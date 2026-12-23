package com.github.gbandszxc.yuuka.data.sync

import com.github.gbandszxc.yuuka.ai.SealedAiVault
import com.github.gbandszxc.yuuka.browser.TabHistory
import com.github.gbandszxc.yuuka.data.crypto.SealedProfileVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity
import com.github.gbandszxc.yuuka.data.repository.WallpaperSlot
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncEngine as Codec
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

object BackupArchive {
    const val MAX_BYTES = 128 * 1024 * 1024
    private const val MAX_ENTRIES = 2048
    private const val MANIFEST = "manifest.json"
    private const val ENCRYPTED = "yuuka-v1.aes"
    private const val BLOCK = 256 * 1024

    fun isEncrypted(file: File): Boolean {
        require(file.length() in 1L..MAX_BYTES.toLong())
        return ZipFile(file).use { it.getEntry(ENCRYPTED) != null }
    }

    fun write(file: File, bundle: BackupBundle, password: String?) {
        val plain = File.createTempFile("snapshot-", ".tmp", file.absoluteFile.parentFile)
        try {
            if (password.isNullOrEmpty()) require(bundle.accounts.none { BackupPart.AiVault in it.parts || BackupPart.ProfileVault in it.parts })
            pack(plain, bundle)
            require(plain.length() <= MAX_BYTES)
            if (password.isNullOrEmpty()) {
                publish(plain, file)
            } else {
                val sealed = File.createTempFile("encrypted-", ".tmp", plain.parentFile)
                try {
                    encrypt(plain, sealed, password)
                    require(sealed.length() <= MAX_BYTES)
                    publish(sealed, file)
                } finally {
                    sealed.delete()
                }
            }
        } finally {
            plain.delete()
        }
    }

    private fun publish(source: File, target: File) {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    fun read(file: File, password: String?, expectEncrypted: Boolean? = null): BackupBundle {
        require(file.length() in 1L..MAX_BYTES.toLong())
        return ZipFile(file).use { zip ->
            val entry = zip.getEntry(ENCRYPTED)
            val isEncrypted = entry != null
            if (expectEncrypted != null) require(isEncrypted == expectEncrypted)
            if (entry == null) return@use unpack(zip).also {
                require(it.accounts.none { account -> BackupPart.AiVault in account.parts || BackupPart.ProfileVault in account.parts })
            }
            require(zip.size() == 1 && entry.size in 1L..MAX_BYTES.toLong())
            if (password.isNullOrEmpty()) throw BackupPasswordException()
            val plain = File.createTempFile("unsealed-", ".tmp", file.absoluteFile.parentFile)
            try {
                decrypt(zip, entry, plain, password)
                ZipFile(plain).use(::unpack)
            } finally {
                plain.delete()
            }
        }
    }

    private fun encrypt(plain: File, sealed: File, password: String) {
        val salt = SealedVault.newSalt()
        val key = SecretKeySpec(SealedVault.derive(password, salt), "AES")
        val length = plain.length().toInt()
        ZipOutputStream(sealed.outputStream().buffered()).use { zip ->
            zip.setLevel(0)
            zip.putNextEntry(ZipEntry(ENCRYPTED))
            val out = DataOutputStream(zip)
            out.write(Base64.getDecoder().decode(salt))
            out.writeInt(length)
            DataInputStream(plain.inputStream()).use { input ->
                val buffer = ByteArray(BLOCK)
                for (offset in 0 until length step BLOCK) {
                    val count = minOf(BLOCK, length - offset)
                    input.readFully(buffer, 0, count)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, key)
                    check(cipher.iv.size == 12)
                    cipher.updateAAD("$ENCRYPTED:$length:$offset".encodeToByteArray())
                    out.write(cipher.iv)
                    out.write(cipher.doFinal(buffer, 0, count))
                }
            }
        }
    }

