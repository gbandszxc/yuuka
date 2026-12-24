package com.github.gbandszxc.yuuka.ai

import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.sync.AccountSyncRecord
import com.github.gbandszxc.yuuka.data.sync.BackupAccount
import com.github.gbandszxc.yuuka.data.sync.BackupArchive
import com.github.gbandszxc.yuuka.data.sync.BackupBundle
import com.github.gbandszxc.yuuka.data.sync.BackupPart
import com.github.gbandszxc.yuuka.data.sync.BackupPasswordException
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncEngine
import com.github.gbandszxc.yuuka.data.sync.WebDavSyncSnapshot
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.json.JSONObject

class AiVaultAndConfigTest {
    private val root = File("").absoluteFile.let { if (it.name == "app") it.parentFile else it }
    private val file = File.createTempFile("ai-archive-", ".zip", File(root, "tmp").apply { mkdirs() })

    @AfterTest
    fun cleanup() {
        file.delete()
    }

    private fun profile(
        id: String,
        presetId: String = "deepseek",
        name: String = "Profile $id",
        protocol: AiApiProtocol = AiApiProtocol.OpenAiChat,
        baseUrl: String = "https://api.deepseek.com/v1",
        apiKey: String = "sk-secret-$id",
        model: String = "deepseek-chat",
        extraParamsJson: String = "",
        updatedAt: Long = 100L,
        deletedAt: Long? = null,
    ) = AiProviderProfile(
        id = id,
        presetId = presetId,
        name = name,
        protocol = protocol,
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        extraParamsJson = extraParamsJson,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
    )

    @Test
    fun sealedAiVaultAuthenticatesKeyAccountAndPayload() {
        val salt = SealedVault.newSalt()
        val key = SealedVault.derive("master-password-1234", salt)
        val original = AiProviderVault(
            activeId = "p1",
            activeChangedAt = 500L,
            records = listOf(profile(id = "p1", apiKey = "sk-live-super-secret", extraParamsJson = """{"temperature":0.2}""")),
        )
        val encoded = SealedAiVault.seal("default", salt, key, original).encode()
        assertEquals(3, JSONObject(encoded).length())
        assertFalse(encoded.contains("sk-live-super-secret"))
        assertFalse(encoded.contains("api.deepseek.com"))

        val decoded = SealedAiVault.decode(encoded)
        val reDerived = SealedVault.derive("master-password-1234", decoded.salt)
        assertEquals(original.encode(), decoded.open("default", reDerived).encode())
        assertFails { decoded.open("default", ByteArray(32)) }
        assertFails { decoded.open("other", key) }

        val json = JSONObject(encoded)
        val raw = Base64.getDecoder().decode(json.getString("data"))
        raw[raw.lastIndex] = (raw.last().toInt() xor 1).toByte()
        json.put("data", Base64.getEncoder().encodeToString(raw))
        assertFails { SealedAiVault.decode(json.toString()).open("default", key) }
    }

    @Test
    fun vaultMergeAppliesLwwTombstonesAndActiveSelection() {
        val p1 = profile(id = "p1", name = "Alpha", updatedAt = 100L)
        val p2 = profile(id = "p2", name = "Beta", updatedAt = 100L)
        val p1Deleted = p1.copy(apiKey = "", extraParamsJson = "", updatedAt = 200L, deletedAt = 200L)
        val p1StaleEdit = p1.copy(name = "Alpha Edited", updatedAt = 150L, deletedAt = null)
        val p1TieEdit = p1.copy(name = "Alpha Tie", updatedAt = 200L, deletedAt = null)
        val p2Newer = p2.copy(model = "deepseek-reasoner", updatedAt = 250L)

        val left = AiProviderVault("p2", 300L, listOf(p1Deleted, p2))
        val right = AiProviderVault("p1", 100L, listOf(p1StaleEdit, p2Newer))
        val merged = left.merge(right)
        assertEquals(merged.encode(), right.merge(left).encode())
        assertEquals(listOf("p2"), merged.profiles.map { it.id })
        assertEquals("deepseek-reasoner", merged.profiles.single().model)
        assertEquals("p2", merged.activeProfile?.id)
        val tomb = merged.allRecords().first { it.id == "p1" }
        assertEquals("", tomb.apiKey)
        assertEquals("", tomb.extraParamsJson)
        assertEquals(200L, tomb.deletedAt)

        val tieMerged = AiProviderVault("p1", 200L, listOf(p1Deleted)).merge(AiProviderVault("p2", 200L, listOf(p1TieEdit)))
        assertTrue(tieMerged.profiles.isEmpty())
        assertNull(tieMerged.activeProfile)
        assertEquals("p2", tieMerged.activeId)

        val local = AiProviderVault().upsert(p1, selectActive = true).upsert(p2)
        assertEquals(p1.id, local.activeProfile?.id)
        val afterDelete = local.delete(p1.id)
        assertEquals(p2.id, afterDelete.activeProfile?.id)
        val removed = afterDelete.allRecords().first { it.id == p1.id }
        assertEquals("", removed.apiKey)
        assertEquals("", removed.extraParamsJson)
        assertTrue(removed.deletedAt != null)
        val roundTripped = AiProviderVault.decode(afterDelete.encode())
        assertEquals(afterDelete.encode(), roundTripped.encode())
    }

