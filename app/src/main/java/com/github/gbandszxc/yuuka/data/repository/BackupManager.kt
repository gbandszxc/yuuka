package com.github.gbandszxc.yuuka.data.repository

import android.content.Context
import android.net.Uri
import android.os.Build
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.db.RegistryMetaDao
import com.github.gbandszxc.yuuka.data.db.RegistryMetaEntity
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity
import com.github.gbandszxc.yuuka.data.db.WebDavConfigEntity
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.toHex
import com.github.gbandszxc.yuuka.data.sync.*
import com.github.gbandszxc.yuuka.data.sync.BackupPart.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class BackupManager internal constructor(
    private val context: Context,
    private val repo: YuukaRepository,
    private val cloud: CloudBackups,
    private val mutex: Mutex,
    private val meta: RegistryMetaDao,
) {
    internal var readTabs: (suspend (String) -> List<SessionTabEntity>?)? = null
    internal var restoreTabs: (suspend (String, List<SessionTabEntity>) -> Unit)? = null

    private data class Pending(
        val summary: BackupSummary,
        val file: File,
        val encrypted: Boolean,
        val password: String?,
        val endpoint: String? = null,
        val head: String? = null,
    )

    @Volatile private var pending: Pending? = null
    private val cache get() = File(context.cacheDir, "webdav-current.zip")
    private fun previewTempFile(id: String) = File(context.cacheDir, "backup-preview-$id.zip")
    private val device get() = Build.MODEL.ifBlank { Build.MANUFACTURER }

    private fun fail(message: Int): Nothing = throw WebDavClientException(context.getString(message))

    private suspend fun <T> operation(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                repo.awaitInitialized()
                block()
            } catch (e: Exception) {
                when (e) {
                    is CancellationException, is BackupPasswordException, is GenerationChangedException,
                    is WebDavClientException -> throw e
                    is BackupConflictException -> fail(R.string.webdav_error_conflict)
                    else -> fail(R.string.snapshot_failed)
                }
            }
        }
    }

    private suspend fun credentials() = repo.getResolvedWebDavCredentials() ?: fail(R.string.webdav_error_not_configured)

    private fun ResolvedWebDavCredentials.endpoint(): String {
        val key = listOf(serverUrl.trimEnd('/'), username, remotePath.trim('/')).joinToString("\u0000")
        return "snapshot.generation." + SharedHttp.sha256Hex(key.toByteArray())
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { stream ->
            val buffer = ByteArray(65536)
            while (true) {
                val length = stream.read(buffer)
                if (length < 0) break
                digest.update(buffer, 0, length)
            }
        }
        return digest.digest().toHex()
    }

    private fun BackupBundle.summary(file: File, manual: Boolean, hash: String = file.sha256(), encrypted: Boolean = BackupArchive.isEncrypted(file)) = BackupSummary(
        UUID.randomUUID().toString(), createdAt, device, file.length(), hash,
        encrypted, active.size, counts(), manual,
    )

    private suspend fun remote(
        config: ResolvedWebDavCredentials,
        item: BackupSummary,
        password: String?,
        target: File = cache,
    ): BackupBundle {
        if (item.encrypted && password.isNullOrEmpty()) throw BackupPasswordException()
        if (!target.isFile || target.length() != item.size || target.sha256() != item.sha256) {
            cloud.download(config, item, target)
        }
        val bundle = BackupArchive.read(target, password, expectEncrypted = item.encrypted)
        require(bundle.createdAt == item.createdAt && bundle.device == item.device && bundle.active.size == item.accounts)
        require(bundle.counts() == item.counts && Vault !in item.counts && AiVault !in item.counts && ProfileVault !in item.counts)
        return bundle
    }

    private suspend fun publish(
        config: ResolvedWebDavCredentials,
        index: CloudIndex,
        bundle: BackupBundle,
        password: String?,
        manual: Boolean,
        reset: Boolean,
    ): CloudIndex {
        require(password == null || password.length >= 8 && password.isNotBlank())
        val file = cache
        BackupArchive.write(file, bundle, password)
        val item = bundle.summary(file, manual)
        return cloud.publish(config, index, item, file, reset)
    }

    private suspend fun result(config: WebDavConfigEntity, message: Int): SyncResult {
        val result = SyncResult(true, context.getString(message))
        repo.backupConfig().upsert(config.copy(lastSyncAt = result.syncedAt, lastSyncStatus = result.message))
        return result
    }

    suspend fun list(): List<BackupSummary> = operation { cloud.list(credentials()).backups }

    suspend fun sync(password: String? = null, acceptGeneration: String? = null): SyncResult =
        synchronize(password, acceptGeneration, manual = false)

    suspend fun create(
        password: String? = null,
        includeTabs: Boolean = false,
        overwrite: Boolean = false,
        currentPassword: String? = null,
    ): SyncResult = synchronize(currentPassword, null, manual = true, includeTabs, overwrite, password)

    private suspend fun synchronize(
        password: String?,
        accepted: String?,
        manual: Boolean,
        includeTabs: Boolean = false,
        overwrite: Boolean = false,
        newPassword: String? = null,
    ) = operation {
        val config = credentials()
        val settings = requireNotNull(repo.backupConfig().get())
        val parts = settings.syncParts() + if (includeTabs) setOf(Tabs) else emptySet()
        val index = cloud.list(config)
        val head = index.backups.firstOrNull()
        val generation = meta.getValue(config.endpoint())
        if (!overwrite && head != null && generation != null && generation != index.generation && accepted != head.id) {
            val counts = repo.backupCounts(head.counts.keys).values
                .flatMap { it.entries }
                .groupBy({ it.key }, { it.value })
                .mapValues { (_, list) -> list.sum() }
            throw GenerationChangedException(head, counts, generation == LOCAL_RESTORE)
        }
        val local = BackupBundle(System.currentTimeMillis(), device, repo.backupAccounts(parts))
        val remote = head?.let { remote(config, it, password) }
        val combined = local.copy(accounts = syncAccounts(local.accounts, remote?.accounts.orEmpty(), overwrite))
        val changed = manual || combined.accounts != remote?.accounts
        val next = if (changed) {
            publish(config, index, combined, newPassword ?: password.takeIf { head?.encrypted == true }, manual, overwrite)
        } else index
        if (!manual) repo.applyBackup(combined.accounts, local.accounts, parts - Tabs)
        meta.upsert(RegistryMetaEntity(config.endpoint(), next.generation))
        val pendingVaults = mutableSetOf<BackupPart>()
        suspend fun syncVault(part: BackupPart, sync: suspend () -> SyncResult) {
            try {
                if (!sync().success) pendingVaults.add(part)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                pendingVaults.add(part)
            }
        }
        for (account in combined.active) {
            syncVault(Vault) { repo.passwords.sync(account.record.id, config) }
            if (settings.syncAiVault) {
                syncVault(AiVault) { repo.aiConfigs.sync(account.record.id, config) }
            }
            if (settings.syncProfileVault) {
                syncVault(ProfileVault) { repo.profileVault.sync(account.record.id, config) }
            }
        }
        result(settings, when {
            pendingVaults.size > 1 -> R.string.snapshot_vault_pending
            Vault in pendingVaults -> R.string.snapshot_password_vault_pending
            AiVault in pendingVaults -> R.string.snapshot_ai_vault_pending
            ProfileVault in pendingVaults -> R.string.snapshot_profile_vault_pending
            overwrite -> R.string.snapshot_overwritten
            manual -> R.string.snapshot_created
            else -> R.string.snapshot_synced
        })
    }

    suspend fun export(uri: Uri, includeTabs: Boolean, includeVault: Boolean, password: String? = null) = operation {
        require(password == null || password.length >= 8 && password.isNotBlank())
        require(!includeVault || password != null)
        val parts = standardParts.toMutableSet()
        if (includeTabs) parts.add(Tabs)
        if (includeVault) {
            parts.add(Vault)
            parts.add(AiVault)
            parts.add(ProfileVault)
        }
        val file = File.createTempFile("export-", ".zip", context.cacheDir)
        try {
            val bundle = BackupBundle(
                System.currentTimeMillis(),
                device,
                repo.backupAccounts(parts, vaultFallbackPassword = password.takeIf { includeVault }),
            )
            BackupArchive.write(file, bundle, password)
            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                file.inputStream().use { it.copyTo(output) }
            }
            SyncResult(true, context.getString(R.string.snapshot_exported))
        } finally {
            file.delete()
        }
    }

    suspend fun previewLocal(uri: Uri, password: String? = null): BackupPreview = operation {
        val file = File.createTempFile("import-", ".zip", context.cacheDir)
        var handedOff = false
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var size = 0
                    while (true) {
                        val length = input.read(buffer)
                        if (length < 0) break
                        size += length
                        if (size > BackupArchive.MAX_BYTES) fail(R.string.snapshot_large)
                        output.write(buffer, 0, length)
                    }
                }
            }
            val encrypted = BackupArchive.isEncrypted(file)
            val bundle = BackupArchive.read(file, password)
            if (Vault in bundle.counts() || AiVault in bundle.counts() || ProfileVault in bundle.counts()) require(encrypted)
            val summary = bundle.summary(file, true, encrypted = encrypted)
            val keptFile = previewTempFile(summary.id)
            if (!file.renameTo(keptFile)) {
                file.copyTo(keptFile, overwrite = true)
            } else {
                handedOff = true
            }
            prepare(Pending(summary, keptFile, encrypted, password), bundle)
        } finally {
            if (!handedOff) file.delete()
        }
    }

    suspend fun preview(id: String, password: String? = null): BackupPreview = operation {
        val config = credentials()
        val index = cloud.list(config)
        val item = index.backups.firstOrNull { it.id == id } ?: throw BackupConflictException()
        val file = cache
        val bundle = remote(config, item, password, file)
        prepare(Pending(item, file, item.encrypted, password, config.endpoint(), index.backups.first().id), bundle)
    }

    private suspend fun prepare(value: Pending, bundle: BackupBundle): BackupPreview {
        pending?.let { old ->
            if (old.file != value.file && old.file != cache) old.file.delete()
        }
        val localCounts = repo.backupCounts(value.summary.counts.keys)
        val accounts = bundle.active.map { account ->
            val record = account.record
            BackupAccountPreview(record.id, record.nickname, account.counts(), localCounts[record.id].orEmpty())
        }
        pending = value
        return BackupPreview(value.summary, accounts)
    }

    fun discardPreview(id: String) {
        val current = pending ?: return
        if (current.summary.id == id) {
            pending = null
            if (current.file != cache) current.file.delete()
        }
    }

    suspend fun restore(
        id: String,
        accountIds: Set<String>,
        parts: Set<BackupPart>,
        replace: Boolean,
        publish: Boolean = false,
        currentPassword: String? = null,
    ): SyncResult = operation {
        val preview = pending?.takeIf { it.summary.id == id } ?: fail(R.string.snapshot_expired)
        val bundle = BackupArchive.read(preview.file, preview.password)
        val cloudSource = preview.endpoint != null
        require(!publish || cloudSource)
        require((Vault !in parts && AiVault !in parts && ProfileVault !in parts) || (!cloudSource && replace))
        val selected = bundle.active.filter { it.record.id in accountIds }.map { account ->
            val data = account.select(parts)
            if (cloudSource || Userscripts !in data.parts) data
            else data.copy(data = data.data.copy(userscripts = data.data.userscripts.map { it.copy(enabled = false) }))
        }.filter { it.parts.isNotEmpty() }
        require(selected.isNotEmpty())
        val local = repo.backupAccounts(parts)
        val existing = local.associateBy { it.record.id }
        val updates = selected.map { account ->
            val old = existing[account.record.id]?.takeIf { it.record.deletedAt == null }
            old?.select(account.parts)?.receive(account, replace) ?: account
        }
        if (Vault in parts) for (account in updates) {
            account.vault?.let { repo.passwords.checkImport(account.record.id, it) }
        }
        if (AiVault in parts) for (account in updates) {
            account.aiVault?.let { repo.aiConfigs.checkImport(account.record.id, it) }
        }
        if (ProfileVault in parts) for (account in updates) {
            account.profileVault?.let { repo.profileVault.checkImport(account.record.id, it) }
        }
        val config = if (cloudSource) credentials() else null
        if (config != null) {
            if (config.endpoint() != preview.endpoint) throw BackupConflictException()
            val index = cloud.list(config)
            val head = index.backups.firstOrNull() ?: throw BackupConflictException()
            if (preview.head != head.id) throw BackupConflictException()
            val next = if (publish) {
                val base = if (head.id == id && !head.encrypted) bundle else remote(config, head, currentPassword)
                val accounts = base.accounts.associateBy { it.record.id }.toMutableMap()
                for (update in updates) {
                    val old = accounts[update.record.id]?.takeIf { it.record.deletedAt == null }
                    accounts[update.record.id] = old?.receive(update, replace = true) ?: update
                }
                val newBundle = BackupBundle(System.currentTimeMillis(), device, accounts.values.toList())
                publish(config, index, newBundle, currentPassword.takeIf { head.encrypted }, manual = true, reset = true)
            } else index
            repo.applyBackup(updates, local, parts, vaultUnlockPassword = preview.password)
            val complete = bundle.active.all {
                it.record.id in accountIds && (it.parts intersect standardParts).all(parts::contains)
            }
            if (publish || head.id == id && complete) {
                meta.upsert(RegistryMetaEntity(config.endpoint(), next.generation))
            } else if (replace && head.id != id && parts.any { it in standardParts }) {
                meta.upsert(RegistryMetaEntity(config.endpoint(), LOCAL_RESTORE))
            }
            result(requireNotNull(repo.backupConfig().get()), R.string.snapshot_restored)
        } else {
            repo.applyBackup(updates, local, parts, vaultUnlockPassword = preview.password)
            if (replace && parts.any { it in standardParts }) {
                repo.getResolvedWebDavCredentials()?.let {
                    meta.upsert(RegistryMetaEntity(it.endpoint(), LOCAL_RESTORE))
                }
            }
            SyncResult(true, context.getString(R.string.snapshot_restored))
        }.also { discardPreview(id) }
    }

    private companion object {
        const val LOCAL_RESTORE = "local-restore"
    }
}
