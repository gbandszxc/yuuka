package com.github.gbandszxc.yuuka.data.sync

import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptEntity
import com.github.gbandszxc.yuuka.data.repository.HomeQuickDialPresets
import com.github.gbandszxc.yuuka.data.repository.WallpaperSlot
import com.github.gbandszxc.yuuka.i18n.AppLocale
import org.json.JSONArray
import org.json.JSONObject

data class SyncedSetting(
    val value: String,
    val updatedAt: Long,
)

data class UserProfileSyncPayload(
    val nickname: String,
    val bio: String,
    val avatarFileName: String?,
    val updatedAt: Long,
)

data class HomeWallpaperSyncPayload(
    val fileName: String?,
    val updatedAt: Long,
    val slot: WallpaperSlot = WallpaperSlot.PhonePortrait,
    val opacity: Int = 100,
)

class SyncedWallpaper(val meta: HomeWallpaperSyncPayload, val bytes: ByteArray?) {
    override fun equals(other: Any?) =
        other is SyncedWallpaper && meta == other.meta && bytes.contentEquals(other.bytes)

    override fun hashCode() = 31 * meta.hashCode() + (bytes?.contentHashCode() ?: 0)
}



data class AccountSyncRecord(
    val id: String,
    val nickname: String,
    val bio: String,
    val avatarFileName: String?,
    val position: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

data class WebDavSyncSnapshot(
    val settings: Map<String, SyncedSetting> = emptyMap(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val profile: UserProfileSyncPayload = UserProfileSyncPayload("", "", null, 0L),
    val avatarBytes: ByteArray? = null,
    val userscripts: List<UserscriptEntity> = emptyList(),
    val quickDials: List<QuickDialEntity> = emptyList(),
    val wallpapers: Map<WallpaperSlot, SyncedWallpaper> = emptyMap(),
    val history: List<HistoryEntity> = emptyList(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WebDavSyncSnapshot) return false
        return settings == other.settings &&
            bookmarks == other.bookmarks &&
            profile == other.profile &&
            avatarBytes.contentEquals(other.avatarBytes) &&
            userscripts == other.userscripts &&
            quickDials == other.quickDials &&
            wallpapers == other.wallpapers &&
            history == other.history
    }

    override fun hashCode(): Int {
        var result = settings.hashCode()
        result = 31 * result + bookmarks.hashCode()
        result = 31 * result + profile.hashCode()
        result = 31 * result + (avatarBytes?.contentHashCode() ?: 0)
        result = 31 * result + userscripts.hashCode()
        result = 31 * result + quickDials.hashCode()
        result = 31 * result + wallpapers.hashCode()
        result = 31 * result + history.hashCode()
        return result
    }
}

object WebDavSyncEngine {
    const val DEFAULT_ACCOUNT_ID = "default"

    fun mergeBookmarks(
        local: List<BookmarkEntity>,
        remote: List<BookmarkEntity>,
    ): List<BookmarkEntity> {
        val localById = local.associateBy { it.id }
        val remoteById = remote.associateBy { it.id }
        val allIds = LinkedHashSet<String>(localById.size + remoteById.size).apply {
            addAll(localById.keys)
            addAll(remoteById.keys)
        }
        val merged = ArrayList<BookmarkEntity>(allIds.size)
        for (id in allIds) {
            val l = localById[id]
            val r = remoteById[id]
            val winner = when {
                l == null -> r!!
                r == null -> l
                r.updatedAt > l.updatedAt -> r
                l.updatedAt > r.updatedAt -> l
                r.deletedAt != null && l.deletedAt == null -> r
                else -> l
            }
            merged.add(winner)
        }
        return merged.sortedWith(compareBy<BookmarkEntity>({ it.position }, { it.createdAt }, { it.id }))
    }

    fun mergeSettings(
        local: Map<String, SyncedSetting>,
        remote: Map<String, SyncedSetting>,
    ): Map<String, SyncedSetting> {
        val allKeys = LinkedHashSet<String>(local.size + remote.size).apply {
            addAll(local.keys)
            addAll(remote.keys)
        }
        val merged = LinkedHashMap<String, SyncedSetting>(allKeys.size)
        for (key in allKeys) {
            val l = local[key]
            val r = remote[key]
            val winner = when {
                l == null -> r!!
                r == null -> l
                l.updatedAt == 0L || r.updatedAt > l.updatedAt -> r
                else -> l
            }
            merged[key] = winner
        }
        return merged
    }

    fun mergeProfile(
        local: UserProfileSyncPayload,
        remote: UserProfileSyncPayload,
    ): UserProfileSyncPayload {
        return if (local.updatedAt == 0L || remote.updatedAt > local.updatedAt) remote else local
    }

    private fun isInitialDial(dial: QuickDialEntity): Boolean {
        if (dial.updatedAt != 0L || dial.deletedAt != null || dial.favicon != null) return false
        val preset = HomeQuickDialPresets.initial.getOrNull(dial.position) ?: return false
        return dial.id == "qd_${preset.id}" && dial.url == preset.url &&
            AppLocale.isDefaultQuickDialTitle(preset.id, dial.title)
    }

    fun mergeQuickDials(
        local: List<QuickDialEntity>,
        remote: List<QuickDialEntity>?,
    ): List<QuickDialEntity> {
        val candidates = when {
            remote == null -> local
            local.all(::isInitialDial) -> remote
            remote.isNotEmpty() && remote.all(::isInitialDial) -> local
            else -> remote + local.filterNot(::isInitialDial)
        }
        val byChange = compareBy<QuickDialEntity>(
            { maxOf(it.updatedAt, it.deletedAt ?: 0L) },
            { it.deletedAt != null },
            { !isInitialDial(it) },
        )
        val merged = candidates.groupBy { it.id }.mapValuesTo(mutableMapOf()) { (_, versions) ->
            versions.maxWith(byChange)
        }
        val actions = merged.values.filter { it.deletedAt == null }
            .groupBy { HomeQuickDialPresets.byUrl(it.url) }
        for ((preset, dials) in actions) {
            if (preset == null || dials.size < 2) continue
            val (plain, customized) = dials.partition {
                it.favicon.isNullOrBlank() && AppLocale.isDefaultQuickDialTitle(preset.id, it.title)
            }
            val winner = customized.ifEmpty { plain }.maxWith(byChange.thenBy { it.id })
            for (dial in plain) {
                if (dial.id == winner.id) continue
                val time = maxOf(1L, dial.updatedAt, winner.updatedAt)
                merged[dial.id] = dial.copy(updatedAt = time, deletedAt = time)
            }
        }
        return merged.values.sortedWith(compareBy<QuickDialEntity>({ it.position }, { it.id }))
    }

    fun mergeHistory(
        local: List<HistoryEntity>,
        remote: List<HistoryEntity>,
        cutoff: Long = HistoryEntity.cutoff(),
    ): List<HistoryEntity> {
        val merged = LinkedHashMap<Pair<String, Long>, HistoryEntity>()
        for (item in local + remote) {
            if (item.url.isBlank() || item.visitedAt < cutoff) continue
            val key = item.url to item.visitedAt
            val existing = merged[key]
            val clean = item.copy(id = 0L, title = item.title.ifBlank { item.url })
            if (existing == null || (existing.title == existing.url && clean.title != clean.url)) {
                merged[key] = clean
            }
        }
        return merged.values
            .sortedWith(compareByDescending<HistoryEntity> { it.visitedAt }.thenBy { it.url })
            .take(HistoryEntity.LIMIT)
    }

    fun mergeAccounts(
        local: List<AccountSyncRecord>,
        remote: List<AccountSyncRecord>,
    ): List<AccountSyncRecord> {
        val localById = local.associateBy { it.id }
        val remoteById = remote.associateBy { it.id }
        val allIds = LinkedHashSet<String>(localById.size + remoteById.size).apply {
            addAll(localById.keys)
            addAll(remoteById.keys)
        }
        val merged = ArrayList<AccountSyncRecord>(allIds.size)
        for (id in allIds) {
            val l = localById[id]
            val r = remoteById[id]
            val winner = when {
                l == null -> r!!
                r == null -> l
                r.updatedAt > l.updatedAt -> r
                l.updatedAt > r.updatedAt -> l
                r.deletedAt != null && l.deletedAt == null -> r
                id == DEFAULT_ACCOUNT_ID && l.updatedAt == 0L -> r
                else -> l
            }
            merged.add(if (winner.id == DEFAULT_ACCOUNT_ID) winner.copy(deletedAt = null) else winner)
        }
        return merged.sortedWith(compareBy<AccountSyncRecord>({ it.position }, { it.createdAt }, { it.id }))
    }

    fun mergeUserscripts(
        local: List<UserscriptEntity>,
        remote: List<UserscriptEntity>,
    ): List<UserscriptEntity> {
        val localById = local.associateBy { it.id }
        val remoteById = remote.associateBy { it.id }
        val allIds = LinkedHashSet<String>(localById.size + remoteById.size).apply {
            addAll(localById.keys)
            addAll(remoteById.keys)
        }
        val merged = ArrayList<UserscriptEntity>(allIds.size)
        for (id in allIds) {
            val l = localById[id]
            val r = remoteById[id]
            val winner = when {
                l == null -> r!!
                r == null -> l
                r.updatedAt > l.updatedAt -> r
                else -> l
            }
            merged.add(winner)
        }
        return merged.sortedWith(compareByDescending<UserscriptEntity> { it.installedAt }.thenBy { it.id })
    }

    fun serializeSettingsJson(settings: Map<String, SyncedSetting>): String {
        val itemsObj = JSONObject()
        for ((key, entry) in settings.toSortedMap()) {
            itemsObj.put(
                key,
                JSONObject()
                    .put("value", entry.value)
                    .put("updatedAt", entry.updatedAt),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("items", itemsObj)
            .toString()
    }

    fun parseSettingsJson(raw: String): Map<String, SyncedSetting> = parseSettingsJson(JSONObject(raw))

    fun parseSettingsJson(root: JSONObject): Map<String, SyncedSetting> {
        val itemsObj = root.optJSONObject("items") ?: return emptyMap()
        val result = LinkedHashMap<String, SyncedSetting>()
        val keys = itemsObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = itemsObj.optJSONObject(key) ?: continue
            result[key] = SyncedSetting(
                value = obj.optString("value", ""),
                updatedAt = obj.optLong("updatedAt", 0L),
            )
        }
        return result
    }

    fun serializeBookmarksJson(bookmarks: List<BookmarkEntity>): String {
        val itemsArr = JSONArray()
        for (item in bookmarks) {
            itemsArr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("parentId", item.parentId ?: JSONObject.NULL)
                    .put("title", item.title)
                    .put("url", item.url ?: JSONObject.NULL)
                    .put("isFolder", item.isFolder)
                    .put("position", item.position)
                    .put("faviconUrl", item.faviconUrl ?: JSONObject.NULL)
                    .put("createdAt", item.createdAt)
                    .put("updatedAt", item.updatedAt)
                    .put("deletedAt", item.deletedAt ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("items", itemsArr)
            .toString()
    }

    fun parseBookmarksJson(raw: String): List<BookmarkEntity> = parseBookmarksJson(JSONObject(raw))

    fun parseBookmarksJson(root: JSONObject): List<BookmarkEntity> {
        val arr = root.optJSONArray("items") ?: return emptyList()
        val result = ArrayList<BookmarkEntity>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optNullableString("id") ?: continue
            result.add(
                BookmarkEntity(
                    id = id,
                    parentId = obj.optNullableString("parentId"),
                    title = obj.optString("title", ""),
                    url = obj.optNullableString("url"),
                    isFolder = obj.optBoolean("isFolder", false),
                    position = obj.optInt("position", 0),
                    faviconUrl = obj.optNullableString("faviconUrl"),
                    createdAt = obj.optLong("createdAt", 0L),
                    updatedAt = obj.optLong("updatedAt", 0L),
                    deletedAt = obj.optNullableLong("deletedAt"),
                ),
            )
        }
        return result
    }

    fun serializeProfileJson(profile: UserProfileSyncPayload): String {
        return JSONObject()
            .put("version", 1)
            .put("nickname", profile.nickname)
            .put("bio", profile.bio)
            .put("avatarFileName", profile.avatarFileName ?: JSONObject.NULL)
            .put("updatedAt", profile.updatedAt)
            .toString()
    }

    fun serializeQuickDialsJson(dials: List<QuickDialEntity>): String {
        val arr = JSONArray()
        for (dial in dials) {
            arr.put(
                JSONObject()
                    .put("id", dial.id)
                    .put("title", dial.title)
                    .put("url", dial.url)
                    .put("favicon", dial.favicon)
                    .put("position", dial.position)
                    .put("updatedAt", dial.updatedAt)
                    .put("deletedAt", dial.deletedAt ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("items", arr)
            .toString()
    }

    fun parseQuickDialsJson(raw: String): List<QuickDialEntity> = parseQuickDialsJson(JSONObject(raw))

    fun parseQuickDialsJson(root: JSONObject): List<QuickDialEntity> {
        val arr = root.getJSONArray("items")
        val result = ArrayList<QuickDialEntity>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val id = requireNotNull(obj.optNullableString("id")?.takeIf { it.isNotBlank() })
            require(!obj.optNullableString("url").isNullOrBlank() || !obj.isNull("deletedAt"))
            result.add(
                QuickDialEntity(
                    id = id,
                    title = obj.optString("title", ""),
                    url = obj.optString("url", ""),
                    favicon = obj.optNullableString("favicon")?.takeIf { it.length <= 256 * 1024 },
                    position = obj.optInt("position", 0),
                    updatedAt = obj.optLong("updatedAt", 0L),
                    deletedAt = obj.optNullableLong("deletedAt"),
                ),
            )
        }
        return result
    }

    fun serializeWallpaperMetaJson(payload: HomeWallpaperSyncPayload): String {
        return JSONObject()
            .put("version", 2)
            .put("slot", payload.slot.id)
            .put("opacity", payload.opacity)
            .put("fileName", payload.fileName ?: JSONObject.NULL)
            .put("updatedAt", payload.updatedAt)
            .toString()
    }

    fun parseWallpaperMetaJson(
        obj: JSONObject,
        slot: WallpaperSlot,
    ): HomeWallpaperSyncPayload {
        require(obj.getString("slot") == slot.id && obj.has("fileName"))
        return HomeWallpaperSyncPayload(
            fileName = obj.optNullableString("fileName")?.let { slot.fileName },
            updatedAt = obj.getLong("updatedAt").also { require(it >= 0L) },
            slot = slot,
            opacity = obj.getInt("opacity").coerceIn(0, 100),
        )
    }

    fun serializeHistoryJson(history: List<HistoryEntity>): String {
        val arr = JSONArray()
        for (item in history) {
            arr.put(
                JSONObject()
                    .put("url", item.url)
                    .put("title", item.title)
                    .put("visitedAt", item.visitedAt),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("items", arr)
            .toString()
    }

    fun parseHistoryJson(raw: String): List<HistoryEntity> = parseHistoryJson(JSONObject(raw))

    fun parseHistoryJson(root: JSONObject): List<HistoryEntity> {
        val arr = root.optJSONArray("items") ?: return emptyList()
        val result = ArrayList<HistoryEntity>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val url = obj.optNullableString("url")?.takeIf { it.isNotBlank() } ?: continue
            result.add(
                HistoryEntity(
                    id = 0L,
                    url = url,
                    title = obj.optString("title", url),
                    visitedAt = obj.optLong("visitedAt", 0L),
                ),
            )
        }
        return result
    }

    fun serializeAccountsJson(accounts: List<AccountSyncRecord>): String {
        val arr = JSONArray()
        for (acc in accounts) {
            arr.put(
                JSONObject()
                    .put("id", acc.id)
                    .put("nickname", acc.nickname)
                    .put("bio", acc.bio)
                    .put("avatarFileName", acc.avatarFileName ?: JSONObject.NULL)
                    .put("position", acc.position)
                    .put("createdAt", acc.createdAt)
                    .put("updatedAt", acc.updatedAt)
                    .put("deletedAt", acc.deletedAt ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("items", arr)
            .toString()
    }

    fun parseAccountsJson(raw: String): List<AccountSyncRecord> = parseAccountsJson(JSONObject(raw))

    fun parseAccountsJson(root: JSONObject): List<AccountSyncRecord> {
        val arr = root.optJSONArray("items") ?: return emptyList()
        val result = ArrayList<AccountSyncRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optNullableString("id") ?: continue
            result.add(
                AccountSyncRecord(
                    id = id,
                    nickname = obj.optString("nickname", "Yuuka"),
                    bio = obj.optString("bio", ""),
                    avatarFileName = obj.optNullableString("avatarFileName"),
                    position = obj.optInt("position", 0),
                    createdAt = obj.optLong("createdAt", 0L),
                    updatedAt = obj.optLong("updatedAt", 0L),
                    deletedAt = obj.optNullableLong("deletedAt"),
                ),
            )
        }
        return result
    }

    fun parseProfileJson(raw: String): UserProfileSyncPayload = parseProfileJson(JSONObject(raw))

    fun parseProfileJson(obj: JSONObject): UserProfileSyncPayload {
        return UserProfileSyncPayload(
            nickname = obj.optString("nickname", "Yuuka"),
            bio = obj.optString("bio", ""),
            avatarFileName = obj.optNullableString("avatarFileName"),
            updatedAt = obj.optLong("updatedAt", 0L),
        )
    }

    fun serializeUserscriptsJson(scripts: List<UserscriptEntity>): String {
        val arr = JSONArray()
        for (s in scripts) {
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("namespace", s.namespace)
                    .put("version", s.version)
                    .put("description", s.description)
                    .put("author", s.author)
                    .put("iconUrl", s.iconUrl ?: JSONObject.NULL)
                    .put("homepageUrl", s.homepageUrl ?: JSONObject.NULL)
                    .put("supportUrl", s.supportUrl ?: JSONObject.NULL)
                    .put("updateUrl", s.updateUrl ?: JSONObject.NULL)
                    .put("downloadUrl", s.downloadUrl ?: JSONObject.NULL)
                    .put("matchesJson", s.matchesJson)
                    .put("includesJson", s.includesJson)
                    .put("excludesJson", s.excludesJson)
                    .put("excludeMatchesJson", s.excludeMatchesJson)
                    .put("grantsJson", s.grantsJson)
                    .put("connectsJson", s.connectsJson)
                    .put("requiresJson", s.requiresJson)
                    .put("resourcesJson", s.resourcesJson)
                    .put("runAt", s.runAt)
                    .put("noFrames", s.noFrames)
                    .put("sourceCode", s.sourceCode)
                    .put("enabled", s.enabled)
                    .put("installedAt", s.installedAt)
                    .put("updatedAt", s.updatedAt),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("items", arr)
            .toString()
    }

    fun parseUserscriptsJson(raw: String): List<UserscriptEntity> = parseUserscriptsJson(JSONObject(raw))

    fun parseUserscriptsJson(root: JSONObject): List<UserscriptEntity> {
        val arr = root.optJSONArray("items") ?: return emptyList()
        val result = ArrayList<UserscriptEntity>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optNullableString("id") ?: continue
            result.add(
                UserscriptEntity(
                    id = id,
                    name = obj.optString("name", ""),
                    namespace = obj.optString("namespace", ""),
                    version = obj.optString("version", "0.0.0"),
                    description = obj.optString("description", ""),
                    author = obj.optString("author", ""),
                    iconUrl = obj.optNullableString("iconUrl"),
                    homepageUrl = obj.optNullableString("homepageUrl"),
                    supportUrl = obj.optNullableString("supportUrl"),
                    updateUrl = obj.optNullableString("updateUrl"),
                    downloadUrl = obj.optNullableString("downloadUrl"),
                    matchesJson = obj.optString("matchesJson", "[]"),
                    includesJson = obj.optString("includesJson", "[]"),
                    excludesJson = obj.optString("excludesJson", "[]"),
                    excludeMatchesJson = obj.optString("excludeMatchesJson", "[]"),
                    grantsJson = obj.optString("grantsJson", "[]"),
                    connectsJson = obj.optString("connectsJson", "[]"),
                    requiresJson = obj.optString("requiresJson", "[]"),
                    resourcesJson = obj.optString("resourcesJson", "{}"),
                    runAt = obj.optString("runAt", "document-end"),
                    noFrames = obj.optBoolean("noFrames", false),
                    sourceCode = obj.optString("sourceCode", ""),
                    enabled = obj.optBoolean("enabled", true),
                    installedAt = obj.optLong("installedAt", 0L),
                    updatedAt = obj.optLong("updatedAt", 0L),
                ),
            )
        }
        return result
    }

    // org.json returns literal "null" from optString when value is JSONObject.NULL; check isNull explicitly.
    private fun JSONObject.optNullableString(key: String): String? {
        return if (!has(key) || isNull(key)) null else optString(key)
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        return if (!has(key) || isNull(key)) null else optLong(key)
    }
}