    @Test
    fun jsonConfigValidatesAndDeepMergesRespectingProtectedKeys() {
        assertEquals(0, AiJsonConfig.validateExtraParams("").getOrThrow().length())
        assertEquals(0, AiJsonConfig.validateExtraParams("   ").getOrThrow().length())
        assertTrue(AiJsonConfig.validateExtraParams("""{"temperature":0.3,"nested":{"a":1}}""").isSuccess)
        assertTrue(AiJsonConfig.validateExtraParams("""[1,2,3]""").isFailure)
        assertTrue(AiJsonConfig.validateExtraParams(""""text"""").isFailure)
        assertTrue(AiJsonConfig.validateExtraParams("42").isFailure)
        assertTrue(AiJsonConfig.validateExtraParams("{invalid").isFailure)
        assertTrue(AiJsonConfig.validateExtraParams("""{"a":1}{"b":2}""").isFailure)

        val base = JSONObject("""{"model":"m1","stream":true,"nested":{"a":1,"b":2}}""")
        val merged = AiJsonConfig.mergeExtraParams(
            base = base,
            extraRaw = """{"model":"hacked","stream":false,"temperature":0.4,"nested":{"b":20,"c":3}}""",
            protectedKeys = setOf("model", "stream"),
        )
        assertEquals("m1", merged.getString("model"))
        assertEquals(true, merged.getBoolean("stream"))
        assertEquals(0.4, merged.getDouble("temperature"))
        assertEquals(1, merged.getJSONObject("nested").getInt("a"))
        assertEquals(20, merged.getJSONObject("nested").getInt("b"))
        assertEquals(3, merged.getJSONObject("nested").getInt("c"))
        assertEquals(2, base.getJSONObject("nested").getInt("b"))
        assertEquals(base.toString(), AiJsonConfig.mergeExtraParams(base, "{bad", setOf("model")).toString())
    }

    @Test
    fun endpointsNormalizeAllPresetsAndCustomUrls() {
        val deepseek = AiProviderPresets.byId("deepseek")
        assertEquals("https://api.deepseek.com/v1/chat/completions", AiEndpoints.chatCompletionsUrl(deepseek.baseUrl))
        assertEquals("https://api.deepseek.com/v1/models", AiEndpoints.modelsUrl(profile("d", deepseek.id, baseUrl = deepseek.baseUrl)))

        val goOpenAi = AiProviderPresets.byId("opencode_go_openai")
        val goOpenAiProfile = profile("go1", goOpenAi.id, baseUrl = goOpenAi.baseUrl)
        assertEquals("https://opencode.ai/inference/go/openai/v1/chat/completions", AiEndpoints.chatCompletionsUrl(goOpenAi.baseUrl))
        assertEquals("https://opencode.ai/inference/go/v1/models", AiEndpoints.modelsUrl(goOpenAiProfile))
        assertTrue(AiEndpoints.isOpenCodeEndpoint(goOpenAiProfile))

        val goAnthropic = AiProviderPresets.byId("opencode_go_anthropic")
        val goAnthropicProfile = profile("go2", goAnthropic.id, protocol = AiApiProtocol.Anthropic, baseUrl = goAnthropic.baseUrl)
        assertEquals("https://opencode.ai/inference/go/anthropic/v1/messages", AiEndpoints.anthropicMessagesUrl(goAnthropic.baseUrl))
        assertEquals("https://opencode.ai/inference/go/v1/models", AiEndpoints.modelsUrl(goAnthropicProfile))
        assertTrue(AiEndpoints.isOpenCodeEndpoint(goAnthropicProfile))

        val openAiResponses = AiProviderPresets.byId("openai_responses")
        assertEquals("https://api.openai.com/v1/responses", AiEndpoints.responsesUrl(openAiResponses.baseUrl))
        assertEquals("https://api.openai.com/v1/responses", AiEndpoints.responsesUrl("https://api.openai.com/v1/responses/"))
        assertEquals("https://api.openai.com/v1/models", AiEndpoints.modelsUrl(profile("r", openAiResponses.id, baseUrl = openAiResponses.baseUrl)))

        val openAiChat = AiProviderPresets.byId("openai_chat")
        assertEquals("https://api.openai.com/v1/chat/completions", AiEndpoints.chatCompletionsUrl("https://api.openai.com/v1/chat/completions/"))
        assertEquals("https://api.openai.com/v1/models", AiEndpoints.modelsUrl(profile("c", openAiChat.id, baseUrl = openAiChat.baseUrl)))

        val anthropic = AiProviderPresets.byId("anthropic")
        assertEquals("https://api.anthropic.com/v1/messages", AiEndpoints.anthropicMessagesUrl(anthropic.baseUrl))
        assertEquals("https://api.anthropic.com/v1/messages", AiEndpoints.anthropicMessagesUrl("https://api.anthropic.com/v1"))
        assertEquals("https://api.anthropic.com/v1/messages", AiEndpoints.anthropicMessagesUrl("https://api.anthropic.com/v1/messages/"))
        assertEquals("https://api.anthropic.com/v1/models", AiEndpoints.modelsUrl(profile("a", anthropic.id, protocol = AiApiProtocol.Anthropic, baseUrl = anthropic.baseUrl)))

        val openRouter = AiProviderPresets.byId("openrouter")
        assertEquals("https://openrouter.ai/api/v1/models", AiEndpoints.modelsUrl(profile("or", openRouter.id, baseUrl = openRouter.baseUrl)))

        val gemini = AiProviderPresets.byId("gemini_openai")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            AiEndpoints.modelsUrl(profile("g", gemini.id, baseUrl = gemini.baseUrl)),
        )

        val customFull = profile("x", "custom", baseUrl = "https://llm.example.org/v1/chat/completions")
        assertEquals("https://llm.example.org/v1/chat/completions", AiEndpoints.chatCompletionsUrl(customFull.baseUrl))
        assertEquals("https://llm.example.org/v1/models", AiEndpoints.modelsUrl(customFull))
        assertFalse(AiEndpoints.isOpenCodeEndpoint(customFull))
        assertTrue(AiEndpoints.isOpenCodeEndpoint(profile("oc", "custom", baseUrl = "https://sub.opencode.ai/v1")))
    }

    @Test
    fun backupArchiveRoundTripsEncryptedAiVaultAndRejectsUnencrypted() {
        val account = AccountSyncRecord("acc_ai", "AI", "", null, 0, 10, 10)
        val sealedAi = SealedAiVault.seal(
            account.id,
            SealedVault.newSalt(),
            ByteArray(32) { 7 },
            AiProviderVault().upsert(profile("p1"), selectActive = true),
        ).encode()
        val backup = BackupBundle(
            createdAt = 123L,
            device = "Device",
            accounts = listOf(BackupAccount(account, setOf(BackupPart.AiVault), WebDavSyncSnapshot(), aiVault = sealedAi)),
        )

        assertFailsWith<IllegalArgumentException> { BackupArchive.write(file, backup, null) }

        BackupArchive.write(file, backup, "backup-secret")
        assertTrue(BackupArchive.isEncrypted(file))
        assertFailsWith<BackupPasswordException> { BackupArchive.read(file, null) }
        assertFailsWith<BackupPasswordException> { BackupArchive.read(file, "wrong") }
        assertEquals(backup, BackupArchive.read(file, "backup-secret"))

        val aiBytes = sealedAi.encodeToByteArray()
        val accountsBytes = WebDavSyncEngine.serializeAccountsJson(listOf(account)).encodeToByteArray()
        fun sha(bytes: ByteArray) = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
        val manifestBytes = JSONObject()
            .put("format", "yuuka")
            .put("version", 1)
            .put("createdAt", 123L)
            .put("device", "Device")
            .put("parts", JSONObject().put("acc_ai", org.json.JSONArray().put("AiVault")))
            .put("sha256", JSONObject().put("accounts.json", sha(accountsBytes)).put("accounts/acc_ai/ai_vault.json", sha(aiBytes)))
            .toString()
            .encodeToByteArray()
        ZipOutputStream(file.outputStream()).use { zip ->
            listOf("accounts.json" to accountsBytes, "accounts/acc_ai/ai_vault.json" to aiBytes, "manifest.json" to manifestBytes).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name).apply {
                    crc = CRC32().apply { update(bytes) }.value
                    size = bytes.size.toLong()
                })
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        assertFailsWith<IllegalArgumentException> { BackupArchive.read(file, null) }
        assertEquals(1, ZipFile(file).use { it.size() } - 2)
    }

