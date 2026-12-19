package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.repository.HomeQuickDialPresets
import com.github.gbandszxc.yuuka.data.repository.WallpaperSlot
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.SyncedWallpaper
import com.github.gbandszxc.yuuka.data.sync.WebDavClient
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncScope
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncSnapshot
import com.github.gbandszxc.yuuka.data.sync.AccountSyncRecord
import com.github.gbandszxc.yuuka.data.sync.HomeWallpaperSyncPayload
import com.github.gbandszxc.yuuka.data.sync.SyncedSetting
import com.github.gbandszxc.yuuka.data.sync.UserProfileSyncPayload
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Test

class WebDavMergeTest {
    private val server = ResolvedWebDavCredentials("https://example.org/", "", "", "")
    private val scope = WebDavSyncScope(false, false, false, false, syncHistory = false)
    private val empty = WebDavSyncSnapshot(emptyMap(), emptyList(), UserProfileSyncPayload("", "", null, 0), null, emptyList())
    private val defaults = listOf(
        QuickDialEntity("qd_bookmarks", "书签", HomeQuickDialPresets.URL_BOOKMARKS, 0),
        QuickDialEntity("qd_history", "History", HomeQuickDialPresets.URL_HISTORY, 1),
    )

    private fun syncEngine(cloud: MutableMap<String, ByteArray>): WebDavSyncEngine {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val name = request.url.pathSegments.last()
            if (request.method == "PUT") cloud[name] = Buffer().also { request.body!!.writeTo(it) }.readByteArray()
            val bytes = cloud[name]
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (bytes == null) 404 else 200).message("OK")
                .body((bytes ?: byteArrayOf()).toResponseBody()).build()
        }.build()
        return WebDavSyncEngine(WebDavClient(client))
    }

    @Test
    fun freshHomeAdoptsExistingCloudLayoutWithoutWritingDefaultsBack() = runBlocking {
        val cloud = mutableMapOf<String, ByteArray>()
        val engine = syncEngine(cloud)
        val fresh = empty.copy(quickDials = defaults)
        val file = WebDavSyncEngine.FILE_QUICK_DIALS
        val custom = listOf(
            QuickDialEntity("video", "Videos", "https://video.test/", 0, 30),
            defaults[1].copy(id = "history", position = 1, updatedAt = 20),
            defaults[0].copy(id = "books", title = "Favorites", position = 2, updatedAt = 10, favicon = "custom"),
        )
        assertEquals(defaults, engine.syncBidirectional(server, scope, fresh).getOrThrow().snapshot.quickDials)
        for (layout in listOf(custom, custom.take(1), emptyList())) {
            cloud[file] = WebDavSyncEngine.serializeQuickDialsJson(layout).toByteArray()
            val first = engine.syncBidirectional(server, scope, fresh).getOrThrow()
            assertEquals(layout, first.snapshot.quickDials)
            assertEquals(0, first.uploadedCount)
            assertEquals(0, engine.syncBidirectional(server, scope, first.snapshot).getOrThrow().uploadedCount)
        }
        cloud[file] = "{}".toByteArray()
        assertEquals(true, engine.syncBidirectional(server, scope, fresh).isFailure)
        assertEquals("{}", cloud.getValue(file).decodeToString())
    }

    @Test
    fun duplicatedPresetsConvergeWithoutLosingNewEditsOrMergingWebLinks() {
        val (books, history) = defaults
        val custom = books.copy(id = "custom", title = "Favorites", position = 4, updatedAt = 40, favicon = "image")
        val recent = history.copy(id = "recent", position = 5, updatedAt = 50)
        val site = QuickDialEntity("one", "One", "https://example.org/", 2, 20)
        val other = site.copy(id = "two", title = "Two", position = 3)
        val polluted = defaults + listOf(site, other, custom, recent)
        val merged = WebDavSyncEngine.mergeQuickDials(defaults, polluted)
        assertEquals(listOf(site, other, custom, recent), merged.filter { it.deletedAt == null })
        assertEquals(merged, WebDavSyncEngine.mergeQuickDials(polluted, merged))
        assertEquals(merged, WebDavSyncEngine.mergeQuickDials(merged, polluted))
        val moved = custom.copy(position = 0, updatedAt = 90)
        val deleted = recent.copy(deletedAt = 80)
        val next = WebDavSyncEngine.mergeQuickDials(listOf(moved, deleted), merged)
        assertEquals(listOf(moved, site, other), next.filter { it.deletedAt == null })
    }

    @Test
    fun legacyWallpaperAndEachOrientationSyncIndependently() = runBlocking {
        val cloud = mutableMapOf(
            "home_wallpaper.json" to """{"fileName":"home_wallpaper.jpg","updatedAt":2}""".toByteArray(),
            "home_wallpaper.jpg" to byteArrayOf(42),
        )
        val engine = syncEngine(cloud)
        val phone = WallpaperSlot.forScreen(390, false)
        val tablet = WallpaperSlot.forScreen(600, true)
        val others = listOf(WallpaperSlot.forScreen(390, true), WallpaperSlot.forScreen(600, false), tablet)
        val local = empty.copy(wallpapers = others.associateWith { slot ->
            SyncedWallpaper(HomeWallpaperSyncPayload(slot.fileName, 3, slot, 80), slot.id.toByteArray())
        })
        val result = engine.syncBidirectional(server, scope, local).getOrThrow().snapshot
        assertEquals(4, result.wallpapers.size)
        assertEquals(SyncedWallpaper(HomeWallpaperSyncPayload(phone.fileName, 2), byteArrayOf(42)), result.wallpapers[phone])
        assertEquals(true, cloud.getValue("home_wallpaper.json").decodeToString().contains("phone_portrait"))
        assertEquals(local.wallpapers, result.wallpapers - phone)
        val removal = SyncedWallpaper(HomeWallpaperSyncPayload(null, 5, tablet), null)
        val removed = result.copy(wallpapers = result.wallpapers + (tablet to removal))
        engine.uploadBackup(server, scope, removed).getOrThrow()
        assertEquals(removed.wallpapers, engine.restoreBackup(server, scope, empty).getOrThrow().snapshot.wallpapers)
        assertEquals(removed.wallpapers, engine.syncBidirectional(server, scope, result).getOrThrow().snapshot.wallpapers)
        cloud.remove(phone.fileName)
        assertEquals(true, engine.restoreBackup(server, scope, empty).isFailure)
        assertEquals(empty, engine.syncBidirectional(server, scope.copy(syncHome = false), empty).getOrThrow().snapshot)
    }

    @Test
    fun mergeBookmarksRespectsTombstonesAndTimestampConflicts() {
        val local = listOf(
            bookmark(id = "keep_local_newer", title = "Local Newer", updatedAt = 300L),
            bookmark(id = "overwrite_by_remote", title = "Local Older", updatedAt = 100L),
            bookmark(id = "deleted_locally", title = "Deleted", updatedAt = 400L, deletedAt = 400L),
            bookmark(id = "resurrected_remotely", title = "Old Delete", updatedAt = 200L, deletedAt = 200L),
            bookmark(id = "local_only", title = "Local Only", updatedAt = 150L),
        )
        val remote = listOf(
            bookmark(id = "keep_local_newer", title = "Remote Older", updatedAt = 250L),
            bookmark(id = "overwrite_by_remote", title = "Remote Newer", updatedAt = 200L),
            bookmark(id = "deleted_locally", title = "Still Active Remotely", updatedAt = 350L, deletedAt = null),
            bookmark(id = "resurrected_remotely", title = "Recreated Later", updatedAt = 500L, deletedAt = null),
            bookmark(id = "remote_only", title = "Remote Only", updatedAt = 180L),
        )

        val merged = WebDavSyncEngine.mergeBookmarks(local, remote).associateBy { it.id }

        assertEquals(6, merged.size)
        assertEquals("Local Newer", merged.getValue("keep_local_newer").title)
        assertEquals("Remote Newer", merged.getValue("overwrite_by_remote").title)

        val deletedLocally = merged.getValue("deleted_locally")
        assertNotNull(deletedLocally.deletedAt)
        assertEquals(400L, deletedLocally.deletedAt)

        val recreated = merged.getValue("resurrected_remotely")
        assertNull(recreated.deletedAt)
        assertEquals("Recreated Later", recreated.title)

        assertEquals("Local Only", merged.getValue("local_only").title)
        assertEquals("Remote Only", merged.getValue("remote_only").title)
    }

    @Test
    fun mergeBookmarksPrefersTombstoneOnEqualTimestampTie() {
        val local = listOf(bookmark(id = "tie", title = "Active", updatedAt = 500L, deletedAt = null))
        val remote = listOf(bookmark(id = "tie", title = "Active", updatedAt = 500L, deletedAt = 500L))

        val merged = WebDavSyncEngine.mergeBookmarks(local, remote)
        assertEquals(1, merged.size)
        assertEquals(500L, merged.single().deletedAt)
    }

    @Test
    fun mergeSettingsAndProfileUseLastWriteWins() {
        val localSettings = mapOf(
            "language" to SyncedSetting("Auto", updatedAt = 0L),
            "theme" to SyncedSetting("Dark", updatedAt = 200L),
            "zoom" to SyncedSetting("100", updatedAt = 100L),
            "local_only" to SyncedSetting("true", updatedAt = 50L),
        )
        val remoteSettings = mapOf(
            "language" to SyncedSetting("Chinese", updatedAt = 0L),
            "theme" to SyncedSetting("Light", updatedAt = 150L),
            "zoom" to SyncedSetting("125", updatedAt = 300L),
            "remote_only" to SyncedSetting("Bing", updatedAt = 90L),
        )

        val mergedSettings = WebDavSyncEngine.mergeSettings(localSettings, remoteSettings)
        assertEquals(5, mergedSettings.size)
        assertEquals("Chinese", mergedSettings.getValue("language").value)
        assertEquals("Dark", mergedSettings.getValue("theme").value)
        assertEquals("125", mergedSettings.getValue("zoom").value)
        assertEquals("true", mergedSettings.getValue("local_only").value)
        assertEquals("Bing", mergedSettings.getValue("remote_only").value)

        val localProfile = UserProfileSyncPayload(
            nickname = "Old Nick",
            bio = "Local Bio",
            avatarFileName = null,
            updatedAt = 100L,
        )
        val remoteProfile = UserProfileSyncPayload(
            nickname = "New Nick",
            bio = "Remote Bio",
            avatarFileName = "avatar.png",
            updatedAt = 250L,
        )
        assertEquals(remoteProfile, WebDavSyncEngine.mergeProfile(localProfile, remoteProfile))
        assertEquals(remoteProfile, WebDavSyncEngine.mergeProfile(remoteProfile, localProfile))
        val legacy = remoteProfile.copy(updatedAt = 0)
        assertEquals(legacy, WebDavSyncEngine.mergeProfile(empty.profile, legacy))
    }

    @Test
    fun jsonRoundTripPreservesNullFieldsWithoutStringNullCorruption() {
        val bookmarks = listOf(
            BookmarkEntity(
                id = "b1",
                parentId = null,
                title = "Root",
                url = "https://yuuka.test",
                isFolder = false,
                position = 0,
                faviconUrl = null,
                createdAt = 1000L,
                updatedAt = 2000L,
                deletedAt = null,
            ),
            BookmarkEntity(
                id = "f1",
                parentId = "root",
                title = "Folder",
                url = null,
                isFolder = true,
                position = 1,
                faviconUrl = null,
                createdAt = 1000L,
                updatedAt = 3000L,
                deletedAt = 3000L,
            ),
        )

        val parsedBookmarks = WebDavSyncEngine.parseBookmarksJson(
            WebDavSyncEngine.serializeBookmarksJson(bookmarks),
        )
        assertEquals(bookmarks, parsedBookmarks)

        val profile = UserProfileSyncPayload(
            nickname = "Yuuka",
            bio = "",
            avatarFileName = null,
            updatedAt = 12345L,
        )
        val parsedProfile = WebDavSyncEngine.parseProfileJson(
            WebDavSyncEngine.serializeProfileJson(profile),
        )
        assertEquals(profile, parsedProfile)

        val settings = mapOf("k" to SyncedSetting("v", 777L))
        val parsedSettings = WebDavSyncEngine.parseSettingsJson(
            WebDavSyncEngine.serializeSettingsJson(settings),
        )
        assertEquals(settings, parsedSettings)
    }

    @Test
    fun mergeQuickDialsAndHomePayloadRoundTrip() {
        val local = listOf(
            QuickDialEntity("d1", "Local New", "https://a.test", 2, updatedAt = 300L, favicon = "d2VicA=="),
            QuickDialEntity("d2", "Deleted Local", "https://b.test", 1, updatedAt = 400L, deletedAt = 400L),
            QuickDialEntity("d3", "Old Delete", "https://c.test", 2, updatedAt = 100L, deletedAt = 100L),
        )
        val remote = listOf(
            QuickDialEntity("d1", "Remote Old", "https://a.test", 0, updatedAt = 200L),
            QuickDialEntity("d2", "Still Active", "https://b.test", 1, updatedAt = 350L),
            QuickDialEntity("d3", "Recreated Remote", "https://c.test", 0, updatedAt = 500L),
            QuickDialEntity("d4", "Remote Only", "https://d.test", 3, updatedAt = 250L,
                favicon = "data:image/webp;base64," + "abcd".repeat(18000)),
        )

        val merged = WebDavSyncEngine.mergeQuickDials(local, remote).associateBy { it.id }
        assertEquals(4, merged.size)
        assertEquals("Local New", merged.getValue("d1").title)
        assertEquals(400L, merged.getValue("d2").deletedAt)
        assertNull(merged.getValue("d3").deletedAt)
        assertEquals("Recreated Remote", merged.getValue("d3").title)
        assertEquals("Remote Only", merged.getValue("d4").title)

        val roundTrippedDials = WebDavSyncEngine.parseQuickDialsJson(
            WebDavSyncEngine.serializeQuickDialsJson(merged.values.toList()),
        )
        assertEquals(merged.values.toList(), roundTrippedDials)
        val synced = WebDavSyncEngine.mergeQuickDials(remote, roundTrippedDials)
        assertEquals(listOf("d3", "d1", "d4"), synced.filter { it.deletedAt == null }.map { it.id })

        val wall = HomeWallpaperSyncPayload(fileName = "home_wallpaper.jpg", updatedAt = 888L)
        val parsedWall = WebDavSyncEngine.parseWallpaperMetaJson(
            org.json.JSONObject(WebDavSyncEngine.serializeWallpaperMetaJson(wall)), wall.slot,
        )
        assertEquals(wall, parsedWall)
    }

    @Test
    fun mergeAccountsAndHistoryRoundTrip() {
        val localAccounts = listOf(
            AccountSyncRecord("default", "Local Default", "", null, 0, 100L, 150L, deletedAt = 999L),
            AccountSyncRecord("acc_work", "Work Local", "bio", "avatar.png", 1, 200L, 300L),
            AccountSyncRecord("acc_old", "Old", "", null, 2, 200L, 400L, deletedAt = 400L),
        )
        val remoteAccounts = listOf(
            AccountSyncRecord("default", "Remote Default", "", null, 0, 100L, 250L, deletedAt = 250L),
            AccountSyncRecord("acc_work", "Work Remote", "", null, 1, 200L, 200L),
            AccountSyncRecord("acc_old", "Old Active", "", null, 2, 200L, 350L, deletedAt = null),
            AccountSyncRecord("acc_alt", "Alt", "hello", null, 3, 210L, 210L),
        )

        val mergedAccounts = WebDavSyncEngine.mergeAccounts(localAccounts, remoteAccounts).associateBy { it.id }
        assertEquals(4, mergedAccounts.size)
        assertNull(mergedAccounts.getValue("default").deletedAt)
        assertEquals("Remote Default", mergedAccounts.getValue("default").nickname)
        assertEquals("Work Local", mergedAccounts.getValue("acc_work").nickname)
        assertEquals(400L, mergedAccounts.getValue("acc_old").deletedAt)
        assertEquals("Alt", mergedAccounts.getValue("acc_alt").nickname)
        val fresh = localAccounts.first().copy(updatedAt = 0, deletedAt = null)
        val original = remoteAccounts.first().copy(updatedAt = 0, createdAt = 1, deletedAt = null)
        assertEquals(listOf(original), WebDavSyncEngine.mergeAccounts(listOf(fresh), listOf(original)))

        val roundTrippedAccounts = WebDavSyncEngine.parseAccountsJson(
            WebDavSyncEngine.serializeAccountsJson(mergedAccounts.values.toList()),
        )
        assertEquals(mergedAccounts.values.toList(), roundTrippedAccounts)

        val localHistory = listOf(
            HistoryEntity(1, "https://a.test", "", 1000L),
            HistoryEntity(2, "https://b.test", "Page B", 900L),
        )
        val remoteHistory = listOf(
            HistoryEntity(9, "https://a.test", "Page A", 1000L),
            HistoryEntity(10, "https://c.test", "Page C", 1200L),
        )
        val mergedHistory = WebDavSyncEngine.mergeHistory(localHistory, remoteHistory)
        assertEquals(listOf("https://c.test", "https://a.test", "https://b.test"), mergedHistory.map { it.url })
        assertEquals("Page A", mergedHistory[1].title)

        val roundTrippedHistory = WebDavSyncEngine.parseHistoryJson(
            WebDavSyncEngine.serializeHistoryJson(mergedHistory),
        )
        assertEquals(mergedHistory, roundTrippedHistory)
    }

    private fun bookmark(
        id: String,
        title: String,
        updatedAt: Long,
        deletedAt: Long? = null,
    ): BookmarkEntity {
        return BookmarkEntity(
            id = id,
            parentId = null,
            title = title,
            url = "https://example.com/$id",
            isFolder = false,
            position = 0,
            faviconUrl = null,
            createdAt = 100L,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
        )
    }
}
