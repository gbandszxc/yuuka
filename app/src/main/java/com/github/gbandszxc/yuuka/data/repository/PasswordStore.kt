package com.github.gbandszxc.yuuka.data.repository

import com.github.gbandszxc.yuuka.data.crypto.PasswordVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.crypto.SecretCrypto
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.displayLoginOrigin
import com.github.gbandszxc.yuuka.data.crypto.lanPermission
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.data.crypto.privateLanIp
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.db.SettingDao
import com.github.gbandszxc.yuuka.data.db.SettingEntity
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.WebDavClient
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val VAULT = "password_vault_v1"
private const val LAN_PERMISSIONS = "password_lan_permissions"
private const val FILE = "passwords.v1.json"

class PasswordState(
    val account: String,
    val exists: Boolean = false,
    val enabled: Boolean = false,
    val pending: Boolean = false,
    val vault: PasswordVault? = null,
    val allowedLan: Set<String> = emptySet(),
) {
    val locked get() = exists && vault == null
}

internal fun ResolvedWebDavCredentials.forAccount(id: String): ResolvedWebDavCredentials {
    if (id == AccountIds.DEFAULT) return this
    val base = remotePath.trim().trimEnd('/')
    return copy(remotePath = listOf(base, "accounts", id).filter { it.isNotEmpty() }.joinToString("/"))
}

private class LocalVault(val file: SealedVault, val wrapped: String = "", val pending: Boolean = false) {
    fun key(): ByteArray? = SecretCrypto.vault.decrypt(wrapped).takeIf { it.isNotEmpty() }
        ?.let { Base64.getDecoder().decode(it) }

    fun entity(): SettingEntity = SettingEntity(VAULT, JSONObject().put("file", file.encode())
        .put("key", wrapped).put("pending", pending).toString())
}

private fun readVault(value: String?): LocalVault? {
    val json = JSONObject(value ?: return null)
    return LocalVault(SealedVault.decode(json.getString("file")), json.getString("key"), json.getBoolean("pending"))
}