    @Test
    fun backupPasswordSealsAndUnlocksLocalOnlyAiVaultRoundTrip() {
        val account = AccountSyncRecord("acc_local", "Local", "", null, 0, 1L, 1L)
        val localVault = AiProviderVault().upsert(
            profile("p-local", apiKey = "sk-local-only-secret", extraParamsJson = """{"temperature":0.1}"""),
            selectActive = true,
        )
        val backupPassword = "export-password-8"
        val salt = SealedVault.newSalt()
        val key = SealedVault.derive(backupPassword, salt)
        val sealedAi = SealedAiVault.seal(account.id, salt, key, localVault).encode()
        val backup = BackupBundle(
            createdAt = 456L,
            device = "Device",
            accounts = listOf(BackupAccount(account, setOf(BackupPart.AiVault), WebDavSyncSnapshot(), aiVault = sealedAi)),
        )

        BackupArchive.write(file, backup, backupPassword)
        val restored = BackupArchive.read(file, backupPassword)
        val restoredEncoded = requireNotNull(restored.accounts.single().aiVault)
        val decoded = SealedAiVault.decode(restoredEncoded)
        val unlocked = decoded.open(account.id, SealedVault.derive(backupPassword, decoded.salt))
        assertEquals(localVault.encode(), unlocked.encode())
        assertFails { decoded.open(account.id, SealedVault.derive("wrong-password-8", decoded.salt)) }
    }

