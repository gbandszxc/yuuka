package com.github.gbandszxc.yuuka.data.crypto

import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

data class AutofillProfile(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val fullName: String = "",
    val email: String = "",
    val phone: String = "",
    val organization: String = "",
    val jobTitle: String = "",
    val addressLine1: String = "",
    val addressLine2: String = "",
    val city: String = "",
    val stateProvince: String = "",
    val postalCode: String = "",
    val country: String = "",
    val website: String = "",
    val notes: String = "",
    val customFields: Map<String, String> = emptyMap(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

class AutofillProfileVault(
    val defaultId: String? = null,
    val defaultChangedAt: Long = 0L,
    private val records: List<AutofillProfile> = emptyList(),
) {
    val profiles: List<AutofillProfile> = records
        .filter { it.deletedAt == null }
        .sortedWith(compareBy({ it.label.lowercase(Locale.ROOT) }, { it.id }))

    val defaultProfile: AutofillProfile? =
        profiles.firstOrNull { it.id == defaultId } ?: profiles.firstOrNull()

    fun allRecords(): List<AutofillProfile> = records.sortedBy { it.id }

    fun upsert(profile: AutofillProfile, selectDefault: Boolean = false): AutofillProfileVault {
        val prev = records.firstOrNull { it.id == profile.id }
        val ts = nextTimestamp(prev?.let(::recordTimestamp) ?: 0L)
        val saved = profile.copy(updatedAt = maxOf(profile.updatedAt, ts), deletedAt = null)
        val nextRecords = records.filterNot { it.id == saved.id } + saved
        val changeDefault = selectDefault || defaultProfile == null
        return AutofillProfileVault(
            defaultId = if (changeDefault) saved.id else defaultId,
            defaultChangedAt = if (changeDefault) nextTimestamp(defaultChangedAt) else defaultChangedAt,
            records = nextRecords,
        )
    }

    fun delete(id: String): AutofillProfileVault {
        val prev = records.firstOrNull { it.id == id } ?: return this
        if (prev.deletedAt != null) return this
        val deletedAt = nextTimestamp(recordTimestamp(prev))
        val tombstone = AutofillProfile(
            id = prev.id,
            label = "",
            updatedAt = deletedAt,
            deletedAt = deletedAt,
        )
        val nextRecords = records.filterNot { it.id == id } + tombstone
        return if (defaultId == id) {
            val fallback = nextRecords
                .filter { it.deletedAt == null }
                .sortedWith(compareBy({ it.label.lowercase(Locale.ROOT) }, { it.id }))
                .firstOrNull()?.id
            AutofillProfileVault(fallback, nextTimestamp(defaultChangedAt), nextRecords)
        } else {
            AutofillProfileVault(defaultId, defaultChangedAt, nextRecords)
        }
    }

    fun selectDefault(id: String?): AutofillProfileVault =
        AutofillProfileVault(defaultId = id, defaultChangedAt = nextTimestamp(defaultChangedAt), records = records)

    fun merge(other: AutofillProfileVault): AutofillProfileVault {
        val selected = maxOf(
            defaultId to defaultChangedAt,
            other.defaultId to other.defaultChangedAt,
            compareBy<Pair<String?, Long>>({ it.second }, { it.first != null }, { it.first.orEmpty() }),
        )
        val merged = (records + other.records).groupBy { it.id }.values.map { versions ->
            versions.maxWith(
                compareBy<AutofillProfile>(
                    ::recordTimestamp,
                    { it.deletedAt != null },
                    { it.label },
                    { it.fullName },
                    { it.email },
                    { it.phone },
                    { it.organization },
                    { it.jobTitle },
                    { it.addressLine1 },
                    { it.addressLine2 },
                    { it.city },
                    { it.stateProvince },
                    { it.postalCode },
                    { it.country },
                    { it.website },
                    { it.notes },
                    { encodeCustomFields(it.customFields).toString() },
                ),
            )
        }
        return AutofillProfileVault(selected.first, selected.second, merged)
    }

    fun encode(): String {
        val rows = JSONArray()
        for (item in records.sortedBy { it.id }) {
            rows.put(
                JSONObject()
                    .put("id", item.id)
                    .put("label", item.label)
                    .put("fullName", item.fullName)
                    .put("email", item.email)
                    .put("phone", item.phone)
                    .put("organization", item.organization)
                    .put("jobTitle", item.jobTitle)
                    .put("addressLine1", item.addressLine1)
                    .put("addressLine2", item.addressLine2)
                    .put("city", item.city)
                    .put("stateProvince", item.stateProvince)
                    .put("postalCode", item.postalCode)
                    .put("country", item.country)
                    .put("website", item.website)
                    .put("notes", item.notes)
                    .put("customFields", encodeCustomFields(item.customFields))
                    .put("updatedAt", item.updatedAt)
                    .put("deletedAt", item.deletedAt ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("defaultId", defaultId ?: JSONObject.NULL)
            .put("defaultChangedAt", defaultChangedAt)
            .put("records", rows)
            .toString()
    }

    companion object {
        private fun nextTimestamp(previous: Long): Long = maxOf(System.currentTimeMillis(), previous + 1)

        private fun recordTimestamp(record: AutofillProfile): Long = maxOf(record.updatedAt, record.deletedAt ?: 0L)

        private fun encodeCustomFields(fields: Map<String, String>): JSONArray {
            val array = JSONArray()
            for ((key, value) in fields.toSortedMap()) {
                array.put(JSONArray().put(key).put(value))
            }
            return array
        }

        private fun decodeCustomFields(array: JSONArray?): Map<String, String> {
            if (array == null || array.length() == 0) return emptyMap()
            return buildMap(array.length()) {
                for (i in 0 until array.length()) {
                    val pair = array.getJSONArray(i)
                    put(pair.getString(0), pair.getString(1))
                }
            }
        }

        fun decode(text: String): AutofillProfileVault {
            val json = JSONObject(text)
            val rows = json.getJSONArray("records")
            val defaultId = if (json.isNull("defaultId")) null else json.getString("defaultId")
            val records = List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                AutofillProfile(
                    id = row.getString("id"),
                    label = row.optString("label", ""),
                    fullName = row.optString("fullName", ""),
                    email = row.optString("email", ""),
                    phone = row.optString("phone", ""),
                    organization = row.optString("organization", ""),
                    jobTitle = row.optString("jobTitle", ""),
                    addressLine1 = row.optString("addressLine1", ""),
                    addressLine2 = row.optString("addressLine2", ""),
                    city = row.optString("city", ""),
                    stateProvince = row.optString("stateProvince", ""),
                    postalCode = row.optString("postalCode", ""),
                    country = row.optString("country", ""),
                    website = row.optString("website", ""),
                    notes = row.optString("notes", ""),
                    customFields = decodeCustomFields(row.optJSONArray("customFields")),
                    updatedAt = row.getLong("updatedAt"),
                    deletedAt = if (row.isNull("deletedAt")) null else row.getLong("deletedAt"),
                )
            }
            return AutofillProfileVault(defaultId, json.optLong("defaultChangedAt", 0L), records)
        }
    }
}

class SealedProfileVault private constructor(val salt: String, private val payload: String) {
    fun encode(): String = JSONObject().put("v", 1).put("salt", salt)
        .put("data", payload).toString().also {
            if (it.length > MAX_BYTES) throw VaultException(VaultError.VaultTooLarge)
        }

    fun open(account: String, key: ByteArray): AutofillProfileVault {
        val bytes = Base64.getDecoder().decode(payload)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(header(account, salt))
        return AutofillProfileVault.decode(cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString())
    }

    companion object {
        // Android CursorWindow 需要容纳完整的本机密文记录及设备密钥封装。
        const val MAX_BYTES = SealedVault.MAX_BYTES

        private fun header(account: String, salt: String) =
            "yuuka-profile:v1:$account:$salt".encodeToByteArray()

        fun seal(account: String, salt: String, key: ByteArray, vault: AutofillProfileVault): SealedProfileVault {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            cipher.updateAAD(header(account, salt))
            val bytes = cipher.iv + cipher.doFinal(vault.encode().encodeToByteArray())
            return SealedProfileVault(salt, Base64.getEncoder().encodeToString(bytes))
        }

        fun decode(text: String): SealedProfileVault {
            val json = JSONObject(text)
            require(json.getInt("v") == 1)
            val salt = json.getString("salt")
            val data = json.getString("data")
            require(Base64.getDecoder().decode(salt).size == 16 && Base64.getDecoder().decode(data).size > 28)
            return SealedProfileVault(salt, data)
        }
    }
}