    private fun decrypt(zip: ZipFile, entry: ZipEntry, plain: File, password: String) {
        DataInputStream(zip.getInputStream(entry)).use { input ->
            val salt = ByteArray(16).also { input.readFully(it) }
            val length = input.readInt()
            require(length in 1..MAX_BYTES && entry.size == 20L + length + 28L * ((length + BLOCK - 1) / BLOCK))
            val key = SecretKeySpec(SealedVault.derive(password, Base64.getEncoder().encodeToString(salt)), "AES")
            plain.outputStream().use { out ->
                val buffer = ByteArray(BLOCK + 16)
                val iv = ByteArray(12)
                for (offset in 0 until length step BLOCK) {
                    val count = minOf(BLOCK, length - offset) + 16
                    input.readFully(iv)
                    input.readFully(buffer, 0, count)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    cipher.updateAAD("$ENCRYPTED:$length:$offset".encodeToByteArray())
                    try {
                        out.write(cipher.doFinal(buffer, 0, count))
                    } catch (_: BadPaddingException) {
                        throw BackupPasswordException()
                    }
                }
                require(input.read() == -1)
            }
        }
    }

    private fun digest(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun limit(path: String) = when {
        path == MANIFEST || path.endsWith("/vault.json") || path.endsWith("/ai_vault.json") -> 1024 * 1024
        path.endsWith("/profile_vault.json") -> SealedProfileVault.MAX_BYTES
        path.endsWith(".json") -> 16 * 1024 * 1024
        else -> 32 * 1024 * 1024
    }

    private fun checkAccounts(accounts: List<AccountSyncRecord>) {
        require(accounts.isNotEmpty() && accounts.distinctBy { it.id }.size == accounts.size)
        for (account in accounts) {
            require(AccountIds.isValid(account.id))
            require(account.id != AccountIds.DEFAULT || account.deletedAt == null)
            checkAvatarName(account.avatarFileName)
        }
    }

    private fun checkAvatarName(name: String?) {
        require(name == null || name == "avatar.webp" || name == "avatar.png")
    }

    private fun vaultText(text: String): String {
        require(JSONObject(text).length() == 4)
        SealedVault.decode(text)
        return text
    }

    private fun aiVaultText(text: String): String {
        require(JSONObject(text).length() == 3)
        SealedAiVault.decode(text)
        return text
    }

    private fun profileVaultText(text: String): String {
        require(JSONObject(text).length() == 3)
        SealedProfileVault.decode(text)
        return text
    }

    private fun pack(file: File, bundle: BackupBundle) {
        val records = bundle.accounts.map { it.record }
        checkAccounts(records)
        val sections = JSONObject()
        val hashes = JSONObject()
        var total = 0
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun put(path: String, bytes: ByteArray) {
                require(bytes.size in 1..limit(path))
                total += bytes.size
                require(total <= MAX_BYTES && hashes.length() < MAX_ENTRIES && !hashes.has(path))
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
                if (path != MANIFEST) hashes.put(path, digest(bytes))
            }
            put("accounts.json", Codec.serializeAccountsJson(records).encodeToByteArray())
            for (account in bundle.accounts) {
                val (record, parts, data) = account
                require(record.deletedAt == null || parts.isEmpty())
                sections.put(record.id, JSONArray(parts.map { it.name }))
                val prefix = "accounts/${record.id}/"
                fun json(name: String, value: String) = put(prefix + name, value.encodeToByteArray())
                for (part in parts) when (part) {
                    BackupPart.Settings -> json("settings.json", Codec.serializeSettingsJson(data.settings))
                    BackupPart.Bookmarks -> json("bookmarks.json", Codec.serializeBookmarksJson(data.bookmarks))
                    BackupPart.Userscripts -> json("userscripts.json", Codec.serializeUserscriptsJson(data.userscripts))
                    BackupPart.History -> json("history.json", Codec.serializeHistoryJson(data.history))
                    BackupPart.Tabs -> json("tabs.json", encodeTabs(account.tabs))
                    BackupPart.Vault -> json("vault.json", vaultText(requireNotNull(account.vault)))
                    BackupPart.AiVault -> json("ai_vault.json", aiVaultText(requireNotNull(account.aiVault)))
                    BackupPart.ProfileVault -> json("profile_vault.json", profileVaultText(requireNotNull(account.profileVault)))
                    BackupPart.Profile -> {
                        val avatar = data.profile.avatarFileName
                        checkAvatarName(avatar)
                        json("profile.json", Codec.serializeProfileJson(data.profile))
                        if (avatar != null) put(prefix + avatar, requireNotNull(data.avatarBytes))
                    }
                    BackupPart.Home -> {
                        json("quick_dials.json", Codec.serializeQuickDialsJson(data.quickDials))
                        val walls = JSONObject()
                        for ((slot, image) in data.wallpapers) {
                            require(image.meta.slot == slot)
                            walls.put(slot.id, JSONObject(Codec.serializeWallpaperMetaJson(image.meta)))
                            if (image.meta.fileName != null) put("${prefix}wallpapers/${slot.id}.jpg", requireNotNull(image.bytes))
                        }
                        json("wallpapers.json", walls.toString())
                    }
                }
            }
            val manifest = JSONObject().put("format", "yuuka").put("version", 1)
                .put("createdAt", bundle.createdAt).put("device", bundle.device)
                .put("parts", sections).put("sha256", hashes)
            put(MANIFEST, manifest.toString().encodeToByteArray())
        }
    }