    @Test
    fun roleRoutingResolvesOverridesClearsOnDeleteAndMergesCommutatively() {
        val p1 = profile(id = "p1", name = "Alpha", model = "alpha-default", updatedAt = 100L)
        val p2 = profile(id = "p2", name = "Beta", model = "beta-default", updatedAt = 100L)
        val p3 = profile(id = "p3", name = "Gamma", model = "gamma-default", updatedAt = 100L)

        var vault = AiProviderVault().upsert(p1, selectActive = true).upsert(p2)
        assertEquals("alpha-default", vault.resolveProfile(AiModelRole.Default)?.model)
        assertEquals("alpha-default", vault.resolveProfile(AiModelRole.Fast)?.model)
        assertEquals("alpha-default", vault.resolveProfile(AiModelRole.Smart)?.model)

        vault = vault
            .selectRoleBinding(AiModelRole.Fast, AiRoleBinding("p2", "  beta-fast  "))
            .selectRoleBinding(AiModelRole.Smart, AiRoleBinding("p2", "   "))
            .upsert(p3)
        assertEquals("p2", vault.resolveProfile(AiModelRole.Fast)?.id)
        assertEquals("beta-fast", vault.resolveProfile(AiModelRole.Fast)?.model)
        assertEquals("p2", vault.resolveProfile(AiModelRole.Smart)?.id)
        assertEquals("beta-default", vault.resolveProfile(AiModelRole.Smart)?.model)
        assertEquals("p1", vault.activeProfile?.id)

        val defaultSwitched = vault.selectRoleBinding(AiModelRole.Default, AiRoleBinding("p3", "ignored"))
        assertEquals("p3", defaultSwitched.activeProfile?.id)
        assertEquals("gamma-default", defaultSwitched.activeProfile?.model)

        val roundTripped = AiProviderVault.decode(vault.encode())
        assertEquals(vault.encode(), roundTripped.encode())
        assertEquals("beta-fast", roundTripped.resolveProfile(AiModelRole.Fast)?.model)

        val afterDeleteP2 = vault.delete("p2")
        assertNull(afterDeleteP2.fastBinding)
        assertNull(afterDeleteP2.smartBinding)
        assertTrue(afterDeleteP2.fastChangedAt > vault.fastChangedAt)
        assertTrue(afterDeleteP2.smartChangedAt > vault.smartChangedAt)
        assertEquals("p1", afterDeleteP2.resolveProfile(AiModelRole.Fast)?.id)
        assertEquals("p1", afterDeleteP2.resolveProfile(AiModelRole.Smart)?.id)

        val left = AiProviderVault(
            activeId = "p1",
            activeChangedAt = 100L,
            records = listOf(p1, p2, p3),
            fastBinding = AiRoleBinding("p2", "fast-a"),
            fastChangedAt = 200L,
            smartBinding = AiRoleBinding("p2", "smart-old"),
            smartChangedAt = 150L,
        )
        val right = AiProviderVault(
            activeId = "p1",
            activeChangedAt = 100L,
            records = listOf(p1, p2, p3),
            fastBinding = AiRoleBinding("p3", "fast-b"),
            fastChangedAt = 200L,
            smartBinding = null,
            smartChangedAt = 300L,
        )
        val mergedLR = left.merge(right)
        val mergedRL = right.merge(left)
        assertEquals(mergedLR.encode(), mergedRL.encode())
        assertEquals(AiRoleBinding("p3", "fast-b"), mergedLR.fastBinding)
        assertNull(mergedLR.smartBinding)
        assertEquals("p1", mergedLR.resolveProfile(AiModelRole.Smart)?.id)

        val salt = SealedVault.newSalt()
        val key = SealedVault.derive("master-password-1234", salt)
        val sealedEncoded = SealedAiVault.seal("default", salt, key, mergedLR).encode()
        assertEquals(3, JSONObject(sealedEncoded).length())
        assertEquals(mergedLR.encode(), SealedAiVault.decode(sealedEncoded).open("default", key).encode())
    }

