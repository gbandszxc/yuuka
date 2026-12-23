package com.github.gbandszxc.yuuka.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecretCrypto private constructor(private val alias: String) {
    companion object {
        val webDav = SecretCrypto("yuuka_webdav_key")
        val vault = SecretCrypto("yuuka_vault_key")
        val ai = SecretCrypto("yuuka_ai_key")
        val profileVault = SecretCrypto("yuuka_profile_vault_key")
        val downloads = SecretCrypto("yuuka_downloads_key")
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_PREFIX = "v1"
        private const val GCM_TAG_BITS = 128
    }

    private val keyCache = java.util.concurrent.ConcurrentHashMap<String, SecretKey>()

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            encryptWith(getOrCreateKey(), plain)
        } catch (_: Throwable) {
            keyCache.remove(alias)
            try {
                encryptWith(getOrCreateKey(), plain)
            } catch (_: Throwable) {
                ""
            }
        }
    }

    private fun encryptWith(key: SecretKey, plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val encrypted = Base64.encodeToString(
            cipher.doFinal(plain.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP,
        )
        return "$FORMAT_PREFIX:$iv:$encrypted"
    }

    fun decrypt(cipherText: String): String {
        if (cipherText.isBlank()) return ""
        val parts = cipherText.split(':', limit = 3)
        if (parts.size != 3 || parts[0] != FORMAT_PREFIX) return ""
        return try {
            val key = getExistingKey() ?: return ""
            decryptWith(key, parts[1], parts[2])
        } catch (_: Throwable) {
            keyCache.remove(alias)
            try {
                val key = getExistingKey() ?: return ""
                decryptWith(key, parts[1], parts[2])
            } catch (_: Throwable) {
                ""
            }
        }
    }

    private fun decryptWith(key: SecretKey, ivEncoded: String, payloadEncoded: String): String {
        val iv = Base64.decode(ivEncoded, Base64.NO_WRAP)
        val payload = Base64.decode(payloadEncoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(payload), Charsets.UTF_8)
    }

    @Synchronized
    private fun getExistingKey(): SecretKey? {
        keyCache[alias]?.let { return it }
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val entry = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
        return entry?.secretKey?.also { keyCache[alias] = it }
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey().also { keyCache[alias] = it }
    }
}
