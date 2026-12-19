package com.github.gbandszxc.yuuka.data.repository

import android.content.Context
import androidx.annotation.StringRes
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
import com.github.gbandszxc.yuuka.data.db.UserProfileEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptResourceEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptValueEntity
import com.github.gbandszxc.yuuka.data.db.WebDavConfigEntity
import com.github.gbandszxc.yuuka.data.db.YuukaDatabase
import com.github.gbandszxc.yuuka.data.sync.AccountSyncRecord
import com.github.gbandszxc.yuuka.data.sync.AccountsManifestSyncResult
import com.github.gbandszxc.yuuka.data.sync.HomeWallpaperSyncPayload
import com.github.gbandszxc.yuuka.data.sync.SyncedWallpaper
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.SyncedSetting
import com.github.gbandszxc.yuuka.data.sync.UserProfileSyncPayload
import com.github.gbandszxc.yuuka.data.sync.WebDavClient
import com.github.gbandszxc.yuuka.data.sync.WebDavClientException
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncEngine
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncOutcome
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncScope
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncSnapshot
import java.io.File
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
    private val legacyAvatarDir = File(appContext.filesDir, AVATARS_DIR).apply { mkdirs() }
    private val legacyWallpaperDir = File(appContext.filesDir, WALLPAPERS_DIR).apply { mkdirs() }
    private val accountsRootDir = File(appContext.filesDir, ACCOUNTS_DIR).apply { mkdirs() }
    private val webDavClient = WebDavClient(context = appContext)
    private val webDavSyncEngine = WebDavSyncEngine(webDavClient, context = appContext)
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
    val passwords = PasswordStore(
        appContext, activeAccountId, { dbFor(it).settingDao() }, ::getResolvedWebDavCredentials, webDavClient, syncMutex,
    ) { config, id ->
        val account = registryDb.accountDao().getById(id) ?: error(appContext.getString(R.string.repo_account_not_found))
        val manifest = webDavSyncEngine.syncAccountsManifest(config, listOf(account.syncRecord())).getOrThrow()
        check(manifest.accounts.any { it.id == id && it.deletedAt == null }) {
            appContext.getString(R.string.repo_cloud_account_deleted)
        }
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
            dbFor(accountId).settingDao().observeAll().map(::mapEntitiesToSettings)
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

    suspend fun saveSettings(settings: BrowserSettings) {
        val accountId = _activeAccountId.value
        settingsMutex.withLock {
            val current = getCurrentSettings(accountId)
            val timestamp = if (settings.updatedAt > 0L) settings.updatedAt else System.currentTimeMillis()
            persistSettingsDiff(accountId, current, settings, timestamp)
        }
    }

    fun observeActiveBookmarks(): Flow<List<BookmarkEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).bookmarkDao().observeActive()
        }
    }

    fun observeAllBookmarks(): Flow<List<BookmarkEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).bookmarkDao().observeAll()
        }
    }

    suspend fun addBookmark(
        title: String,
        url: String,
        parentId: String? = null,
        faviconUrl: String? = null,
    ): BookmarkEntity {
        val dao = dbFor().bookmarkDao()
        val now = System.currentTimeMillis()
        val siblings = dao.getActiveByParent(parentId)
        val nextPos = (siblings.maxOfOrNull { it.position } ?: -1) + 1
        val entity = BookmarkEntity(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            title = title.trim().ifEmpty { url.trim() },
            url = url.trim(),
            isFolder = false,
            position = nextPos,
            faviconUrl = faviconUrl,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        dao.upsert(entity)
        return entity
    }

    suspend fun addFolder(title: String, parentId: String? = null): BookmarkEntity {
        val dao = dbFor().bookmarkDao()
        val now = System.currentTimeMillis()
        val siblings = dao.getActiveByParent(parentId)
        val nextPos = (siblings.maxOfOrNull { it.position } ?: -1) + 1
        val entity = BookmarkEntity(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            title = title.trim().ifEmpty { appContext.getString(R.string.repo_new_folder) },
            url = null,
            isFolder = true,
            position = nextPos,
            faviconUrl = null,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        dao.upsert(entity)
        return entity
    }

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

    suspend fun isBookmarked(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return dbFor().bookmarkDao().getActiveByUrl(trimmed).isNotEmpty()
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

    fun observeHistory(limit: Int = 500): Flow<List<HistoryEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).historyDao().observeRecent(limit)
        }
    }

    fun searchHistory(query: String, limit: Int = 100): Flow<List<HistoryEntity>> {
        val trimmed = query.trim()
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).historyDao().search(trimmed, limit)
        }
    }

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
                dao.insert(latest.copy(title = cleanTitle, visitedAt = now))
            }
            return
        }
        dao.insert(
            HistoryEntity(
                url = cleanUrl,
                title = cleanTitle,
                visitedAt = now,
            ),
        )
    }

    suspend fun deleteHistoryItem(id: Long) {
        dbFor().historyDao().deleteById(id)
    }

    suspend fun clearHistory() {
        dbFor().historyDao().clearAll()
    }

    suspend fun clearSiteRecords(
        accountId: String,
        host: String,
        selection: ClearDataSelection,
    ): Set<String> = withContext(Dispatchers.IO) {
        val db = dbFor(accountId)
        if (selection.clearHistory) {
            val history = db.historyDao()
            history.getUrls().filter { siteHost(it) == host }.chunked(500).forEach { history.deleteUrls(it) }
        }
        if (!selection.clearDownloadRecords) return@withContext emptySet()
        val downloads = db.downloadDao()
        val ids = downloads.getFinished().filter { siteHost(it.url) == host }.map { it.id }
        ids.chunked(500).forEach { downloads.deleteFinished(it) }
        ids.toSet()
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
            title = title.trim().ifEmpty { HomeQuickDialPresets.byUrl(target)?.title ?: site?.host ?: target },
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
        dbFor(account).settingDao().observeAll().map { settings ->
            val raw = settings.firstOrNull { it.key == KEY_SCRIPT_UPDATES }?.value ?: return@map emptyMap()
            val json = org.json.JSONObject(raw)
            json.keys().asSequence().associateWith { json.getString(it) }
        }
    }

    suspend fun saveScriptUpdates(account: String, updates: Map<String, String>) {
        if (account == activeAccountId.value) {
            dbFor(account).settingDao().upsert(SettingEntity(KEY_SCRIPT_UPDATES, org.json.JSONObject(updates).toString()))
        }
    }

    fun observeUserscripts(): Flow<List<UserscriptEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).userscriptDao().observeAll()
        }
    }

    fun observeEnabledUserscripts(): Flow<List<UserscriptEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).userscriptDao().observeEnabled()
        }
    }

    suspend fun getUserscripts(): List<UserscriptEntity> {
        return dbFor().userscriptDao().getAll()
    }

    suspend fun getEnabledUserscripts(): List<UserscriptEntity> {
        return dbFor().userscriptDao().getEnabled()
    }

    suspend fun getUserscript(id: String): UserscriptEntity? {
        return dbFor().userscriptDao().getById(id)
    }

    suspend fun findUserscript(name: String, namespace: String): UserscriptEntity? {
        return dbFor().userscriptDao().findByNameAndNamespace(name, namespace)
    }

    suspend fun saveUserscript(script: UserscriptEntity) {
        dbFor().userscriptDao().upsert(script)
    }

    suspend fun setUserscriptEnabled(id: String, enabled: Boolean) {
        dbFor().userscriptDao().setEnabled(id, enabled, System.currentTimeMillis())
    }

    suspend fun deleteUserscript(id: String) {
        val db = dbFor()
        db.userscriptDao().deleteById(id)
        db.userscriptValueDao().deleteByScript(id)
        db.userscriptResourceDao().deleteByScript(id)
    }

    fun observeUserscriptValues(scriptId: String): Flow<List<UserscriptValueEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).userscriptValueDao().observeByScript(scriptId)
        }
    }

    suspend fun getUserscriptValues(scriptId: String): Map<String, String> {
        return dbFor().userscriptValueDao().getByScript(scriptId)
            .associate { it.key to it.valueJson }
    }

    suspend fun getUserscriptValue(scriptId: String, key: String): String? {
        return dbFor().userscriptValueDao().getValue(scriptId, key)?.valueJson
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

    suspend fun clearUserscriptValues(scriptId: String) {
        dbFor().userscriptValueDao().deleteByScript(scriptId)
    }

    fun observeUserscriptResources(scriptId: String): Flow<List<UserscriptResourceEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).userscriptResourceDao().observeByScript(scriptId)
        }
    }

    suspend fun getUserscriptResources(scriptId: String): List<UserscriptResourceEntity> {
        return dbFor().userscriptResourceDao().getByScript(scriptId)
    }

    suspend fun saveUserscriptResources(resources: List<UserscriptResourceEntity>) {
        if (resources.isNotEmpty()) {
            dbFor().userscriptResourceDao().upsertAll(resources)
        }
    }

    suspend fun replaceUserscriptResources(scriptId: String, resources: List<UserscriptResourceEntity>) {
        dbFor().userscriptResourceDao().replaceByScript(scriptId, resources)
    }

    fun observeDownloads(): Flow<List<DownloadEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).downloadDao().observeAll()
        }
    }

    suspend fun upsertDownload(download: DownloadEntity) {
        dbFor().downloadDao().upsert(download)
    }

    suspend fun getDownload(id: String): DownloadEntity? {
        return dbFor().downloadDao().getById(id)
    }

    suspend fun deleteDownload(id: String) {
        dbFor().downloadDao().deleteById(id)
    }

    suspend fun clearDownloads() {
        dbFor().downloadDao().clearAll()
    }

    fun observePluginStates(): Flow<List<PluginStateEntity>> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).pluginStateDao().observeAll()
        }
    }

    fun observePluginEnabled(pluginId: String): Flow<Boolean> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).pluginStateDao().observeAll().map { states ->
                states.firstOrNull { it.pluginId == pluginId }?.enabled ?: false
            }
        }
    }

    suspend fun isPluginEnabled(pluginId: String): Boolean {
        return dbFor().pluginStateDao().getById(pluginId)?.enabled ?: false
    }

    suspend fun getPluginState(pluginId: String): PluginStateEntity {
        return dbFor().pluginStateDao().getById(pluginId) ?: PluginStateEntity(
            pluginId = pluginId,
            enabled = false,
            configJson = "{}",
        )
    }

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        val dao = dbFor().pluginStateDao()
        val current = dao.getById(pluginId) ?: PluginStateEntity(pluginId, false, "{}")
        dao.upsert(current.copy(enabled = enabled))
    }

    suspend fun updatePluginConfig(pluginId: String, configJson: String) {
        val dao = dbFor().pluginStateDao()
        val current = dao.getById(pluginId) ?: PluginStateEntity(pluginId, false, "{}")
        dao.upsert(current.copy(configJson = configJson))
    }

    fun observeUserProfile(): Flow<UserProfile> {
        return activeAccountId.flatMapLatest { accountId ->
            dbFor(accountId).userProfileDao().observe().map { entity -> mapEntityToProfile(entity, accountId) }
        }
    }

    suspend fun getUserProfile(accountId: String = _activeAccountId.value): UserProfile {
        return mapEntityToProfile(dbFor(accountId).userProfileDao().get(), accountId)
    }

    suspend fun updateUserProfile(nickname: String) {
        ensureInitialized()
        val accountId = _activeAccountId.value
        val existing = dbFor(accountId).userProfileDao().get()
        val now = System.currentTimeMillis()
        val cleanNickname = nickname.trim().ifEmpty { "Yuuka" }
        val cleanBio = existing?.bio.orEmpty()
        dbFor(accountId).userProfileDao().upsert(
            UserProfileEntity(
                id = 1,
                nickname = cleanNickname,
                bio = cleanBio,
                avatarFileName = existing?.avatarFileName,
                updatedAt = now,
            ),
        )
        val regAcc = registryDb.accountDao().getById(accountId)
        registryDb.accountDao().upsert(
            AccountEntity(
                id = accountId,
                nickname = cleanNickname,
                bio = cleanBio,
                avatarFileName = existing?.avatarFileName,
                position = regAcc?.position ?: 0,
                createdAt = regAcc?.createdAt ?: now,
                updatedAt = now,
                deletedAt = null,
            ),
        )
    }

    suspend fun saveAvatarBytes(bytes: ByteArray, fileName: String = DEFAULT_AVATAR_NAME): String {
        ensureInitialized()
        val accountId = _activeAccountId.value
        return withContext(Dispatchers.IO) {
            val safeName = sanitizeAvatarFileName(fileName)
            val target = resolveSafeAvatarFile(safeName, accountId)
            val existing = dbFor(accountId).userProfileDao().get()
            if (existing?.avatarFileName != null && existing.avatarFileName != safeName) {
                runCatching { resolveSafeAvatarFile(existing.avatarFileName, accountId).delete() }
            }
            target.writeBytes(bytes)
            val now = System.currentTimeMillis()
            val cleanNickname = existing?.nickname ?: "Yuuka"
            val cleanBio = existing?.bio ?: ""
            dbFor(accountId).userProfileDao().upsert(
                UserProfileEntity(
                    id = 1,
                    nickname = cleanNickname,
                    bio = cleanBio,
                    avatarFileName = safeName,
                    updatedAt = now,
                ),
            )
            val regAcc = registryDb.accountDao().getById(accountId)
            registryDb.accountDao().upsert(
                AccountEntity(
                    id = accountId,
                    nickname = cleanNickname,
                    bio = cleanBio,
                    avatarFileName = safeName,
                    position = regAcc?.position ?: 0,
                    createdAt = regAcc?.createdAt ?: now,
                    updatedAt = now,
                    deletedAt = null,
                ),
            )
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
            val now = System.currentTimeMillis()
            val cleanNickname = existing?.nickname ?: "Yuuka"
            val cleanBio = existing?.bio ?: ""
            dbFor(accountId).userProfileDao().upsert(
                UserProfileEntity(
                    id = 1,
                    nickname = cleanNickname,
                    bio = cleanBio,
                    avatarFileName = null,
                    updatedAt = now,
                ),
            )
            val regAcc = registryDb.accountDao().getById(accountId)
            registryDb.accountDao().upsert(
                AccountEntity(
                    id = accountId,
                    nickname = cleanNickname,
                    bio = cleanBio,
                    avatarFileName = null,
                    position = regAcc?.position ?: 0,
                    createdAt = regAcc?.createdAt ?: now,
                    updatedAt = now,
                    deletedAt = null,
                ),
            )
        }
    }

    fun getAvatarFile(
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

    private fun writeWallpaper(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        try {
            temp.writeBytes(bytes)
            check(temp.renameTo(file)) { "Wallpaper write failed" }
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
                        writeWallpaper(resolveSafeWallpaperFile(slot.fileName, accountId), image.cropped)
                        image.source?.let { writeWallpaper(wallpaperSource(accountId, slot), it) }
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
                    lastSyncAt = it.lastSyncAt,
                    lastSyncStatus = it.lastSyncStatus,
                )
            }
        }
    }

    private fun WebDavConfigEntity?.encryptedPasswordFor(serverUrl: String, username: String): String =
        this?.takeIf { it.serverUrl == serverUrl.trim() && it.username == username.trim() }
            ?.encryptedPassword.orEmpty()

    private suspend fun getResolvedWebDavCredentials(): ResolvedWebDavCredentials? {
        val entity = globalDb().webDavConfigDao().get() ?: return null
        if (entity.serverUrl.isBlank()) return null
        return ResolvedWebDavCredentials(
            serverUrl = entity.serverUrl,
            remotePath = entity.remotePath,
            username = entity.username,
            password = SecretCrypto.webDav.decrypt(entity.encryptedPassword),
        )
    }

    suspend fun saveWebDavConfig(
        presetId: String,
        serverUrl: String,
        remotePath: String,
        username: String,
        password: String?,
        syncSettings: Boolean,
        syncBookmarks: Boolean,
        syncProfile: Boolean,
        syncUserscripts: Boolean,
        syncHome: Boolean = true,
        syncHistory: Boolean = true,
    ) {
        val dao = globalDb().webDavConfigDao()
        val existing = dao.get()
        val encryptedPassword = when {
            password == null -> existing.encryptedPasswordFor(serverUrl, username)
            password.isEmpty() -> ""
            else -> SecretCrypto.webDav.encrypt(password)
        }
        dao.upsert(
            WebDavConfigEntity(
                id = 1,
                presetId = presetId,
                serverUrl = serverUrl.trim(),
                remotePath = remotePath.trim().ifEmpty { "Yuuka" },
                username = username.trim(),
                encryptedPassword = encryptedPassword,
                syncSettings = syncSettings,
                syncBookmarks = syncBookmarks,
                syncProfile = syncProfile,
                syncUserscripts = syncUserscripts,
                syncHome = syncHome,
                syncHistory = syncHistory,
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

    suspend fun syncNow(): SyncResult {
        return executeSync(
            manifestOp = { creds, local -> webDavSyncEngine.syncAccountsManifest(creds, local) },
            accountOp = { creds, syncScope, snapshot ->
                webDavSyncEngine.syncBidirectional(creds, syncScope, snapshot)
            },
        )
    }

    suspend fun uploadToWebDav(): SyncResult {
        return executeSync(
            manifestOp = { creds, local -> webDavSyncEngine.uploadAccountsManifest(creds, local) },
            accountOp = { creds, syncScope, snapshot ->
                webDavSyncEngine.uploadBackup(creds, syncScope, snapshot)
            },
        )
    }

    suspend fun restoreFromWebDav(): SyncResult {
        return executeSync(
            restoreOnly = true,
            manifestOp = { creds, local -> webDavSyncEngine.restoreAccountsManifest(creds, local) },
            accountOp = { creds, syncScope, snapshot ->
                webDavSyncEngine.restoreBackup(creds, syncScope, snapshot)
            },
        )
    }

    private fun AccountEntity.syncRecord() = AccountSyncRecord(
        id, nickname, bio, avatarFileName, position, createdAt, updatedAt, deletedAt,
    )

    private suspend fun executeSync(
        restoreOnly: Boolean = false,
        manifestOp: suspend (
            ResolvedWebDavCredentials,
            List<AccountSyncRecord>,
        ) -> Result<AccountsManifestSyncResult>,
        accountOp: suspend (
            ResolvedWebDavCredentials,
            WebDavSyncScope,
            WebDavSyncSnapshot,
        ) -> Result<WebDavSyncOutcome>,
    ): SyncResult {
        ensureInitialized()
        return syncMutex.withLock {
            val configDao = globalDb().webDavConfigDao()
            val config = configDao.get()
                ?: return@withLock SyncResult(
                    success = false,
                    message = appContext.getString(R.string.webdav_error_not_configured),
                )
            if (config.serverUrl.isBlank()) {
                return@withLock SyncResult(
                    success = false,
                    message = appContext.getString(R.string.webdav_error_empty_url),
                )
            }

            val rootCredentials = ResolvedWebDavCredentials(
                serverUrl = config.serverUrl,
                remotePath = config.remotePath,
                username = config.username,
                password = SecretCrypto.webDav.decrypt(config.encryptedPassword),
            )
            val syncScope = WebDavSyncScope(
                syncSettings = config.syncSettings,
                syncBookmarks = config.syncBookmarks,
                syncProfile = config.syncProfile,
                syncUserscripts = config.syncUserscripts,
                syncHome = config.syncHome,
                syncHistory = config.syncHistory,
            )

            val localAccounts = registryDb.accountDao().getAll().map { it.syncRecord() }
            val manifestResult = manifestOp(rootCredentials, localAccounts).getOrElse { error ->
                val message = webDavErrorMessage(error, R.string.webdav_error_sync_failed)
                configDao.upsert(config.copy(lastSyncStatus = message))
                return@withLock SyncResult(success = false, message = message)
            }

            reconcileSyncedAccounts(manifestResult.accounts)

            val activeAccounts = registryDb.accountDao().getActive()
            var totalUploaded = manifestResult.uploadedCount
            var totalDownloaded = manifestResult.downloadedCount
            var latestSyncedAt = System.currentTimeMillis()

            for (account in activeAccounts) {
                if (!AccountIds.isValid(account.id)) continue
                val accountCreds = rootCredentials.forAccount(account.id)
                val outcome = try {
                    val local = buildLocalSnapshot(account.id, syncScope.syncHome)
                    val result = accountOp(accountCreds, syncScope, local).getOrThrow()
                    applySyncedSnapshot(account.id, result.snapshot, syncScope, local.wallpapers)
                    result
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (error: Exception) {
                    val message = webDavErrorMessage(error, R.string.webdav_error_sync_failed)
                    configDao.upsert(config.copy(lastSyncStatus = message))
                    return@withLock SyncResult(success = false, message = message)
                }
                val vault = try {
                    passwords.sync(account.id, accountCreds, restoreOnly)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = if (e is IllegalStateException) e.message.orEmpty()
                        else appContext.getString(R.string.webdav_error_vault_sync_failed)
                    configDao.upsert(config.copy(lastSyncStatus = message))
                    return@withLock SyncResult(false, message)
                }
                totalUploaded += outcome.uploadedCount + vault.uploadedCount
                totalDownloaded += outcome.downloadedCount + vault.downloadedCount
                latestSyncedAt = outcome.syncedAt
            }

            val summary = if (activeAccounts.size > 1) {
                appContext.getString(
                    R.string.webdav_sync_summary_multi,
                    activeAccounts.size,
                    totalUploaded,
                    totalDownloaded,
                )
            } else {
                appContext.getString(
                    R.string.webdav_sync_summary_single,
                    totalUploaded,
                    totalDownloaded,
                )
            }
            configDao.upsert(
                config.copy(
                    lastSyncAt = latestSyncedAt,
                    lastSyncStatus = summary,
                ),
            )
            SyncResult(
                success = true,
                message = summary,
                syncedAt = latestSyncedAt,
                uploadedCount = totalUploaded,
                downloadedCount = totalDownloaded,
            )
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

    private suspend fun buildLocalSnapshot(accountId: String, syncHome: Boolean): WebDavSyncSnapshot {
        val db = dbFor(accountId)
        val settingEntities = db.settingDao().getAll()
        val settingsMap = mapEntitiesToSyncedSettings(settingEntities)
        val bookmarks = db.bookmarkDao().getAll()
        val profileEntity = db.userProfileDao().get()
        val avatarBytes = withContext(Dispatchers.IO) {
            profileEntity?.avatarFileName?.let { fileName ->
                getAvatarFile(fileName, accountId)?.takeIf { it.exists() }?.readBytes()
            }
        }
        val profilePayload = UserProfileSyncPayload(
            nickname = profileEntity?.nickname ?: "Yuuka",
            bio = profileEntity?.bio ?: "",
            avatarFileName = profileEntity?.avatarFileName,
            updatedAt = profileEntity?.updatedAt ?: 0L,
        )
        val userscripts = db.userscriptDao().getAll()
        val quickDials = db.quickDialDao().getAll()
        val wallpapers = if (!syncHome) emptyMap() else withContext(Dispatchers.IO) {
            settingsMutex.withLock {
                getCurrentSettings(accountId).wallpapers.mapValues { (slot, wall) ->
                    val bytes = getWallpaperFile(wall.fileName, accountId)?.readBytes()
                    val meta = HomeWallpaperSyncPayload(wall.fileName, wall.updatedAt, slot, wall.opacity)
                    SyncedWallpaper(meta, bytes)
                }
            }
        }
        val history = db.historyDao().getAll()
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
        syncScope: WebDavSyncScope,
        previousWallpapers: Map<WallpaperSlot, SyncedWallpaper>,
    ) {
        val db = dbFor(accountId)
        if (syncScope.syncSettings) {
            settingsMutex.withLock {
                val upserts = mutableListOf<SettingEntity>()
                for ((key, entry) in snapshot.settings) {
                    if (key !in SETTING_KEYS) continue
                    upserts.add(SettingEntity(key, entry.value))
                    upserts.add(SettingEntity("$SETTING_TS_PREFIX$key", entry.updatedAt.toString()))
                }
                if (upserts.isNotEmpty()) {
                    db.settingDao().upsertAll(upserts)
                }
            }
        }
        if (syncScope.syncBookmarks) {
            db.bookmarkDao().replaceAll(snapshot.bookmarks)
        }
        if (syncScope.syncProfile) {
            val safeAvatarName = if (snapshot.profile.avatarFileName != null && snapshot.avatarBytes != null) {
                val name = sanitizeFileName(snapshot.profile.avatarFileName, DEFAULT_AVATAR_NAME)
                withContext(Dispatchers.IO) {
                    resolveSafeAvatarFile(name, accountId).writeBytes(snapshot.avatarBytes)
                }
                name
            } else if (snapshot.profile.avatarFileName == null) {
                val existing = db.userProfileDao().get()
                if (existing?.avatarFileName != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { resolveSafeAvatarFile(existing.avatarFileName, accountId).delete() }
                    }
                }
                null
            } else {
                sanitizeFileName(snapshot.profile.avatarFileName, DEFAULT_AVATAR_NAME)
            }
            val cleanNickname = snapshot.profile.nickname.ifBlank { "Yuuka" }
            db.userProfileDao().upsert(
                UserProfileEntity(
                    id = 1,
                    nickname = cleanNickname,
                    bio = snapshot.profile.bio,
                    avatarFileName = safeAvatarName,
                    updatedAt = snapshot.profile.updatedAt,
                ),
            )
            val regAcc = registryDb.accountDao().getById(accountId)
            registryDb.accountDao().upsert(
                AccountEntity(
                    id = accountId,
                    nickname = cleanNickname,
                    bio = snapshot.profile.bio,
                    avatarFileName = safeAvatarName,
                    position = regAcc?.position ?: 0,
                    createdAt = regAcc?.createdAt ?: snapshot.profile.updatedAt,
                    updatedAt = snapshot.profile.updatedAt,
                    deletedAt = null,
                ),
            )
        }
        if (syncScope.syncUserscripts) {
            db.userscriptDao().replaceAll(snapshot.userscripts)
        }
        if (syncScope.syncHome) {
            db.quickDialDao().replaceAll(snapshot.quickDials)
            db.settingDao().upsert(SettingEntity(KEY_QUICK_DIAL_SEEDED, "true"))

            withContext(Dispatchers.IO) {
                settingsMutex.withLock {
                    val current = getCurrentSettings(accountId)
                    val updated = current.wallpapers.toMutableMap()
                    val changed = snapshot.wallpapers.filter { (slot, image) ->
                        val before = previousWallpapers[slot]
                        image != before && current.wallpapers[slot]?.updatedAt == before?.meta?.updatedAt
                    }
                    if (changed.isEmpty()) return@withLock
                    for (image in changed.values) {
                        val bytes = image.bytes ?: continue
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                            throw WebDavClientException(appContext.getString(R.string.webdav_wallpaper_error))
                        }
                    }
                    for ((slot, image) in changed) {
                        val meta = image.meta
                        image.bytes?.let { writeWallpaper(resolveSafeWallpaperFile(slot.fileName, accountId), it) }
                        updated[slot] = HomeWallpaper(meta.fileName, meta.updatedAt, meta.opacity)
                    }
                    persistSettingsDiff(accountId, current, current.copy(wallpapers = updated), System.currentTimeMillis())
                    for ((slot, image) in changed) {
                        wallpaperSource(accountId, slot).delete()
                        if (image.meta.fileName == null) getWallpaperFile(current.wallpapers[slot]?.fileName, accountId)?.delete()
                    }
                }
            }
        }
        if (syncScope.syncHistory) {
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
        val existingRaw = dao.getAll().associate { it.key to it.value }
        val toUpsert = mutableListOf<SettingEntity>()
        for ((key, value) in nextValues) {
            if (existingRaw[key] != value || prevValues[key] != value || !existingRaw.containsKey(key)) {
                toUpsert.add(SettingEntity(key, value))
                val tsKey = "$SETTING_TS_PREFIX$key"
                if (prevValues[key] != value || !existingRaw.containsKey(tsKey)) {
                    toUpsert.add(SettingEntity(tsKey, timestamp.toString()))
                }
            }
        }
        if (toUpsert.isNotEmpty()) {
            dao.upsertAll(toUpsert)
        }
    }

    private fun settingsToValueMap(settings: BrowserSettings): Map<String, String> {
        return mapOf(
            KEY_APP_LANGUAGE to settings.appLanguage.name,
            KEY_THEME_MODE to settings.themeMode.name,
            KEY_MOTION_PRESET to settings.motionPreset.name,
            KEY_SEARCH_ENGINE to settings.searchEngine.name,
            KEY_CUSTOM_SEARCH_URL to settings.customSearchUrl,
            KEY_DEFAULT_UA_MODE to settings.defaultUaMode.name,
            KEY_CUSTOM_UA to settings.customUa,
            KEY_TEXT_ZOOM_PERCENT to settings.textZoomPercent.coerceIn(50, 200).toString(),
            KEY_JAVASCRIPT_ENABLED to settings.javaScriptEnabled.toString(),
            KEY_ACCEPT_COOKIES to settings.acceptCookies.toString(),
            KEY_DO_NOT_TRACK to settings.doNotTrack.toString(),
            KEY_BLOCK_THIRD_PARTY_COOKIES to settings.blockThirdPartyCookies.toString(),
            KEY_HOME_LOGO_SIZE to settings.homeStyle.logoSize.toString(),
            KEY_HOME_LOGO_OPACITY to settings.homeStyle.logoOpacity.toString(),
            KEY_HOME_SEARCH_RADIUS to settings.homeStyle.searchRadius.toString(),
            KEY_HOME_SEARCH_OPACITY to settings.homeStyle.searchOpacity.toString(),
            KEY_HOME_SEARCH_HEIGHT to settings.homeStyle.searchHeight.toString(),
            KEY_HOME_SEARCH_WIDTH to settings.homeStyle.searchWidth.toString(),
            KEY_HOME_SEARCH_RIM to settings.homeStyle.searchRim.toString(),
            KEY_HOME_SEARCH_FONT_SIZE to settings.homeStyle.searchFontSize.toString(),
            KEY_HOME_ICON_SIZE to settings.homeStyle.iconSize.toString(),
            KEY_HOME_ICON_RADIUS to settings.homeStyle.iconRadius.toString(),
            KEY_HOME_LABEL_SIZE to settings.homeStyle.labelSize.toString(),
            KEY_HOME_SHOW_LOGO to settings.homeShowLogo.toString(),
            KEY_HOME_GRID_COLUMNS to settings.homeGridColumns.coerceIn(4, 6).toString(),
            KEY_HOME_GRID_ROWS to settings.homeGridRows.coerceIn(3, 4).toString(),
            KEY_SCRIPT_INTERVAL to settings.scriptCheckInterval.name,
            KEY_SEARCH_PREVIEW to settings.searchPreview.name,
            KEY_TAB_LIST_MODE to settings.tabListMode.toString(),
            KEY_STARTUP_MODE to settings.startupMode.name,
            KEY_HOME_URL to settings.homeUrl,
            KEY_HOME_TEXT_COLOR to settings.homeTextColor.name,
            KEY_MENU_ACTIONS to settings.menuActionIds.joinToString(","),
        ) + buildMap {
            for ((slot, wall) in settings.wallpapers) {
                put(KEY_HOME_WALLPAPER_FILE + slot.suffix, wall.fileName.orEmpty())
                put(KEY_HOME_WALLPAPER_UPDATED_AT + slot.suffix, wall.updatedAt.toString())
                put(KEY_HOME_WALLPAPER_OPACITY + slot.suffix, wall.opacity.toString())
                put(KEY_LOCAL_WALLPAPER_FRAME + slot.suffix, wall.frame?.encode(wall.updatedAt).orEmpty())
            }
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
        val menuIds = if (map.containsKey(KEY_MENU_ACTIONS)) {
            MenuActionCatalog.sanitize(map[KEY_MENU_ACTIONS].orEmpty())
        } else {
            defaults.menuActionIds
        }
        return BrowserSettings(
            sites = entities.filter { it.key.startsWith(SITE_PREFIX) }
                .associate { it.key.removePrefix(SITE_PREFIX) to SiteSettings.decode(it.value) },
            appLanguage = enumOrDefault(map[KEY_APP_LANGUAGE], defaults.appLanguage),
            themeMode = enumOrDefault(map[KEY_THEME_MODE], defaults.themeMode),
            motionPreset = enumOrDefault(map[KEY_MOTION_PRESET], defaults.motionPreset),
            searchEngine = enumOrDefault(map[KEY_SEARCH_ENGINE], defaults.searchEngine),
            customSearchUrl = map[KEY_CUSTOM_SEARCH_URL] ?: defaults.customSearchUrl,
            defaultUaMode = enumOrDefault(map[KEY_DEFAULT_UA_MODE], defaults.defaultUaMode),
            customUa = map[KEY_CUSTOM_UA] ?: defaults.customUa,
            textZoomPercent = (map[KEY_TEXT_ZOOM_PERCENT]?.toIntOrNull() ?: defaults.textZoomPercent)
                .coerceIn(50, 200),
            javaScriptEnabled = map[KEY_JAVASCRIPT_ENABLED]?.toBooleanStrictOrNull() ?: defaults.javaScriptEnabled,
            acceptCookies = map[KEY_ACCEPT_COOKIES]?.toBooleanStrictOrNull() ?: defaults.acceptCookies,
            doNotTrack = map[KEY_DO_NOT_TRACK]?.toBooleanStrictOrNull() ?: defaults.doNotTrack,
            blockThirdPartyCookies = map[KEY_BLOCK_THIRD_PARTY_COOKIES]?.toBooleanStrictOrNull()
                ?: defaults.blockThirdPartyCookies,
            homeStyle = HomeStyle(
                logoSize = map[KEY_HOME_LOGO_SIZE]?.toIntOrNull()?.coerceIn(32, 96) ?: defaults.homeStyle.logoSize,
                logoOpacity = map[KEY_HOME_LOGO_OPACITY]?.toIntOrNull()?.coerceIn(0, 100) ?: defaults.homeStyle.logoOpacity,
                searchRadius = map[KEY_HOME_SEARCH_RADIUS]?.toIntOrNull()?.coerceIn(0, 100) ?: defaults.homeStyle.searchRadius,
                searchOpacity = map[KEY_HOME_SEARCH_OPACITY]?.toIntOrNull()?.coerceIn(0, 100) ?: defaults.homeStyle.searchOpacity,
                searchHeight = map[KEY_HOME_SEARCH_HEIGHT]?.toIntOrNull()?.coerceIn(48, 76) ?: defaults.homeStyle.searchHeight,
                searchWidth = map[KEY_HOME_SEARCH_WIDTH]?.toIntOrNull()?.coerceIn(60, 100) ?: defaults.homeStyle.searchWidth,
                searchRim = map[KEY_HOME_SEARCH_RIM]?.toIntOrNull()?.coerceIn(0, 30) ?: defaults.homeStyle.searchRim,
                searchFontSize = map[KEY_HOME_SEARCH_FONT_SIZE]?.toIntOrNull()?.coerceIn(12, 22) ?: defaults.homeStyle.searchFontSize,
                iconSize = map[KEY_HOME_ICON_SIZE]?.toIntOrNull()?.coerceIn(32, 56) ?: defaults.homeStyle.iconSize,
                iconRadius = map[KEY_HOME_ICON_RADIUS]?.toIntOrNull()?.coerceIn(0, 100) ?: defaults.homeStyle.iconRadius,
                labelSize = map[KEY_HOME_LABEL_SIZE]?.toIntOrNull()?.coerceIn(10, 16) ?: defaults.homeStyle.labelSize,
            ),
            homeShowLogo = map[KEY_HOME_SHOW_LOGO]?.toBooleanStrictOrNull() ?: defaults.homeShowLogo,
            homeGridColumns = (map[KEY_HOME_GRID_COLUMNS]?.toIntOrNull() ?: defaults.homeGridColumns)
                .coerceIn(4, 6),
            homeGridRows = (map[KEY_HOME_GRID_ROWS]?.toIntOrNull() ?: defaults.homeGridRows)
                .coerceIn(3, 4),
            scriptCheckInterval = enumOrDefault(map[KEY_SCRIPT_INTERVAL], defaults.scriptCheckInterval),
            searchPreview = enumOrDefault(map[KEY_SEARCH_PREVIEW], defaults.searchPreview),
            tabListMode = map[KEY_TAB_LIST_MODE]?.toBooleanStrictOrNull() ?: defaults.tabListMode,
            startupMode = enumOrDefault(map[KEY_STARTUP_MODE], StartupMode.Restore),
            homeUrl = map[KEY_HOME_URL]?.takeIf { it.isNotBlank() }?.let { QuickDialSite.address(it)?.toString() }.orEmpty(),
            wallpapers = wallpapers,
            homeTextColor = enumOrDefault(map[KEY_HOME_TEXT_COLOR], defaults.homeTextColor),
            menuActionIds = menuIds,
            updatedAt = maxTs,
        )
    }

    private fun mapEntitiesToSyncedSettings(entities: List<SettingEntity>): Map<String, SyncedSetting> {
        val map = entities.associate { it.key to it.value }
        val currentValues = settingsToValueMap(mapEntitiesToSettings(entities))
        val synced = LinkedHashMap<String, SyncedSetting>(SETTING_KEYS.size)
        for (key in SETTING_KEYS) {
            val value = map[key] ?: currentValues[key] ?: continue
            val ts = map["$SETTING_TS_PREFIX$key"]?.toLongOrNull() ?: 0L
            synced[key] = SyncedSetting(value = value, updatedAt = ts)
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

    private fun avatarDirFor(accountId: String): File {
        return if (accountId == AccountIds.DEFAULT) {
            legacyAvatarDir
        } else {
            val accountDir = resolveSafeFile(accountsRootDir, sanitizeFileName(accountId, AccountIds.DEFAULT))
            File(accountDir, AVATARS_DIR).apply { mkdirs() }
        }
    }

    private fun wallpaperDirFor(accountId: String): File {
        return if (accountId == AccountIds.DEFAULT) {
            legacyWallpaperDir
        } else {
            val accountDir = resolveSafeFile(accountsRootDir, sanitizeFileName(accountId, AccountIds.DEFAULT))
            File(accountDir, WALLPAPERS_DIR).apply { mkdirs() }
        }
    }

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

        private const val KEY_APP_LANGUAGE = "settings.app_language"
        private const val KEY_THEME_MODE = "settings.theme_mode"
        private const val KEY_MOTION_PRESET = "settings.motion_preset"
        private const val KEY_SEARCH_ENGINE = "settings.search_engine"
        private const val KEY_CUSTOM_SEARCH_URL = "settings.custom_search_url"
        private const val KEY_DEFAULT_UA_MODE = "settings.default_ua_mode"
        private const val KEY_CUSTOM_UA = "settings.custom_ua"
        private const val KEY_TEXT_ZOOM_PERCENT = "settings.text_zoom_percent"
        private const val KEY_JAVASCRIPT_ENABLED = "settings.javascript_enabled"
        private const val KEY_ACCEPT_COOKIES = "settings.accept_cookies"
        private const val KEY_DO_NOT_TRACK = "settings.do_not_track"
        private const val KEY_BLOCK_THIRD_PARTY_COOKIES = "settings.block_third_party_cookies"
        private const val KEY_HOME_LOGO_SIZE = "settings.home_logo_size"
        private const val KEY_HOME_LOGO_OPACITY = "settings.home_logo_opacity"
        private const val KEY_HOME_SEARCH_RADIUS = "settings.home_search_radius"
        private const val KEY_HOME_SEARCH_OPACITY = "settings.home_search_opacity"
        private const val KEY_HOME_SEARCH_HEIGHT = "settings.home_search_height"
        private const val KEY_HOME_SEARCH_WIDTH = "settings.home_search_width"
        private const val KEY_HOME_SEARCH_RIM = "settings.home_search_rim"
        private const val KEY_HOME_SEARCH_FONT_SIZE = "settings.home_search_font_size"
        private const val KEY_HOME_ICON_SIZE = "settings.home_icon_size"
        private const val KEY_HOME_ICON_RADIUS = "settings.home_icon_radius"
        private const val KEY_HOME_LABEL_SIZE = "settings.home_label_size"
        private const val KEY_HOME_SHOW_LOGO = "settings.home_show_logo"
        private const val KEY_HOME_GRID_COLUMNS = "settings.home_grid_columns"
        private const val KEY_HOME_GRID_ROWS = "settings.home_grid_rows"
        private const val KEY_SCRIPT_INTERVAL = "settings.script_check_interval"
        private const val KEY_SCRIPT_UPDATES = "local.script_updates"
        private const val SITE_PREFIX = "local.site."
        private const val KEY_SEARCH_PREVIEW = "settings.search_preview"
        private const val KEY_TAB_LIST_MODE = "settings.tab_list_mode"
        private const val KEY_STARTUP_MODE = "local.startup_mode"
        private const val KEY_HOME_URL = "local.home_url"
        private const val KEY_HOME_WALLPAPER_OPACITY = "settings.home_wallpaper_opacity"
        private const val KEY_HOME_TEXT_COLOR = "settings.home_text_color"
        private const val KEY_LOCAL_WALLPAPER_FRAME = "local.wallpaper_frame"
        private const val KEY_HOME_WALLPAPER_FILE = "settings.home_wallpaper_file"
        private const val KEY_HOME_WALLPAPER_UPDATED_AT = "settings.home_wallpaper_updated_at"
        private const val KEY_MENU_ACTIONS = "settings.menu_actions"

        private val SETTING_KEYS = listOf(
            KEY_APP_LANGUAGE,
            KEY_THEME_MODE,
            KEY_MOTION_PRESET,
            KEY_SEARCH_ENGINE,
            KEY_CUSTOM_SEARCH_URL,
            KEY_DEFAULT_UA_MODE,
            KEY_CUSTOM_UA,
            KEY_TEXT_ZOOM_PERCENT,
            KEY_JAVASCRIPT_ENABLED,
            KEY_ACCEPT_COOKIES,
            KEY_DO_NOT_TRACK,
            KEY_BLOCK_THIRD_PARTY_COOKIES,
            KEY_HOME_LOGO_SIZE,
            KEY_HOME_LOGO_OPACITY,
            KEY_HOME_SEARCH_RADIUS,
            KEY_HOME_SEARCH_OPACITY,
            KEY_HOME_SEARCH_HEIGHT,
            KEY_HOME_SEARCH_WIDTH,
            KEY_HOME_SEARCH_RIM,
            KEY_HOME_SEARCH_FONT_SIZE,
            KEY_HOME_ICON_SIZE,
            KEY_HOME_ICON_RADIUS,
            KEY_HOME_LABEL_SIZE,
            KEY_HOME_SHOW_LOGO,
            KEY_HOME_GRID_COLUMNS,
            KEY_HOME_GRID_ROWS,
            KEY_SCRIPT_INTERVAL,
            KEY_SEARCH_PREVIEW,
            KEY_TAB_LIST_MODE,
            KEY_HOME_TEXT_COLOR,
            KEY_MENU_ACTIONS,
        )

        private fun defaultQuickDials(context: Context) = listOf(
            QuickDialEntity(
                "qd_bookmarks",
                context.getString(R.string.quick_dial_bookmarks),
                HomeQuickDialPresets.URL_BOOKMARKS,
                0,
            ),
            QuickDialEntity(
                "qd_history",
                context.getString(R.string.quick_dial_history),
                HomeQuickDialPresets.URL_HISTORY,
                1,
            ),
        )

        @Volatile
        private var INSTANCE: YuukaRepository? = null

        fun getInstance(context: Context): YuukaRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: YuukaRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
