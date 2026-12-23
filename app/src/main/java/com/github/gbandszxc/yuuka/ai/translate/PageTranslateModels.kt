package com.github.gbandszxc.yuuka.ai.translate

import androidx.annotation.StringRes
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiJsonExtractor
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.data.db.TranslationGlossaryEntity
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

enum class TranslateDisplayMode(val wireId: String) {
    Original("original"),
    Bilingual("bilingual"),
    TranslatedOnly("translated"),
}

enum class TranslateStylePreset(val wireId: String) {
    SubtleTint("tint"),
    LeftBar("bar"),
    Underline("underline"),
}

enum class TranslateTargetLang(
    val code: String,
    val englishName: String,
    @param:StringRes val labelRes: Int,
) {
    ZhCn("zh-CN", "Simplified Chinese", R.string.ai_translate_lang_zh_cn),
    En("en", "English", R.string.ai_translate_lang_en),
    Ja("ja", "Japanese", R.string.ai_translate_lang_ja),
    Ko("ko", "Korean", R.string.ai_translate_lang_ko),
    Fr("fr", "French", R.string.ai_translate_lang_fr),
    De("de", "German", R.string.ai_translate_lang_de),
    Es("es", "Spanish", R.string.ai_translate_lang_es),
}

enum class TranslatePhase {
    Idle,
    Pass1,
    Pass2,
    Ready,
    Error,
}

data class TranslationBrief(
    val detectedLang: String = "",
    val domainTone: String = "",
    val glossary: Map<String, String> = emptyMap(),
    val keepOriginal: List<String> = emptyList(),
)

data class TranslateBlockItem(
    val id: String,
    val text: String,
    val hash: String,
    val tagCount: Int = 0,
)

data class TabTranslateState(
    val tabId: String,
    val url: String = "",
    val host: String = "",
    val active: Boolean = false,
    val phase: TranslatePhase = TranslatePhase.Idle,
    val displayMode: TranslateDisplayMode = TranslateDisplayMode.Bilingual,
    val stylePreset: TranslateStylePreset = TranslateStylePreset.LeftBar,
    val targetLang: TranslateTargetLang = TranslateTargetLang.ZhCn,
    val brief: TranslationBrief? = null,
    val userGlossary: List<TranslationGlossaryEntity> = emptyList(),
    val translatedCount: Int = 0,
    val totalCount: Int = 0,
    val usage: AiUsage? = null,
    val error: String? = null,
    val inputTranslating: Boolean = false,
    val lastInputStatus: String? = null,
)