class PasswordStore internal constructor(
    private val account: StateFlow<String>,
    private val dao: (String) -> SettingDao,
    private val credentials: suspend () -> ResolvedWebDavCredentials?,
    private val client: WebDavClient,
    private val mutex: Mutex,
    private val registerAccount: suspend (ResolvedWebDavCredentials, String) -> Unit,
) {
    private fun permissions(id: String, value: String?): Set<String> {
        val lines = SecretCrypto.vault.decrypt(value.orEmpty()).lines()
        if (lines.first() != id) return emptySet()
        return lines.drop(1).mapNotNull(::lanPermission).toSet()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val states = account.flatMapLatest { id ->
        dao(id).observeAll().map { rows ->
            rows.firstOrNull { it.key == VAULT }?.value to rows.firstOrNull { it.key == LAN_PERMISSIONS }?.value
        }.distinctUntilChanged().map { (value, grants) ->
            try {
                val local = readVault(value)
                PasswordState(
                    account = id,
                    exists = local != null,
                    enabled = local?.file?.enabled == true,
                    pending = local?.pending == true,
                    vault = local?.key()?.let { local.file.open(id, it) },
                    allowedLan = permissions(id, grants),
                )
            } catch (_: Exception) {
                PasswordState(id, exists = true)
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun local(id: String) = readVault(dao(id).getByKey(VAULT)?.value)

    private suspend fun run(id: String, block: suspend () -> SyncResult): SyncResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                check(account.value == id) { "当前账号已切换" }
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncResult(false, if (e is IllegalStateException) e.message.orEmpty() else "密码库操作失败，请检查 WebDAV 配置和网络")
            }
        }
    }

    private suspend fun server(id: String) = credentials()?.forAccount(id) ?: error("请先保存 WebDAV 配置")

    suspend fun prepare(id: String) = run(id) {
        val config = server(id)
        client.ensureRemoteDirectory(config).getOrThrow()
        sync(id, config, restoreOnly = true)
    }

    private fun SealedVault.authenticate(id: String, key: ByteArray): PasswordVault = try {
        open(id, key)
    } catch (_: Exception) {
        error("主密码错误或密码库已损坏")
    }

    suspend fun verifyMaster(id: String, master: String, login: SiteLogin) = run(id) {
        val file = local(id)?.file ?: error("找不到密码库")
        val vault = file.authenticate(id, SealedVault.derive(master, file.salt))
        check(vault.enabled && vault.logins.any { it.id == login.id && it.updatedAt == login.updatedAt }) {
            "密码已变化，请重新打开"
        }
        SyncResult(true, "")
    }

    suspend fun unlock(id: String, master: String, create: Boolean) = run(id) {
        val local = local(id)
        check(create == (local == null)) { "密码库已变化，请重新打开" }
        if (create) check(master.length >= 12 && master.isNotBlank()) { "主密码至少需要 12 位" }
        val salt = local?.file?.salt ?: SealedVault.newSalt()
        val key = SealedVault.derive(master, salt)
        val vault = local?.file?.authenticate(id, key) ?: PasswordVault()
        val wrapped = SecretCrypto.vault.encrypt(Base64.getEncoder().encodeToString(key))
        check(wrapped.isNotBlank()) { "无法使用设备密钥，请稍后再试" }
        if (create) {
            val root = credentials() ?: error("请先保存 WebDAV 配置")
            val config = root.forAccount(id)
            check(client.getBytes(config, FILE, SealedVault.MAX_BYTES).getOrThrow() == null) {
                "云端已有密码库，请重新同步并解锁"
            }
            if (id != AccountIds.DEFAULT) registerAccount(root, id)
            val file = SealedVault.seal(id, salt, key, vault)
            client.putBytes(config, FILE, file.encode().encodeToByteArray(), "application/json", "If-None-Match" to "*").getOrThrow()
            dao(id).upsert(LocalVault(file, wrapped).entity())
            SyncResult(true, "已开启 Yuuka 密码管理器并同步")
        } else {
            dao(id).upsert(LocalVault(local!!.file, wrapped, local.pending).entity())
            SyncResult(true, "密码库已解锁")
        }
    }

    suspend fun select(id: String, enabled: Boolean) = change(id) { it.select(enabled) }

    suspend fun setLanPermission(id: String, address: String, allow: Boolean) = run(id) {
        val grant = lanPermission(address) ?: error("请输入局域网 IPv4 地址")
        val settings = dao(id)
        val current = permissions(id, settings.getByKey(LAN_PERMISSIONS)?.value)
        val next = when {
            !allow -> current - grant
            ':' !in grant -> current.filterNot { privateLanIp(it) == grant }.toSet() + grant
            privateLanIp(grant) in current -> error("此 IP 的全部端口已授权")
            else -> current + grant
        }
        if (next.isEmpty()) {
            settings.deleteByKey(LAN_PERMISSIONS)
        } else {
            val wrapped = SecretCrypto.vault.encrypt(id + "\n" + next.joinToString("\n", transform = ::displayLoginOrigin))
            check(wrapped.isNotBlank()) { "无法保存本机授权" }
            settings.upsert(SettingEntity(LAN_PERMISSIONS, wrapped))
        }
        SyncResult(true, if (allow) "本机已允许该地址" else "已撤销该地址的授权")
    }

    suspend fun save(id: String, login: SiteLogin) = change(id) {
        check(it.enabled) { "请先开启 Yuuka 密码管理器" }
        if (login.origin.startsWith("http://")) {
            val allowed = permissions(id, dao(id).getByKey(LAN_PERMISSIONS)?.value)
            check(loginOrigin(login.origin, allowed) != null) { "请先授权该局域网地址" }
        }
        it.update(login)
    }

    private suspend fun change(id: String, edit: suspend (PasswordVault) -> PasswordVault) = run(id) {
        val local = local(id) ?: error("找不到密码库")
        val key = local.key() ?: error("请先解锁密码库")
        val changed = edit(local.file.open(id, key))
        val file = SealedVault.seal(id, local.file.salt, key, changed)
        dao(id).upsert(LocalVault(file, local.wrapped, pending = true).entity())
        try {
            sync(id, server(id))
            SyncResult(true, "密码库已同步")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SyncResult(true, "已保存在本机，WebDAV 同步失败，请稍后重新同步")
        }
    }

    internal suspend fun sync(
        id: String,
        config: ResolvedWebDavCredentials,
        restoreOnly: Boolean = false,
    ): SyncResult = withContext(Dispatchers.IO) {
        val local = local(id)
        var tag: String? = null
        val bytes = client.getBytes(config, FILE, SealedVault.MAX_BYTES) { tag = it }.getOrThrow()
        val remote = bytes?.let { SealedVault.decode(it.decodeToString()) }
        val downloaded = if (remote == null) 0 else 1
        var uploaded = 0
        if (local == null) {
            if (remote != null) dao(id).upsert(LocalVault(remote).entity())
        } else if (remote != null || !restoreOnly) {
            check(remote == null || remote.salt == local.file.salt) { "云端是另一个密码库，已停止覆盖" }
            val key = local.key()
            if (key == null) {
                check(!local.pending) { "请先解锁本机密码库再同步" }
                if (remote != null && local.wrapped.isEmpty()) dao(id).upsert(LocalVault(remote).entity())
                else check(remote?.encode() == local.file.encode()) { "请先解锁本机密码库再同步" }
            } else {
                val current = local.file.open(id, key)
                val cloud = remote?.open(id, key)
                val merged = cloud?.let { current.merge(it) } ?: current
                val needsUpload = cloud?.encode() != merged.encode()
                val file = when {
                    remote != null && !needsUpload -> remote
                    merged.encode() == current.encode() -> local.file
                    else -> SealedVault.seal(id, local.file.salt, key, merged)
                }
                if (needsUpload && !restoreOnly) {
                    val condition = if (remote == null) "If-None-Match" to "*"
                        else tag?.takeUnless { it.startsWith("W/") }?.let { "If-Match" to it }
                    client.putBytes(config, FILE, file.encode().encodeToByteArray(), "application/json", condition).getOrThrow()
                    uploaded++
                }
                val next = LocalVault(file, local.wrapped, needsUpload && restoreOnly)
                if (next.entity() != local.entity()) dao(id).upsert(next.entity())
            }
        }
        SyncResult(true, "", uploadedCount = uploaded, downloadedCount = downloaded)
    }
}
