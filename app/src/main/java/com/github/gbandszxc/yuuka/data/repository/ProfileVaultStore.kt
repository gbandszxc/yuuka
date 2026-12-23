package com.github.gbandszxc.yuuka.data.repository

import android.content.Context
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfile
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfileVault
import com.github.gbandszxc.yuuka.data.crypto.SealedProfileVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.crypto.SecretCrypto
import com.github.gbandszxc.yuuka.data.crypto.VaultError
import com.github.gbandszxc.yuuka.data.crypto.VaultException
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

private const val PROFILE_LOCAL = "profile_vault_local_v1"
private const val PROFILE_VAULT = "profile_vault_v1"

data class ProfileVaultState(
    val account: String,
    val profiles: List<AutofillProfile> = emptyList(),
    val defaultProfileId: String? = null,
    val syncExists: Boolean = false,
    val syncLocked: Boolean = false,
    val syncPending: Boolean = false,
) {
    val defaultProfile: AutofillProfile?
        get() = profiles.firstOrNull { it.id == defaultProfileId } ?: profiles.firstOrNull()
}

sealed interface ProfileCloudPrepareResult {
    data object AutoSynced : ProfileCloudPrepareResult
    data object NeedsCreate : ProfileCloudPrepareResult
    data object NeedsUnlock : ProfileCloudPrepareResult
    data class Error(val message: String) : ProfileCloudPrepareResult
}

private fun ResolvedWebDavCredentials.vaultFolder() = copy(remotePath = remotePath.trimEnd('/') + "/vaults")

private fun profileVaultFile(id: String): String {
    require(AccountIds.isValid(id))
    return "$id.profile.json"
}

private class LocalProfileVault(val file: SealedProfileVault, val wrapped: String = "", val pending: Boolean = false) {
    fun key(): ByteArray? = SecretCrypto.profileVault.decrypt(wrapped).takeIf { it.isNotEmpty() }
        ?.let { Base64.getDecoder().decode(it) }

    fun entity(): SettingEntity = SettingEntity(
        PROFILE_VAULT,
        JSONObject().put("file", file.encode()).put("key", wrapped).put("pending", pending).toString(),
    )
}

private fun readSealedProfile(value: String?): LocalProfileVault? {
    val json = JSONObject(value ?: return null)
    return LocalProfileVault(SealedProfileVault.decode(json.getString("file")), json.getString("key"), json.getBoolean("pending"))
}

private fun readLocalProfilePlain(value: String?): AutofillProfileVault? {
    val raw = SecretCrypto.profileVault.decrypt(value.orEmpty())
    if (raw.isBlank()) return null
    return AutofillProfileVault.decode(raw)
}

