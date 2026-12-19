package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.crypto.PasswordVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity
import com.github.gbandszxc.yuuka.data.repository.WallpaperSlot
import com.github.gbandszxc.yuuka.data.sync.AccountSyncRecord
import com.github.gbandszxc.yuuka.data.sync.BackupAccount
import com.github.gbandszxc.yuuka.data.sync.BackupArchive
import com.github.gbandszxc.yuuka.data.sync.BackupBundle
import com.github.gbandszxc.yuuka.data.sync.BackupPart
import com.github.gbandszxc.yuuka.data.sync.BackupPasswordException
import com.github.gbandszxc.yuuka.data.sync.HomeWallpaperSyncPayload
import com.github.gbandszxc.yuuka.data.sync.SyncedWallpaper
import com.github.gbandszxc.yuuka.data.sync.UserProfileSyncPayload
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncSnapshot
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BackupArchiveTest {
    private val root = File(System.getProperty("user.dir")).let { if (it.name == "app") it.parentFile else it }
    private val file = File.createTempFile("archive-", ".zip", File(root, "tmp").apply { mkdirs() })
    private val account = AccountSyncRecord("acc_work", "工作", "", "avatar.webp", 1, 12, 13)
    private val data = WebDavSyncSnapshot(
        profile = UserProfileSyncPayload("工作", "", "avatar.webp", 13),
        avatarBytes = byteArrayOf(2, 3),
        quickDials = listOf(QuickDialEntity("link", "Title", "https://example.org/", 0)),
        wallpapers = WallpaperSlot.entries.associateWith { slot ->
            SyncedWallpaper(HomeWallpaperSyncPayload(slot.fileName, 10, slot), Random(12).nextBytes(90_000))
        },
    )
    private val active = BackupAccount(
        account, setOf(BackupPart.Profile, BackupPart.Home, BackupPart.Tabs, BackupPart.Bookmarks), data,
        tabs = listOf(SessionTabEntity("t", 0, "Work", "https://example.org/", "Page", false, null, true)),
    )
    private val deleted = BackupAccount(account.copy(id = "acc_old", deletedAt = 14), emptySet(), WebDavSyncSnapshot())
    private val bundle = BackupBundle(99, "Device", listOf(active, deleted))

    @AfterTest
    fun cleanup() {
        file.delete()
    }

    @Test
    fun partialArchivesPreserveEmptyCategoriesAndRejectMissingOrUnexpectedEntries() {
        BackupArchive.write(file, bundle, null)
        assertEquals(false, BackupArchive.isEncrypted(file))
        assertEquals(bundle, BackupArchive.read(file, null))
        val entries = ZipFile(file).use { zip ->
            zip.entries().asSequence().associate { it.name to zip.getInputStream(it).use { stream -> stream.readBytes() } }
        }
        val avatar = "accounts/acc_work/avatar.webp"
        for (invalid in listOf(entries - avatar, entries + ("../x" to byteArrayOf(1)), entries + (avatar to byteArrayOf(1)))) {
            ZipOutputStream(file.outputStream()).use { zip ->
                invalid.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            assertFailsWith<IllegalArgumentException> { BackupArchive.read(file, null) }
        }
    }

    @Test
    fun protectedSnapshotsAuthenticateAllBlocksAndKeepPreviousFileOnFailure() {
        val sealed = SealedVault.seal(account.id, SealedVault.newSalt(), ByteArray(32), PasswordVault()).encode()
        val backup = bundle.copy(accounts = listOf(active.copy(parts = active.parts + BackupPart.Vault, vault = sealed)))
        BackupArchive.write(file, backup, "password")
        assertEquals(true, BackupArchive.isEncrypted(file))
        assertFailsWith<BackupPasswordException> { BackupArchive.read(file, null) }
        assertFailsWith<BackupPasswordException> { BackupArchive.read(file, "wrong") }
        assertFailsWith<IllegalArgumentException> { BackupArchive.write(file, bundle.copy(accounts = listOf(active, active)), null) }
        assertEquals(backup, BackupArchive.read(file, "password"))
        val (name, payload) = ZipFile(file).use { zip ->
            val entry = zip.entries().nextElement()
            entry.name to zip.getInputStream(entry).use { it.readBytes() }
        }
        payload[payload.lastIndex] = payload.last().inc()
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(payload)
        }
        assertFailsWith<BackupPasswordException> { BackupArchive.read(file, "password") }
    }
}
