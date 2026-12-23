package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.crypto.AutofillProfile
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfileVault
import com.github.gbandszxc.yuuka.data.crypto.PasswordVault
import com.github.gbandszxc.yuuka.data.crypto.SealedProfileVault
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
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncEngine
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncSnapshot
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BackupArchiveTest {
    private val root = File("").absoluteFile.let { if (it.name == "app") it.parentFile else it }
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
        tabs = listOf(
            SessionTabEntity(
                id = "t",
                position = 0,
                groupName = "Work",
                url = "https://example.org/b",
                title = "B",
                desktop = false,
                openerId = null,
                selected = true,
                historyJson = """[{"u":""},{"u":"https://example.org/a","t":"A"},{"u":""},{"u":"https://example.org/b","t":"B"}]""",
                historyIndex = 3,
            ),
        ),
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

    @Test
    fun backupRejectsInvalidUrlsInsideTabHistoryJson() {
        BackupArchive.write(file, bundle, null)
        val entries = ZipFile(file).use { zip ->
            zip.entries().asSequence().associate { it.name to zip.getInputStream(it).use { stream -> stream.readBytes() } }
        }.toMutableMap()
        val tabsPath = "accounts/acc_work/tabs.json"
        val badTabs = JSONArray().put(
            JSONObject()
                .put("id", "t")
                .put("position", 0)
                .put("group", "Work")
                .put("url", "https://example.org/b")
                .put("title", "B")
                .put("desktop", false)
                .put("opener", JSONObject.NULL)
                .put("selected", true)
                .put("historyJson", """[{"u":"javascript:alert(1)"},{"u":"https://example.org/b","t":"B"}]""")
                .put("historyIndex", 1),
        ).toString().encodeToByteArray()
        entries[tabsPath] = badTabs
        val manifest = JSONObject(entries.getValue("manifest.json").decodeToString())
        val digest = java.util.Base64.getEncoder().encodeToString(
            java.security.MessageDigest.getInstance("SHA-256").digest(badTabs),
        )
        manifest.getJSONObject("sha256").put(tabsPath, digest)
        entries["manifest.json"] = manifest.toString().encodeToByteArray()
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                val entry = ZipEntry(name).apply {
                    crc = CRC32().apply { update(bytes) }.value
                    size = bytes.size.toLong()
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        assertFailsWith<IllegalArgumentException> { BackupArchive.read(file, null) }
    }

    @Test
    fun backupArchiveRoundTripsEncryptedProfileVaultAndRejectsUnencrypted() {
        val sealedProfile = SealedProfileVault.seal(
            account.id,
            SealedVault.newSalt(),
            ByteArray(32) { 9 },
            AutofillProfileVault().upsert(
                AutofillProfile(
                    id = "prof1",
                    label = "Home",
                    fullName = "Hayase Yuuka",
                    email = "yuuka@example.org",
                    customFields = mapOf("role" to "treasurer"),
                ),
                selectDefault = true,
            ),
        ).encode()
        val backup = BackupBundle(
            createdAt = 321L,
            device = "Device",
            accounts = listOf(
                BackupAccount(
                    account,
                    setOf(BackupPart.ProfileVault),
                    WebDavSyncSnapshot(),
                    profileVault = sealedProfile,
                ),
            ),
        )

        assertFailsWith<IllegalArgumentException> { BackupArchive.write(file, backup, null) }

        BackupArchive.write(file, backup, "backup-secret")
        assertEquals(true, BackupArchive.isEncrypted(file))
        assertFailsWith<BackupPasswordException> { BackupArchive.read(file, null) }
        assertFailsWith<BackupPasswordException> { BackupArchive.read(file, "wrong") }
        assertEquals(backup, BackupArchive.read(file, "backup-secret"))

        val profileBytes = sealedProfile.encodeToByteArray()
        val accountsBytes = WebDavSyncEngine.serializeAccountsJson(listOf(account)).encodeToByteArray()
        fun sha(bytes: ByteArray) = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
        val manifestBytes = JSONObject()
            .put("format", "yuuka")
            .put("version", 1)
            .put("createdAt", 321L)
            .put("device", "Device")
            .put("parts", JSONObject().put(account.id, JSONArray().put("ProfileVault")))
            .put(
                "sha256",
                JSONObject()
                    .put("accounts.json", sha(accountsBytes))
                    .put("accounts/${account.id}/profile_vault.json", sha(profileBytes)),
            )
            .toString()
            .encodeToByteArray()
        ZipOutputStream(file.outputStream()).use { zip ->
            listOf(
                "accounts.json" to accountsBytes,
                "accounts/${account.id}/profile_vault.json" to profileBytes,
                "manifest.json" to manifestBytes,
            ).forEach { (name, bytes) ->
                zip.putNextEntry(
                    ZipEntry(name).apply {
                        crc = CRC32().apply { update(bytes) }.value
                        size = bytes.size.toLong()
                    },
                )
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        assertFailsWith<IllegalArgumentException> { BackupArchive.read(file, null) }
    }
}