    private fun unpack(zip: ZipFile): BackupBundle {
        require(zip.size() in 2..MAX_ENTRIES)
        var remaining = MAX_BYTES.toLong()
        val consumed = mutableSetOf<String>()
        fun get(path: String): ByteArray {
            val entry = requireNotNull(zip.getEntry(path))
            require(entry.name == path && consumed.add(path))
            require(entry.size in 1L..minOf(limit(path).toLong(), remaining))
            remaining -= entry.size
            val bytes = ByteArray(entry.size.toInt())
            DataInputStream(zip.getInputStream(entry)).use { input ->
                input.readFully(bytes)
                require(input.read() == -1)
            }
            require(CRC32().apply { update(bytes) }.value == entry.crc)
            return bytes
        }
        val manifest = JSONObject(get(MANIFEST).decodeToString(throwOnInvalidSequence = true))
        require(manifest.getString("format") == "yuuka" && manifest.getInt("version") == 1)
        val sections = manifest.getJSONObject("parts")
        val hashes = manifest.getJSONObject("sha256")
        require(hashes.length() == zip.size() - 1)
        fun verified(path: String) = get(path).also { require(digest(it) == hashes.getString(path)) }
        val records = rows(verified("accounts.json").decodeToString(throwOnInvalidSequence = true), Codec::parseAccountsJson)
        checkAccounts(records)
        require(sections.length() == records.size)
        val accounts = records.map { record ->
            val names = sections.getJSONArray(record.id)
            require(names.length() <= BackupPart.entries.size)
            val parts = List(names.length()) { BackupPart.valueOf(names.getString(it)) }.toSet()
            require(parts.size == names.length() && (record.deletedAt == null || parts.isEmpty()))
            val prefix = "accounts/${record.id}/"
            fun json(name: String) = verified(prefix + name).decodeToString(throwOnInvalidSequence = true)
            var data = WebDavSyncSnapshot()
            var tabs = emptyList<SessionTabEntity>()
            var vault: String? = null
            var aiVault: String? = null
            var profileVault: String? = null
            for (part in parts) when (part) {
                BackupPart.Settings -> {
                    val root = jsonV1(json("settings.json"))
                    val settings = Codec.parseSettingsJson(root)
                    require(settings.size == root.getJSONObject("items").length())
                    data = data.copy(settings = settings)
                }
                BackupPart.Bookmarks -> data = data.copy(bookmarks = rows(json("bookmarks.json"), Codec::parseBookmarksJson) { it.id })
                BackupPart.Userscripts -> data = data.copy(userscripts = rows(json("userscripts.json"), Codec::parseUserscriptsJson) { it.id })
                BackupPart.History -> data = data.copy(history = rows(json("history.json"), Codec::parseHistoryJson))
                BackupPart.Tabs -> tabs = decodeTabs(json("tabs.json"))
                BackupPart.Vault -> vault = vaultText(json("vault.json"))
                BackupPart.AiVault -> aiVault = aiVaultText(json("ai_vault.json"))
                BackupPart.ProfileVault -> profileVault = profileVaultText(json("profile_vault.json"))
                BackupPart.Profile -> {
                    val root = jsonV1(json("profile.json"))
                    require(root.has("avatarFileName"))
                    val profile = Codec.parseProfileJson(root)
                    checkAvatarName(profile.avatarFileName)
                    data = data.copy(profile = profile, avatarBytes = profile.avatarFileName?.let { verified(prefix + it) })
                }
                BackupPart.Home -> {
                    val dials = rows(json("quick_dials.json"), Codec::parseQuickDialsJson) { it.id }
                    val walls = JSONObject(json("wallpapers.json"))
                    val images = buildMap {
                        for (slot in WallpaperSlot.entries) {
                            if (!walls.has(slot.id)) continue
                            val encoded = walls.getJSONObject(slot.id)
                            require(encoded.getInt("version") == 2 && encoded.getString("slot") == slot.id)
                            val meta = Codec.parseWallpaperMetaJson(encoded, slot)
                            val bytes = meta.fileName?.let { verified("${prefix}wallpapers/${slot.id}.jpg") }
                            put(slot, SyncedWallpaper(meta, bytes))
                        }
                    }
                    require(images.size == walls.length())
                    data = data.copy(quickDials = dials, wallpapers = images)
                }
            }
            BackupAccount(record, parts, data, tabs, vault, aiVault, profileVault)
        }
        require(consumed.size == zip.size())
        return BackupBundle(manifest.getLong("createdAt"), manifest.getString("device"), accounts)
    }

