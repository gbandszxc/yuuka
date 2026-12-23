package com.github.gbandszxc.yuuka.data.repository

import android.content.Context
import androidx.annotation.StringRes
import androidx.room.withTransaction
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.bookmark.BookmarkHtmlCodec
import com.github.gbandszxc.yuuka.data.crypto.SecretCrypto
import com.github.gbandszxc.yuuka.data.db.AccountEntity
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.db.AccountRegistryDatabase
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.DownloadEntity
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.data.db.PluginStateEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.db.RegistryMetaEntity
import com.github.gbandszxc.yuuka.data.db.SettingEntity
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity
import com.github.gbandszxc.yuuka.data.db.TranslationCacheEntity
import com.github.gbandszxc.yuuka.data.db.TranslationGlossaryEntity
import com.github.gbandszxc.yuuka.data.db.UserProfileEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptResourceEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptValueEntity
import com.github.gbandszxc.yuuka.data.db.WebDavConfigEntity
import com.github.gbandszxc.yuuka.data.db.YuukaDatabase
import com.github.gbandszxc.yuuka.data.sync.AccountSyncRecord
import com.github.gbandszxc.yuuka.data.sync.BackupAccount
import com.github.gbandszxc.yuuka.data.sync.BackupConflictException
import com.github.gbandszxc.yuuka.data.sync.BackupPart
import com.github.gbandszxc.yuuka.data.sync.BackupPart.*
import com.github.gbandszxc.yuuka.data.sync.CloudBackups
import com.github.gbandszxc.yuuka.data.sync.select
import com.github.gbandszxc.yuuka.data.sync.HomeWallpaperSyncPayload
import com.github.gbandszxc.yuuka.data.sync.SyncedWallpaper
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.SyncedSetting
import com.github.gbandszxc.yuuka.data.sync.UserProfileSyncPayload
import com.github.gbandszxc.yuuka.data.sync.WebDavClient
import com.github.gbandszxc.yuuka.data.sync.WebDavClientException
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncSnapshot
import com.github.gbandszxc.yuuka.i18n.AppLocale
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class YuukaRepository(context: Context) {
    private val appContext = context.applicationContext
    private val registryDb = AccountRegistryDatabase.getInstance(appContext)
    private val legacyAvatarDir by lazy { File(appContext.filesDir, AVATARS_DIR).apply { mkdirs() } }
    private val legacyWallpaperDir by lazy { File(appContext.filesDir, WALLPAPERS_DIR).apply { mkdirs() } }
    private val accountsRootDir by lazy { File(appContext.filesDir, ACCOUNTS_DIR).apply { mkdirs() } }
    private val webDavClient by lazy { WebDavClient(context = appContext) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val initMutex = Mutex()
    private val seedMutex = Mutex()
    private val settingsMutex = Mutex()
    private val syncMutex = Mutex()

    @Volatile
    private var registryInitialized = false
    private val _initializedFlow = MutableStateFlow(false)
    private val seededAccounts = ConcurrentHashMap.newKeySet<String>()

    private val _activeAccountId = MutableStateFlow(AccountIds.DEFAULT)
    val activeAccountId: StateFlow<String> = _activeAccountId.asStateFlow()
    val passwords by lazy {
        PasswordStore(
            appContext, scope, activeAccountId, { dbFor(it).settingDao() }, ::getResolvedWebDavCredentials, webDavClient, syncMutex,
        )
    }
    val aiConfigs by lazy {
        AiConfigStore(
            appContext, scope, activeAccountId, { dbFor(it).settingDao() },
            { backupConfig().get()?.takeIf { it.syncAiVault }?.resolveCredentials() },
            passwords::unlockedKey, webDavClient, syncMutex,
        )
    }
    val profileVault by lazy {
        ProfileVaultStore(
            appContext, scope, activeAccountId, { dbFor(it).settingDao() },
            { backupConfig().get()?.takeIf { it.syncProfileVault }?.resolveCredentials() },
            passwords::unlockedKey, webDavClient, syncMutex,
        )
    }
    val backups by lazy {
        BackupManager(appContext, this, CloudBackups(webDavClient), syncMutex, registryDb.metaDao())
    }

    val notificationAccess = activeAccountId.flatMapLatest { account ->
        dbFor(account).settingDao().observeByPrefix(NOTIFICATION_PREFIX).map { settings ->
            NotificationAccess(account, settings.mapTo(mutableSetOf()) { it.key.removePrefix(NOTIFICATION_PREFIX) })
        }
    }.stateIn(scope, SharingStarted.Eagerly, NotificationAccess())

    suspend fun setNotificationAccess(account: String, source: String, enabled: Boolean) {
        if (account != activeAccountId.value) return
        val dao = dbFor(account).settingDao()
        val key = NOTIFICATION_PREFIX + source
        if (enabled) dao.upsert(SettingEntity(key, "1")) else dao.deleteByKey(key)
    }

    val settings: StateFlow<BrowserSettings> = observeSettings()
        .stateIn(scope, SharingStarted.Eagerly, BrowserSettings())

    init {
        scope.launch {
            ensureInitialized()
        }
    }

    suspend fun awaitInitialized() {
        ensureInitialized()
        _initializedFlow.first { it }
    }

    fun observeAccounts(): Flow<List<UserAccount>> {
        return registryDb.accountDao().observeActive().map { list ->
            list.map(::mapAccountEntity)
        }
    }

    fun observeActiveAccount(): Flow<UserAccount> {
        return combine(
            registryDb.accountDao().observeActive(),
            activeAccountId,
        ) { list, currentId ->
            list.firstOrNull { it.id == currentId }
                ?: list.firstOrNull { it.id == AccountIds.DEFAULT }
                ?: list.firstOrNull()
        }.map { entity ->
            entity?.let(::mapAccountEntity) ?: UserAccount(id = AccountIds.DEFAULT, nickname = "Yuuka")
        }
    }

    suspend fun getActiveAccount(): UserAccount {
        ensureInitialized()
        val currentId = _activeAccountId.value
        val entity = registryDb.accountDao().getById(currentId)?.takeIf { it.deletedAt == null }
            ?: registryDb.accountDao().getById(AccountIds.DEFAULT)
        return entity?.let(::mapAccountEntity) ?: UserAccount(id = AccountIds.DEFAULT, nickname = "Yuuka")
    }

    suspend fun createAccount(
        nickname: String,
        bio: String = "",
        avatarBytes: ByteArray? = null,
    ): UserAccount {
        ensureInitialized()
        val now = System.currentTimeMillis()
        val accountId = "acc_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val existing = registryDb.accountDao().getActive()
        val nextPos = (existing.maxOfOrNull { it.position } ?: 0) + 1
        val cleanName = nickname.trim().ifEmpty { appContext.getString(R.string.repo_default_account_name, existing.size + 1) }
        val cleanBio = bio.trim()
        val avatarName = if (avatarBytes != null) {
            withContext(Dispatchers.IO) {
                resolveSafeAvatarFile(DEFAULT_AVATAR_NAME, accountId).writeBytes(avatarBytes)
            }
            DEFAULT_AVATAR_NAME
        } else {
            null
        }
        val entity = AccountEntity(
            id = accountId,
            nickname = cleanName,
            bio = cleanBio,
            avatarFileName = avatarName,
            position = nextPos,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        registryDb.accountDao().upsert(entity)
        dbFor(accountId).userProfileDao().upsert(
            UserProfileEntity(
                id = 1,
                nickname = cleanName,
                bio = cleanBio,
                avatarFileName = avatarName,
                updatedAt = now,
            ),
        )
        ensureAccountSeeded(accountId)
        return mapAccountEntity(entity)
    }

    suspend fun switchAccount(accountId: String): Boolean {
        ensureInitialized()
        if (!AccountIds.isValid(accountId)) return false
        val target = registryDb.accountDao().getById(accountId)
        if (target == null || target.deletedAt != null) return false
        ensureAccountSeeded(accountId)
        registryDb.metaDao().upsert(RegistryMetaEntity(META_ACTIVE_ACCOUNT, accountId))
        _activeAccountId.value = accountId
        return true
    }

    suspend fun deleteAccount(accountId: String): Boolean {
        ensureInitialized()
        if (accountId == AccountIds.DEFAULT || !AccountIds.isValid(accountId)) return false
        registryDb.accountDao().getById(accountId) ?: return false
        if (_activeAccountId.value == accountId) {
            switchAccount(AccountIds.DEFAULT)
        }
        val now = System.currentTimeMillis()
        registryDb.accountDao().markDeleted(accountId, deletedAt = now, updatedAt = now)
        cleanupAccountStorage(accountId)
        return true
    }

    fun observeSettings(): Flow<BrowserSettings> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).settingDao().observeNonVault().map(::mapEntitiesToSettings)
        }
    }

    suspend fun getCurrentSettings(accountId: String = _activeAccountId.value): BrowserSettings {
        return mapEntitiesToSettings(dbFor(accountId).settingDao().getAll())
    }

    suspend fun loadSession(accountId: String, mode: StartupMode): List<SessionTabEntity> {
        val dao = dbFor(accountId).sessionTabDao()
        if (mode == StartupMode.Restore) return dao.load()
        dao.clear()
        return emptyList()
    }

    suspend fun saveSession(accountId: String, tabs: List<SessionTabEntity>) {
        settingsMutex.withLock {
            if (accountId != _activeAccountId.value) return
            val db = dbFor(accountId)
            val mode = db.settingDao().getByKey(KEY_STARTUP_MODE)?.value
            if (enumOrDefault(mode, StartupMode.Restore) == StartupMode.Restore) {
                db.sessionTabDao().replace(tabs)
            }
        }
    }

    suspend fun updateSettings(transform: (BrowserSettings) -> BrowserSettings) {
        val accountId = _activeAccountId.value
        settingsMutex.withLock {
            val current = getCurrentSettings(accountId)
            val updated = transform(current)
            persistSettingsDiff(accountId, current, updated, System.currentTimeMillis())
            if (updated.startupMode != StartupMode.Restore && current.startupMode != updated.startupMode) {
                dbFor(accountId).sessionTabDao().clear()
            }
        }
    }

    suspend fun updateSite(accountId: String, host: String, change: (SiteSettings) -> SiteSettings) {
        val dao = dbFor(accountId).settingDao()
        val key = SITE_PREFIX + host
        settingsMutex.withLock {
            val next = change(dao.getByKey(key)?.value?.let(SiteSettings::decode) ?: SiteSettings())
            if (next == SiteSettings()) dao.deleteByKey(key) else dao.upsert(SettingEntity(key, next.encode()))
        }
    }

    fun observeActiveBookmarks(): Flow<List<BookmarkEntity>> = observeCurrent { it.bookmarkDao().observeActive() }

    private fun <T> observeCurrent(block: (YuukaDatabase) -> Flow<T>): Flow<T> =
        activeAccountId.flatMapLatest { block(dbFor(it)) }

    private suspend fun addBookmarkNode(
        title: String,
        url: String?,
        isFolder: Boolean,
        parentId: String?,
        faviconUrl: String?,
    ): BookmarkEntity {
        val dao = dbFor().bookmarkDao()
        val now = System.currentTimeMillis()
        val nextPos = (dao.getActiveByParent(parentId).maxOfOrNull { it.position } ?: -1) + 1
        val entity = BookmarkEntity(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            title = title.trim().ifEmpty {
                if (isFolder) appContext.getString(R.string.repo_new_folder) else url.orEmpty().trim()
            },
            url = if (isFolder) null else url?.trim(),
            isFolder = isFolder,
            position = nextPos,
            faviconUrl = faviconUrl,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        dao.upsert(entity)
        return entity
    }

    suspend fun addBookmark(
        title: String,
        url: String,
        parentId: String? = null,
        faviconUrl: String? = null,
    ): BookmarkEntity = addBookmarkNode(title, url, isFolder = false, parentId = parentId, faviconUrl = faviconUrl)

    suspend fun addFolder(title: String, parentId: String? = null): BookmarkEntity =
        addBookmarkNode(title, url = null, isFolder = true, parentId = parentId, faviconUrl = null)

    suspend fun updateBookmark(id: String, title: String, url: String?, parentId: String?): Boolean =
        dbFor().bookmarkDao().updateBookmarks(setOf(id), parentId, title, url)

    suspend fun moveBookmarks(ids: Set<String>, parentId: String?): Boolean =
        dbFor().bookmarkDao().updateBookmarks(ids, parentId, null, null)

    suspend fun removePageBookmark(accountId: String, id: String): Long {
        val now = System.currentTimeMillis()
        dbFor(accountId).bookmarkDao().markDeleted(id, now, now)
        return now
    }

    suspend fun undoBookmarkRemoval(accountId: String, id: String, removedAt: Long): Boolean =
        accountId == activeAccountId.value &&
            dbFor(accountId).bookmarkDao().restoreBookmark(id, removedAt, System.currentTimeMillis()) == 1

    suspend fun deleteBookmarks(ids: Set<String>) {
        dbFor().bookmarkDao().deleteBookmarks(ids)
    }

    suspend fun importBookmarksHtml(html: String, targetParentId: String? = null): Int {
        val parsed = BookmarkHtmlCodec.parse(html)
        if (parsed.isEmpty()) return 0
        val dao = dbFor().bookmarkDao()
        val now = System.currentTimeMillis()
        val rawEntities = BookmarkHtmlCodec.flattenToEntities(
            nodes = parsed,
            parentId = targetParentId,
            nowMillis = now,
        )
        val existingRootOffset = (dao.getActiveByParent(targetParentId)
            .maxOfOrNull { it.position } ?: -1) + 1
        val adjusted = rawEntities.map { entity ->
            if (entity.parentId == targetParentId) {
                entity.copy(position = entity.position + existingRootOffset)
            } else {
                entity
            }
        }
        dao.upsertAll(adjusted)
        return adjusted.size
    }

    suspend fun exportBookmarksHtml(): String {
        val active = dbFor().bookmarkDao().getActive()
        val tree = BookmarkHtmlCodec.buildTreeFromEntities(active)
        return BookmarkHtmlCodec.serialize(tree)
    }

    fun observeHistory(limit: Int = HistoryEntity.LIMIT): Flow<List<HistoryEntity>> =
        observeCurrent { it.historyDao().observeRecent(limit) }

    private val historyInsertCounter = java.util.concurrent.atomic.AtomicInteger(0)

    suspend fun recordHistory(url: String, title: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty() ||
            cleanUrl.equals("about:blank", ignoreCase = true) ||
            cleanUrl.startsWith("data:", ignoreCase = true) ||
            cleanUrl.startsWith("javascript:", ignoreCase = true)
        ) {
            return
        }
        val dao = dbFor().historyDao()
        val cleanTitle = title.trim().ifEmpty { cleanUrl }
        val now = System.currentTimeMillis()
        val latest = dao.getLatest()
        if (latest != null && latest.url == cleanUrl && now - latest.visitedAt <= 5_000L) {
            if (latest.title != cleanTitle) {
                dao.record(latest.copy(title = cleanTitle, visitedAt = now))
            }
            return
        }
        dao.record(HistoryEntity(url = cleanUrl, title = cleanTitle, visitedAt = now))
        if ((historyInsertCounter.incrementAndGet() and 31) == 0) {
            dao.prune()
        }
    }

    suspend fun deleteHistoryItem(id: Long) {
        dbFor().historyDao().deleteById(id)
    }

    suspend fun clearHistory() {
        dbFor().historyDao().clearAll()
    }

    private val translationCacheInsertCounter = java.util.concurrent.atomic.AtomicInteger(0)

    suspend fun getTranslationCache(keys: List<String>): Map<String, TranslationCacheEntity> {
        if (keys.isEmpty()) return emptyMap()
        val dao = dbFor().translationCacheDao()
        val now = System.currentTimeMillis()
        val found = buildList {
            keys.distinct().chunked(500).forEach { chunk ->
                val rows = dao.getByKeys(chunk)
                if (rows.isNotEmpty()) {
                    dao.touchAccessed(rows.map { it.cacheKey }, now)
                    addAll(rows.map { it.copy(lastAccessedAt = now) })
                }
            }
        }
        return found.associateBy { it.cacheKey }
    }

    suspend fun putTranslationCache(entries: List<TranslationCacheEntity>) {
        if (entries.isEmpty()) return
        val dao = dbFor().translationCacheDao()
        dao.upsertAll(entries)
        if ((translationCacheInsertCounter.incrementAndGet() and 15) == 0) {
            dao.prune(
                cutoff = System.currentTimeMillis() - TRANSLATION_CACHE_MAX_AGE_MS,
                limit = TRANSLATION_CACHE_LIMIT,
            )
        }
    }

    suspend fun clearTranslationCache() {
        dbFor().translationCacheDao().clearAll()
    }

    private fun normalizeGlossaryDomain(domain: String): String =
        domain.trim().lowercase(Locale.ROOT).ifEmpty { "*" }

    fun observeGlossaryForDomain(domain: String): Flow<List<TranslationGlossaryEntity>> {
        val normalized = normalizeGlossaryDomain(domain)
        return observeCurrent { it.translationGlossaryDao().observeForDomain(normalized) }
    }

    suspend fun getGlossaryForDomain(domain: String): List<TranslationGlossaryEntity> =
        dbFor().translationGlossaryDao().getActiveForDomain(normalizeGlossaryDomain(domain))

    suspend fun upsertGlossaryTerm(
        domain: String,
        sourceTerm: String,
        targetTerm: String,
        caseSensitive: Boolean = false,
    ) {
        val cleanSource = sourceTerm.trim()
        val cleanTarget = targetTerm.trim()
        if (cleanSource.isEmpty() || cleanTarget.isEmpty()) return
        val normalized = normalizeGlossaryDomain(domain)
        val dao = dbFor().translationGlossaryDao()
        val now = System.currentTimeMillis()
        val existing = dao.getActiveForDomain(normalized).firstOrNull {
            it.domain == normalized && if (caseSensitive || it.caseSensitive) {
                it.sourceTerm == cleanSource
            } else {
                it.sourceTerm.equals(cleanSource, ignoreCase = true)
            }
        }
        dao.upsert(
            TranslationGlossaryEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                domain = normalized,
                sourceTerm = cleanSource,
                targetTerm = cleanTarget,
                caseSensitive = caseSensitive,
                updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1),
                deletedAt = null,
            ),
        )
    }

    suspend fun deleteGlossaryTerm(id: String) {
        val now = System.currentTimeMillis()
        dbFor().translationGlossaryDao().markDeleted(id, deletedAt = now, updatedAt = now)
    }

    suspend fun clearSiteRecords(
        accountId: String,
        host: String,
        selection: ClearDataSelection,
    ): Set<String> = withContext(Dispatchers.IO) {
        val db = dbFor(accountId)
        db.withTransaction {
            if (selection.clearHistory) {
                val history = db.historyDao()
                history.getUrls().filter { siteHost(it) == host }.chunked(500).forEach { history.deleteUrls(it) }
            }
            if (!selection.clearDownloadRecords) return@withTransaction emptySet()
            val downloads = db.downloadDao()
            val ids = downloads.getFinished().filter { siteHost(it.url) == host }.map { it.id }
            ids.chunked(500).forEach { downloads.deleteFinished(it) }
            ids.toSet()
        }
    }

    fun observeQuickDials(): Flow<List<QuickDialEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).quickDialDao().observeActive()
        }
    }

    suspend fun addQuickDial(title: String, url: String, customIcon: String? = null) {
        saveQuickDial(null, title, url, customIcon)
    }

    suspend fun updateQuickDial(id: String, title: String, url: String, customIcon: String?) {
        saveQuickDial(id, title, url, customIcon)
    }

    private suspend fun saveQuickDial(id: String?, title: String, url: String, customIcon: String?) {
        val accountId = _activeAccountId.value
        ensureAccountSeeded(accountId)
        val dao = dbFor(accountId).quickDialDao()
        val previous = id?.let { dao.getById(it)?.takeIf { row -> row.deletedAt == null } ?: return }
        val site = QuickDialSite.address(url)
        val target = site?.toString() ?: url.trim()
        val item = QuickDialEntity(
            id = id ?: UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { HomeQuickDialPresets.byUrl(target)?.titleRes?.let(appContext::getString) ?: site?.host ?: target },
            url = target,
            position = previous?.position ?: ((dao.getActive().maxOfOrNull { it.position } ?: -1) + 1),
            updatedAt = System.currentTimeMillis(),
            favicon = customIcon ?: previous?.takeIf { it.url == target && !QuickDialSite.isCustom(it.favicon) }?.favicon,
        )
        dao.upsert(item)
        if (site != null && (title.isBlank() || item.favicon == null)) {
            scope.launch {
                val info = QuickDialSite.fetch(site)
                val name = if (title.isBlank()) info.title ?: item.title else item.title
                val icon = item.favicon ?: info.icon
                if (name != item.title || icon != item.favicon) {
                    runCatching {
                        dao.applySiteInfo(item.id, target, item.title, name, info.icon, System.currentTimeMillis())
                    }
                }
            }
        }
    }

    suspend fun deleteQuickDial(id: String) {
        val accountId = _activeAccountId.value
        ensureAccountSeeded(accountId)
        val now = System.currentTimeMillis()
        dbFor(accountId).quickDialDao().markDeleted(id, deletedAt = now, updatedAt = now)
    }

    suspend fun reorderQuickDials(orderedIds: List<String>) {
        val accountId = _activeAccountId.value
        ensureAccountSeeded(accountId)
        val dao = dbFor(accountId).quickDialDao()
        val now = System.currentTimeMillis()
        val existingById = dao.getActive().associateBy { it.id }
        val orderedSet = orderedIds.toHashSet()
        val reordered = orderedIds.mapIndexedNotNull { idx, id ->
            existingById[id]?.copy(position = idx, updatedAt = now)
        }
        val remaining = existingById.values
            .filter { it.id !in orderedSet }
            .mapIndexed { idx, item -> item.copy(position = reordered.size + idx, updatedAt = now) }
        dao.upsertAll(reordered + remaining)
    }

    fun observeScriptUpdates(): Flow<Map<String, String>> = activeAccountId.flatMapLatest { account ->
        dbFor(account).settingDao().observeByKey(KEY_SCRIPT_UPDATES)
            .map { it?.value }
            .distinctUntilChanged()
            .map { raw ->
                if (raw == null) return@map emptyMap()
                val json = org.json.JSONObject(raw)
                json.keys().asSequence().associateWith { json.getString(it) }
            }
    }

    suspend fun saveScriptUpdates(account: String, updates: Map<String, String>) {
        if (account == activeAccountId.value) {
            dbFor(account).settingDao().upsert(SettingEntity(KEY_SCRIPT_UPDATES, org.json.JSONObject(updates).toString()))
        }
    }

    fun observeUserscriptSummaries(): Flow<List<com.github.gbandszxc.yuuka.data.db.UserscriptSummaryRow>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).userscriptDao().observeSummaries()
        }
    }

    fun observeUserscripts(): Flow<List<UserscriptEntity>> = observeCurrent { it.userscriptDao().observeAll() }

    suspend fun getUserscripts(): List<UserscriptEntity> {
        return dbFor().userscriptDao().getAll()
    }

    suspend fun getEnabledUserscripts(): List<UserscriptEntity> {
        return dbFor().userscriptDao().getEnabled()
    }

    suspend fun getUserscript(id: String): UserscriptEntity? {
        return dbFor().userscriptDao().getById(id)
    }

    suspend fun saveUserscript(script: UserscriptEntity) {
        dbFor().userscriptDao().upsert(script)
    }

    suspend fun setUserscriptEnabled(id: String, enabled: Boolean) {
        dbFor().userscriptDao().setEnabled(id, enabled, System.currentTimeMillis())
    }

    suspend fun deleteUserscript(id: String) {
        val db = dbFor()
        db.withTransaction {
            db.settingDao().deleteByKey(NOTIFICATION_PREFIX + NotificationAccess.script(id))
            db.userscriptDao().deleteById(id)
            db.userscriptValueDao().deleteByScript(id)
            db.userscriptResourceDao().deleteByScript(id)
        }
    }

    suspend fun getUserscriptValues(scriptId: String): Map<String, String> {
        return dbFor().userscriptValueDao().getByScript(scriptId)
            .associate { it.key to it.valueJson }
    }

    suspend fun getUserscriptValuesBatch(scriptIds: List<String>): Map<String, Map<String, String>> {
        if (scriptIds.isEmpty()) return emptyMap()
        return dbFor().userscriptValueDao().getByScripts(scriptIds)
            .groupBy { it.scriptId }
            .mapValues { (_, list) -> list.associate { it.key to it.valueJson } }
    }

    suspend fun setUserscriptValue(scriptId: String, key: String, valueJson: String) {
        dbFor().userscriptValueDao().upsert(
            UserscriptValueEntity(
                scriptId = scriptId,
                key = key,
                valueJson = valueJson,
            ),
        )
    }

    suspend fun deleteUserscriptValue(scriptId: String, key: String) {
        dbFor().userscriptValueDao().deleteValue(scriptId, key)
    }

    suspend fun getUserscriptResources(scriptId: String): List<UserscriptResourceEntity> {
        return dbFor().userscriptResourceDao().getByScript(scriptId)
    }

    suspend fun getUserscriptResourcesBatch(scriptIds: List<String>): Map<String, List<UserscriptResourceEntity>> {
        if (scriptIds.isEmpty()) return emptyMap()
        return dbFor().userscriptResourceDao().getByScripts(scriptIds).groupBy { it.scriptId }
    }

    suspend fun replaceUserscriptResources(scriptId: String, resources: List<UserscriptResourceEntity>) {
        dbFor().userscriptResourceDao().replaceByScript(scriptId, resources)
    }

    suspend fun getDownloads(account: String) = dbFor(account).downloadDao().getAll()

    suspend fun claimNotificationPrompt(): Boolean = settingsMutex.withLock {
        val dao = registryDb.metaDao()
        val key = "notification_prompt"
        if (dao.getValue(key) != null) return@withLock false
        dao.upsert(RegistryMetaEntity(key, "1"))
        true
    }

    suspend fun upsertDownload(download: DownloadEntity, account: String) {
        if (account != activeAccountId.value) {
            val owner = registryDb.accountDao().getById(account) ?: return
            if (owner.deletedAt != null) return
        }
        dbFor(account).downloadDao().upsert(download)
    }

    suspend fun deleteDownload(id: String, account: String) {
        dbFor(account).downloadDao().deleteById(id)
    }

    suspend fun clearDownloads(account: String): Set<String> {
        val db = dbFor(account)
        return db.withTransaction {
            val dao = db.downloadDao()
            val ids = dao.getFinished().map { it.id }
            ids.chunked(500).forEach { dao.deleteFinished(it) }
            ids.toSet()
        }
    }

    fun observePluginStates(): Flow<List<PluginStateEntity>> = observeCurrent { it.pluginStateDao().observeAll() }

    private suspend fun updatePluginState(pluginId: String, transform: (PluginStateEntity) -> PluginStateEntity) {
        val dao = dbFor().pluginStateDao()
        val current = dao.getById(pluginId) ?: PluginStateEntity(pluginId, false, "{}")
        dao.upsert(transform(current))
    }

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) =
        updatePluginState(pluginId) { it.copy(enabled = enabled) }

    suspend fun updatePluginConfig(pluginId: String, configJson: String) =
        updatePluginState(pluginId) { it.copy(configJson = configJson) }

    fun observeUserProfile(): Flow<UserProfile> = activeAccountId.flatMapLatest { accountId ->
        dbFor(accountId).userProfileDao().observe().map { entity -> mapEntityToProfile(entity, accountId) }
    }

    private suspend fun updateProfileRecord(
        accountId: String,
        nicknameTransform: (UserProfileEntity?) -> String = { it?.nickname ?: "Yuuka" },
        avatarTransform: (UserProfileEntity?) -> String? = { it?.avatarFileName },
    ) {
        val existing = dbFor(accountId).userProfileDao().get()
        val now = System.currentTimeMillis()
        val cleanNickname = nicknameTransform(existing).trim().ifEmpty { "Yuuka" }
        val cleanBio = existing?.bio.orEmpty()
        val nextAvatar = avatarTransform(existing)
        dbFor(accountId).userProfileDao().upsert(
            UserProfileEntity(id = 1, nickname = cleanNickname, bio = cleanBio, avatarFileName = nextAvatar, updatedAt = now),
        )
        val regAcc = registryDb.accountDao().getById(accountId)
        registryDb.accountDao().upsert(
            AccountEntity(
                id = accountId,
                nickname = cleanNickname,
                bio = cleanBio,
                avatarFileName = nextAvatar,
                position = regAcc?.position ?: 0,
                createdAt = regAcc?.createdAt ?: now,
                updatedAt = now,
                deletedAt = null,
            ),
        )
    }

    suspend fun updateUserProfile(nickname: String) {
        ensureInitialized()
        updateProfileRecord(_activeAccountId.value, nicknameTransform = { nickname })
    }

    suspend fun saveAvatarBytes(bytes: ByteArray, fileName: String = DEFAULT_AVATAR_NAME): String {
        ensureInitialized()
        val accountId = _activeAccountId.value
        return withContext(Dispatchers.IO) {
            val safeName = sanitizeAvatarFileName(fileName)
            val existing = dbFor(accountId).userProfileDao().get()
            if (existing?.avatarFileName != null && existing.avatarFileName != safeName) {
                runCatching { resolveSafeAvatarFile(existing.avatarFileName, accountId).delete() }
            }
            resolveSafeAvatarFile(safeName, accountId).writeBytes(bytes)
            updateProfileRecord(accountId, avatarTransform = { safeName })
            safeName
        }
    }

    suspend fun clearAvatar() {
        ensureInitialized()
        val accountId = _activeAccountId.value
        withContext(Dispatchers.IO) {
            val existing = dbFor(accountId).userProfileDao().get()
            if (existing?.avatarFileName != null) {
                runCatching { resolveSafeAvatarFile(existing.avatarFileName, accountId).delete() }
            }
            updateProfileRecord(accountId, avatarTransform = { null })
        }
    }

    private fun getAvatarFile(
        fileName: String? = null,
        accountId: String = _activeAccountId.value,
    ): File? {
        val name = fileName?.takeIf { it.isNotBlank() } ?: return null
        val file = resolveSafeAvatarFile(sanitizeFileName(name, DEFAULT_AVATAR_NAME), accountId)
        return file.takeIf { it.exists() && it.isFile }
    }

    fun getWallpaperFile(
        fileName: String? = null,
        accountId: String = _activeAccountId.value,
    ): File? {
        val name = fileName?.takeIf { it.isNotBlank() } ?: return null
        val file = resolveSafeWallpaperFile(sanitizeFileName(name, DEFAULT_WALLPAPER_NAME), accountId)
        return file.takeIf { it.exists() && it.isFile }
    }

    fun wallpaperSource(accountId: String, slot: WallpaperSlot): File =
        File(wallpaperDirFor(accountId), "source/home${slot.suffix}.jpg")

    private fun writeImage(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        try {
            temp.writeBytes(bytes)
            check(temp.renameTo(file)) { "Image write failed" }
        } finally {
            temp.delete()
        }
    }

    suspend fun saveHome(accountId: String, draft: BrowserSettings, image: WallpaperEdit?, remove: Boolean) {
        withContext(Dispatchers.IO) {
            settingsMutex.withLock {
                val slot = draft.wallpaperSlot
                val current = getCurrentSettings(accountId)
                val old = current.wallpapers[slot] ?: HomeWallpaper()
                val now = maxOf(System.currentTimeMillis(), old.updatedAt + 1)
                val nextWall = when {
                    remove -> HomeWallpaper(updatedAt = now)
                    image != null -> {
                        writeImage(resolveSafeWallpaperFile(slot.fileName, accountId), image.cropped)
                        image.source?.let { writeImage(wallpaperSource(accountId, slot), it) }
                        HomeWallpaper(slot.fileName, now, draft.wallpaper.opacity, image.frame)
                    }
                    draft.wallpaper.opacity != old.opacity && old.fileName != null ->
                        old.copy(updatedAt = now, opacity = draft.wallpaper.opacity)
                    else -> old
                }
                val next = current.copy(
                    homeStyle = draft.homeStyle,
                    homeGridRows = draft.homeGridRows,
                    homeGridColumns = draft.homeGridColumns,
                    homeShowLogo = draft.homeShowLogo,
                    homeTextColor = draft.homeTextColor,
                    wallpapers = current.wallpapers + (slot to nextWall),
                )
                persistSettingsDiff(accountId, current, next, now)
                if (remove) {
                    getWallpaperFile(old.fileName, accountId)?.delete()
                    wallpaperSource(accountId, slot).delete()
                }
            }
        }
    }

    fun observeWebDavConfig(): Flow<WebDavConfigSummary?> {
        return globalDb().webDavConfigDao().observe().map { entity ->
            entity?.let {
                WebDavConfigSummary(
                    presetId = it.presetId,
                    serverUrl = it.serverUrl,
                    remotePath = it.remotePath,
                    username = it.username,
                    hasPassword = it.encryptedPassword.isNotBlank(),
                    syncSettings = it.syncSettings,
                    syncBookmarks = it.syncBookmarks,
                    syncProfile = it.syncProfile,
                    syncUserscripts = it.syncUserscripts,
                    syncHome = it.syncHome,
                    syncHistory = it.syncHistory,
                    syncAiVault = it.syncAiVault,
                    syncProfileVault = it.syncProfileVault,
                    lastSyncAt = it.lastSyncAt,
                    lastSyncStatus = it.lastSyncStatus,
                )
            }
        }
    }

    private fun WebDavConfigEntity?.encryptedPasswordFor(serverUrl: String, username: String): String =
        this?.takeIf { it.serverUrl == serverUrl.trim() && it.username == username.trim() }
            ?.encryptedPassword.orEmpty()

    internal suspend fun getResolvedWebDavCredentials() = backupConfig().get()?.resolveCredentials()

    private fun WebDavConfigEntity.resolveCredentials(): ResolvedWebDavCredentials? {
        if (serverUrl.isBlank()) return null
        return ResolvedWebDavCredentials(
            serverUrl = serverUrl,
            remotePath = remotePath,
            username = username,
            password = SecretCrypto.webDav.decrypt(encryptedPassword),
        )
    }

    suspend fun saveWebDavConfig(input: WebDavConfigInput) = syncMutex.withLock {
        val dao = globalDb().webDavConfigDao()
        val existing = dao.get()
        val encryptedPassword = when {
            input.password == null -> existing.encryptedPasswordFor(input.serverUrl, input.username)
            input.password.isEmpty() -> ""
            else -> SecretCrypto.webDav.encrypt(input.password)
        }
        dao.upsert(
            WebDavConfigEntity(
                id = 1,
                presetId = input.presetId,
                serverUrl = input.serverUrl.trim(),
                remotePath = input.remotePath.trim().ifEmpty { "Yuuka" },
                username = input.username.trim(),
                encryptedPassword = encryptedPassword,
                syncSettings = input.syncSettings,
                syncBookmarks = input.syncBookmarks,
                syncProfile = input.syncProfile,
                syncUserscripts = input.syncUserscripts,
                syncHome = input.syncHome,
                syncHistory = input.syncHistory,
                syncAiVault = input.syncAiVault,
                syncProfileVault = input.syncProfileVault,
                lastSyncAt = existing?.lastSyncAt,
                lastSyncStatus = existing?.lastSyncStatus,
            ),
        )
    }

    suspend fun clearWebDavConfig() = syncMutex.withLock {
        globalDb().webDavConfigDao().clear()
    }

    suspend fun testWebDav(credentials: ResolvedWebDavCredentials): SyncResult {
        val resolved = if (credentials.password.isEmpty()) {
            val saved = globalDb().webDavConfigDao().get()
            val encrypted = saved.encryptedPasswordFor(credentials.serverUrl, credentials.username)
            credentials.copy(password = SecretCrypto.webDav.decrypt(encrypted))
        } else credentials
        val result = webDavClient.testConnection(resolved)
        return result.fold(
            onSuccess = { msg -> SyncResult(success = true, message = msg) },
            onFailure = { err ->
                SyncResult(
                    success = false,
                    message = webDavErrorMessage(err, R.string.webdav_error_connection_failed),
                )
            },
        )
    }

    internal fun backupConfig() = globalDb().webDavConfigDao()

    internal suspend fun backupCounts(parts: Set<BackupPart>): Map<String, Map<BackupPart, Int>> {
        awaitInitialized()
        return registryDb.accountDao().getActive().associate { account ->
            val db = dbFor(account.id)
            val counts = buildMap {
                if (Settings in parts) put(Settings, SETTING_KEYS.size)
                if (Bookmarks in parts) put(Bookmarks, db.bookmarkDao().countActive())
                if (Profile in parts) put(Profile, 1)
                if (Userscripts in parts) put(Userscripts, db.userscriptDao().count())
                if (Home in parts) {
                    val wallpapersCount = getCurrentSettings(account.id).wallpapers.count { it.value.fileName != null }
                    put(Home, db.quickDialDao().countActive() + wallpapersCount)
                }
                if (History in parts) put(History, db.historyDao().count())
                if (Tabs in parts) put(Tabs, backups.readTabs?.invoke(account.id)?.size ?: db.sessionTabDao().count())
                if (Vault in parts && db.settingDao().getByKey("password_vault_v1") != null) put(Vault, 1)
                if (AiVault in parts && aiConfigs.hasExportableData(account.id)) put(AiVault, 1)
                if (ProfileVault in parts && profileVault.hasExportableData(account.id)) put(ProfileVault, 1)
            }
            account.id to counts
        }
    }

    internal suspend fun backupAccounts(
        parts: Set<BackupPart>,
        vaultFallbackPassword: String? = null,
    ): List<BackupAccount> {
        awaitInitialized()
        return registryDb.accountDao().getAll().map { account ->
            val record = AccountSyncRecord(
                account.id, account.nickname, if (Profile in parts) account.bio else "",
                account.avatarFileName.takeIf { Profile in parts },
                account.position, account.createdAt, account.updatedAt, account.deletedAt,
            )
            if (account.deletedAt != null) {
                BackupAccount(record, emptySet(), WebDavSyncSnapshot())
            } else {
                val vault = if (Vault in parts) passwords.exportSealed(account.id) else null
                val aiVault = if (AiVault in parts) aiConfigs.exportSealed(account.id, fallbackPassword = vaultFallbackPassword) else null
                val profileVaultData = if (ProfileVault in parts) profileVault.exportSealed(account.id, fallbackPassword = vaultFallbackPassword) else null
                val tabs = if (Tabs in parts) {
                    backups.readTabs?.invoke(account.id) ?: dbFor(account.id).sessionTabDao().load()
                } else emptyList()
                val selected = parts
                    .let { if (vault == null) it - Vault else it }
                    .let { if (aiVault == null) it - AiVault else it }
                    .let { if (profileVaultData == null) it - ProfileVault else it }
                BackupAccount(record, selected, buildLocalSnapshot(account.id, selected), tabs, vault, aiVault, profileVaultData)
            }
        }
    }

    internal suspend fun applyBackup(
        incoming: List<BackupAccount>,
        before: List<BackupAccount>,
        parts: Set<BackupPart>,
        vaultUnlockPassword: String? = null,
    ) {
        val previous = before.associateBy { it.record.id }
        val changes = incoming.map { it.select(parts) }.filter { it != previous[it.record.id]?.select(parts) }
        for (account in changes) {
            val id = account.record.id
            account.vault?.let { passwords.checkImport(id, it) }
            account.aiVault?.let { aiConfigs.checkImport(id, it) }
            account.profileVault?.let { profileVault.checkImport(id, it) }
            val data = account.data
            for (bytes in data.wallpapers.values.mapNotNull { it.bytes } + listOfNotNull(data.avatarBytes)) {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw WebDavClientException(appContext.getString(R.string.webdav_wallpaper_error))
                }
            }
        }
        for (account in changes) {
            val id = account.record.id
            val old = previous[id]
            val record = if (old != null && Profile !in account.parts && account.record.deletedAt == null) {
                old.record.copy(deletedAt = null)
            } else account.record
            reconcileSyncedAccounts(listOf(record))
            if (record.deletedAt != null) continue
            val baseline = old?.takeIf { it.record.deletedAt == null }?.data ?: buildLocalSnapshot(id, account.parts)
            settingsMutex.withLock {
                val db = dbFor(id)
                val avatarWrite = if (Profile in account.parts &&
                    (account.data.profile != baseline.profile || !account.data.avatarBytes.contentEquals(baseline.avatarBytes))
                ) {
                    val name = account.data.profile.avatarFileName
                    if (name != null) writeImage(resolveSafeAvatarFile(name, id), requireNotNull(account.data.avatarBytes))
                    else baseline.profile.avatarFileName?.let { getAvatarFile(it, id)?.delete() }
                    true
                } else false
                val wallpaperUpdates = if (Home in account.parts) {
                    val current = getCurrentSettings(id)
                    val updated = current.wallpapers.toMutableMap()
                    for (slot in account.data.wallpapers.keys + baseline.wallpapers.keys) {
                        val before = baseline.wallpapers[slot]
                        val image = account.data.wallpapers[slot]
                        if (image == before || current.wallpapers[slot]?.updatedAt != before?.meta?.updatedAt) continue
                        val meta = image?.meta ?: HomeWallpaperSyncPayload(null, 0, slot)
                        image?.bytes?.let { writeImage(resolveSafeWallpaperFile(slot.fileName, id), it) }
                        updated[slot] = HomeWallpaper(meta.fileName, meta.updatedAt, meta.opacity)
                        wallpaperSource(id, slot).delete()
                        if (meta.fileName == null) getWallpaperFile(current.wallpapers[slot]?.fileName, id)?.delete()
                    }
                    if (updated != current.wallpapers) current to updated else null
                } else null
                db.withTransaction {
                    applySyncedSnapshot(id, account.data, account.parts, baseline, avatarWrite, wallpaperUpdates)
                    account.vault?.let { passwords.importSealed(id, it, verified = true) }
                    account.aiVault?.let { aiConfigs.importSealed(id, it, verified = true, unlockPassword = vaultUnlockPassword) }
                    account.profileVault?.let { profileVault.importSealed(id, it, verified = true, unlockPassword = vaultUnlockPassword) }
                    if (Tabs in account.parts && getCurrentSettings(id).startupMode == StartupMode.Restore) {
                        db.sessionTabDao().replace(account.tabs)
                    }
                }
                if (Tabs in account.parts) backups.restoreTabs?.invoke(id, account.tabs)
            }
        }
    }

    private fun webDavErrorMessage(error: Throwable, @StringRes fallbackRes: Int): String {
        val message = error.message
        return if (error is WebDavClientException && !message.isNullOrBlank()) {
            message
        } else {
            appContext.getString(fallbackRes)
        }
    }

    private suspend fun reconcileSyncedAccounts(records: List<AccountSyncRecord>) {
        val currentActive = _activeAccountId.value
        for (record in records) {
            if (!AccountIds.isValid(record.id)) continue
            val isDeleted = record.id != AccountIds.DEFAULT && record.deletedAt != null
            if (isDeleted && currentActive == record.id) {
                switchAccount(AccountIds.DEFAULT)
            }
            val entity = AccountEntity(
                id = record.id,
                nickname = record.nickname.ifBlank { "Yuuka" },
                bio = record.bio,
                avatarFileName = record.avatarFileName,
                position = record.position,
                createdAt = record.createdAt,
                updatedAt = record.updatedAt,
                deletedAt = if (record.id == AccountIds.DEFAULT) null else record.deletedAt,
            )
            registryDb.accountDao().upsert(entity)
            if (isDeleted) {
                cleanupAccountStorage(record.id)
            } else {
                ensureAccountSeeded(record.id, entity.nickname, entity.bio)
            }
        }
    }

    private suspend fun buildLocalSnapshot(accountId: String, parts: Set<BackupPart>): WebDavSyncSnapshot {
        val db = dbFor(accountId)
        val settingsMap = if (Settings in parts) mapEntitiesToSyncedSettings(db.settingDao().getAll()) else emptyMap()
        val bookmarks = if (Bookmarks in parts) db.bookmarkDao().getAll() else emptyList()
        val profileEntity = if (Profile in parts) db.userProfileDao().get() else null
        val avatarBytes = profileEntity?.avatarFileName?.let { getAvatarFile(it, accountId)?.readBytes() }
        val profilePayload = UserProfileSyncPayload(
            nickname = profileEntity?.nickname.orEmpty(),
            bio = profileEntity?.bio ?: "",
            avatarFileName = profileEntity?.avatarFileName?.takeIf { avatarBytes != null },
            updatedAt = profileEntity?.updatedAt ?: 0L,
        )
        val userscripts = if (Userscripts in parts) db.userscriptDao().getAll() else emptyList()
        val quickDials = if (Home in parts) db.quickDialDao().getAll() else emptyList()
        val wallpapers = if (Home !in parts) emptyMap() else withContext(Dispatchers.IO) {
            settingsMutex.withLock {
                getCurrentSettings(accountId).wallpapers.mapValues { (slot, wall) ->
                    val bytes = getWallpaperFile(wall.fileName, accountId)?.readBytes()
                    val meta = HomeWallpaperSyncPayload(wall.fileName, wall.updatedAt, slot, wall.opacity)
                    SyncedWallpaper(meta, bytes)
                }
            }
        }
        val history = if (History in parts) {
            db.historyDao().prune()
            db.historyDao().getAll().map { it.copy(id = 0L) }
        } else emptyList()
        return WebDavSyncSnapshot(
            settings = settingsMap,
            bookmarks = bookmarks,
            profile = profilePayload,
            avatarBytes = avatarBytes,
            userscripts = userscripts,
            quickDials = quickDials,
            wallpapers = wallpapers,
            history = history,
        )
    }

    private suspend fun applySyncedSnapshot(
        accountId: String,
        snapshot: WebDavSyncSnapshot,
        parts: Set<BackupPart>,
        previous: WebDavSyncSnapshot,
        avatarUpdated: Boolean,
        wallpaperUpdates: Pair<BrowserSettings, Map<WallpaperSlot, HomeWallpaper>>?,
    ) {
        val db = dbFor(accountId)
        if (Settings in parts) {
            val current = mapEntitiesToSyncedSettings(db.settingDao().getAll())
            val upserts = mutableListOf<SettingEntity>()
            for ((key, entry) in snapshot.settings) {
                if (key !in SETTING_KEYS || current[key] != previous.settings[key] || current[key] == entry) continue
                upserts.add(SettingEntity(key, entry.value))
                upserts.add(SettingEntity("$SETTING_TS_PREFIX$key", entry.updatedAt.toString()))
            }
            if (upserts.isNotEmpty()) db.settingDao().upsertAll(upserts)
        }
        if (Bookmarks in parts && snapshot.bookmarks != previous.bookmarks) {
            val current = db.bookmarkDao().getAll()
            if (current != previous.bookmarks) throw BackupConflictException()
            db.bookmarkDao().replaceAll(snapshot.bookmarks)
        }
        if (avatarUpdated) {
            db.userProfileDao().upsert(
                UserProfileEntity(
                    id = 1,
                    nickname = snapshot.profile.nickname.ifBlank { "Yuuka" },
                    bio = snapshot.profile.bio,
                    avatarFileName = snapshot.profile.avatarFileName,
                    updatedAt = snapshot.profile.updatedAt,
                ),
            )
        }
        if (Userscripts in parts && snapshot.userscripts != previous.userscripts) {
            if (db.userscriptDao().getAll() != previous.userscripts) throw BackupConflictException()
            db.userscriptDao().replaceAll(snapshot.userscripts)
        }
        if (Home in parts) {
            db.quickDialDao().applySync(previous.quickDials, snapshot.quickDials)
            db.settingDao().upsert(SettingEntity(KEY_QUICK_DIAL_SEEDED, "true"))
            if (wallpaperUpdates != null) {
                persistSettingsDiff(accountId, wallpaperUpdates.first, wallpaperUpdates.first.copy(wallpapers = wallpaperUpdates.second), System.currentTimeMillis())
            }
        }
        if (History in parts && snapshot.history != previous.history) {
            val current = db.historyDao().getAll().map { it.copy(id = 0L) }
            if (current != previous.history) throw BackupConflictException()
            db.historyDao().replaceAll(snapshot.history)
        }
    }

    private suspend fun ensureInitialized() {
        if (registryInitialized) return
        initMutex.withLock {
            if (registryInitialized) return
            val existingDefault = registryDb.accountDao().getById(AccountIds.DEFAULT)
            if (existingDefault == null) {
                val legacyProfile = globalDb().userProfileDao().get()
                val now = System.currentTimeMillis()
                registryDb.accountDao().upsert(
                    AccountEntity(
                        id = AccountIds.DEFAULT,
                        nickname = legacyProfile?.nickname?.ifBlank { "Yuuka" } ?: "Yuuka",
                        bio = legacyProfile?.bio ?: "",
                        avatarFileName = legacyProfile?.avatarFileName,
                        position = 0,
                        createdAt = legacyProfile?.updatedAt?.takeIf { it > 0L } ?: now,
                        updatedAt = legacyProfile?.updatedAt ?: 0L,
                        deletedAt = null,
                    ),
                )
            } else if (existingDefault.deletedAt != null) {
                registryDb.accountDao().upsert(existingDefault.copy(deletedAt = null))
            }

            val savedId = registryDb.metaDao().getValue(META_ACTIVE_ACCOUNT)
            val resolvedId = if (savedId != null && AccountIds.isValid(savedId)) {
                val found = registryDb.accountDao().getById(savedId)
                if (found != null && found.deletedAt == null) savedId else AccountIds.DEFAULT
            } else {
                AccountIds.DEFAULT
            }
            if (savedId != resolvedId) {
                registryDb.metaDao().upsert(RegistryMetaEntity(META_ACTIVE_ACCOUNT, resolvedId))
            }
            _activeAccountId.value = resolvedId
            ensureAccountSeeded(resolvedId)
            registryInitialized = true
            _initializedFlow.value = true
        }
    }

    private suspend fun ensureAccountSeeded(
        accountId: String,
        fallbackNickname: String = "Yuuka",
        fallbackBio: String = "",
    ) {
        if (accountId in seededAccounts) return
        seedMutex.withLock {
            if (accountId in seededAccounts) return
            val db = dbFor(accountId)
            val marker = db.settingDao().getByKey(KEY_QUICK_DIAL_SEEDED)
            if (marker == null) {
                if (db.quickDialDao().count() == 0) {
                    db.quickDialDao().upsertAll(defaultQuickDials(appContext))
                }
                db.settingDao().upsert(SettingEntity(KEY_QUICK_DIAL_SEEDED, "true"))
            }
            if (db.userProfileDao().get() == null) {
                db.userProfileDao().upsert(
                    UserProfileEntity(
                        id = 1,
                        nickname = fallbackNickname.ifBlank { "Yuuka" },
                        bio = fallbackBio,
                        avatarFileName = null,
                        updatedAt = 0L,
                    ),
                )
            }
            seededAccounts.add(accountId)
        }
    }

    private suspend fun cleanupAccountStorage(accountId: String) {
        if (accountId == AccountIds.DEFAULT || !AccountIds.isValid(accountId)) return
        seededAccounts.remove(accountId)
        withContext(Dispatchers.IO) {
            YuukaDatabase.closeAndDeleteAccount(appContext, accountId)
            val accountDir = File(accountsRootDir, accountId)
            runCatching {
                val rootCanonical = accountsRootDir.canonicalFile
                if (accountDir.canonicalFile.parentFile == rootCanonical) {
                    accountDir.deleteRecursively()
                }
            }
        }
    }

    private fun dbFor(accountId: String = _activeAccountId.value): YuukaDatabase =
        YuukaDatabase.forAccount(appContext, accountId)

    private fun globalDb(): YuukaDatabase =
        YuukaDatabase.forAccount(appContext, AccountIds.DEFAULT)

    private fun mapAccountEntity(entity: AccountEntity): UserAccount {
        val avatarPath = getAvatarFile(entity.avatarFileName, entity.id)?.absolutePath
        return UserAccount(
            id = entity.id,
            nickname = entity.nickname.ifBlank { "Yuuka" },
            bio = entity.bio,
            avatarFileName = if (avatarPath != null) entity.avatarFileName else null,
            avatarPath = avatarPath,
            position = entity.position,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )
    }

    private suspend fun persistSettingsDiff(
        accountId: String,
        previous: BrowserSettings,
        next: BrowserSettings,
        timestamp: Long,
    ) {
        val dao = dbFor(accountId).settingDao()
        val prevValues = settingsToValueMap(previous)
        val nextValues = settingsToValueMap(next)
        val toUpsert = mutableListOf<SettingEntity>()
        for ((key, value) in nextValues) {
            if (prevValues[key] == value) continue
            toUpsert.add(SettingEntity(key, value))
            toUpsert.add(SettingEntity("$SETTING_TS_PREFIX$key", timestamp.toString()))
        }
        if (toUpsert.isNotEmpty()) {
            dao.upsertAll(toUpsert)
        }
    }

    private fun settingsToValueMap(settings: BrowserSettings): Map<String, String> =
        buildMap(SETTING_SPECS.size + 2 + settings.wallpapers.size * 4) {
            for (spec in SETTING_SPECS) put(spec.key, spec.write(settings))
            put(KEY_STARTUP_MODE, settings.startupMode.name)
            put(KEY_HOME_URL, settings.homeUrl)
            put(KEY_DOWNLOAD_DIRECTORY, settings.downloads.directoryUri)
            for ((slot, wall) in settings.wallpapers) {
                put(KEY_HOME_WALLPAPER_FILE + slot.suffix, wall.fileName.orEmpty())
                put(KEY_HOME_WALLPAPER_UPDATED_AT + slot.suffix, wall.updatedAt.toString())
                put(KEY_HOME_WALLPAPER_OPACITY + slot.suffix, wall.opacity.toString())
                put(KEY_LOCAL_WALLPAPER_FRAME + slot.suffix, wall.frame?.encode(wall.updatedAt).orEmpty())
            }
        }

    private fun mapEntitiesToSettings(entities: List<SettingEntity>): BrowserSettings {
        val map = entities.associate { it.key to it.value }
        val defaults = BrowserSettings()
        val wallpapers = buildMap {
            for (slot in WallpaperSlot.entries) {
                val name = map[KEY_HOME_WALLPAPER_FILE + slot.suffix]?.takeIf { it.isNotBlank() }
                val time = map[KEY_HOME_WALLPAPER_UPDATED_AT + slot.suffix]?.toLongOrNull() ?: 0L
                if (name == null && time == 0L) continue
                val opacity = map[KEY_HOME_WALLPAPER_OPACITY + slot.suffix]?.toIntOrNull()?.coerceIn(0, 100) ?: 100
                val frame = WallpaperFrame.decode(map[KEY_LOCAL_WALLPAPER_FRAME + slot.suffix], time)
                put(slot, HomeWallpaper(name, time, opacity, frame))
            }
        }
        val maxTs = SETTING_KEYS.maxOfOrNull { key ->
            map["$SETTING_TS_PREFIX$key"]?.toLongOrNull() ?: 0L
        } ?: 0L
        val base = defaults.copy(
            downloads = defaults.downloads.copy(directoryUri = map[KEY_DOWNLOAD_DIRECTORY].orEmpty()),
            sites = entities.filter { it.key.startsWith(SITE_PREFIX) }
                .associate { it.key.removePrefix(SITE_PREFIX) to SiteSettings.decode(it.value) },
            startupMode = enumOrDefault(map[KEY_STARTUP_MODE], StartupMode.Restore),
            homeUrl = map[KEY_HOME_URL]?.takeIf { it.isNotBlank() }?.let { QuickDialSite.address(it)?.toString() }.orEmpty(),
            wallpapers = wallpapers,
            updatedAt = maxTs,
        )
        return SETTING_SPECS.fold(base) { acc, spec ->
            map[spec.key]?.let { spec.read(acc, it) } ?: acc
        }
    }

    private fun mapEntitiesToSyncedSettings(entities: List<SettingEntity>): Map<String, SyncedSetting> {
        val map = entities.associate { it.key to it.value }
        val defaults = BrowserSettings()
        val synced = LinkedHashMap<String, SyncedSetting>(SETTING_SPECS.size)
        for (spec in SETTING_SPECS) {
            val value = map[spec.key] ?: spec.write(defaults)
            val ts = map["$SETTING_TS_PREFIX${spec.key}"]?.toLongOrNull() ?: 0L
            synced[spec.key] = SyncedSetting(value = value, updatedAt = ts)
        }
        return synced
    }

    private fun mapEntityToProfile(entity: UserProfileEntity?, accountId: String): UserProfile {
        val fileName = entity?.avatarFileName
        val avatarPath = getAvatarFile(fileName, accountId)?.absolutePath
        return UserProfile(
            nickname = entity?.nickname ?: "Yuuka",
            bio = entity?.bio ?: "",
            avatarFileName = if (avatarPath != null) fileName else null,
            avatarPath = avatarPath,
            updatedAt = entity?.updatedAt ?: 0L,
        )
    }

    private fun accountSubDir(accountId: String, dirName: String, legacyDir: File): File =
        if (accountId == AccountIds.DEFAULT) legacyDir
        else File(resolveSafeFile(accountsRootDir, sanitizeFileName(accountId, AccountIds.DEFAULT)), dirName).apply { mkdirs() }

    private fun avatarDirFor(accountId: String): File = accountSubDir(accountId, AVATARS_DIR, legacyAvatarDir)

    private fun wallpaperDirFor(accountId: String): File = accountSubDir(accountId, WALLPAPERS_DIR, legacyWallpaperDir)

    private fun sanitizeFileName(raw: String?, fallback: String): String {
        val base = raw?.let { File(it).name }?.trim().orEmpty()
        return if (base.isEmpty() || base == "." || base == "..") fallback else base
    }

    private fun resolveSafeFile(dir: File, safeName: String): File {
        val candidate = File(dir, safeName)
        val dirCanonical = dir.canonicalFile
        val candidateCanonical = candidate.canonicalFile
        require(candidateCanonical.parentFile == dirCanonical) { "Invalid path" }
        return candidate
    }

    private fun sanitizeAvatarFileName(raw: String?): String =
        sanitizeFileName(raw, DEFAULT_AVATAR_NAME)

    private fun resolveSafeAvatarFile(
        safeName: String,
        accountId: String = _activeAccountId.value,
    ): File = resolveSafeFile(avatarDirFor(accountId), safeName)

    private fun resolveSafeWallpaperFile(
        safeName: String,
        accountId: String = _activeAccountId.value,
    ): File = resolveSafeFile(wallpaperDirFor(accountId), safeName)

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return enumValues<T>().firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: default
    }

    companion object {
        private const val AVATARS_DIR = "avatars"
        private const val WALLPAPERS_DIR = "wallpapers"
        private const val ACCOUNTS_DIR = "accounts"
        private const val DEFAULT_AVATAR_NAME = "avatar.webp"
        private const val DEFAULT_WALLPAPER_NAME = "home_wallpaper.jpg"
        private const val META_ACTIVE_ACCOUNT = "active_account_id"
        private const val KEY_QUICK_DIAL_SEEDED = "internal.quick_dial_seeded"
        private const val SETTING_TS_PREFIX = "settings_ts."
        private const val TRANSLATION_CACHE_LIMIT = 4_000
        private const val TRANSLATION_CACHE_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

        private class SettingSpec(
            val key: String,
            val write: (BrowserSettings) -> String,
            val read: (BrowserSettings, String) -> BrowserSettings,
        )

        private inline fun <reified T : Enum<T>> enumSpec(
            key: String,
            crossinline get: (BrowserSettings) -> T,
            crossinline set: (BrowserSettings, T) -> BrowserSettings,
        ) = SettingSpec(
            key = key,
            write = { get(it).name },
            read = { s, raw ->
                val v = enumValues<T>().firstOrNull { it.name.equals(raw, ignoreCase = true) }
                if (v != null) set(s, v) else s
            },
        )

        private fun boolSpec(
            key: String,
            get: (BrowserSettings) -> Boolean,
            set: (BrowserSettings, Boolean) -> BrowserSettings,
        ) = SettingSpec(
            key = key,
            write = { get(it).toString() },
            read = { s, raw -> raw.toBooleanStrictOrNull()?.let { set(s, it) } ?: s },
        )

        private fun intSpec(
            key: String,
            range: IntRange,
            get: (BrowserSettings) -> Int,
            set: (BrowserSettings, Int) -> BrowserSettings,
        ) = SettingSpec(
            key = key,
            write = { get(it).coerceIn(range).toString() },
            read = { s, raw -> raw.toIntOrNull()?.coerceIn(range)?.let { set(s, it) } ?: s },
        )

        private fun styleSpec(
            key: String,
            range: IntRange,
            get: (HomeStyle) -> Int,
            set: (HomeStyle, Int) -> HomeStyle,
        ) = intSpec(key, range, { get(it.homeStyle) }, { s, v -> s.copy(homeStyle = set(s.homeStyle, v)) })

        private fun stringSpec(
            key: String,
            get: (BrowserSettings) -> String,
            set: (BrowserSettings, String) -> BrowserSettings,
        ) = SettingSpec(key, get, set)

        private const val NOTIFICATION_PREFIX = "local.notification."
        private const val KEY_SCRIPT_UPDATES = "local.script_updates"
        private const val SITE_PREFIX = "local.site."
        private const val KEY_STARTUP_MODE = "local.startup_mode"
        private const val KEY_HOME_URL = "local.home_url"
        private const val KEY_DOWNLOAD_DIRECTORY = "local.download_directory"
        private const val KEY_HOME_WALLPAPER_OPACITY = "settings.home_wallpaper_opacity"
        private const val KEY_LOCAL_WALLPAPER_FRAME = "local.wallpaper_frame"
        private const val KEY_HOME_WALLPAPER_FILE = "settings.home_wallpaper_file"
        private const val KEY_HOME_WALLPAPER_UPDATED_AT = "settings.home_wallpaper_updated_at"

        private val SETTING_SPECS = listOf(
            intSpec("settings.download_threads", DownloadSettings.threadRange, { it.downloads.threads },
                { s, v -> s.copy(downloads = s.downloads.copy(threads = v)) }),
            intSpec("settings.download_segment_mib", 1..16, { it.downloads.minSegmentMiB },
                { s, v -> if (v in DownloadSettings.segmentSizes) s.copy(downloads = s.downloads.copy(minSegmentMiB = v)) else s }),
            enumSpec("settings.app_language", { it.appLanguage }, { s, v -> s.copy(appLanguage = v) }),
            enumSpec("settings.theme_mode", { it.themeMode }, { s, v -> s.copy(themeMode = v) }),
            enumSpec("settings.motion_preset", { it.motionPreset }, { s, v -> s.copy(motionPreset = v) }),
            enumSpec("settings.search_engine", { it.searchEngine }, { s, v -> s.copy(searchEngine = v) }),
            stringSpec("settings.custom_search_url", { it.customSearchUrl }, { s, v -> s.copy(customSearchUrl = v) }),
            enumSpec("settings.default_ua_mode", { it.defaultUaMode }, { s, v -> s.copy(defaultUaMode = v) }),
            stringSpec("settings.custom_ua", { it.customUa }, { s, v -> s.copy(customUa = v) }),
            intSpec("settings.text_zoom_percent", 50..200, { it.textZoomPercent }, { s, v -> s.copy(textZoomPercent = v) }),
            boolSpec("settings.javascript_enabled", { it.javaScriptEnabled }, { s, v -> s.copy(javaScriptEnabled = v) }),
            boolSpec("settings.accept_cookies", { it.acceptCookies }, { s, v -> s.copy(acceptCookies = v) }),
            boolSpec("settings.do_not_track", { it.doNotTrack }, { s, v -> s.copy(doNotTrack = v) }),
            boolSpec("settings.block_third_party_cookies", { it.blockThirdPartyCookies }, { s, v -> s.copy(blockThirdPartyCookies = v) }),
            styleSpec("settings.home_logo_size", 32..96, { it.logoSize }, { h, v -> h.copy(logoSize = v) }),
            styleSpec("settings.home_logo_opacity", 0..100, { it.logoOpacity }, { h, v -> h.copy(logoOpacity = v) }),
            styleSpec("settings.home_search_radius", 0..100, { it.searchRadius }, { h, v -> h.copy(searchRadius = v) }),
            styleSpec("settings.home_search_opacity", 0..100, { it.searchOpacity }, { h, v -> h.copy(searchOpacity = v) }),
            styleSpec("settings.home_search_height", 48..76, { it.searchHeight }, { h, v -> h.copy(searchHeight = v) }),
            styleSpec("settings.home_search_width", 60..100, { it.searchWidth }, { h, v -> h.copy(searchWidth = v) }),
            styleSpec("settings.home_search_rim", 0..30, { it.searchRim }, { h, v -> h.copy(searchRim = v) }),
            styleSpec("settings.home_search_font_size", 12..22, { it.searchFontSize }, { h, v -> h.copy(searchFontSize = v) }),
            styleSpec("settings.home_icon_size", 32..56, { it.iconSize }, { h, v -> h.copy(iconSize = v) }),
            styleSpec("settings.home_icon_radius", 0..100, { it.iconRadius }, { h, v -> h.copy(iconRadius = v) }),
            styleSpec("settings.home_label_size", 10..16, { it.labelSize }, { h, v -> h.copy(labelSize = v) }),
            boolSpec("settings.home_show_logo", { it.homeShowLogo }, { s, v -> s.copy(homeShowLogo = v) }),
            boolSpec("settings.home_swipe_to_search", { it.homeSwipeToSearch }, { s, v -> s.copy(homeSwipeToSearch = v) }),
            boolSpec("settings.web_pull_to_refresh", { it.webPullToRefresh }, { s, v -> s.copy(webPullToRefresh = v) }),
            intSpec("settings.home_grid_columns", 4..6, { it.homeGridColumns }, { s, v -> s.copy(homeGridColumns = v) }),
            intSpec("settings.home_grid_rows", 3..4, { it.homeGridRows }, { s, v -> s.copy(homeGridRows = v) }),
            enumSpec("settings.script_check_interval", { it.scriptCheckInterval }, { s, v -> s.copy(scriptCheckInterval = v) }),
            enumSpec("settings.search_preview", { it.searchPreview }, { s, v -> s.copy(searchPreview = v) }),
            boolSpec("settings.tab_list_mode", { it.tabListMode }, { s, v -> s.copy(tabListMode = v) }),
            enumSpec("settings.home_text_color", { it.homeTextColor }, { s, v -> s.copy(homeTextColor = v) }),
            SettingSpec(
                key = "settings.menu_actions",
                write = { it.menuActionIds.joinToString(",") },
                read = { s, raw -> s.copy(menuActionIds = MenuActionCatalog.sanitize(raw)) },
            ),
        )

        private val SETTING_KEYS = SETTING_SPECS.map(SettingSpec::key)

        private fun defaultQuickDials(context: Context) = HomeQuickDialPresets.initial.mapIndexed { index, preset ->
            QuickDialEntity(
                id = "qd_${preset.id}",
                title = context.getString(preset.titleRes),
                url = preset.url,
                position = index,
            )
        }

        @Volatile
        private var INSTANCE: YuukaRepository? = null

        fun getInstance(context: Context): YuukaRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: YuukaRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
