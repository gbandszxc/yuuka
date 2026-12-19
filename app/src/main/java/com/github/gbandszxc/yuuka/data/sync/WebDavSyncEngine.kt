package com.github.gbandszxc.yuuka.data.sync

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptEntity
import com.github.gbandszxc.yuuka.data.repository.HomeQuickDialPresets
import com.github.gbandszxc.yuuka.data.repository.WallpaperSlot
import com.github.gbandszxc.yuuka.i18n.AppLocale
import kotlin.coroutines.cancellation.CancellationException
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

data class WebDavSyncScope(
    val syncSettings: Boolean,
    val syncBookmarks: Boolean,
    val syncProfile: Boolean,
    val syncUserscripts: Boolean,
    val syncHome: Boolean = true,
    val syncHistory: Boolean = true,
)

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

data class AccountsManifestSyncResult(
    val accounts: List<AccountSyncRecord>,
    val uploadedCount: Int,
    val downloadedCount: Int,
)

data class WebDavSyncSnapshot(
    val settings: Map<String, SyncedSetting>,
    val bookmarks: List<BookmarkEntity>,
    val profile: UserProfileSyncPayload,
    val avatarBytes: ByteArray?,
    val userscripts: List<UserscriptEntity>,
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

data class WebDavSyncOutcome(
    val snapshot: WebDavSyncSnapshot,
    val uploadedCount: Int,
    val downloadedCount: Int,
    val syncedAt: Long,
    val summary: String,
)

class WebDavSyncEngine(
    private val client: WebDavClient,
    private val context: Context? = null,
) {
    private fun msg(@StringRes id: Int, fallback: String, vararg args: Any): String =
        context?.getString(id, *args) ?: fallback

    private fun msgPlural(
        @PluralsRes id: Int,
        quantity: Int,
        fallback: String,
        vararg args: Any,
    ): String = context?.resources?.getQuantityString(id, quantity, *args) ?: fallback

    suspend fun syncBidirectional(
        credentials: ResolvedWebDavCredentials,
        scope: WebDavSyncScope,
        local: WebDavSyncSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<WebDavSyncOutcome> {
        return runSafe {
            client.ensureRemoteDirectory(credentials).getOrThrow()
            var uploaded = 0
            var downloaded = 0

            var nextSettings = local.settings
            if (scope.syncSettings) {
                val remoteBytes = client.getBytes(credentials, FILE_SETTINGS).getOrThrow()
                val remoteSettings = if (remoteBytes != null) {
                    downloaded++
                    parseSettingsJson(remoteBytes.toString(Charsets.UTF_8))
                } else {
                    null
                }
                nextSettings = if (remoteSettings != null) {
                    mergeSettings(local.settings, remoteSettings)
                } else {
                    local.settings
                }
                if (remoteSettings == null || nextSettings != remoteSettings) {
                    client.putBytes(
                        credentials,
                        FILE_SETTINGS,
                        serializeSettingsJson(nextSettings).toByteArray(Charsets.UTF_8),
                        MEDIA_TYPE_JSON,
                    ).getOrThrow()
                    uploaded++
                }
            }

            var nextBookmarks = local.bookmarks
            if (scope.syncBookmarks) {
                val remoteBytes = client.getBytes(credentials, FILE_BOOKMARKS).getOrThrow()
                val remoteBookmarks = if (remoteBytes != null) {
                    downloaded++
                    parseBookmarksJson(remoteBytes.toString(Charsets.UTF_8))
                } else {
                    null
                }
                nextBookmarks = if (remoteBookmarks != null) {
                    mergeBookmarks(local.bookmarks, remoteBookmarks)
                } else {
                    mergeBookmarks(local.bookmarks, emptyList())
                }
                if (remoteBookmarks == null || nextBookmarks != remoteBookmarks) {
                    client.putBytes(
                        credentials,
                        FILE_BOOKMARKS,
                        serializeBookmarksJson(nextBookmarks).toByteArray(Charsets.UTF_8),
                        MEDIA_TYPE_JSON,
                    ).getOrThrow()
                    uploaded++
                }
            }

            var nextProfile = local.profile
            var nextAvatarBytes = local.avatarBytes
            if (scope.syncProfile) {
                val remoteBytes = client.getBytes(credentials, FILE_PROFILE).getOrThrow()
                val remoteProfile = if (remoteBytes != null) {
                    downloaded++
                    parseProfileJson(remoteBytes.toString(Charsets.UTF_8))
                } else {
                    null
                }
                nextProfile = if (remoteProfile != null) {
                    mergeProfile(local.profile, remoteProfile)
                } else {
                    local.profile
                }
                if (nextProfile.avatarFileName != null) {
                    val remoteWon = nextProfile != local.profile
                    if (remoteWon || local.avatarBytes == null) {
                        val fetchedAvatar = client.getBytes(credentials, avatarFile(nextProfile)).getOrThrow()
                        if (fetchedAvatar != null) {
                            downloaded++
                            nextAvatarBytes = fetchedAvatar
                        } else if (remoteWon) {
                            nextAvatarBytes = null
                        }
                    } else if (
                        remoteProfile == null ||
                        local.profile.updatedAt > remoteProfile.updatedAt ||
                        remoteProfile.avatarFileName == null
                    ) {
                        client.putBytes(
                            credentials,
                            avatarFile(local.profile),
                            local.avatarBytes,
                            avatarMimeType(local.profile),
                        ).getOrThrow()
                        uploaded++
                    }
                } else {
                    nextAvatarBytes = null
                }
                if (remoteProfile == null || nextProfile != remoteProfile) {
                    client.putBytes(
                        credentials,
                        FILE_PROFILE,
                        serializeProfileJson(nextProfile).toByteArray(Charsets.UTF_8),
                        MEDIA_TYPE_JSON,
                    ).getOrThrow()
                    uploaded++
                }
            }

            var nextUserscripts = local.userscripts
            if (scope.syncUserscripts) {
                val remoteBytes = client.getBytes(credentials, FILE_USERSCRIPTS).getOrThrow()
                val remoteScripts = if (remoteBytes != null) {
                    downloaded++
                    parseUserscriptsJson(remoteBytes.toString(Charsets.UTF_8))
                } else {
                    null
                }
                nextUserscripts = if (remoteScripts != null) {
                    mergeUserscripts(local.userscripts, remoteScripts)
                } else {
                    local.userscripts
                }
                if (remoteScripts == null || nextUserscripts != remoteScripts) {
                    client.putBytes(
                        credentials,
                        FILE_USERSCRIPTS,
                        serializeUserscriptsJson(nextUserscripts).toByteArray(Charsets.UTF_8),
                        MEDIA_TYPE_JSON,
                    ).getOrThrow()
                    uploaded++
                }
            }

            var nextQuickDials = local.quickDials
            val wallpapers = local.wallpapers.toMutableMap()
            if (scope.syncHome) {
                val remoteDialsBytes = client.getBytes(credentials, FILE_QUICK_DIALS).getOrThrow()
                val remoteDials = if (remoteDialsBytes != null) {
                    downloaded++
                    parseQuickDialsJson(remoteDialsBytes.toString(Charsets.UTF_8))
                } else {
                    null
                }
                nextQuickDials = mergeQuickDials(local.quickDials, remoteDials)
                if (remoteDials == null || nextQuickDials != remoteDials) {
                    client.putBytes(
                        credentials,
                        FILE_QUICK_DIALS,
                        serializeQuickDialsJson(nextQuickDials).toByteArray(Charsets.UTF_8),
                        MEDIA_TYPE_JSON,
                    ).getOrThrow()
                    uploaded++
                }

                for (slot in WallpaperSlot.entries) {
                    val bytes = client.getBytes(credentials, slot.metaName, maxBytes = 64 * 1024).getOrThrow()
                    val raw = bytes?.let { JSONObject(it.toString(Charsets.UTF_8)) }
                    if (raw != null) downloaded++
                    val remote = raw?.let { parseWallpaperMetaJson(it, slot, nextSettings) }
                    val image = wallpapers[slot]
                    val winner = when {
                        remote == null -> image?.meta ?: continue
                        image == null || image.meta.fileName != null && image.bytes == null -> remote
                        else -> mergeWallpaper(image.meta, remote)
                    }
                    if (image == null || winner != image.meta || winner.fileName != null && image.bytes == null) {
                        wallpapers[slot] = downloadWallpaper(credentials, winner)
                        if (winner.fileName != null) downloaded++
                    }
                    if (winner != remote) {
                        uploaded += uploadWallpaper(credentials, wallpapers.getValue(slot))
                    } else if (!raw.has("slot")) {
                        putWallpaperMeta(credentials, winner)
                        uploaded++
                    }
                }
            }

            var nextHistory = local.history
            if (scope.syncHistory) {
                val remoteHistoryBytes = client.getBytes(credentials, FILE_HISTORY).getOrThrow()
                val remoteHistory = if (remoteHistoryBytes != null) {
                    downloaded++
                    parseHistoryJson(remoteHistoryBytes.toString(Charsets.UTF_8))
                } else {
                    null
                }
                nextHistory = if (remoteHistory != null) {
                    mergeHistory(local.history, remoteHistory)
                } else {
                    mergeHistory(local.history, emptyList())
                }
                if (remoteHistory == null || nextHistory != remoteHistory) {
                    client.putBytes(
                        credentials,
                        FILE_HISTORY,
                        serializeHistoryJson(nextHistory).toByteArray(Charsets.UTF_8),
                        MEDIA_TYPE_JSON,
                    ).getOrThrow()
                    uploaded++
                }
            }

            WebDavSyncOutcome(
                snapshot = WebDavSyncSnapshot(
                    settings = nextSettings,
                    bookmarks = nextBookmarks,
                    profile = nextProfile,
                    avatarBytes = nextAvatarBytes,
                    userscripts = nextUserscripts,
                    quickDials = nextQuickDials,
                    wallpapers = wallpapers,
                    history = nextHistory,
                ),
                uploadedCount = uploaded,
                downloadedCount = downloaded,
                syncedAt = nowMillis,
                summary = msg(
                    R.string.webdav_sync_summary_single,
                    "Sync complete ($uploaded uploaded, $downloaded downloaded)",
                    uploaded,
                    downloaded,
                ),
            )
        }
    }

    suspend fun uploadBackup(
        credentials: ResolvedWebDavCredentials,
        scope: WebDavSyncScope,
        local: WebDavSyncSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<WebDavSyncOutcome> {
        return runSafe {
            client.ensureRemoteDirectory(credentials).getOrThrow()
            var uploaded = 0

            if (scope.syncSettings) {
                client.putBytes(
                    credentials,
                    FILE_SETTINGS,
                    serializeSettingsJson(local.settings).toByteArray(Charsets.UTF_8),
                    MEDIA_TYPE_JSON,
                ).getOrThrow()
                uploaded++
            }
            if (scope.syncBookmarks) {
                client.putBytes(
                    credentials,
                    FILE_BOOKMARKS,
                    serializeBookmarksJson(local.bookmarks).toByteArray(Charsets.UTF_8),
                    MEDIA_TYPE_JSON,
                ).getOrThrow()
                uploaded++
            }
            if (scope.syncProfile) {
                client.putBytes(
                    credentials,
                    FILE_PROFILE,
                    serializeProfileJson(local.profile).toByteArray(Charsets.UTF_8),
                    MEDIA_TYPE_JSON,
                ).getOrThrow()
                uploaded++
                if (local.profile.avatarFileName != null && local.avatarBytes != null) {
                    client.putBytes(
                        credentials,
                        avatarFile(local.profile),
                        local.avatarBytes,
                        avatarMimeType(local.profile),
                    ).getOrThrow()
                    uploaded++
                }
            }
            if (scope.syncUserscripts) {
                client.putBytes(
                    credentials,
                    FILE_USERSCRIPTS,
                    serializeUserscriptsJson(local.userscripts).toByteArray(Charsets.UTF_8),
                    MEDIA_TYPE_JSON,
                ).getOrThrow()
                uploaded++
            }
            if (scope.syncHome) {
                client.putBytes(
                    credentials,
                    FILE_QUICK_DIALS,
                    serializeQuickDialsJson(local.quickDials).toByteArray(Charsets.UTF_8),
                    MEDIA_TYPE_JSON,
                ).getOrThrow()
                uploaded++
                for (image in local.wallpapers.values) uploaded += uploadWallpaper(credentials, image)
            }
            if (scope.syncHistory) {
                client.putBytes(
                    credentials,
                    FILE_HISTORY,
                    serializeHistoryJson(local.history).toByteArray(Charsets.UTF_8),
                    MEDIA_TYPE_JSON,
                ).getOrThrow()
                uploaded++
            }

            WebDavSyncOutcome(
                snapshot = local,
                uploadedCount = uploaded,
                downloadedCount = 0,
                syncedAt = nowMillis,
                summary = msgPlural(
                    R.plurals.webdav_upload_summary,
                    uploaded,
                    if (uploaded == 1) {
                        "Backup uploaded (1 item)"
                    } else {
                        "Backup uploaded ($uploaded items)"
                    },
                    uploaded,
                ),
            )
        }
    }

    suspend fun restoreBackup(
        credentials: ResolvedWebDavCredentials,
        scope: WebDavSyncScope,
        local: WebDavSyncSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<WebDavSyncOutcome> {
        return runSafe {
            var downloaded = 0
            var nextSettings = local.settings
            var nextBookmarks = local.bookmarks
            var nextProfile = local.profile
            var nextAvatarBytes = local.avatarBytes
            var nextUserscripts = local.userscripts
            var nextQuickDials = local.quickDials
            val wallpapers = local.wallpapers.toMutableMap()
            var nextHistory = local.history

            if (scope.syncSettings) {
                val bytes = client.getBytes(credentials, FILE_SETTINGS).getOrThrow()
                if (bytes != null) {
                    nextSettings = parseSettingsJson(bytes.toString(Charsets.UTF_8))
                    downloaded++
                }
            }
            if (scope.syncBookmarks) {
                val bytes = client.getBytes(credentials, FILE_BOOKMARKS).getOrThrow()
                if (bytes != null) {
                    nextBookmarks = parseBookmarksJson(bytes.toString(Charsets.UTF_8))
                    downloaded++
                }
            }
            if (scope.syncProfile) {
                val bytes = client.getBytes(credentials, FILE_PROFILE).getOrThrow()
                if (bytes != null) {
                    nextProfile = parseProfileJson(bytes.toString(Charsets.UTF_8))
                    downloaded++
                    if (nextProfile.avatarFileName != null) {
                        nextAvatarBytes = client.getBytes(credentials, avatarFile(nextProfile)).getOrThrow()
                        if (nextAvatarBytes != null) downloaded++
                    } else {
                        nextAvatarBytes = null
                    }
                }
            }
            if (scope.syncUserscripts) {
                val bytes = client.getBytes(credentials, FILE_USERSCRIPTS).getOrThrow()
                if (bytes != null) {
                    nextUserscripts = parseUserscriptsJson(bytes.toString(Charsets.UTF_8))
                    downloaded++
                }
            }
            if (scope.syncHome) {
                val dialBytes = client.getBytes(credentials, FILE_QUICK_DIALS).getOrThrow()
                if (dialBytes != null) {
                    nextQuickDials = mergeQuickDials(emptyList(), parseQuickDialsJson(dialBytes.toString(Charsets.UTF_8)))
                    downloaded++
                }
                for (slot in WallpaperSlot.entries) {
                    val bytes = client.getBytes(credentials, slot.metaName, maxBytes = 64 * 1024).getOrThrow() ?: continue
                    val meta = parseWallpaperMetaJson(JSONObject(bytes.toString(Charsets.UTF_8)), slot, nextSettings)
                    wallpapers[slot] = downloadWallpaper(credentials, meta)
                    downloaded += if (meta.fileName == null) 1 else 2
                }
            }

            if (scope.syncHistory) {
                val historyBytes = client.getBytes(credentials, FILE_HISTORY).getOrThrow()
                if (historyBytes != null) {
                    nextHistory = parseHistoryJson(historyBytes.toString(Charsets.UTF_8))
                    downloaded++
                }
            }

            WebDavSyncOutcome(
                snapshot = WebDavSyncSnapshot(
                    settings = nextSettings,
                    bookmarks = nextBookmarks,
                    profile = nextProfile,
                    avatarBytes = nextAvatarBytes,
                    userscripts = nextUserscripts,
                    quickDials = nextQuickDials,
                    wallpapers = wallpapers,
                    history = nextHistory,
                ),
                uploadedCount = 0,
                downloadedCount = downloaded,
                syncedAt = nowMillis,
                summary = msgPlural(
                    R.plurals.webdav_restore_summary,
                    downloaded,
                    if (downloaded == 1) {
                        "Restored from cloud (1 item)"
                    } else {
                        "Restored from cloud ($downloaded items)"
                    },
                    downloaded,
                ),
            )
        }
    }

    suspend fun syncAccountsManifest(
        credentials: ResolvedWebDavCredentials,
        local: List<AccountSyncRecord>,
    ): Result<AccountsManifestSyncResult> {
        return runSafe {
            client.ensureRemoteDirectory(credentials).getOrThrow()
            var uploaded = 0
            var downloaded = 0
            val remoteBytes = client.getBytes(credentials, FILE_ACCOUNTS).getOrThrow()
            val remote = if (remoteBytes != null) {
                downloaded++
                parseAccountsJson(remoteBytes.toString(Charsets.UTF_8))
            } else {
                null
            }
            val merged = if (remote != null) {
                mergeAccounts(local, remote)
            } else {
                mergeAccounts(local, emptyList())
            }
            if (remote == null || merged != remote) {
                client.putBytes(
                    credentials,
                    FILE_ACCOUNTS,
                    serializeAccountsJson(merged).toByteArray(Charsets.UTF_8),
                    MEDIA_TYPE_JSON,
                ).getOrThrow()
                uploaded++
            }
            AccountsManifestSyncResult(
                accounts = merged,
                uploadedCount = uploaded,
                downloadedCount = downloaded,
            )
        }
    }

    suspend fun uploadAccountsManifest(
        credentials: ResolvedWebDavCredentials,
        local: List<AccountSyncRecord>,
    ): Result<AccountsManifestSyncResult> {
        return runSafe {
            client.ensureRemoteDirectory(credentials).getOrThrow()
            client.putBytes(
                credentials,
                FILE_ACCOUNTS,
                serializeAccountsJson(local).toByteArray(Charsets.UTF_8),
                MEDIA_TYPE_JSON,
            ).getOrThrow()
            AccountsManifestSyncResult(
                accounts = local,
                uploadedCount = 1,
                downloadedCount = 0,
            )
        }
    }

    suspend fun restoreAccountsManifest(
        credentials: ResolvedWebDavCredentials,
        local: List<AccountSyncRecord>,
    ): Result<AccountsManifestSyncResult> {
        return runSafe {
            val remoteBytes = client.getBytes(credentials, FILE_ACCOUNTS).getOrThrow()
            if (remoteBytes != null) {
                val parsed = parseAccountsJson(remoteBytes.toString(Charsets.UTF_8))
                val normalized = parsed.map { if (it.id == DEFAULT_ACCOUNT_ID) it.copy(deletedAt = null) else it }
                AccountsManifestSyncResult(
                    accounts = normalized.ifEmpty { local },
                    uploadedCount = 0,
                    downloadedCount = 1,
                )
            } else {
                AccountsManifestSyncResult(
                    accounts = local,
                    uploadedCount = 0,
                    downloadedCount = 0,
                )
            }
        }
    }

    private fun wallpaperError() = WebDavClientException(msg(R.string.webdav_wallpaper_error, "Missing or invalid wallpaper"))

    private suspend fun downloadWallpaper(config: ResolvedWebDavCredentials, meta: HomeWallpaperSyncPayload): SyncedWallpaper {
        if (meta.fileName == null) return SyncedWallpaper(meta, null)
        val bytes = client.getBytes(config, meta.slot.fileName, maxBytes = 32 * 1024 * 1024).getOrThrow()
        if (bytes == null || bytes.isEmpty()) throw wallpaperError()
        return SyncedWallpaper(meta, bytes)
    }

    private suspend fun putWallpaperMeta(config: ResolvedWebDavCredentials, meta: HomeWallpaperSyncPayload) {
        client.putBytes(config, meta.slot.metaName, serializeWallpaperMetaJson(meta).toByteArray(), MEDIA_TYPE_JSON).getOrThrow()
    }

    private suspend fun uploadWallpaper(config: ResolvedWebDavCredentials, image: SyncedWallpaper): Int {
        if (image.meta.fileName != null) {
            val bytes = image.bytes ?: throw wallpaperError()
            client.putBytes(config, image.meta.slot.fileName, bytes, MEDIA_TYPE_JPEG).getOrThrow()
        }
        putWallpaperMeta(config, image.meta)
        return if (image.meta.fileName == null) 1 else 2
    }

    private inline fun <T> runSafe(block: () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    companion object {
        const val FILE_SETTINGS = "settings.json"
        const val FILE_BOOKMARKS = "bookmarks.json"
        const val FILE_PROFILE = "profile.json"
        const val FILE_USERSCRIPTS = "userscripts.json"
        const val FILE_QUICK_DIALS = "quick_dials.json"
        const val FILE_HISTORY = "history.json"
        const val FILE_ACCOUNTS = "accounts.json"
        const val DEFAULT_ACCOUNT_ID = "default"
        const val MAX_SYNC_HISTORY = 500

        private const val MEDIA_TYPE_JSON = "application/json; charset=utf-8"
        private const val MEDIA_TYPE_JPEG = "image/jpeg"

        private fun avatarFile(profile: UserProfileSyncPayload) =
            if (profile.avatarFileName == "avatar.webp") "avatar.webp" else "avatar.png"

        private fun avatarMimeType(profile: UserProfileSyncPayload) =
            if (avatarFile(profile) == "avatar.webp") "image/webp" else "image/png"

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

        fun mergeWallpaper(
            local: HomeWallpaperSyncPayload,
            remote: HomeWallpaperSyncPayload,
        ): HomeWallpaperSyncPayload {
            return if (remote.updatedAt > local.updatedAt) remote else local
        }

        fun mergeHistory(
            local: List<HistoryEntity>,
            remote: List<HistoryEntity>,
            maxItems: Int = MAX_SYNC_HISTORY,
        ): List<HistoryEntity> {
            val merged = LinkedHashMap<Pair<String, Long>, HistoryEntity>()
            for (item in local + remote) {
                if (item.url.isBlank()) continue
                val key = item.url to item.visitedAt
                val existing = merged[key]
                val clean = item.copy(id = 0L, title = item.title.ifBlank { item.url })
                if (existing == null || (existing.title == existing.url && clean.title != clean.url)) {
                    merged[key] = clean
                }
            }
            return merged.values
                .sortedWith(compareByDescending<HistoryEntity> { it.visitedAt }.thenBy { it.url })
                .take(maxItems)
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
                .toString(2)
        }

        fun parseSettingsJson(raw: String): Map<String, SyncedSetting> {
            val root = JSONObject(raw)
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
                .toString(2)
        }

        fun parseBookmarksJson(raw: String): List<BookmarkEntity> {
            val root = JSONObject(raw)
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
                .toString(2)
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
                .toString(2)
        }

        fun parseQuickDialsJson(raw: String): List<QuickDialEntity> {
            val root = JSONObject(raw)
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
                .toString(2)
        }

        fun parseWallpaperMetaJson(
            obj: JSONObject,
            slot: WallpaperSlot,
            settings: Map<String, SyncedSetting> = emptyMap(),
        ): HomeWallpaperSyncPayload {
            val legacyOpacity = settings["settings.home_wallpaper_opacity"]?.value?.toIntOrNull() ?: 100
            require(obj.optString("slot", WallpaperSlot.PhonePortrait.id) == slot.id && obj.has("fileName"))
            return HomeWallpaperSyncPayload(
                fileName = obj.optNullableString("fileName")?.let { slot.fileName },
                updatedAt = obj.getLong("updatedAt").also { require(it >= 0L) },
                slot = slot,
                opacity = obj.optInt("opacity", if (obj.has("slot")) 100 else legacyOpacity).coerceIn(0, 100),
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
                .toString(2)
        }

        fun parseHistoryJson(raw: String): List<HistoryEntity> {
            val root = JSONObject(raw)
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
                .toString(2)
        }

        fun parseAccountsJson(raw: String): List<AccountSyncRecord> {
            val root = JSONObject(raw)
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

        fun parseProfileJson(raw: String): UserProfileSyncPayload {
            val obj = JSONObject(raw)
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
                .toString(2)
        }

        fun parseUserscriptsJson(raw: String): List<UserscriptEntity> {
            val root = JSONObject(raw)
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
}