object PageTranslateCodec {
    private val TAG_TOKEN_REGEX = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9_-]*)([^<>]*)>""")
    private val PLACEHOLDER_NAME_REGEX = Regex("""^t(\d+)$""")

    fun normalizeHost(url: String): String {
        val raw = url.trim()
        if (raw.isEmpty()) return ""
        val scheme = raw.substringBefore(':', missingDelimiterValue = "").lowercase(Locale.ROOT)
        if (scheme in setOf("about", "data", "javascript", "blob", "file", "content")) return ""
        val host = runCatching { URI(raw).host }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: run {
                val withoutScheme = if ("://" in raw) raw.substringAfter("://") else raw
                withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
                    .substringAfterLast('@').substringBefore(':')
            }
        return host.trim().lowercase(Locale.ROOT).removePrefix("www.").trimEnd('.')
    }

    fun cacheKey(
        sourceText: String,
        targetLang: String,
        model: String,
        glossaryFingerprint: String,
    ): String = sha256Hex(
        lengthPrefixed("v1", targetLang, model, glossaryFingerprint, sourceText),
    )

    fun glossaryFingerprint(glossary: Map<String, String>): String {
        val sorted = glossary.entries
            .mapNotNull { (k, v) ->
                val ck = k.trim()
                val cv = v.trim()
                if (ck.isEmpty() || cv.isEmpty()) null else ck to cv
            }
            .sortedWith(compareBy({ it.first.lowercase(Locale.ROOT) }, { it.first }, { it.second }))
        val parts = ArrayList<String>(sorted.size * 2)
        for ((k, v) in sorted) {
            parts.add(k)
            parts.add(v)
        }
        return sha256Hex(lengthPrefixed(*parts.toTypedArray())).take(16)
    }

    fun mergeGlossary(
        aiGlossary: Map<String, String>,
        userGlossary: Map<String, String>,
    ): Map<String, String> {
        val cleanedUser = LinkedHashMap<String, String>()
        val userLowerKeys = HashSet<String>()
        for ((k, v) in userGlossary) {
            val ck = k.trim()
            val cv = v.trim()
            if (ck.isEmpty() || cv.isEmpty()) continue
            val lower = ck.lowercase(Locale.ROOT)
            cleanedUser.entries.removeAll { it.key.lowercase(Locale.ROOT) == lower }
            cleanedUser[ck] = cv
            userLowerKeys.add(lower)
        }
        val merged = LinkedHashMap<String, String>()
        for ((k, v) in aiGlossary) {
            val ck = k.trim()
            val cv = v.trim()
            if (ck.isEmpty() || cv.isEmpty()) continue
            if (ck.lowercase(Locale.ROOT) !in userLowerKeys) {
                merged[ck] = cv
            }
        }
        merged.putAll(cleanedUser)
        return merged
    }

    fun parseBriefJson(
        raw: String,
        userGlossary: Map<String, String>,
    ): TranslationBrief {
        val obj = AiJsonExtractor.extractObject(raw)
            ?: return TranslationBrief(glossary = mergeGlossary(emptyMap(), userGlossary))
        val detectedLang = firstNonBlank(obj, "detectedLang", "detected_lang", "lang", "sourceLang", "source_lang")
        val domainTone = firstNonBlank(obj, "domainTone", "domain_tone", "tone", "style")
        val aiGlossary = parseGlossaryNode(obj.opt("glossary"))
        val keepOriginal = parseStringList(obj.optJSONArray("keepOriginal") ?: obj.optJSONArray("keep_original"))
        return TranslationBrief(
            detectedLang = detectedLang,
            domainTone = domainTone,
            glossary = mergeGlossary(aiGlossary, userGlossary),
            keepOriginal = keepOriginal,
        )
    }

    fun parsePass2Items(
        raw: String,
        expectedIds: Set<String>,
    ): Map<String, String> {
        if (expectedIds.isEmpty()) return emptyMap()
        val cleaned = AiJsonExtractor.stripThinkingAndFences(raw)
        val out = LinkedHashMap<String, String>()

        if (cleaned.startsWith('[')) {
            AiJsonExtractor.extractArray(raw)?.let { collectArrayItems(it, expectedIds, out) }
            if (out.isNotEmpty()) return out
        }

        val obj = AiJsonExtractor.extractObject(raw)
        if (obj != null) {
            when (val itemsNode = obj.opt("items")) {
                is JSONArray -> collectArrayItems(itemsNode, expectedIds, out)
            }
            if (out.isEmpty()) {
                when (val trNode = obj.opt("translations")) {
                    is JSONObject -> collectMapItems(trNode, expectedIds, out)
                    is JSONArray -> collectArrayItems(trNode, expectedIds, out)
                }
            }
            if (out.isEmpty()) {
                collectMapItems(obj, expectedIds, out)
            }
            if (out.isNotEmpty()) return out
        }

        AiJsonExtractor.extractArray(raw)?.let { collectArrayItems(it, expectedIds, out) }
        return out
    }

    fun sanitizeInlinePlaceholderResult(translated: String, allowedTagCount: Int): String {
        if (translated.isEmpty() || '<' !in translated) return translated
        val tokens = ArrayList<PlaceholderToken>()
        var cursor = 0
        for (match in TAG_TOKEN_REGEX.findAll(translated)) {
            if (match.range.first > cursor) {
                tokens.add(PlaceholderToken.Text(translated.substring(cursor, match.range.first)))
            }
            val isClosing = match.groupValues[1] == "/"
            val tagName = match.groupValues[2]
            val rest = match.groupValues[3]
            val phMatch = PLACEHOLDER_NAME_REGEX.matchEntire(tagName)
            val index = phMatch?.groupValues?.get(1)?.toIntOrNull()
            if (index != null && index in 0 until allowedTagCount && rest.isBlank()) {
                tokens.add(PlaceholderToken.Tag(index = index, closing = isClosing, raw = match.value))
            }
            cursor = match.range.last + 1
        }
        if (cursor < translated.length) {
            tokens.add(PlaceholderToken.Text(translated.substring(cursor)))
        }

        val keep = BooleanArray(tokens.size) { i -> tokens[i] is PlaceholderToken.Text }
        val openStack = ArrayDeque<Pair<Int, Int>>()
        for (i in tokens.indices) {
            val token = tokens[i] as? PlaceholderToken.Tag ?: continue
            if (!token.closing) {
                openStack.addLast(i to token.index)
            } else {
                val matchPos = openStack.indexOfLast { it.second == token.index }
                if (matchPos >= 0) {
                    while (openStack.size - 1 > matchPos) {
                        openStack.removeLast()
                    }
                    val (openIdx, _) = openStack.removeLast()
                    keep[openIdx] = true
                    keep[i] = true
                }
            }
        }

        val result = StringBuilder(translated.length)
        for (i in tokens.indices) {
            if (!keep[i]) continue
            when (val token = tokens[i]) {
                is PlaceholderToken.Text -> result.append(token.value)
                is PlaceholderToken.Tag -> result.append(token.raw)
            }
        }
        return result.toString()
    }

    fun buildPass1Prompt(
        sampleJson: String,
        targetLang: TranslateTargetLang,
        userGlossary: Map<String, String>,
    ): Pair<String, String> {
        val system = buildString {
            append("You are an expert translation editor. Analyze the web page sample and prepare a compact translation brief for ")
            append(targetLang.englishName)
            append(" (")
            append(targetLang.code)
            append("). Return strict JSON only with no markdown fences or extra text: ")
            append("""{"detectedLang":"ISO code","domainTone":"concise tone/register","glossary":{"source term":"target term"},"keepOriginal":["brands/code/symbols"]}.""")
            append(" Include up to 20 high-value domain terms or proper nouns that need consistent translation.")
            append(" Preserve any user glossary mappings exactly.")
        }
        val userPayload = JSONObject()
            .put("targetLang", targetLang.code)
            .put("targetLanguage", targetLang.englishName)
            .put("userGlossary", JSONObject(userGlossary))
            .put("sample", runCatching { JSONObject(sampleJson) }.getOrElse { sampleJson })
            .toString()
        return system to userPayload
    }

    fun buildPass2Prompt(
        brief: TranslationBrief,
        targetLang: TranslateTargetLang,
        blocks: List<TranslateBlockItem>,
    ): Pair<String, String> {
        val system = buildString {
            append("Translate every block text into natural, accurate ")
            append(targetLang.englishName)
            append(" (")
            append(targetLang.code)
            append("). Follow the brief tone, glossary, and keepOriginal list strictly.")
            append(" Preserve exact <tN>...</tN> placeholder tags around corresponding translated phrases;")
            append(" never introduce HTML tags, rename IDs, or omit placeholders.")
            append(" Return strict JSON only: ")
            append("""{"items":[{"id":"...","text":"..."}]}.""")
        }
        val blockArray = JSONArray()
        for (block in blocks) {
            blockArray.put(JSONObject().put("id", block.id).put("text", block.text))
        }
        val userPayload = JSONObject()
            .put("targetLang", targetLang.code)
            .put("detectedLang", brief.detectedLang)
            .put("domainTone", brief.domainTone)
            .put("glossary", JSONObject(brief.glossary))
            .put("keepOriginal", JSONArray(brief.keepOriginal))
            .put("blocks", blockArray)
            .toString()
        return system to userPayload
    }

    fun decodeJsString(raw: String?): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return runCatching {
            when (val value = JSONTokener(trimmed).nextValue()) {
                is String -> value
                JSONObject.NULL -> null
                else -> trimmed
            }
        }.getOrNull()
    }

    fun decodeJsObject(raw: String?): JSONObject? {
        val decoded = decodeJsString(raw)?.trim().orEmpty()
        if (decoded.isEmpty() || !decoded.startsWith('{')) return null
        return runCatching { JSONObject(decoded) }.getOrNull()
    }

    private fun parseGlossaryNode(node: Any?): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (!node.isNull(key)) {
                        val value = node.optString(key, "").trim()
                        if (key.isNotBlank() && value.isNotEmpty()) map[key.trim()] = value
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val item = node.optJSONObject(i) ?: continue
                    val src = firstNonBlank(item, "source", "src", "term", "from")
                    val dst = firstNonBlank(item, "target", "dst", "translation", "to")
                    if (src.isNotEmpty() && dst.isNotEmpty()) map[src] = dst
                }
            }
        }
        return map
    }

    private fun parseStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val seen = LinkedHashSet<String>()
        for (i in 0 until array.length()) {
            if (array.isNull(i)) continue
            val value = array.optString(i, "").trim()
            if (value.isNotEmpty()) seen.add(value)
        }
        return seen.toList()
    }

    private fun collectArrayItems(
        array: JSONArray,
        expectedIds: Set<String>,
        out: MutableMap<String, String>,
    ) {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = if (item.isNull("id")) "" else item.optString("id", "").trim()
            if (id !in expectedIds) continue
            val text = firstNonBlank(item, "text", "translation", "translated")
            if (text.isNotEmpty()) out[id] = text
        }
    }

    private fun collectMapItems(
        obj: JSONObject,
        expectedIds: Set<String>,
        out: MutableMap<String, String>,
    ) {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in expectedIds || obj.isNull(key)) continue
            val value = obj.opt(key)
            if (value is String) {
                val trimmed = value.trim()
                if (trimmed.isNotEmpty()) out[key] = trimmed
            }
        }
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (obj.isNull(key)) continue
            val value = obj.optString(key, "").trim()
            if (value.isNotEmpty()) return value
        }
        return ""
    }

    private fun lengthPrefixed(vararg parts: String): String =
        parts.joinToString("|") { "${it.length}:$it" }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val hex = CharArray(digest.size * 2)
        val digits = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }

    private sealed interface PlaceholderToken {
        data class Text(val value: String) : PlaceholderToken
        data class Tag(val index: Int, val closing: Boolean, val raw: String) : PlaceholderToken
    }
}
