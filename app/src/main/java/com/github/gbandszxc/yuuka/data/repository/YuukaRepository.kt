package com.github.gbandszxc.yuuka.data.repository

import android.content.Context
import com.github.gbandszxc.yuuka.data.bookmark.BookmarkHtmlCodec
import com.github.gbandszxc.yuuka.data.crypto.SecretCrypto
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.DownloadEntity
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.data.db.PluginStateEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.db.SettingEntity
import com.github.gbandszxc.yuuka.data.db.UserProfileEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptResourceEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptValueEntity
import com.github.gbandszxc.yuuka.data.db.WebDavConfigEntity
import com.github.gbandszxc.yuuka.data.db.YuukaDatabase
import com.github.gbandszxc.yuuka.data.sync.HomeWallpaperSyncPayload
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.SyncedSetting
import com.github.gbandszxc.yuuka.data.sync.UserProfileSyncPayload
import com.github.gbandszxc.yuuka.data.sync.WebDavClient
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncEngine
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncOutcome
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncScope
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncSnapshot
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class YuukaRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = YuukaDatabase.getInstance(appContext)
    private val avatarDir = File(appContext.filesDir, AVATARS_DIR).apply { mkdirs() }
    private val wallpapersDir = File(appContext.filesDir, WALLPAPERS_DIR).apply { mkdirs() }
    private val webDavClient = WebDavClient()
    private val webDavSyncEngine = WebDavSyncEngine(webDavClient)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val seedMutex = Mutex()
    private val settingsMutex = Mutex()
    private val syncMutex = Mutex()

    @Volatile
    private var seeded = false

    val settings: StateFlow<BrowserSettings> = observeSettings()
        .stateIn(scope, SharingStarted.Eagerly, BrowserSettings())

    init {
        scope.launch {
            ensureSeeded()
        }
    }

    fun observeSettings(): Flow<BrowserSettings> {
        return db.settingDao().observeAll().map(::mapEntitiesToSettings)
    }

    suspend fun getCurrentSettings(): BrowserSettings {
        return mapEntitiesToSettings(db.settingDao().getAll())
    }

    suspend fun updateSettings(transform: (BrowserSettings) -> BrowserSettings) {
        settingsMutex.withLock {
            val current = getCurrentSettings()
            val updated = transform(current)
            persistSettingsDiff(current, updated, System.currentTimeMillis())
        }
    }

    suspend fun saveSettings(settings: BrowserSettings) {
        settingsMutex.withLock {
            val current = getCurrentSettings()
            val timestamp = if (settings.updatedAt > 0L) settings.updatedAt else System.currentTimeMillis()
            persistSettingsDiff(current, settings, timestamp)
        }
    }

    fun observeActiveBookmarks(): Flow<List<BookmarkEntity>> {
        return db.bookmarkDao().observeActive()
    }

    fun observeAllBookmarks(): Flow<List<BookmarkEntity>> {
        return db.bookmarkDao().observeAll()
    }

    suspend fun addBookmark(
        title: String,
        url: String,
        parentId: String? = null,
        faviconUrl: String? = null,
    ): BookmarkEntity {
        val now = System.currentTimeMillis()
        val siblings = db.bookmarkDao().getActiveByParent(parentId)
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
        db.bookmarkDao().upsert(entity)
        return entity
    }

    suspend fun addFolder(title: String, parentId: String? = null): BookmarkEntity {
        val now = System.currentTimeMillis()
        val siblings = db.bookmarkDao().getActiveByParent(parentId)
        val nextPos = (siblings.maxOfOrNull { it.position } ?: -1) + 1
        val entity = BookmarkEntity(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            title = title.trim().ifEmpty { "新建文件夹" },
            url = null,
            isFolder = true,
            position = nextPos,
            faviconUrl = null,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        db.bookmarkDao().upsert(entity)
        return entity
    }

    suspend fun updateBookmark(
        id: String,
        title: String,
        url: String?,
        parentId: String?,
    ) {
        val existing = db.bookmarkDao().getById(id) ?: return
        val now = System.currentTimeMillis()
        db.bookmarkDao().upsert(
            existing.copy(
                title = title.trim().ifEmpty { existing.title },
                url = if (existing.isFolder) null else url?.trim(),
                parentId = parentId,
                updatedAt = now,
            ),
        )
    }

    suspend fun deleteBookmark(id: String) {
        val all = db.bookmarkDao().getAll()
        val byParent = all.groupBy { it.parentId }
        val targetIds = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(id)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!targetIds.add(current)) continue
            byParent[current].orEmpty().forEach { child ->
                queue.addLast(child.id)
            }
        }
        val now = System.currentTimeMillis()
        val tombstones = all.filter { it.id in targetIds }.map { entity ->
            entity.copy(
                deletedAt = now,
                updatedAt = now,
            )
        }
        if (tombstones.isNotEmpty()) {
            db.bookmarkDao().upsertAll(tombstones)
        }
    }

    suspend fun isBookmarked(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return db.bookmarkDao().getActiveByUrl(trimmed).isNotEmpty()
    }

    suspend fun toggleBookmark(
        title: String,
        url: String,
        faviconUrl: String? = null,
    ): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val existing = db.bookmarkDao().getActiveByUrl(trimmed)
        return if (existing.isNotEmpty()) {
            val now = System.currentTimeMillis()
            db.bookmarkDao().upsertAll(
                existing.map { it.copy(deletedAt = now, updatedAt = now) },
            )
            false
        } else {
            addBookmark(title = title, url = trimmed, faviconUrl = faviconUrl)
            true
        }
    }

    suspend fun importBookmarksHtml(html: String, targetParentId: String? = null): Int {
        val parsed = BookmarkHtmlCodec.parse(html)
        if (parsed.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val rawEntities = BookmarkHtmlCodec.flattenToEntities(
            nodes = parsed,
            parentId = targetParentId,
            nowMillis = now,
        )
        val existingRootOffset = (db.bookmarkDao().getActiveByParent(targetParentId)
            .maxOfOrNull { it.position } ?: -1) + 1
        val adjusted = rawEntities.map { entity ->
            if (entity.parentId == targetParentId) {
                entity.copy(position = entity.position + existingRootOffset)
            } else {
                entity
            }
        }
        db.bookmarkDao().upsertAll(adjusted)
        return adjusted.size
    }

    suspend fun exportBookmarksHtml(): String {
        val active = db.bookmarkDao().getActive()
        val tree = BookmarkHtmlCodec.buildTreeFromEntities(active)
        return BookmarkHtmlCodec.serialize(tree)
    }

    fun observeHistory(limit: Int = 500): Flow<List<HistoryEntity>> {
        return db.historyDao().observeRecent(limit)
    }

    fun searchHistory(query: String, limit: Int = 100): Flow<List<HistoryEntity>> {
        return db.historyDao().search(query.trim(), limit)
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
        val cleanTitle = title.trim().ifEmpty { cleanUrl }
        val now = System.currentTimeMillis()
        val latest = db.historyDao().getLatest()
        if (latest != null && latest.url == cleanUrl && now - latest.visitedAt <= 5_000L) {
            if (latest.title != cleanTitle) {
                db.historyDao().insert(latest.copy(title = cleanTitle, visitedAt = now))
            }
            return
        }
        db.historyDao().insert(
            HistoryEntity(
                url = cleanUrl,
                title = cleanTitle,
                visitedAt = now,
            ),
        )
    }

    suspend fun deleteHistoryItem(id: Long) {
        db.historyDao().deleteById(id)
    }

    suspend fun clearHistory() {
        db.historyDao().clearAll()
    }

    fun observeQuickDials(): Flow<List<QuickDialEntity>> {
        return db.quickDialDao().observeActive()
    }

    suspend fun addQuickDial(title: String, url: String): QuickDialEntity {
        ensureSeeded()
        val now = System.currentTimeMillis()
        val current = db.quickDialDao().getActive()
        val nextPos = (current.maxOfOrNull { it.position } ?: -1) + 1
        val item = QuickDialEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { url.trim() },
            url = url.trim(),
            position = nextPos,
            updatedAt = now,
            deletedAt = null,
        )
        db.quickDialDao().upsert(item)
        return item
    }

    suspend fun updateQuickDial(id: String, title: String, url: String) {
        ensureSeeded()
        val now = System.currentTimeMillis()
        val existing = db.quickDialDao().getById(id) ?: return
        db.quickDialDao().upsert(
            existing.copy(
                title = title.trim().ifEmpty { url.trim() },
                url = url.trim(),
                updatedAt = now,
                deletedAt = null,
            ),
        )
    }

    suspend fun deleteQuickDial(id: String) {
        ensureSeeded()
        val now = System.currentTimeMillis()
        db.quickDialDao().markDeleted(id, deletedAt = now, updatedAt = now)
    }

    suspend fun reorderQuickDials(orderedIds: List<String>) {
        ensureSeeded()
        val now = System.currentTimeMillis()
        val existingById = db.quickDialDao().getActive().associateBy { it.id }
        val orderedSet = orderedIds.toHashSet()
        val reordered = orderedIds.mapIndexedNotNull { idx, id ->
            existingById[id]?.copy(position = idx, updatedAt = now)
        }
        val remaining = existingById.values
            .filter { it.id !in orderedSet }
            .mapIndexed { idx, item -> item.copy(position = reordered.size + idx, updatedAt = now) }
        db.quickDialDao().upsertAll(reordered + remaining)
    }

    fun observeUserscripts(): Flow<List<UserscriptEntity>> {
        return db.userscriptDao().observeAll()
    }

    fun observeEnabledUserscripts(): Flow<List<UserscriptEntity>> {
        return db.userscriptDao().observeEnabled()
    }

    suspend fun getUserscripts(): List<UserscriptEntity> {
        return db.userscriptDao().getAll()
    }

    suspend fun getEnabledUserscripts(): List<UserscriptEntity> {
        return db.userscriptDao().getEnabled()
    }

    suspend fun getUserscript(id: String): UserscriptEntity? {
        return db.userscriptDao().getById(id)
    }

    suspend fun findUserscript(name: String, namespace: String): UserscriptEntity? {
        return db.userscriptDao().findByNameAndNamespace(name, namespace)
    }

    suspend fun saveUserscript(script: UserscriptEntity) {
        db.userscriptDao().upsert(script)
    }

    suspend fun setUserscriptEnabled(id: String, enabled: Boolean) {
        db.userscriptDao().setEnabled(id, enabled, System.currentTimeMillis())
    }

    suspend fun deleteUserscript(id: String) {
        db.userscriptDao().deleteById(id)
        db.userscriptValueDao().deleteByScript(id)
        db.userscriptResourceDao().deleteByScript(id)
    }

    fun observeUserscriptValues(scriptId: String): Flow<List<UserscriptValueEntity>> {
        return db.userscriptValueDao().observeByScript(scriptId)
    }

    suspend fun getUserscriptValues(scriptId: String): Map<String, String> {
        return db.userscriptValueDao().getByScript(scriptId)
            .associate { it.key to it.valueJson }
    }

    suspend fun getUserscriptValue(scriptId: String, key: String): String? {
        return db.userscriptValueDao().getValue(scriptId, key)?.valueJson
    }

    suspend fun setUserscriptValue(scriptId: String, key: String, valueJson: String) {
        db.userscriptValueDao().upsert(
            UserscriptValueEntity(
                scriptId = scriptId,
                key = key,
                valueJson = valueJson,
            ),
        )
    }

    suspend fun deleteUserscriptValue(scriptId: String, key: String) {
        db.userscriptValueDao().deleteValue(scriptId, key)
    }

    suspend fun clearUserscriptValues(scriptId: String) {
        db.userscriptValueDao().deleteByScript(scriptId)
    }

    fun observeUserscriptResources(scriptId: String): Flow<List<UserscriptResourceEntity>> {
        return db.userscriptResourceDao().observeByScript(scriptId)
    }

    suspend fun getUserscriptResources(scriptId: String): List<UserscriptResourceEntity> {
        return db.userscriptResourceDao().getByScript(scriptId)
    }

    suspend fun saveUserscriptResources(resources: List<UserscriptResourceEntity>) {
        if (resources.isNotEmpty()) {
            db.userscriptResourceDao().upsertAll(resources)
        }
    }

    suspend fun replaceUserscriptResources(scriptId: String, resources: List<UserscriptResourceEntity>) {
        db.userscriptResourceDao().replaceByScript(scriptId, resources)
    }

    fun observeDownloads(): Flow<List<DownloadEntity>> {
        return db.downloadDao().observeAll()
    }

    suspend fun upsertDownload(download: DownloadEntity) {
        db.downloadDao().upsert(download)
    }

    suspend fun getDownload(id: String): DownloadEntity? {
        return db.downloadDao().getById(id)
    }

    suspend fun deleteDownload(id: String) {
        db.downloadDao().deleteById(id)
    }

    suspend fun clearDownloads() {
        db.downloadDao().clearAll()
    }

    fun observePluginStates(): Flow<List<PluginStateEntity>> {
        return db.pluginStateDao().observeAll()
    }

    fun observePluginEnabled(pluginId: String): Flow<Boolean> {
        return db.pluginStateDao().observeAll().map { states ->
            states.firstOrNull { it.pluginId == pluginId }?.enabled ?: false
        }
    }

    suspend fun isPluginEnabled(pluginId: String): Boolean {
        return db.pluginStateDao().getById(pluginId)?.enabled ?: false
    }

    suspend fun getPluginState(pluginId: String): PluginStateEntity {
        return db.pluginStateDao().getById(pluginId) ?: PluginStateEntity(
            pluginId = pluginId,
            enabled = false,
            configJson = "{}",
        )
    }

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        val current = getPluginState(pluginId)
        db.pluginStateDao().upsert(current.copy(enabled = enabled))
    }

    suspend fun updatePluginConfig(pluginId: String, configJson: String) {
        val current = getPluginState(pluginId)
        db.pluginStateDao().upsert(current.copy(configJson = configJson))
    }

    fun observeUserProfile(): Flow<UserProfile> {
        return db.userProfileDao().observe().map { entity -> mapEntityToProfile(entity) }
    }

    suspend fun getUserProfile(): UserProfile {
        return mapEntityToProfile(db.userProfileDao().get())
    }

    suspend fun updateUserProfile(nickname: String, bio: String) {
        val existing = db.userProfileDao().get()
        val now = System.currentTimeMillis()
        db.userProfileDao().upsert(
            UserProfileEntity(
                id = 1,
                nickname = nickname.trim().ifEmpty { "Yuuka" },
                bio = bio.trim(),
                avatarFileName = existing?.avatarFileName,
                updatedAt = now,
            ),
        )
    }

    suspend fun saveAvatarBytes(bytes: ByteArray, fileName: String = DEFAULT_AVATAR_NAME): String {
        return withContext(Dispatchers.IO) {
            val safeName = sanitizeAvatarFileName(fileName)
            val target = resolveSafeAvatarFile(safeName)
            val existing = db.userProfileDao().get()
            if (existing?.avatarFileName != null && existing.avatarFileName != safeName) {
                runCatching { resolveSafeAvatarFile(existing.avatarFileName).delete() }
            }
            target.writeBytes(bytes)
            val now = System.currentTimeMillis()
            db.userProfileDao().upsert(
                UserProfileEntity(
                    id = 1,
                    nickname = existing?.nickname ?: "Yuuka",
                    bio = existing?.bio ?: "",
                    avatarFileName = safeName,
                    updatedAt = now,
                ),
            )
            safeName
        }
    }

    suspend fun clearAvatar() {
        withContext(Dispatchers.IO) {
            val existing = db.userProfileDao().get()
            if (existing?.avatarFileName != null) {
                runCatching { resolveSafeAvatarFile(existing.avatarFileName).delete() }
            }
            val now = System.currentTimeMillis()
            db.userProfileDao().upsert(
                UserProfileEntity(
                    id = 1,
                    nickname = existing?.nickname ?: "Yuuka",
                    bio = existing?.bio ?: "",
                    avatarFileName = null,
                    updatedAt = now,
                ),
            )
        }
    }

    fun getAvatarFile(fileName: String? = null): File? {
        val name = fileName?.takeIf { it.isNotBlank() } ?: return null
        val file = resolveSafeAvatarFile(sanitizeFileName(name, DEFAULT_AVATAR_NAME))
        return file.takeIf { it.exists() && it.isFile }
    }

    fun getWallpaperFile(fileName: String? = null): File? {
        val name = fileName?.takeIf { it.isNotBlank() } ?: return null
        val file = resolveSafeWallpaperFile(sanitizeFileName(name, DEFAULT_WALLPAPER_NAME))
        return file.takeIf { it.exists() && it.isFile }
    }

    suspend fun saveWallpaperBytes(
        bytes: ByteArray,
        fileName: String = DEFAULT_WALLPAPER_NAME,
    ): String {
        return withContext(Dispatchers.IO) {
            val safeName = sanitizeFileName(fileName, DEFAULT_WALLPAPER_NAME)
            val currentName = getCurrentSettings().homeWallpaperFileName
            if (currentName != null && currentName != safeName) {
                runCatching { resolveSafeWallpaperFile(currentName).delete() }
            }
            resolveSafeWallpaperFile(safeName).writeBytes(bytes)
            val now = System.currentTimeMillis()
            updateSettings {
                it.copy(
                    homeWallpaperFileName = safeName,
                    homeWallpaperUpdatedAt = now,
                )
            }
            safeName
        }
    }

    suspend fun clearWallpaper() {
        withContext(Dispatchers.IO) {
            val currentName = getCurrentSettings().homeWallpaperFileName
            if (currentName != null) {
                runCatching { resolveSafeWallpaperFile(currentName).delete() }
            }
            val now = System.currentTimeMillis()
            updateSettings {
                it.copy(
                    homeWallpaperFileName = null,
                    homeWallpaperUpdatedAt = now,
                )
            }
        }
    }

    fun observeWebDavConfig(): Flow<WebDavConfigSummary?> {
        return db.webDavConfigDao().observe().map { entity ->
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
                    lastSyncAt = it.lastSyncAt,
                    lastSyncStatus = it.lastSyncStatus,
                )
            }
        }
    }

    suspend fun getDecryptedWebDavConfig(): WebDavConfigEditable? {
        val entity = db.webDavConfigDao().get() ?: return null
        return WebDavConfigEditable(
            presetId = entity.presetId,
            serverUrl = entity.serverUrl,
            remotePath = entity.remotePath,
            username = entity.username,
            password = SecretCrypto.decrypt(entity.encryptedPassword),
            syncSettings = entity.syncSettings,
            syncBookmarks = entity.syncBookmarks,
            syncProfile = entity.syncProfile,
            syncUserscripts = entity.syncUserscripts,
            syncHome = entity.syncHome,
            lastSyncAt = entity.lastSyncAt,
            lastSyncStatus = entity.lastSyncStatus,
        )
    }

    suspend fun getResolvedWebDavCredentials(): ResolvedWebDavCredentials? {
        val entity = db.webDavConfigDao().get() ?: return null
        if (entity.serverUrl.isBlank()) return null
        return ResolvedWebDavCredentials(
            serverUrl = entity.serverUrl,
            remotePath = entity.remotePath,
            username = entity.username,
            password = SecretCrypto.decrypt(entity.encryptedPassword),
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
    ) {
        val existing = db.webDavConfigDao().get()
        val encryptedPassword = when {
            password == null -> existing?.encryptedPassword.orEmpty()
            password.isEmpty() -> ""
            else -> SecretCrypto.encrypt(password)
        }
        db.webDavConfigDao().upsert(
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
                lastSyncAt = existing?.lastSyncAt,
                lastSyncStatus = existing?.lastSyncStatus,
            ),
        )
    }

    suspend fun clearWebDavConfig() {
        db.webDavConfigDao().clear()
    }

    suspend fun testWebDav(credentials: ResolvedWebDavCredentials? = null): SyncResult {
        val resolved = credentials ?: getResolvedWebDavCredentials()
            ?: return SyncResult(success = false, message = "请先配置 WebDAV 服务器")
        val result = webDavClient.testConnection(resolved)
        return result.fold(
            onSuccess = { msg -> SyncResult(success = true, message = msg) },
            onFailure = { err -> SyncResult(success = false, message = err.message ?: "WebDAV 连接失败") },
        )
    }

    suspend fun syncNow(): SyncResult {
        return executeSync { credentials, scope, snapshot ->
            webDavSyncEngine.syncBidirectional(credentials, scope, snapshot)
        }
    }

    suspend fun uploadToWebDav(): SyncResult {
        return executeSync { credentials, scope, snapshot ->
            webDavSyncEngine.uploadBackup(credentials, scope, snapshot)
        }
    }

    suspend fun restoreFromWebDav(): SyncResult {
        return executeSync { credentials, scope, snapshot ->
            webDavSyncEngine.restoreBackup(credentials, scope, snapshot)
        }
    }

    private suspend fun executeSync(
        operation: suspend (
            ResolvedWebDavCredentials,
            WebDavSyncScope,
            WebDavSyncSnapshot,
        ) -> Result<WebDavSyncOutcome>,
    ): SyncResult {
        return syncMutex.withLock {
            val config = db.webDavConfigDao().get()
                ?: return@withLock SyncResult(success = false, message = "请先配置 WebDAV 服务器")
            if (config.serverUrl.isBlank()) {
                return@withLock SyncResult(success = false, message = "WebDAV 服务器地址为空")
            }

            val credentials = ResolvedWebDavCredentials(
                serverUrl = config.serverUrl,
                remotePath = config.remotePath,
                username = config.username,
                password = SecretCrypto.decrypt(config.encryptedPassword),
            )
            val syncScope = WebDavSyncScope(
                syncSettings = config.syncSettings,
                syncBookmarks = config.syncBookmarks,
                syncProfile = config.syncProfile,
                syncUserscripts = config.syncUserscripts,
                syncHome = config.syncHome,
            )

            val localSnapshot = buildLocalSnapshot()
            val outcomeResult = operation(credentials, syncScope, localSnapshot)
            outcomeResult.fold(
                onSuccess = { outcome ->
                    applySyncedSnapshot(outcome.snapshot, syncScope)
                    db.webDavConfigDao().upsert(
                        config.copy(
                            lastSyncAt = outcome.syncedAt,
                            lastSyncStatus = outcome.summary,
                        ),
                    )
                    SyncResult(
                        success = true,
                        message = outcome.summary,
                        syncedAt = outcome.syncedAt,
                        uploadedCount = outcome.uploadedCount,
                        downloadedCount = outcome.downloadedCount,
                    )
                },
                onFailure = { error ->
                    val message = error.message ?: "WebDAV 同步失败"
                    db.webDavConfigDao().upsert(
                        config.copy(
                            lastSyncStatus = message,
                        ),
                    )
                    SyncResult(
                        success = false,
                        message = message,
                    )
                },
            )
        }
    }

    private suspend fun buildLocalSnapshot(): WebDavSyncSnapshot {
        val settingEntities = db.settingDao().getAll()
        val settingsMap = mapEntitiesToSyncedSettings(settingEntities)
        val bookmarks = db.bookmarkDao().getAll()
        val profileEntity = db.userProfileDao().get()
        val avatarBytes = withContext(Dispatchers.IO) {
            profileEntity?.avatarFileName?.let { fileName ->
                getAvatarFile(fileName)?.takeIf { it.exists() }?.readBytes()
            }
        }
        val profilePayload = UserProfileSyncPayload(
            nickname = profileEntity?.nickname ?: "Yuuka",
            bio = profileEntity?.bio ?: "",
            avatarFileName = profileEntity?.avatarFileName,
            updatedAt = profileEntity?.updatedAt ?: 0L,
        )
        val userscripts = db.userscriptDao().getAll()
        val currentSettings = mapEntitiesToSettings(settingEntities)
        val quickDials = db.quickDialDao().getAll()
        val wallpaperFile = currentSettings.homeWallpaperFileName?.let { fileName ->
            getWallpaperFile(fileName)
        }
        val wallpaperBytes = withContext(Dispatchers.IO) {
            wallpaperFile?.takeIf { it.exists() }?.readBytes()
        }
        val wallpaperPayload = HomeWallpaperSyncPayload(
            fileName = if (wallpaperBytes != null) wallpaperFile?.name else null,
            updatedAt = currentSettings.homeWallpaperUpdatedAt,
        )
        return WebDavSyncSnapshot(
            settings = settingsMap,
            bookmarks = bookmarks,
            profile = profilePayload,
            avatarBytes = avatarBytes,
            userscripts = userscripts,
            quickDials = quickDials,
            wallpaper = wallpaperPayload,
            wallpaperBytes = wallpaperBytes,
        )
    }

    private suspend fun applySyncedSnapshot(snapshot: WebDavSyncSnapshot, syncScope: WebDavSyncScope) {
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
                    resolveSafeAvatarFile(name).writeBytes(snapshot.avatarBytes)
                }
                name
            } else if (snapshot.profile.avatarFileName == null) {
                val existing = db.userProfileDao().get()
                if (existing?.avatarFileName != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { resolveSafeAvatarFile(existing.avatarFileName).delete() }
                    }
                }
                null
            } else {
                sanitizeFileName(snapshot.profile.avatarFileName, DEFAULT_AVATAR_NAME)
            }
            db.userProfileDao().upsert(
                UserProfileEntity(
                    id = 1,
                    nickname = snapshot.profile.nickname.ifBlank { "Yuuka" },
                    bio = snapshot.profile.bio,
                    avatarFileName = safeAvatarName,
                    updatedAt = snapshot.profile.updatedAt,
                ),
            )
        }
        if (syncScope.syncUserscripts) {
            db.userscriptDao().replaceAll(snapshot.userscripts)
        }
        if (syncScope.syncHome) {
            db.quickDialDao().replaceAll(snapshot.quickDials)
            db.settingDao().upsert(SettingEntity(KEY_QUICK_DIAL_SEEDED, "true"))

            val targetWallName = if (snapshot.wallpaper.fileName != null && snapshot.wallpaperBytes != null) {
                val name = sanitizeFileName(snapshot.wallpaper.fileName, DEFAULT_WALLPAPER_NAME)
                withContext(Dispatchers.IO) {
                    resolveSafeWallpaperFile(name).writeBytes(snapshot.wallpaperBytes)
                }
                name
            } else if (snapshot.wallpaper.fileName == null) {
                val existingName = getCurrentSettings().homeWallpaperFileName
                if (existingName != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { resolveSafeWallpaperFile(existingName).delete() }
                    }
                }
                null
            } else {
                sanitizeFileName(snapshot.wallpaper.fileName, DEFAULT_WALLPAPER_NAME)
            }

            settingsMutex.withLock {
                val ts = snapshot.wallpaper.updatedAt
                db.settingDao().upsertAll(
                    listOf(
                        SettingEntity(KEY_HOME_WALLPAPER_FILE, targetWallName.orEmpty()),
                        SettingEntity("$SETTING_TS_PREFIX$KEY_HOME_WALLPAPER_FILE", ts.toString()),
                        SettingEntity(KEY_HOME_WALLPAPER_UPDATED_AT, ts.toString()),
                        SettingEntity("$SETTING_TS_PREFIX$KEY_HOME_WALLPAPER_UPDATED_AT", ts.toString()),
                    ),
                )
            }
        }
    }

    private suspend fun ensureSeeded() {
        if (seeded) return
        seedMutex.withLock {
            if (seeded) return
            val marker = db.settingDao().getByKey(KEY_QUICK_DIAL_SEEDED)
            if (marker == null) {
                if (db.quickDialDao().count() == 0) {
                    db.quickDialDao().upsertAll(DEFAULT_QUICK_DIALS)
                }
                db.settingDao().upsert(SettingEntity(KEY_QUICK_DIAL_SEEDED, "true"))
            }
            if (db.userProfileDao().get() == null) {
                db.userProfileDao().upsert(
                    UserProfileEntity(
                        id = 1,
                        nickname = "Yuuka",
                        bio = "",
                        avatarFileName = null,
                        updatedAt = 0L,
                    ),
                )
            }
            seeded = true
        }
    }

    private suspend fun persistSettingsDiff(
        previous: BrowserSettings,
        next: BrowserSettings,
        timestamp: Long,
    ) {
        val prevValues = settingsToValueMap(previous)
        val nextValues = settingsToValueMap(next)
        val existingRaw = db.settingDao().getAll().associate { it.key to it.value }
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
            db.settingDao().upsertAll(toUpsert)
        }
    }

    private fun settingsToValueMap(settings: BrowserSettings): Map<String, String> {
        return mapOf(
            KEY_THEME_MODE to settings.themeMode.name,
            KEY_MOTION_PRESET to settings.motionPreset.name,
            KEY_SEARCH_ENGINE to settings.searchEngine.name,
            KEY_CUSTOM_SEARCH_URL to settings.customSearchUrl,
            KEY_DEFAULT_UA_MODE to settings.defaultUaMode.name,
            KEY_CUSTOM_UA to settings.customUa,
            KEY_AUTO_HIDE_TOOLBAR to settings.autoHideToolbar.toString(),
            KEY_TEXT_ZOOM_PERCENT to settings.textZoomPercent.coerceIn(50, 200).toString(),
            KEY_JAVASCRIPT_ENABLED to settings.javaScriptEnabled.toString(),
            KEY_ACCEPT_COOKIES to settings.acceptCookies.toString(),
            KEY_DO_NOT_TRACK to settings.doNotTrack.toString(),
            KEY_BLOCK_THIRD_PARTY_COOKIES to settings.blockThirdPartyCookies.toString(),
            KEY_HOME_SHOW_LOGO to settings.homeShowLogo.toString(),
            KEY_HOME_GRID_COLUMNS to settings.homeGridColumns.coerceIn(4, 6).toString(),
            KEY_HOME_GRID_ROWS to settings.homeGridRows.coerceIn(3, 4).toString(),
            KEY_HOME_WALLPAPER_FILE to settings.homeWallpaperFileName.orEmpty(),
            KEY_HOME_WALLPAPER_UPDATED_AT to settings.homeWallpaperUpdatedAt.toString(),
            KEY_MENU_ACTIONS to settings.menuActionIds.joinToString(","),
        )
    }

    private fun mapEntitiesToSettings(entities: List<SettingEntity>): BrowserSettings {
        val map = entities.associate { it.key to it.value }
        val defaults = BrowserSettings()
        val maxTs = SETTING_KEYS.maxOfOrNull { key ->
            map["$SETTING_TS_PREFIX$key"]?.toLongOrNull() ?: 0L
        } ?: 0L
        val menuIds = if (map.containsKey(KEY_MENU_ACTIONS)) {
            MenuActionCatalog.sanitize(map[KEY_MENU_ACTIONS].orEmpty())
        } else {
            defaults.menuActionIds
        }
        return BrowserSettings(
            themeMode = enumOrDefault(map[KEY_THEME_MODE], defaults.themeMode),
            motionPreset = enumOrDefault(map[KEY_MOTION_PRESET], defaults.motionPreset),
            searchEngine = enumOrDefault(map[KEY_SEARCH_ENGINE], defaults.searchEngine),
            customSearchUrl = map[KEY_CUSTOM_SEARCH_URL] ?: defaults.customSearchUrl,
            defaultUaMode = enumOrDefault(map[KEY_DEFAULT_UA_MODE], defaults.defaultUaMode),
            customUa = map[KEY_CUSTOM_UA] ?: defaults.customUa,
            autoHideToolbar = map[KEY_AUTO_HIDE_TOOLBAR]?.toBooleanStrictOrNull() ?: defaults.autoHideToolbar,
            textZoomPercent = (map[KEY_TEXT_ZOOM_PERCENT]?.toIntOrNull() ?: defaults.textZoomPercent)
                .coerceIn(50, 200),
            javaScriptEnabled = map[KEY_JAVASCRIPT_ENABLED]?.toBooleanStrictOrNull() ?: defaults.javaScriptEnabled,
            acceptCookies = map[KEY_ACCEPT_COOKIES]?.toBooleanStrictOrNull() ?: defaults.acceptCookies,
            doNotTrack = map[KEY_DO_NOT_TRACK]?.toBooleanStrictOrNull() ?: defaults.doNotTrack,
            blockThirdPartyCookies = map[KEY_BLOCK_THIRD_PARTY_COOKIES]?.toBooleanStrictOrNull()
                ?: defaults.blockThirdPartyCookies,
            homeShowLogo = map[KEY_HOME_SHOW_LOGO]?.toBooleanStrictOrNull() ?: defaults.homeShowLogo,
            homeGridColumns = (map[KEY_HOME_GRID_COLUMNS]?.toIntOrNull() ?: defaults.homeGridColumns)
                .coerceIn(4, 6),
            homeGridRows = (map[KEY_HOME_GRID_ROWS]?.toIntOrNull() ?: defaults.homeGridRows)
                .coerceIn(3, 4),
            homeWallpaperFileName = map[KEY_HOME_WALLPAPER_FILE]?.takeIf { it.isNotBlank() },
            homeWallpaperUpdatedAt = map[KEY_HOME_WALLPAPER_UPDATED_AT]?.toLongOrNull()
                ?: defaults.homeWallpaperUpdatedAt,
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

    private fun mapEntityToProfile(entity: UserProfileEntity?): UserProfile {
        val fileName = entity?.avatarFileName
        val avatarPath = getAvatarFile(fileName)?.absolutePath
        return UserProfile(
            nickname = entity?.nickname ?: "Yuuka",
            bio = entity?.bio ?: "",
            avatarFileName = if (avatarPath != null) fileName else null,
            avatarPath = avatarPath,
            updatedAt = entity?.updatedAt ?: 0L,
        )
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

    private fun resolveSafeAvatarFile(safeName: String): File =
        resolveSafeFile(avatarDir, safeName)

    private fun resolveSafeWallpaperFile(safeName: String): File =
        resolveSafeFile(wallpapersDir, safeName)

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return enumValues<T>().firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: default
    }

    companion object {
        private const val AVATARS_DIR = "avatars"
        private const val WALLPAPERS_DIR = "wallpapers"
        private const val DEFAULT_AVATAR_NAME = "avatar.png"
        private const val DEFAULT_WALLPAPER_NAME = "home_wallpaper.jpg"
        private const val KEY_QUICK_DIAL_SEEDED = "internal.quick_dial_seeded"
        private const val SETTING_TS_PREFIX = "settings_ts."

        private const val KEY_THEME_MODE = "settings.theme_mode"
        private const val KEY_MOTION_PRESET = "settings.motion_preset"
        private const val KEY_SEARCH_ENGINE = "settings.search_engine"
        private const val KEY_CUSTOM_SEARCH_URL = "settings.custom_search_url"
        private const val KEY_DEFAULT_UA_MODE = "settings.default_ua_mode"
        private const val KEY_CUSTOM_UA = "settings.custom_ua"
        private const val KEY_AUTO_HIDE_TOOLBAR = "settings.auto_hide_toolbar"
        private const val KEY_TEXT_ZOOM_PERCENT = "settings.text_zoom_percent"
        private const val KEY_JAVASCRIPT_ENABLED = "settings.javascript_enabled"
        private const val KEY_ACCEPT_COOKIES = "settings.accept_cookies"
        private const val KEY_DO_NOT_TRACK = "settings.do_not_track"
        private const val KEY_BLOCK_THIRD_PARTY_COOKIES = "settings.block_third_party_cookies"
        private const val KEY_HOME_SHOW_LOGO = "settings.home_show_logo"
        private const val KEY_HOME_GRID_COLUMNS = "settings.home_grid_columns"
        private const val KEY_HOME_GRID_ROWS = "settings.home_grid_rows"
        private const val KEY_HOME_WALLPAPER_FILE = "settings.home_wallpaper_file"
        private const val KEY_HOME_WALLPAPER_UPDATED_AT = "settings.home_wallpaper_updated_at"
        private const val KEY_MENU_ACTIONS = "settings.menu_actions"

        private val SETTING_KEYS = listOf(
            KEY_THEME_MODE,
            KEY_MOTION_PRESET,
            KEY_SEARCH_ENGINE,
            KEY_CUSTOM_SEARCH_URL,
            KEY_DEFAULT_UA_MODE,
            KEY_CUSTOM_UA,
            KEY_AUTO_HIDE_TOOLBAR,
            KEY_TEXT_ZOOM_PERCENT,
            KEY_JAVASCRIPT_ENABLED,
            KEY_ACCEPT_COOKIES,
            KEY_DO_NOT_TRACK,
            KEY_BLOCK_THIRD_PARTY_COOKIES,
            KEY_HOME_SHOW_LOGO,
            KEY_HOME_GRID_COLUMNS,
            KEY_HOME_GRID_ROWS,
            KEY_HOME_WALLPAPER_FILE,
            KEY_HOME_WALLPAPER_UPDATED_AT,
            KEY_MENU_ACTIONS,
        )

        private val DEFAULT_QUICK_DIALS = listOf(
            QuickDialEntity("qd_bookmarks", "书签", HomeQuickDialPresets.URL_BOOKMARKS, 0),
            QuickDialEntity("qd_history", "历史记录", HomeQuickDialPresets.URL_HISTORY, 1),
            QuickDialEntity("qd_greasyfork", "GreasyFork", "https://greasyfork.org", 2),
            QuickDialEntity("qd_github", "GitHub", "https://github.com", 3),
            QuickDialEntity("qd_bing", "Bing", "https://www.bing.com", 4),
            QuickDialEntity("qd_bilibili", "Bilibili", "https://www.bilibili.com", 5),
            QuickDialEntity("qd_wikipedia", "Wikipedia", "https://www.wikipedia.org", 6),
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
