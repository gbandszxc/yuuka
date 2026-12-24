package com.github.gbandszxc.yuuka.ai

import com.github.gbandszxc.yuuka.data.crypto.SealedVault
import com.github.gbandszxc.yuuka.data.crypto.VaultError
import com.github.gbandszxc.yuuka.data.crypto.VaultException
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

enum class AiModelRole(val wireId: String) {
    Default("default"),
    Fast("fast"),
    Smart("smart"),
}

data class AiRoleBinding(
    val profileId: String,
    val modelOverride: String = "",
)

enum class AiApiProtocol(val wireId: String) {
    OpenAiChat("openai_chat"),
    OpenAiResponses("openai_responses"),
    Anthropic("anthropic"),
    ;

    companion object {
        fun fromWireId(raw: String?): AiApiProtocol =
            entries.firstOrNull { it.wireId == raw || it.name.equals(raw, ignoreCase = true) } ?: OpenAiChat
    }
}

data class AiProviderPreset(
    val id: String,
    val displayName: String,
    val protocol: AiApiProtocol,
    val baseUrl: String,
    val defaultModel: String,
    val suggestedModels: List<String>,
    val modelsEndpoint: String? = null,
    val isOpenCode: Boolean = false,
)

object AiProviderPresets {
    val all: List<AiProviderPreset> = listOf(
        AiProviderPreset(
            id = "deepseek",
            displayName = "DeepSeek",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-chat",
            suggestedModels = listOf("deepseek-chat", "deepseek-reasoner"),
        ),
        AiProviderPreset(
            id = "opencode_go_openai",
            displayName = "OpenCode Go (OpenAI)",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://opencode.ai/inference/go/openai/v1",
            defaultModel = "kimi-k3",
            suggestedModels = listOf("kimi-k3", "glm-5.3", "deepseek-v4.1-flash", "minimax-m3", "qwen3.8-max"),
            modelsEndpoint = "https://opencode.ai/inference/go/v1/models",
            isOpenCode = true,
        ),
        AiProviderPreset(
            id = "opencode_go_anthropic",
            displayName = "OpenCode Go (Anthropic)",
            protocol = AiApiProtocol.Anthropic,
            baseUrl = "https://opencode.ai/inference/go/anthropic",
            defaultModel = "qwen3.8-flash",
            suggestedModels = listOf("qwen3.8-flash", "kimi-k3", "glm-5.3", "minimax-m3"),
            modelsEndpoint = "https://opencode.ai/inference/go/v1/models",
            isOpenCode = true,
        ),
        AiProviderPreset(
            id = "openai_responses",
            displayName = "OpenAI (Responses)",
            protocol = AiApiProtocol.OpenAiResponses,
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-5.4-mini",
            suggestedModels = listOf("gpt-5.4-mini", "gpt-5.4", "gpt-5.4-nano"),
        ),
        AiProviderPreset(
            id = "openai_chat",
            displayName = "OpenAI (Chat)",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-5.4-mini",
            suggestedModels = listOf("gpt-5.4-mini", "gpt-5.4", "gpt-4.1-mini"),
        ),
        AiProviderPreset(
            id = "anthropic",
            displayName = "Anthropic",
            protocol = AiApiProtocol.Anthropic,
            baseUrl = "https://api.anthropic.com",
            defaultModel = "claude-sonnet-4-6",
            suggestedModels = listOf("claude-sonnet-4-6", "claude-haiku-4-5", "claude-opus-4-6"),
        ),
        AiProviderPreset(
            id = "openrouter",
            displayName = "OpenRouter",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "deepseek/deepseek-chat",
            suggestedModels = listOf("deepseek/deepseek-chat", "anthropic/claude-sonnet-4.6", "openai/gpt-5.4-mini"),
        ),
        AiProviderPreset(
            id = "gemini_openai",
            displayName = "Gemini (OpenAI)",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-2.5-flash",
            suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-pro"),
        ),
        AiProviderPreset(
            id = "custom",
            displayName = "Custom",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "",
            defaultModel = "",
            suggestedModels = emptyList(),
        ),
    )