    private fun jsonV1(raw: String) = JSONObject(raw).also { require(it.getInt("version") == 1) }

    private fun <T> rows(raw: String, parse: (JSONObject) -> List<T>, id: ((T) -> String)? = null): List<T> {
        val root = jsonV1(raw)
        val count = root.getJSONArray("items").length()
        val result = parse(root)
        require(result.size == count)
        if (id != null) {
            val seen = mutableSetOf<String>()
            for (row in result) require(id(row).isNotBlank() && seen.add(id(row)))
        }
        return result
    }

    private fun encodeTabs(tabs: List<SessionTabEntity>): String {
        val result = JSONArray()
        for (tab in tabs) {
            result.put(JSONObject().put("id", tab.id).put("position", tab.position).put("group", tab.groupName)
                .put("url", tab.url).put("title", tab.title).put("desktop", tab.desktop)
                .put("opener", tab.openerId ?: JSONObject.NULL).put("selected", tab.selected)
                .put("historyJson", tab.historyJson).put("historyIndex", tab.historyIndex))
        }
        return result.toString()
    }

    private fun decodeTabs(raw: String): List<SessionTabEntity> {
        val array = JSONArray(raw)
        val ids = mutableSetOf<String>()
        return List(array.length()) { index ->
            val item = array.getJSONObject(index)
            val id = item.getString("id")
            val url = item.getString("url")
            require(!item.optBoolean("isIncognito") && id.isNotBlank() && ids.add(id))
            if (url.isNotEmpty()) {
                val address = requireNotNull(url.toHttpUrlOrNull())
                require(address.username.isEmpty() && address.password.isEmpty())
            }
            val historyJson = item.optString("historyJson")
            val historyIndex = item.optInt("historyIndex", 0)
            TabHistory.validateBackupJson(historyJson, historyIndex, url)
            SessionTabEntity(
                id = id,
                position = item.getInt("position"),
                groupName = item.getString("group"),
                url = url,
                title = item.getString("title"),
                desktop = item.getBoolean("desktop"),
                openerId = if (item.isNull("opener")) null else item.getString("opener"),
                selected = item.getBoolean("selected"),
                historyJson = historyJson,
                historyIndex = historyIndex,
            )
        }
    }
}