class ProfileVaultStore internal constructor(
    private val context: Context,
    scope: CoroutineScope,
    private val account: StateFlow<String>,
    private val dao: (String) -> SettingDao,
    private val credentials: suspend () -> ResolvedWebDavCredentials?,
    private val passwordKey: suspend (String) -> Pair<String, ByteArray>?,
    private val client: WebDavClient,
    private val mutex: Mutex,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val states: StateFlow<ProfileVaultState> = account.flatMapLatest { id ->
        dao(id).observeByKeys(listOf(PROFILE_LOCAL, PROFILE_VAULT)).map { rows ->
            rows.firstOrNull { it.key == PROFILE_LOCAL }?.value to rows.firstOrNull { it.key == PROFILE_VAULT }?.value
        }.distinctUntilChanged().map { (localRaw, vaultRaw) ->
            try {
                val localVault = readLocalProfilePlain(localRaw)
                val sealedEntry = readSealedProfile(vaultRaw)
                val vaultKey = sealedEntry?.key()
                val sealedPlain = if (sealedEntry != null && vaultKey != null) {
                    runCatching { sealedEntry.file.open(id, vaultKey) }.getOrNull()
                } else null
                val resolved = localVault ?: sealedPlain ?: AutofillProfileVault()
                ProfileVaultState(
                    account = id,
                    profiles = resolved.profiles,
                    defaultProfileId = resolved.defaultProfile?.id,
                    syncExists = sealedEntry != null,
                    syncLocked = sealedEntry != null && vaultKey == null,
                    syncPending = sealedEntry?.pending == true,
                )
            } catch (_: Exception) {
                ProfileVaultState(id, syncExists = vaultRaw != null, syncLocked = vaultRaw != null)
            }
        }
    }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.Eagerly, ProfileVaultState(""))

    private suspend fun localSealed(id: String) = readSealedProfile(dao(id).getByKey(PROFILE_VAULT)?.value)

    private suspend fun localPlain(id: String) =
        runCatching { readLocalProfilePlain(dao(id).getByKey(PROFILE_LOCAL)?.value) }.getOrNull() ?: AutofillProfileVault()

    private fun wrapKey(key: ByteArray): String {
        val wrapped = SecretCrypto.profileVault.encrypt(Base64.getEncoder().encodeToString(key))
        check(wrapped.isNotBlank()) { context.getString(R.string.pw_error_keystore_unavailable) }
        return wrapped
    }

    private suspend fun writeLocalPlain(id: String, vault: AutofillProfileVault) {
        val encrypted = SecretCrypto.profileVault.encrypt(vault.encode())
        check(encrypted.isNotBlank()) { context.getString(R.string.pw_error_keystore_unavailable) }
        dao(id).upsert(SettingEntity(PROFILE_LOCAL, encrypted))
    }

    private fun SealedProfileVault.authenticate(id: String, key: ByteArray): AutofillProfileVault = try {
        open(id, key)
    } catch (_: Exception) {
        error(context.getString(R.string.pw_error_auth_or_corrupt))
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

    suspend fun saveProfile(id: String, profile: AutofillProfile, selectDefault: Boolean = false): SyncResult =
        change(id) { it.upsert(profile, selectDefault) }

    suspend fun deleteProfile(id: String, profileId: String): SyncResult =
        change(id) { it.delete(profileId) }

    suspend fun selectDefault(id: String, profileId: String?): SyncResult =
        change(id) { it.selectDefault(profileId) }

    private suspend fun change(id: String, edit: (AutofillProfileVault) -> AutofillProfileVault): SyncResult = run(id) {
        val currentLocal = localPlain(id)
        val sealed = localSealed(id)
        val key = sealed?.key()
        val base = if (sealed != null && key != null) {
            runCatching { sealed.file.open(id, key) }.getOrNull()?.let(currentLocal::merge) ?: currentLocal
        } else currentLocal
        val updated = edit(base)
        writeLocalPlain(id, updated)
        if (sealed != null && key != null) {
            val file = SealedProfileVault.seal(id, sealed.file.salt, key, updated)
            dao(id).upsert(LocalProfileVault(file, sealed.wrapped, pending = true).entity())
            try {
                val cred = credentials() ?: return@run SyncResult(true, "")
                sync(id, cred)
                SyncResult(true, context.getString(R.string.pw_synced))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SyncResult(true, context.getString(R.string.pw_saved_locally_sync_failed))
            }
        } else {
            SyncResult(true, "")
        }
    }

    suspend fun prepareCloudSync(id: String): ProfileCloudPrepareResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                check(account.value == id) { context.getString(R.string.pw_error_account_switched) }
                val root = credentials()
                    ?: return@withLock ProfileCloudPrepareResult.Error(context.getString(R.string.pw_error_save_webdav_first))
                val config = root.vaultFolder()
                val sealed = localSealed(id)
                val plain = localPlain(id)
                val pw = passwordKey(id)
                var tag: String? = null
                val bytes = client.getBytes(config, profileVaultFile(id), SealedProfileVault.MAX_BYTES) { tag = it }.getOrThrow()
                val remote = bytes?.let { SealedProfileVault.decode(it.decodeToString()) }
                if (sealed == null) {
                    if (remote == null) {
                        if (pw == null) return@withLock ProfileCloudPrepareResult.NeedsCreate
                        val file = SealedProfileVault.seal(id, pw.first, pw.second, plain)
                        client.ensureRemoteDirectory(config).getOrThrow()
                        client.putBytes(config, profileVaultFile(id), file.encode().encodeToByteArray(), "application/json", "If-None-Match" to "*").getOrThrow()
                        dao(id).upsert(LocalProfileVault(file, wrapKey(pw.second)).entity())
                        return@withLock ProfileCloudPrepareResult.AutoSynced
                    }
                    if (pw != null && remote.salt == pw.first) {
                        val remotePlain = runCatching { remote.open(id, pw.second) }.getOrNull()
                        if (remotePlain != null) {
                            mergeAndStore(id, config, plain, remote, remotePlain, pw.second, wrapKey(pw.second), tag, upload = true)
                            return@withLock ProfileCloudPrepareResult.AutoSynced
                        }
                    }
                    dao(id).upsert(LocalProfileVault(remote).entity())
                    return@withLock ProfileCloudPrepareResult.NeedsUnlock
                }
                if (sealed.key() != null) {
                    sync(id, root)
                    return@withLock ProfileCloudPrepareResult.AutoSynced
                }
                if (pw != null && sealed.file.salt == pw.first && (remote == null || remote.salt == pw.first)) {
                    val localOpened = runCatching { sealed.file.open(id, pw.second) }.getOrNull()
                    val remoteOpened = remote?.let { runCatching { it.open(id, pw.second) }.getOrNull() }
                    if (localOpened != null && (remote == null || remoteOpened != null)) {
                        val base = remoteOpened?.let(localOpened::merge) ?: localOpened
                        mergeAndStore(id, config, plain, remote, base, pw.second, wrapKey(pw.second), tag, upload = true)
                        return@withLock ProfileCloudPrepareResult.AutoSynced
                    }
                }
                ProfileCloudPrepareResult.NeedsUnlock
            } catch (e: CancellationException) {
                throw e
            } catch (e: VaultException) {
                ProfileCloudPrepareResult.Error(vaultErrorMessage(e.error))
            } catch (e: Exception) {
                ProfileCloudPrepareResult.Error(
                    if (e is IllegalStateException) e.message.orEmpty()
                    else context.getString(R.string.pw_error_operation_failed),
                )
            }
        }
    }

    private suspend fun mergeAndStore(
        id: String,
        config: ResolvedWebDavCredentials,
        localPlain: AutofillProfileVault,
        remote: SealedProfileVault?,
        remotePlain: AutofillProfileVault,
        key: ByteArray,
        wrapped: String,
        tag: String?,
        upload: Boolean,
    ) {
        val merged = localPlain.merge(remotePlain)
        val salt = remote?.salt ?: passwordKey(id)?.first ?: SealedVault.newSalt()
        val needsUpload = remote == null || remotePlain.encode() != merged.encode()
        val file = if (remote != null && !needsUpload) remote else SealedProfileVault.seal(id, salt, key, merged)
        if (needsUpload && upload) {
            val condition = if (remote == null) "If-None-Match" to "*"
            else tag?.takeUnless { it.startsWith("W/") }?.let { "If-Match" to it }
            if (remote == null) client.ensureRemoteDirectory(config).getOrThrow()
            client.putBytes(config, profileVaultFile(id), file.encode().encodeToByteArray(), "application/json", condition).getOrThrow()
        }
        writeLocalPlain(id, merged)
        dao(id).upsert(LocalProfileVault(file, wrapped, needsUpload && !upload).entity())
    }

    suspend fun unlockOrCreateCloudSync(id: String, master: String, create: Boolean): SyncResult = run(id) {
        val sealed = localSealed(id)
        check(create == (sealed == null)) { context.getString(R.string.pw_error_vault_changed) }
        val plain = localPlain(id)
        if (create) {
            check(master.length >= 12 && master.isNotBlank()) { context.getString(R.string.pw_error_master_too_short) }
            val salt = SealedVault.newSalt()
            val key = SealedVault.derive(master, salt)
            val wrapped = wrapKey(key)
            val config = server().vaultFolder()
            client.ensureRemoteDirectory(config).getOrThrow()
            check(client.getBytes(config, profileVaultFile(id), SealedProfileVault.MAX_BYTES).getOrThrow() == null) {
                context.getString(R.string.pw_error_cloud_vault_exists)
            }
            val file = SealedProfileVault.seal(id, salt, key, plain)
            client.putBytes(config, profileVaultFile(id), file.encode().encodeToByteArray(), "application/json", "If-None-Match" to "*").getOrThrow()
            dao(id).upsert(LocalProfileVault(file, wrapped).entity())
            return@run SyncResult(true, context.getString(R.string.pw_synced))
        }
        val existing = requireNotNull(sealed)
        val key = SealedVault.derive(master, existing.file.salt)
        val localOpened = existing.file.authenticate(id, key)
        val wrapped = wrapKey(key)
        val root = credentials()
        if (root == null) {
            val merged = localOpened.merge(plain)
            val file = if (merged.encode() == localOpened.encode()) existing.file
            else SealedProfileVault.seal(id, existing.file.salt, key, merged)
            writeLocalPlain(id, merged)
            dao(id).upsert(LocalProfileVault(file, wrapped, existing.pending || merged.encode() != localOpened.encode()).entity())
            return@run SyncResult(true, context.getString(R.string.pw_unlocked))
        }
        val config = root.vaultFolder()
        var tag: String? = null
        val remote = try {
            client.getBytes(config, profileVaultFile(id), SealedProfileVault.MAX_BYTES) { tag = it }.getOrThrow()
                ?.let { SealedProfileVault.decode(it.decodeToString()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            val merged = localOpened.merge(plain)
            val file = if (merged.encode() == localOpened.encode()) existing.file
            else SealedProfileVault.seal(id, existing.file.salt, key, merged)
            writeLocalPlain(id, merged)
            dao(id).upsert(LocalProfileVault(file, wrapped, existing.pending || merged.encode() != localOpened.encode()).entity())
            return@run SyncResult(true, context.getString(R.string.pw_saved_locally_sync_failed))
        }
        check(remote == null || remote.salt == existing.file.salt) {
            context.getString(R.string.pw_error_different_cloud_vault)
        }
        val remoteOpened = remote?.authenticate(id, key)
        val merged = (remoteOpened?.let(localOpened::merge) ?: localOpened).merge(plain)
        val needsUpload = remoteOpened?.encode() != merged.encode()
        val file = when {
            remote != null && !needsUpload -> remote
            merged.encode() == localOpened.encode() -> existing.file
            else -> SealedProfileVault.seal(id, existing.file.salt, key, merged)
        }
        writeLocalPlain(id, merged)
        var pending = needsUpload
        if (needsUpload) {
            try {
                val condition = if (remote == null) "If-None-Match" to "*"
                else tag?.takeUnless { it.startsWith("W/") }?.let { "If-Match" to it }
                if (remote == null) client.ensureRemoteDirectory(config).getOrThrow()
                client.putBytes(config, profileVaultFile(id), file.encode().encodeToByteArray(), "application/json", condition).getOrThrow()
                pending = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                pending = true
            }
        }
        dao(id).upsert(LocalProfileVault(file, wrapped, pending).entity())
        SyncResult(true, context.getString(if (pending) R.string.pw_saved_locally_sync_failed else R.string.pw_unlocked))
    }

    internal suspend fun hasExportableData(id: String): Boolean =
        localSealed(id) != null || localPlain(id).profiles.isNotEmpty()

    internal suspend fun exportSealed(id: String, fallbackPassword: String? = null): String? {
        val sealed = localSealed(id)
        val plain = localPlain(id)
        if (sealed != null) {
            val key = sealed.key() ?: return sealed.file.encode()
            val opened = runCatching { sealed.file.open(id, key) }.getOrNull() ?: return sealed.file.encode()
            val merged = opened.merge(plain)
            return if (merged.encode() == opened.encode()) sealed.file.encode()
            else SealedProfileVault.seal(id, sealed.file.salt, key, merged).encode()
        }
        if (plain.profiles.isEmpty()) return null
        val pw = passwordKey(id)
        if (pw != null) {
            return SealedProfileVault.seal(id, pw.first, pw.second, plain).encode()
        }
        val backupPassword = fallbackPassword?.takeIf { it.isNotBlank() } ?: return null
        val salt = SealedVault.newSalt()
        val key = SealedVault.derive(backupPassword, salt)
        return SealedProfileVault.seal(id, salt, key, plain).encode()
    }

    internal suspend fun checkImport(id: String, encoded: String) {
        val incoming = SealedProfileVault.decode(encoded)
        val existing = localSealed(id) ?: return
        check(existing.file.salt == incoming.salt && !existing.pending) {
            context.getString(R.string.pw_error_different_cloud_vault)
        }
        existing.key()?.let { incoming.authenticate(id, it) }
    }

    internal suspend fun importSealed(
        id: String,
        encoded: String,
        verified: Boolean = false,
        unlockPassword: String? = null,
    ) {
        if (!verified) checkImport(id, encoded)
        val incoming = SealedProfileVault.decode(encoded)
        val existing = localSealed(id)
        val existingMatch = existing?.takeIf { it.file.salt == incoming.salt }?.key()?.let { key ->
            runCatching { key to incoming.open(id, key) }.getOrNull()
        }
        if (existingMatch != null) {
            writeLocalPlain(id, existingMatch.second)
            dao(id).upsert(LocalProfileVault(incoming, wrapKey(existingMatch.first), pending = true).entity())
            return
        }
        val pwMatch = passwordKey(id)?.takeIf { it.first == incoming.salt }?.let { pw ->
            runCatching { pw.second to incoming.open(id, pw.second) }.getOrNull()
        }
        if (pwMatch != null) {
            writeLocalPlain(id, pwMatch.second)
            dao(id).upsert(LocalProfileVault(incoming, wrapKey(pwMatch.first), pending = true).entity())
            return
        }
        val backupMatch = unlockPassword?.takeIf { it.isNotBlank() }?.let { pwd ->
            runCatching {
                val derived = SealedVault.derive(pwd, incoming.salt)
                derived to incoming.open(id, derived)
            }.getOrNull()
        }
        if (backupMatch != null) {
            writeLocalPlain(id, backupMatch.second)
            if (existing == null || existing.file.salt != incoming.salt) {
                dao(id).deleteByKey(PROFILE_VAULT)
            } else {
                dao(id).upsert(LocalProfileVault(incoming, wrapKey(backupMatch.first), pending = true).entity())
            }
            return
        }
        dao(id).deleteByKey(PROFILE_LOCAL)
        dao(id).upsert(LocalProfileVault(incoming, pending = true).entity())
    }

    internal suspend fun sync(
        id: String,
        root: ResolvedWebDavCredentials,
        restoreOnly: Boolean = false,
    ): SyncResult = withContext(Dispatchers.IO) {
        val config = root.vaultFolder()
        val sealed = localSealed(id)
        val plain = localPlain(id)
        var tag: String? = null
        val bytes = client.getBytes(config, profileVaultFile(id), SealedProfileVault.MAX_BYTES) { tag = it }.getOrThrow()
        val remote = bytes?.let { SealedProfileVault.decode(it.decodeToString()) }
        val downloaded = if (remote == null) 0 else 1
        if (sealed == null) {
            val pw = passwordKey(id)
            if (remote == null) {
                if (!restoreOnly && plain.profiles.isNotEmpty()) {
                    if (pw != null) {
                        val file = SealedProfileVault.seal(id, pw.first, pw.second, plain)
                        client.ensureRemoteDirectory(config).getOrThrow()
                        client.putBytes(config, profileVaultFile(id), file.encode().encodeToByteArray(), "application/json", "If-None-Match" to "*").getOrThrow()
                        dao(id).upsert(LocalProfileVault(file, wrapKey(pw.second)).entity())
                    } else {
                        return@withContext SyncResult(false, context.getString(R.string.profile_sync_needs_master), downloadedCount = 0)
                    }
                }
            } else if (pw != null && remote.salt == pw.first) {
                val remotePlain = runCatching { remote.open(id, pw.second) }.getOrNull()
                if (remotePlain != null) {
                    mergeAndStore(id, config, plain, remote, remotePlain, pw.second, wrapKey(pw.second), tag, upload = !restoreOnly)
                } else {
                    dao(id).upsert(LocalProfileVault(remote).entity())
                    return@withContext SyncResult(false, context.getString(R.string.pw_error_unlock_before_sync), downloadedCount = downloaded)
                }
            } else {
                dao(id).upsert(LocalProfileVault(remote).entity())
                return@withContext SyncResult(false, context.getString(R.string.pw_error_unlock_before_sync), downloadedCount = downloaded)
            }
        } else if (remote != null || !restoreOnly) {
            check(remote == null || remote.salt == sealed.file.salt) {
                context.getString(R.string.pw_error_different_cloud_vault)
            }
            val key = sealed.key()
            if (key == null) {
                val pw = passwordKey(id)
                if (pw != null && sealed.file.salt == pw.first && (remote == null || remote.salt == pw.first)) {
                    val localOpened = runCatching { sealed.file.open(id, pw.second) }.getOrNull()
                    val remoteOpened = remote?.let { runCatching { it.open(id, pw.second) }.getOrNull() }
                    if (localOpened != null && (remote == null || remoteOpened != null)) {
                        val base = remoteOpened?.let(localOpened::merge) ?: localOpened
                        mergeAndStore(id, config, plain, remote, base, pw.second, wrapKey(pw.second), tag, upload = !restoreOnly)
                        return@withContext SyncResult(true, "", downloadedCount = downloaded)
                    }
                }
                check(!sealed.pending) { context.getString(R.string.pw_error_unlock_before_sync) }
                if (remote != null && sealed.wrapped.isEmpty()) dao(id).upsert(LocalProfileVault(remote).entity())
                else check(remote?.encode() == sealed.file.encode()) {
                    context.getString(R.string.pw_error_unlock_before_sync)
                }
                return@withContext SyncResult(false, context.getString(R.string.pw_error_unlock_before_sync), downloadedCount = downloaded)
            } else {
                val sealedOpened = sealed.file.open(id, key)
                val current = sealedOpened.merge(plain)
                val cloud = remote?.open(id, key)
                val merged = cloud?.let(current::merge) ?: current
                val needsUpload = cloud?.encode() != merged.encode()
                val file = when {
                    remote != null && !needsUpload -> remote
                    merged.encode() == sealedOpened.encode() -> sealed.file
                    else -> SealedProfileVault.seal(id, sealed.file.salt, key, merged)
                }
                if (needsUpload && !restoreOnly) {
                    val condition = if (remote == null) "If-None-Match" to "*"
                    else tag?.takeUnless { it.startsWith("W/") }?.let { "If-Match" to it }
                    if (remote == null) client.ensureRemoteDirectory(config).getOrThrow()
                    client.putBytes(config, profileVaultFile(id), file.encode().encodeToByteArray(), "application/json", condition).getOrThrow()
                }
                if (merged.encode() != plain.encode()) writeLocalPlain(id, merged)
                val next = LocalProfileVault(file, sealed.wrapped, needsUpload && restoreOnly)
                if (next.entity() != sealed.entity()) dao(id).upsert(next.entity())
            }
        }
        SyncResult(true, "", downloadedCount = downloaded)
    }
}
