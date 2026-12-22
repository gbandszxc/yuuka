package com.github.gbandszxc.yuuka.data.repository

import android.content.Context
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.crypto.PasswordVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.crypto.SecretCrypto
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.VaultError
import com.github.gbandszxc.yuuka.data.crypto.VaultException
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val VAULT = "password_vault_v1"
private const val LAN_PERMISSIONS = "password_lan_permissions"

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

private fun ResolvedWebDavCredentials.vaultFolder() = copy(remotePath = remotePath.trimEnd('/') + "/vaults")

private fun vaultFile(id: String): String {
    require(AccountIds.isValid(id))
    return "$id.json"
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
    private val context: Context,
    scope: CoroutineScope,
    private val account: StateFlow<String>,
    private val dao: (String) -> SettingDao,
    private val credentials: suspend () -> ResolvedWebDavCredentials?,
    private val client: WebDavClient,
    private val mutex: Mutex,
) {
    private fun permissions(id: String, value: String?): Set<String> {
        val lines = SecretCrypto.vault.decrypt(value.orEmpty()).lines()
        if (lines.first() != id) return emptySet()
        return lines.drop(1).mapNotNull(::lanPermission).toSet()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val states: StateFlow<PasswordState> = account.flatMapLatest { id ->
        dao(id).observeByKeys(listOf(VAULT, LAN_PERMISSIONS)).map { rows ->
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
    }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.Eagerly, PasswordState(""))

    private suspend fun local(id: String) = readVault(dao(id).getByKey(VAULT)?.value)

    internal suspend fun unlockedKey(id: String): Pair<String, ByteArray>? = try {
        val local = local(id) ?: return null
        val key = local.key() ?: return null
        local.file.salt to key
    } catch (_: Exception) {
        null
    }

    internal suspend fun exportSealed(id: String) = local(id)?.file?.encode()

    internal suspend fun checkImport(id: String, encoded: String) {
        val incoming = SealedVault.decode(encoded)
        val existing = local(id) ?: return
        check(existing.file.salt == incoming.salt && !existing.pending) {
            context.getString(R.string.pw_error_different_cloud_vault)
        }
        existing.key()?.let { incoming.authenticate(id, it) }
    }

    internal suspend fun importSealed(id: String, encoded: String, verified: Boolean = false) {
        if (!verified) checkImport(id, encoded)
        dao(id).upsert(LocalVault(SealedVault.decode(encoded), pending = true).entity())
    }

    private fun vaultErrorMessage(error: VaultError): String = when (error) {
        VaultError.DuplicateLogin -> context.getString(R.string.vault_error_duplicate_login)
        VaultError.StaleLogin -> context.getString(R.string.vault_error_stale_login)
        VaultError.VaultTooLarge -> context.getString(R.string.vault_error_too_large)
    }

    private suspend fun run(id: String, block: suspend () -> SyncResult): SyncResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                check(account.value == id) { context.getString(R.string.pw_error_account_switched) }
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: VaultException) {
                SyncResult(false, vaultErrorMessage(e.error))
            } catch (e: Exception) {
                SyncResult(
                    false,
                    if (e is IllegalStateException) e.message.orEmpty()
                    else context.getString(R.string.pw_error_operation_failed),
                )
            }
        }
    }

    private suspend fun server() =
        credentials() ?: error(context.getString(R.string.pw_error_save_webdav_first))

    suspend fun prepare(id: String) = run(id) {
        if (local(id) == null) sync(id, server(), restoreOnly = true)
        else SyncResult(true, "")
    }

    private fun SealedVault.authenticate(id: String, key: ByteArray): PasswordVault = try {
        open(id, key)
    } catch (_: Exception) {
        error(context.getString(R.string.pw_error_auth_or_corrupt))
    }

    suspend fun verifyMaster(id: String, master: String, login: SiteLogin) = run(id) {
        val file = local(id)?.file ?: error(context.getString(R.string.pw_error_vault_not_found))
        val vault = file.authenticate(id, SealedVault.derive(master, file.salt))
        check(vault.enabled && vault.logins.any { it.id == login.id && it.updatedAt == login.updatedAt }) {
            context.getString(R.string.pw_error_password_changed)
        }
        SyncResult(true, "")
    }

    suspend fun unlock(id: String, master: String, create: Boolean) = run(id) {
        val local = local(id)
        check(create == (local == null)) { context.getString(R.string.pw_error_vault_changed) }
        if (create) check(master.length >= 12 && master.isNotBlank()) {
            context.getString(R.string.pw_error_master_too_short)
        }
        val salt = local?.file?.salt ?: SealedVault.newSalt()
        val key = SealedVault.derive(master, salt)
        val vault = local?.file?.authenticate(id, key) ?: PasswordVault()
        val wrapped = SecretCrypto.vault.encrypt(Base64.getEncoder().encodeToString(key))
        check(wrapped.isNotBlank()) { context.getString(R.string.pw_error_keystore_unavailable) }
        if (create) {
            val config = server().vaultFolder()
            client.ensureRemoteDirectory(config).getOrThrow()
            check(client.getBytes(config, vaultFile(id), SealedVault.MAX_BYTES).getOrThrow() == null) {
                context.getString(R.string.pw_error_cloud_vault_exists)
            }
            val file = SealedVault.seal(id, salt, key, vault)
            client.putBytes(config, vaultFile(id), file.encode().encodeToByteArray(), "application/json", "If-None-Match" to "*").getOrThrow()
            dao(id).upsert(LocalVault(file, wrapped).entity())
            SyncResult(true, context.getString(R.string.pw_enabled_and_synced))
        } else {
            dao(id).upsert(LocalVault(local!!.file, wrapped, local.pending).entity())
            SyncResult(true, context.getString(R.string.pw_unlocked))
        }
    }

    suspend fun select(id: String, enabled: Boolean) = change(id) { it.select(enabled) }

    suspend fun setLanPermission(id: String, address: String, allow: Boolean) = run(id) {
        val grant = lanPermission(address) ?: error(context.getString(R.string.pw_error_invalid_lan_address))
        val settings = dao(id)
        val current = permissions(id, settings.getByKey(LAN_PERMISSIONS)?.value)
        val next = when {
            !allow -> current - grant
            ':' !in grant -> current.filterNot { privateLanIp(it) == grant }.toSet() + grant
            privateLanIp(grant) in current -> error(context.getString(R.string.pw_error_all_ports_allowed))
            else -> current + grant
        }
        if (next.isEmpty()) {
            settings.deleteByKey(LAN_PERMISSIONS)
        } else {
            val wrapped = SecretCrypto.vault.encrypt(id + "\n" + next.joinToString("\n", transform = ::displayLoginOrigin))
            check(wrapped.isNotBlank()) { context.getString(R.string.pw_error_lan_save_failed) }
            settings.upsert(SettingEntity(LAN_PERMISSIONS, wrapped))
        }
        SyncResult(
            true,
            context.getString(if (allow) R.string.pw_lan_allowed else R.string.pw_lan_revoked),
        )
    }

    suspend fun save(id: String, login: SiteLogin) = change(id) {
        check(it.enabled) { context.getString(R.string.pw_error_enable_first) }
        if (login.origin.startsWith("http://")) {
            val allowed = permissions(id, dao(id).getByKey(LAN_PERMISSIONS)?.value)
            check(loginOrigin(login.origin, allowed) != null) {
                context.getString(R.string.pw_error_authorize_lan_first)
            }
        }
        it.update(login)
    }

    private suspend fun change(id: String, edit: suspend (PasswordVault) -> PasswordVault) = run(id) {
        val local = local(id) ?: error(context.getString(R.string.pw_error_vault_not_found))
        val key = local.key() ?: error(context.getString(R.string.pw_error_unlock_first))
        val changed = edit(local.file.open(id, key))
        val file = SealedVault.seal(id, local.file.salt, key, changed)
        dao(id).upsert(LocalVault(file, local.wrapped, pending = true).entity())
        try {
            sync(id, server())
            SyncResult(true, context.getString(R.string.pw_synced))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SyncResult(true, context.getString(R.string.pw_saved_locally_sync_failed))
        }
    }

    internal suspend fun sync(
        id: String,
        root: ResolvedWebDavCredentials,
        restoreOnly: Boolean = false,
    ): SyncResult = withContext(Dispatchers.IO) {
        val config = root.vaultFolder()
        val local = local(id)
        var tag: String? = null
        val bytes = client.getBytes(config, vaultFile(id), SealedVault.MAX_BYTES) { tag = it }.getOrThrow()
        val remote = bytes?.let { SealedVault.decode(it.decodeToString()) }
        val downloaded = if (remote == null) 0 else 1
        if (local == null) {
            if (remote != null) dao(id).upsert(LocalVault(remote).entity())
        } else if (remote != null || !restoreOnly) {
            check(remote == null || remote.salt == local.file.salt) {
                context.getString(R.string.pw_error_different_cloud_vault)
            }
            val key = local.key()
            if (key == null) {
                check(!local.pending) { context.getString(R.string.pw_error_unlock_before_sync) }
                if (remote != null && local.wrapped.isEmpty()) dao(id).upsert(LocalVault(remote).entity())
                else check(remote?.encode() == local.file.encode()) {
                    context.getString(R.string.pw_error_unlock_before_sync)
                }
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
                    if (remote == null) client.ensureRemoteDirectory(config).getOrThrow()
                    client.putBytes(config, vaultFile(id), file.encode().encodeToByteArray(), "application/json", condition).getOrThrow()
                }
                val next = LocalVault(file, local.wrapped, needsUpload && restoreOnly)
                if (next.entity() != local.entity()) dao(id).upsert(next.entity())
            }
        }
        SyncResult(true, "", downloadedCount = downloaded)
    }
}
