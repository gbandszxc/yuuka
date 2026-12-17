package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.sync.HomeWallpaperSyncPayload
import com.github.gbandszxc.yuuka.data.sync.SyncedSetting
import com.github.gbandszxc.yuuka.data.sync.UserProfileSyncPayload
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncEngine
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Test

class WebDavMergeTest {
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
            "theme" to SyncedSetting("Dark", updatedAt = 200L),
            "zoom" to SyncedSetting("100", updatedAt = 100L),
            "local_only" to SyncedSetting("true", updatedAt = 50L),
        )
        val remoteSettings = mapOf(
            "theme" to SyncedSetting("Light", updatedAt = 150L),
            "zoom" to SyncedSetting("125", updatedAt = 300L),
            "remote_only" to SyncedSetting("Bing", updatedAt = 90L),
        )

        val mergedSettings = WebDavSyncEngine.mergeSettings(localSettings, remoteSettings)
        assertEquals(4, mergedSettings.size)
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
            QuickDialEntity("d1", "Local New", "https://a.test", 0, updatedAt = 300L),
            QuickDialEntity("d2", "Deleted Local", "https://b.test", 1, updatedAt = 400L, deletedAt = 400L),
            QuickDialEntity("d3", "Old Delete", "https://c.test", 2, updatedAt = 100L, deletedAt = 100L),
        )
        val remote = listOf(
            QuickDialEntity("d1", "Remote Old", "https://a.test", 0, updatedAt = 200L),
            QuickDialEntity("d2", "Still Active", "https://b.test", 1, updatedAt = 350L),
            QuickDialEntity("d3", "Recreated Remote", "https://c.test", 2, updatedAt = 500L),
            QuickDialEntity("d4", "Remote Only", "https://d.test", 3, updatedAt = 250L),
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

        val wall = HomeWallpaperSyncPayload(fileName = "home_wallpaper.jpg", updatedAt = 888L)
        val parsedWall = WebDavSyncEngine.parseWallpaperMetaJson(
            WebDavSyncEngine.serializeWallpaperMetaJson(wall),
        )
        assertEquals(wall, parsedWall)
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