    @Test
    fun vaultDecodeSupportsLegacyJsonWithoutRoleFields() {
        val legacyJson = JSONObject()
            .put("activeId", "p1")
            .put("activeChangedAt", 42L)
            .put(
                "records",
                org.json.JSONArray().put(
                    JSONObject()
                        .put("id", "p1")
                        .put("presetId", "deepseek")
                        .put("name", "Legacy")
                        .put("protocol", "openai_chat")
                        .put("baseUrl", "https://api.deepseek.com/v1")
                        .put("apiKey", "sk-legacy")
                        .put("model", "deepseek-chat")
                        .put("extraParamsJson", "")
                        .put("updatedAt", 42L)
                        .put("deletedAt", JSONObject.NULL),
                ),
            )
            .toString()

        val decoded = AiProviderVault.decode(legacyJson)
        assertNull(decoded.fastBinding)
        assertEquals(0L, decoded.fastChangedAt)
        assertNull(decoded.smartBinding)
        assertEquals(0L, decoded.smartChangedAt)
        assertEquals("p1", decoded.resolveProfile(AiModelRole.Fast)?.id)
        assertEquals("p1", decoded.resolveProfile(AiModelRole.Smart)?.id)
        assertNull(decoded.profiles.single().supportsVision)
    }

    @Test
    fun supportsVisionOverrideRoundTripsMergesAndCapabilitiesInferCorrectly() {
        AiModelCapabilities.clearRemoteHintsForTesting()
        try {
            assertTrue(AiModelCapabilities.inferFromModelId("gpt-4o"))
            assertTrue(AiModelCapabilities.inferFromModelId("openai/gpt-5.4-mini"))
            assertTrue(AiModelCapabilities.inferFromModelId("claude-sonnet-4-6"))
            assertTrue(AiModelCapabilities.inferFromModelId("gemini-2.5-flash"))
            assertTrue(AiModelCapabilities.inferFromModelId("qwen3.8-max"))
            assertTrue(AiModelCapabilities.inferFromModelId("kimi-k3"))
            assertFalse(AiModelCapabilities.inferFromModelId("deepseek-chat"))
            assertFalse(AiModelCapabilities.inferFromModelId("deepseek-reasoner"))
            assertFalse(AiModelCapabilities.inferFromModelId("text-embedding-3-large"))
            assertFalse(AiModelCapabilities.inferFromModelId("o3-mini"))

            AiModelCapabilities.recordRemoteHint("custom/my-model", true)
            assertTrue(AiModelCapabilities.supportsVision("custom/my-model", explicitOverride = null))
            assertFalse(AiModelCapabilities.supportsVision("custom/my-model", explicitOverride = false))
            assertTrue(AiModelCapabilities.supportsVision("deepseek-chat", explicitOverride = true))

            val p1 = profile(id = "v1", updatedAt = 100L).copy(supportsVision = true)
            val p1Off = p1.copy(supportsVision = false)
            val mergedLR = AiProviderVault(records = listOf(p1)).merge(AiProviderVault(records = listOf(p1Off)))
            val mergedRL = AiProviderVault(records = listOf(p1Off)).merge(AiProviderVault(records = listOf(p1)))
            assertEquals(mergedLR.encode(), mergedRL.encode())
            assertEquals(true, mergedLR.profiles.single().supportsVision)

            val roundTripped = AiProviderVault.decode(mergedLR.encode())
            assertEquals(true, roundTripped.profiles.single().supportsVision)
            val deleted = roundTripped.delete("v1")
            assertNull(deleted.allRecords().single().supportsVision)
        } finally {
            AiModelCapabilities.clearRemoteHintsForTesting()
        }
    }
}
