package com.github.gbandszxc.yuuka.data.crypto

import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

private fun isPrivateIpv4(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 || it.toInt().toString() != it }) return false
    return when (parts[0]) {
        "10" -> true
        "172" -> parts[1].toInt() in 16..31
        "192" -> parts[1] == "168"
        else -> false
    }
}

private fun canonicalLoginOrigin(url: String?): String? {
    val site = url?.toHttpUrlOrNull() ?: return null
    if (site.username.isNotEmpty() || site.password.isNotEmpty()) return null
    if (!site.isHttps && !isPrivateIpv4(site.host)) return null
    return site.newBuilder().encodedPath("/").query(null).fragment(null).build().toString().dropLast(1)
}

fun privateLanIp(url: String?): String? = url?.toHttpUrlOrNull()
    ?.takeIf { !it.isHttps && it.username.isEmpty() && it.password.isEmpty() && isPrivateIpv4(it.host) }?.host

fun loginOrigin(url: String?, allowedLan: Set<String> = emptySet()): String? =
    canonicalLoginOrigin(url)?.takeIf {
        it.startsWith("https://") || it in allowedLan || it.removePrefix("http://").substringBefore(':') in allowedLan
    }

fun lanPermission(address: String): String? =
    address.trim().takeIf(::isPrivateIpv4) ?: lanLoginOrigin(address)

fun lanLoginOrigin(address: String): String? {
    val value = address.trim().removePrefix("http://").removeSuffix("/")
    if (!Regex("""[0-9.]+:[0-9]{1,5}""").matches(value)) return null
    return canonicalLoginOrigin("http://$value")
}

fun displayLoginOrigin(origin: String): String =
    if (origin.startsWith("http://") && ':' !in origin.removePrefix("http://")) "$origin:80" else origin

fun manualLoginOrigin(website: String, allowedLan: Set<String> = emptySet()): String? {
    val value = website.trim()
    if (value.isEmpty() || value.startsWith('/') || '\\' in value || value.any { it.isISOControl() }) return null
    if ("://" !in value && privateLanIp("http://$value") != null) return loginOrigin("http://$value", allowedLan)
    return loginOrigin(if ("://" in value) value else "https://$value", allowedLan)
}

enum class VaultError { DuplicateLogin, StaleLogin, VaultTooLarge }

class VaultException(val error: VaultError) : IllegalStateException(error.name)

class SiteLogin(
    val origin: String,
    val username: String,
    val password: String,
    val id: String = UUID.randomUUID().toString(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    init {
        require(id.isNotBlank() && updatedAt > 0)
        require(if (origin.isEmpty()) username.isEmpty() && password.isEmpty()
            else canonicalLoginOrigin(origin) == origin && password.isNotEmpty())
    }

    fun edit(user: String, secret: String) = SiteLogin(origin, user, secret, id, nextTimestamp(updatedAt))
    fun delete() = SiteLogin("", "", "", id, nextTimestamp(updatedAt))
}

private fun nextTimestamp(previous: Long) = maxOf(System.currentTimeMillis(), previous + 1)

class PasswordVault(
    val enabled: Boolean = true,
    val changedAt: Long = System.currentTimeMillis(),
    private val records: List<SiteLogin> = emptyList(),
) {
    val logins = records.filter { it.origin.isNotEmpty() }.sortedBy { it.origin }

    fun loginsForOrigin(origin: String) = logins.filter { it.origin == origin }

    fun select(enabled: Boolean) = PasswordVault(enabled, nextTimestamp(changedAt), records)

    fun update(login: SiteLogin): PasswordVault {
        if (loginsForOrigin(login.origin).any { it.id != login.id && it.username == login.username }) {
            throw VaultException(VaultError.DuplicateLogin)
        }
        if (records.any { it.id == login.id && it.updatedAt >= login.updatedAt }) {
            throw VaultException(VaultError.StaleLogin)
        }
        return PasswordVault(enabled, changedAt, records.filterNot { it.id == login.id } + login)
    }

    fun merge(other: PasswordVault): PasswordVault {
        val mode = if (other.changedAt > changedAt || (other.changedAt == changedAt && !other.enabled)) other else this
        val merged = (records + other.records).groupBy { it.id }.values.map { versions ->
            versions.maxWith(compareBy<SiteLogin>({ it.updatedAt }, { it.origin.isEmpty() }, { it.origin }, { it.username }, { it.password }))
        }
        return PasswordVault(mode.enabled, mode.changedAt, merged)
    }

    fun encode(): String {
        val rows = JSONArray()
        for (item in records.sortedBy { it.id }) {
            rows.put(JSONArray().put(item.id).put(item.updatedAt).put(item.origin).put(item.username).put(item.password))
        }
        return JSONObject().put("enabled", enabled).put("changedAt", changedAt).put("rows", rows).toString()
    }

    companion object {
        fun decode(text: String): PasswordVault {
            val json = JSONObject(text)
            val rows = json.getJSONArray("rows")
            return PasswordVault(json.getBoolean("enabled"), json.getLong("changedAt"), List(rows.length()) {
                val row = rows.getJSONArray(it)
                SiteLogin(row.getString(2), row.getString(3), row.getString(4), row.getString(0), row.getLong(1))
            })
        }
    }
}

class SealedVault private constructor(val salt: String, val enabled: Boolean, private val payload: String) {
    fun encode(): String = JSONObject().put("v", 1).put("salt", salt)
        .put("enabled", enabled).put("data", payload).toString().also {
            if (it.length > MAX_BYTES) throw VaultException(VaultError.VaultTooLarge)
        }

    fun open(account: String, key: ByteArray): PasswordVault {
        val bytes = Base64.getDecoder().decode(payload)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(header(account, salt, enabled))
        return PasswordVault.decode(cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString())
    }

    companion object {
        // Android CursorWindow 需要容纳完整的本机密文记录及设备密钥封装。
        const val MAX_BYTES = 1024 * 1024

        private fun header(account: String, salt: String, enabled: Boolean) =
            "yuuka:v1:$account:$salt:$enabled".encodeToByteArray()

        fun newSalt(): String = Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })

        fun derive(master: String, salt: String): ByteArray {
            val spec = PBEKeySpec(master.toCharArray(), Base64.getDecoder().decode(salt), 600_000, 256)
            return try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        fun seal(account: String, salt: String, key: ByteArray, vault: PasswordVault): SealedVault {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            cipher.updateAAD(header(account, salt, vault.enabled))
            val bytes = cipher.iv + cipher.doFinal(vault.encode().encodeToByteArray())
            return SealedVault(salt, vault.enabled, Base64.getEncoder().encodeToString(bytes))
        }

        fun decode(text: String): SealedVault {
            val json = JSONObject(text)
            require(json.getInt("v") == 1)
            val salt = json.getString("salt")
            val data = json.getString("data")
            require(Base64.getDecoder().decode(salt).size == 16 && Base64.getDecoder().decode(data).size > 28)
            return SealedVault(salt, json.getBoolean("enabled"), data)
        }
    }
}
