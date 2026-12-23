package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.crypto.AutofillProfile
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfileVault
import com.github.gbandszxc.yuuka.data.crypto.SealedProfileVault
import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.json.JSONObject

class ProfileVaultTest {
    private fun profile(
        id: String,
        label: String = "Profile $id",
        fullName: String = "Hayase Yuuka",
        email: String = "yuuka@millennium.edu",
        phone: String = "+81-3-0000-0000",
        organization: String = "Millennium",
        jobTitle: String = "Treasurer",
        addressLine1: String = "1-2-3 Seminar",
        addressLine2: String = "Room 101",
        city: String = "Kivotos",
        stateProvince: String = "District 1",
        postalCode: String = "100-0001",
        country: String = "JP",
        website: String = "https://example.org",
        notes: String = "Primary",
        customFields: Map<String, String> = mapOf("b" to "2", "a" to "1"),
        updatedAt: Long = 100L,
        deletedAt: Long? = null,
    ) = AutofillProfile(
        id = id,
        label = label,
        fullName = fullName,
        email = email,
        phone = phone,
        organization = organization,
        jobTitle = jobTitle,
        addressLine1 = addressLine1,
        addressLine2 = addressLine2,
        city = city,
        stateProvince = stateProvince,
        postalCode = postalCode,
        country = country,
        website = website,
        notes = notes,
        customFields = customFields,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
    )

    @Test
    fun mergeIsCommutativeAndDeterministicAcrossCustomFieldOrderAndTies() {
        val p1Tombstone = AutofillProfile(id = "p1", label = "", updatedAt = 200L, deletedAt = 200L)
        val p1TieLive = profile(id = "p1", label = "Work Tie", updatedAt = 200L, deletedAt = null)
        val p2Left = profile(
            id = "p2",
            label = "Alpha",
            customFields = linkedMapOf("z" to "last", "a" to "first"),
            updatedAt = 300L,
        )
        val p2Right = profile(
            id = "p2",
            label = "Beta",
            customFields = linkedMapOf("a" to "first", "z" to "last"),
            updatedAt = 300L,
        )
        val p3Newer = profile(id = "p3", label = "Travel", updatedAt = 400L)
        val p3Older = profile(id = "p3", label = "Old Travel", updatedAt = 250L)

        val left = AutofillProfileVault("p2", 500L, listOf(p1Tombstone, p2Left, p3Older))
        val right = AutofillProfileVault("p3", 500L, listOf(p1TieLive, p2Right, p3Newer))

        val lr = left.merge(right)
        val rl = right.merge(left)
        assertEquals(lr.encode(), rl.encode())
        assertEquals(listOf("p2", "p3"), lr.profiles.map { it.id })
        assertEquals("Beta", lr.profiles.first { it.id == "p2" }.label)
        assertEquals("Travel", lr.profiles.first { it.id == "p3" }.label)
        assertEquals("p3", lr.defaultProfile?.id)
        val removed = lr.allRecords().first { it.id == "p1" }
        assertEquals(200L, removed.deletedAt)
        assertEquals("", removed.label)

        val encodedSameOrder = AutofillProfileVault(
            records = listOf(
                profile(id = "a", customFields = linkedMapOf("k2" to "v2", "k1" to "v1")),
                profile(id = "b", customFields = linkedMapOf("k1" to "v1")),
            ),
        ).encode()
        val encodedReversedOrder = AutofillProfileVault(
            records = listOf(
                profile(id = "b", customFields = linkedMapOf("k1" to "v1")),
                profile(id = "a", customFields = linkedMapOf("k1" to "v1", "k2" to "v2")),
            ),
        ).encode()
        assertEquals(encodedSameOrder, encodedReversedOrder)
    }

    @Test
    fun deleteWritesTombstoneZeroingAllPiiAndFallsBackDefault() {
        val first = profile(id = "p1", label = "Alpha")
        val second = profile(id = "p2", label = "Beta")
        val vault = AutofillProfileVault().upsert(first, selectDefault = true).upsert(second)
        assertEquals("p1", vault.defaultProfile?.id)

        val afterDelete = vault.delete("p1")
        assertEquals(listOf("p2"), afterDelete.profiles.map { it.id })
        assertEquals("p2", afterDelete.defaultProfile?.id)

        val tombstone = afterDelete.allRecords().first { it.id == "p1" }
        assertTrue(tombstone.deletedAt != null)
        assertEquals("", tombstone.label)
        assertEquals("", tombstone.fullName)
        assertEquals("", tombstone.email)
        assertEquals("", tombstone.phone)
        assertEquals("", tombstone.organization)
        assertEquals("", tombstone.jobTitle)
        assertEquals("", tombstone.addressLine1)
        assertEquals("", tombstone.addressLine2)
        assertEquals("", tombstone.city)
        assertEquals("", tombstone.stateProvince)
        assertEquals("", tombstone.postalCode)
        assertEquals("", tombstone.country)
        assertEquals("", tombstone.website)
        assertEquals("", tombstone.notes)
        assertTrue(tombstone.customFields.isEmpty())

        val empty = afterDelete.delete("p2")
        assertTrue(empty.profiles.isEmpty())
        assertNull(empty.defaultProfile)
    }

    @Test
    fun sealedProfileVaultRoundTripsAndRejectsWrongKeyAccountAndTampering() {
        val salt = SealedVault.newSalt()
        val key = SealedVault.derive("master-password-1234", salt)
        val original = AutofillProfileVault().upsert(
            profile(
                id = "p-secret",
                fullName = "Private Name",
                email = "private@example.org",
                customFields = mapOf("taxId" to "999-00-1111", "alias" to "Yuuka"),
            ),
            selectDefault = true,
        )
        val encoded = SealedProfileVault.seal("default", salt, key, original).encode()
        assertEquals(3, JSONObject(encoded).length())
        assertFalse(encoded.contains("Private Name"))
        assertFalse(encoded.contains("private@example.org"))
        assertFalse(encoded.contains("999-00-1111"))

        val decoded = SealedProfileVault.decode(encoded)
        val reDerived = SealedVault.derive("master-password-1234", decoded.salt)
        assertEquals(original.encode(), decoded.open("default", reDerived).encode())
        assertFails { decoded.open("default", ByteArray(32)) }
        assertFails { decoded.open("other", key) }

        val json = JSONObject(encoded)
        val raw = Base64.getDecoder().decode(json.getString("data"))
        raw[raw.lastIndex] = (raw.last().toInt() xor 1).toByte()
        json.put("data", Base64.getEncoder().encodeToString(raw))
        assertFails { SealedProfileVault.decode(json.toString()).open("default", key) }
    }
}