    fun byId(id: String): AiProviderPreset = all.firstOrNull { it.id == id } ?: all.last()
}

data class AiProviderProfile(
    val id: String = UUID.randomUUID().toString(),
    val presetId: String = "custom",
    val name: String,
    val protocol: AiApiProtocol,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val extraParamsJson: String = "",
    val supportsVision: Boolean? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

fun AiProviderProfile.resolvedSupportsVision(): Boolean =
    AiModelCapabilities.supportsVision(model, supportsVision)

object AiJsonConfig {
    fun validateExtraParams(raw: String): Result<JSONObject> = runCatching {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@runCatching JSONObject()
        val tokener = JSONTokener(trimmed)
        val parsed = tokener.nextValue()
        require(parsed is JSONObject && tokener.nextClean() == 0.toChar()) { "Extra params must be a JSON object" }
        parsed
    }

    fun mergeExtraParams(base: JSONObject, extraRaw: String, protectedKeys: Set<String>): JSONObject {
        val result = JSONObject(base.toString())
        val extra = validateExtraParams(extraRaw).getOrNull() ?: return result
        deepMerge(result, extra, protectedKeys)
        return result
    }

    private fun deepMerge(target: JSONObject, source: JSONObject, protectedKeys: Set<String>) {
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key in protectedKeys) continue
            val incoming = source.opt(key)
            val existing = target.opt(key)
            when {
                incoming is JSONObject && existing is JSONObject -> {
                    val nested = JSONObject(existing.toString())
                    deepMerge(nested, incoming, emptySet())
                    target.put(key, nested)
                }
                incoming is JSONObject -> target.put(key, JSONObject(incoming.toString()))
                incoming is JSONArray -> target.put(key, JSONArray(incoming.toString()))
                else -> target.put(key, incoming)
            }
        }
    }
}

object AiEndpoints {
    private val VERSIONED_API_SUFFIX = Regex(".*/v\\d+(?:beta|alpha)?(?:/openai)?$", RegexOption.IGNORE_CASE)
    private val ENDPOINT_SUFFIXES = listOf("/chat/completions", "/responses", "/messages")

    fun chatCompletionsUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return if (clean.endsWith("/chat/completions", ignoreCase = true)) clean else "$clean/chat/completions"
    }

    fun responsesUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return if (clean.endsWith("/responses", ignoreCase = true)) clean else "$clean/responses"
    }

    fun anthropicMessagesUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith("/messages", ignoreCase = true) -> clean
            clean.endsWith("/v1", ignoreCase = true) -> "$clean/messages"
            else -> "$clean/v1/messages"
        }
    }

    fun modelsUrl(profile: AiProviderProfile): String {
        val clean = profile.baseUrl.trim().trimEnd('/')
        val preset = AiProviderPresets.byId(profile.presetId)
        val parsed = clean.toHttpUrlOrNull()
        val presetEndpoint = preset.modelsEndpoint
        if (presetEndpoint != null) {
            val presetBase = preset.baseUrl.trimEnd('/')
            val presetHost = presetBase.toHttpUrlOrNull()?.host
            val sameInferenceGo = parsed != null && presetHost != null &&
                parsed.host.equals(presetHost, ignoreCase = true) &&
                parsed.encodedPath.startsWith("/inference/go")
            if (clean.equals(presetBase, ignoreCase = true) || sameInferenceGo) {
                return presetEndpoint
            }
        }
        if (parsed != null && isOpenCodeHost(parsed.host) && parsed.encodedPath.startsWith("/inference/go")) {
            return "https://opencode.ai/inference/go/v1/models"
        }
        val stripped = stripEndpointSuffix(clean)
        return when {
            stripped.endsWith("/models", ignoreCase = true) -> stripped
            stripped.endsWith("/openai", ignoreCase = true) -> "$stripped/models"
            VERSIONED_API_SUFFIX.matches(stripped) -> "$stripped/models"
            else -> "$stripped/v1/models"
        }
    }

    fun isOpenCodeEndpoint(profile: AiProviderProfile): Boolean {
        if (AiProviderPresets.byId(profile.presetId).isOpenCode) return true
        val host = profile.baseUrl.trim().toHttpUrlOrNull()?.host ?: return false
        return isOpenCodeHost(host)
    }

    private fun isOpenCodeHost(host: String): Boolean =
        host.equals("opencode.ai", ignoreCase = true) || host.endsWith(".opencode.ai", ignoreCase = true)

    private fun stripEndpointSuffix(url: String): String {
        for (suffix in ENDPOINT_SUFFIXES) {
            if (url.endsWith(suffix, ignoreCase = true)) {
                return url.dropLast(suffix.length).trimEnd('/')
            }
        }
        return url
    }
}

class AiProviderVault(
    val activeId: String? = null,
    val activeChangedAt: Long = 0L,
    private val records: List<AiProviderProfile> = emptyList(),
    val fastBinding: AiRoleBinding? = null,
    val fastChangedAt: Long = 0L,
    val smartBinding: AiRoleBinding? = null,
    val smartChangedAt: Long = 0L,
) {
    val profiles: List<AiProviderProfile> = records
        .filter { it.deletedAt == null }
        .sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id }))

    val activeProfile: AiProviderProfile? =
        profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    fun resolveProfile(role: AiModelRole): AiProviderProfile? {
        val binding = when (role) {
            AiModelRole.Default -> return activeProfile
            AiModelRole.Fast -> fastBinding
            AiModelRole.Smart -> smartBinding
        } ?: return activeProfile
        val profile = profiles.firstOrNull { it.id == binding.profileId } ?: return activeProfile
        val overrideModel = binding.modelOverride.trim()
        return if (overrideModel.isEmpty()) profile else profile.copy(model = overrideModel)
    }

    fun allRecords(): List<AiProviderProfile> = records.sortedBy { it.id }

    fun upsert(profile: AiProviderProfile, selectActive: Boolean = false): AiProviderVault {
        val prev = records.firstOrNull { it.id == profile.id }
        val ts = nextTimestamp(prev?.let(::recordTimestamp) ?: 0L)
        val saved = profile.copy(updatedAt = maxOf(profile.updatedAt, ts), deletedAt = null)
        val nextRecords = records.filterNot { it.id == saved.id } + saved
        val changeActive = selectActive || activeProfile == null
        return AiProviderVault(
            activeId = if (changeActive) saved.id else activeId,
            activeChangedAt = if (changeActive) nextTimestamp(activeChangedAt) else activeChangedAt,
            records = nextRecords,
            fastBinding = fastBinding,
            fastChangedAt = fastChangedAt,
            smartBinding = smartBinding,
            smartChangedAt = smartChangedAt,
        )
    }

    fun delete(id: String): AiProviderVault {
        val prev = records.firstOrNull { it.id == id } ?: return this
        if (prev.deletedAt != null) return this
        val deletedAt = nextTimestamp(recordTimestamp(prev))
        val tombstone = prev.copy(
            apiKey = "",
            extraParamsJson = "",
            supportsVision = null,
            updatedAt = deletedAt,
            deletedAt = deletedAt,
        )
        val nextRecords = records.filterNot { it.id == id } + tombstone
        val clearFast = fastBinding?.profileId == id
        val clearSmart = smartBinding?.profileId == id
        val nextFastBinding = if (clearFast) null else fastBinding
        val nextFastChangedAt = if (clearFast) nextTimestamp(fastChangedAt) else fastChangedAt
        val nextSmartBinding = if (clearSmart) null else smartBinding
        val nextSmartChangedAt = if (clearSmart) nextTimestamp(smartChangedAt) else smartChangedAt
        return if (activeId == id) {
            val fallback = nextRecords
                .filter { it.deletedAt == null }
                .sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id }))
                .firstOrNull()?.id
            AiProviderVault(
                activeId = fallback,
                activeChangedAt = nextTimestamp(activeChangedAt),
                records = nextRecords,
                fastBinding = nextFastBinding,
                fastChangedAt = nextFastChangedAt,
                smartBinding = nextSmartBinding,
                smartChangedAt = nextSmartChangedAt,
            )
        } else {
            AiProviderVault(
                activeId = activeId,
                activeChangedAt = activeChangedAt,
                records = nextRecords,
                fastBinding = nextFastBinding,
                fastChangedAt = nextFastChangedAt,
                smartBinding = nextSmartBinding,
                smartChangedAt = nextSmartChangedAt,
            )
        }
    }

    fun selectActive(id: String?): AiProviderVault =
        AiProviderVault(
            activeId = id,
            activeChangedAt = nextTimestamp(activeChangedAt),
            records = records,
            fastBinding = fastBinding,
            fastChangedAt = fastChangedAt,
            smartBinding = smartBinding,
            smartChangedAt = smartChangedAt,
        )

    fun selectRoleBinding(role: AiModelRole, binding: AiRoleBinding?): AiProviderVault {
        val normalized = binding?.let {
            val trimmedId = it.profileId.trim()
            if (trimmedId.isEmpty()) null else AiRoleBinding(trimmedId, it.modelOverride.trim())
        }
        return when (role) {
            AiModelRole.Default -> selectActive(normalized?.profileId)
            AiModelRole.Fast -> AiProviderVault(
                activeId = activeId,
                activeChangedAt = activeChangedAt,
                records = records,
                fastBinding = normalized,
                fastChangedAt = nextTimestamp(fastChangedAt),
                smartBinding = smartBinding,
                smartChangedAt = smartChangedAt,
            )
            AiModelRole.Smart -> AiProviderVault(
                activeId = activeId,
                activeChangedAt = activeChangedAt,
                records = records,
                fastBinding = fastBinding,
                fastChangedAt = fastChangedAt,
                smartBinding = normalized,
                smartChangedAt = nextTimestamp(smartChangedAt),
            )
        }
    }

    fun merge(other: AiProviderVault): AiProviderVault {
        val active = maxOf(
            activeId to activeChangedAt,
            other.activeId to other.activeChangedAt,
            compareBy<Pair<String?, Long>>({ it.second }, { it.first != null }, { it.first.orEmpty() }),
        )
        val bindingOrder = compareBy<Pair<AiRoleBinding?, Long>>(
            { it.second },
            { it.first != null },
            { it.first?.profileId.orEmpty() },
            { it.first?.modelOverride.orEmpty() },
        )
        val fast = maxOf(fastBinding to fastChangedAt, other.fastBinding to other.fastChangedAt, bindingOrder)
        val smart = maxOf(smartBinding to smartChangedAt, other.smartBinding to other.smartChangedAt, bindingOrder)
        val merged = (records + other.records).groupBy { it.id }.values.map { versions ->
            versions.maxWith(
                compareBy<AiProviderProfile>(
                    ::recordTimestamp,
                    { it.deletedAt != null },
                    { it.name },
                    { it.presetId },
                    { it.protocol.wireId },
                    { it.baseUrl },
                    { it.model },
                    { it.apiKey },
                    { it.extraParamsJson },
                    {
                        when (it.supportsVision) {
                            true -> 2
                            false -> 1
                            null -> 0
                        }
                    },
                ),
            )
        }
        return AiProviderVault(
            activeId = active.first,
            activeChangedAt = active.second,
            records = merged,
            fastBinding = fast.first,
            fastChangedAt = fast.second,
            smartBinding = smart.first,
            smartChangedAt = smart.second,
        )
    }

    fun encode(): String {
        val rows = JSONArray()
        for (item in records.sortedBy { it.id }) {
            rows.put(
                JSONObject()
                    .put("id", item.id)
                    .put("presetId", item.presetId)
                    .put("name", item.name)
                    .put("protocol", item.protocol.wireId)
                    .put("baseUrl", item.baseUrl)
                    .put("apiKey", item.apiKey)
                    .put("model", item.model)
                    .put("extraParamsJson", item.extraParamsJson)
                    .put("supportsVision", item.supportsVision ?: JSONObject.NULL)
                    .put("updatedAt", item.updatedAt)
                    .put("deletedAt", item.deletedAt ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("activeId", activeId ?: JSONObject.NULL)
            .put("activeChangedAt", activeChangedAt)
            .put("fastBinding", encodeBinding(fastBinding))
            .put("fastChangedAt", fastChangedAt)
            .put("smartBinding", encodeBinding(smartBinding))
            .put("smartChangedAt", smartChangedAt)
            .put("records", rows)
            .toString()
    }

    companion object {
        private fun nextTimestamp(previous: Long): Long = maxOf(System.currentTimeMillis(), previous + 1)

        private fun recordTimestamp(record: AiProviderProfile): Long = maxOf(record.updatedAt, record.deletedAt ?: 0L)

        private fun encodeBinding(binding: AiRoleBinding?): Any =
            if (binding == null) JSONObject.NULL
            else JSONObject()
                .put("profileId", binding.profileId)
                .put("modelOverride", binding.modelOverride)

        private fun decodeBinding(json: JSONObject, key: String): AiRoleBinding? {
            val obj = json.optJSONObject(key) ?: return null
            val profileId = obj.optString("profileId", "").trim()
            if (profileId.isEmpty()) return null
            return AiRoleBinding(
                profileId = profileId,
                modelOverride = obj.optString("modelOverride", "").trim(),
            )
        }

        fun decode(text: String): AiProviderVault {
            val json = JSONObject(text)
            val rows = json.getJSONArray("records")
            val activeId = if (json.isNull("activeId")) null else json.getString("activeId")
            val records = List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                AiProviderProfile(
                    id = row.getString("id"),
                    presetId = row.optString("presetId", "custom"),
                    name = row.getString("name"),
                    protocol = AiApiProtocol.fromWireId(row.optString("protocol")),
                    baseUrl = row.getString("baseUrl"),
                    apiKey = row.optString("apiKey", ""),
                    model = row.optString("model", ""),
                    extraParamsJson = row.optString("extraParamsJson", ""),
                    supportsVision = if (!row.has("supportsVision") || row.isNull("supportsVision")) {
                        null
                    } else {
                        row.optBoolean("supportsVision")
                    },
                    updatedAt = row.getLong("updatedAt"),
                    deletedAt = if (row.isNull("deletedAt")) null else row.getLong("deletedAt"),
                )
            }
            return AiProviderVault(
                activeId = activeId,
                activeChangedAt = json.optLong("activeChangedAt", 0L),
                records = records,
                fastBinding = decodeBinding(json, "fastBinding"),
                fastChangedAt = json.optLong("fastChangedAt", 0L),
                smartBinding = decodeBinding(json, "smartBinding"),
                smartChangedAt = json.optLong("smartChangedAt", 0L),
            )
        }
    }
}

class SealedAiVault private constructor(val salt: String, private val payload: String) {
    fun encode(): String = JSONObject().put("v", 1).put("salt", salt)
        .put("data", payload).toString().also {
            if (it.length > MAX_BYTES) throw VaultException(VaultError.VaultTooLarge)
        }

    fun open(account: String, key: ByteArray): AiProviderVault {
        val bytes = Base64.getDecoder().decode(payload)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(header(account, salt))
        return AiProviderVault.decode(cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString())
    }

    companion object {
        // Android CursorWindow 需要容纳完整的本机密文记录及设备密钥封装。
        const val MAX_BYTES = SealedVault.MAX_BYTES

        private fun header(account: String, salt: String) =
            "yuuka-ai:v1:$account:$salt".encodeToByteArray()

        fun seal(account: String, salt: String, key: ByteArray, vault: AiProviderVault): SealedAiVault {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            cipher.updateAAD(header(account, salt))
            val bytes = cipher.iv + cipher.doFinal(vault.encode().encodeToByteArray())
            return SealedAiVault(salt, Base64.getEncoder().encodeToString(bytes))
        }

        fun decode(text: String): SealedAiVault {
            val json = JSONObject(text)
            require(json.getInt("v") == 1)
            val salt = json.getString("salt")
            val data = json.getString("data")
            require(Base64.getDecoder().decode(salt).size == 16 && Base64.getDecoder().decode(data).size > 28)
            return SealedAiVault(salt, data)
        }
    }
}
