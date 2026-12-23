package com.github.gbandszxc.yuuka.ai.autofill

import com.github.gbandszxc.yuuka.ai.AiJsonExtractor
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfile
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

enum class AutofillPrivacyMode(val wireId: String) {
    DesensitizedOnly("desensitized"),
    AllowTextDrafting("drafting"),
}

data class AutofillFieldOption(
    val value: String,
    val text: String,
)

data class ScannedFormField(
    val id: String,
    val tag: String,
    val type: String,
    val name: String,
    val htmlId: String,
    val autocomplete: String,
    val placeholder: String,
    val label: String,
    val sectionHeading: String,
    val currentValueLength: Int,
    val options: List<AutofillFieldOption> = emptyList(),
)

data class AutofillPlaceholderSpec(
    val token: String,
    val label: String,
    val lengthBucket: String,
    val scriptHint: String,
)

data class AutofillProposal(
    val fieldId: String,
    val fieldLabel: String,
    val fieldType: String,
    val proposedValue: String,
    val selected: Boolean = true,
    val sensitive: Boolean = false,
    val sourceToken: String = "",
)

data class TabAutofillState(
    val tabId: String,
    val url: String = "",
    val selectedProfileId: String? = null,
    val privacyMode: AutofillPrivacyMode = AutofillPrivacyMode.DesensitizedOnly,
    val scannedFields: List<ScannedFormField> = emptyList(),
    val proposals: List<AutofillProposal> = emptyList(),
    val isScanning: Boolean = false,
    val isApplying: Boolean = false,
    val appliedCount: Int? = null,
    val usage: AiUsage? = null,
    val error: String? = null,
)

object AutofillDesensitizer {
    private const val MAX_OPTIONS_IN_PROMPT = 40
    private val FORBIDDEN_TYPES = setOf(
        "password",
        "hidden",
        "file",
        "submit",
        "button",
        "image",
        "reset",
    )
    private val FORBIDDEN_AUTOCOMPLETE_TOKENS = setOf(
        "one-time-code",
        "cc-csc",
        "cc-number",
        "cc-exp",
        "cc-exp-month",
        "cc-exp-year",
        "current-password",
        "new-password",
    )
    private val OTP_REGEX = Regex(
        "otp|captcha|verification.?code|verify.?code|one.?time|auth.?code|totp|2fa|验证码|校验码|动态码",
        RegexOption.IGNORE_CASE,
    )
    private val CARD_REGEX = Regex(
        "cvv|cvc|cc-csc|cc-number|card.?number|security.?code|card.?code|cc-exp|expir(?:y|ation)|卡号|安全码|有效期",
        RegexOption.IGNORE_CASE,
    )
    private val SENSITIVE_FIELD_REGEX = Regex(
        "email|e-mail|phone|mobile|tel|addr|street|postal|zip|ssn|id.?card|passport|tax|bank|电话|手机|邮箱|地址|邮编|身份证",
        RegexOption.IGNORE_CASE,
    )
    private val TOKEN_REGEX = Regex("\\{\\{([A-Za-z0-9_]+)\\}\\}")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val NON_ALNUM_REGEX = Regex("[^A-Za-z0-9]+")
    private val KNOWN_COUNTRY_DIAL_PREFIX = Regex("^(?:\\+|00)(?:852|853|886|86|81|82|44|49|33|61|65|1)[\\s\\-().]*")
    private val GENERIC_COUNTRY_DIAL_PREFIX = Regex("^(?:\\+|00)\\d{1,3}[\\s\\-().]+")
    private val CJK_NAME_REGEX = Regex("^[\\u4E00-\\u9FFF]{2,4}$")
    private val SENSITIVE_STANDARD_TOKENS = setOf(
        "{{EMAIL}}",
        "{{PHONE}}",
        "{{ADDR_1}}",
        "{{ADDR_2}}",
        "{{POSTAL}}",
        "{{NOTES}}",
    )
    private val COUNTRY_CODE_MAP = mapOf(
        "china" to "CN",
        "中国" to "CN",
        "cn" to "CN",
        "chn" to "CN",
        "united states" to "US",
        "united states of america" to "US",
        "usa" to "US",
        "us" to "US",
        "美国" to "US",
        "japan" to "JP",
        "日本" to "JP",
        "jp" to "JP",
        "jpn" to "JP",
        "united kingdom" to "GB",
        "uk" to "GB",
        "gb" to "GB",
        "great britain" to "GB",
        "英国" to "GB",
        "south korea" to "KR",
        "korea" to "KR",
        "韩国" to "KR",
        "kr" to "KR",
        "taiwan" to "TW",
        "台湾" to "TW",
        "tw" to "TW",
        "hong kong" to "HK",
        "香港" to "HK",
        "hk" to "HK",
        "singapore" to "SG",
        "新加坡" to "SG",
        "sg" to "SG",
        "canada" to "CA",
        "加拿大" to "CA",
        "ca" to "CA",
        "australia" to "AU",
        "澳大利亚" to "AU",
        "au" to "AU",
        "germany" to "DE",
        "德国" to "DE",
        "de" to "DE",
        "france" to "FR",
        "法国" to "FR",
        "fr" to "FR",
    )

    fun isForbiddenField(
        type: String,
        name: String,
        htmlId: String,
        autocomplete: String,
        placeholder: String,
        label: String,
    ): Boolean {
        val normalizedType = type.trim().lowercase(Locale.ROOT)
        if (normalizedType in FORBIDDEN_TYPES) return true
        val autocompleteTokens = autocomplete
            .trim()
            .lowercase(Locale.ROOT)
            .split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
        if (autocompleteTokens.any { it in FORBIDDEN_AUTOCOMPLETE_TOKENS }) return true
        val haystack = listOf(name, htmlId, autocomplete, placeholder, label).joinToString(" ")
        return OTP_REGEX.containsMatchIn(haystack) || CARD_REGEX.containsMatchIn(haystack)
    }

    fun buildPlaceholderCatalog(profile: AutofillProfile): List<AutofillPlaceholderSpec> {
        val specs = mutableListOf<AutofillPlaceholderSpec>()
        fun addIfPresent(token: String, label: String, value: String) {
            if (value.isBlank()) return
            specs += AutofillPlaceholderSpec(
                token = token,
                label = label,
                lengthBucket = lengthBucketOf(value),
                scriptHint = scriptHintOf(value),
            )
        }

        addIfPresent("{{FULL_NAME}}", "Full name", profile.fullName)
        addIfPresent("{{EMAIL}}", "Email", profile.email)
        addIfPresent("{{PHONE}}", "Phone", profile.phone)
        addIfPresent("{{ORG}}", "Organization", profile.organization)
        addIfPresent("{{JOB_TITLE}}", "Job title", profile.jobTitle)
        addIfPresent("{{ADDR_1}}", "Address line 1", profile.addressLine1)
        addIfPresent("{{ADDR_2}}", "Address line 2", profile.addressLine2)
        addIfPresent("{{CITY}}", "City", profile.city)
        addIfPresent("{{STATE}}", "State / Province", profile.stateProvince)
        addIfPresent("{{POSTAL}}", "Postal code", profile.postalCode)
        addIfPresent("{{COUNTRY}}", "Country / Region", profile.country)
        addIfPresent("{{WEBSITE}}", "Website", profile.website)
        addIfPresent("{{NOTES}}", "Notes", profile.notes)

        for ((token, rawKey) in customTokenMap(profile)) {
            val value = profile.customFields[rawKey].orEmpty()
            addIfPresent(token, rawKey, value)
        }
        return specs
    }

    fun valueForToken(token: String, profile: AutofillProfile): String? {
        val normalized = normalizeToken(token)
        val raw = when (normalized) {
            "{{FULL_NAME}}" -> profile.fullName
            "{{EMAIL}}" -> profile.email
            "{{PHONE}}" -> profile.phone
            "{{ORG}}" -> profile.organization
            "{{JOB_TITLE}}" -> profile.jobTitle
            "{{ADDR_1}}" -> profile.addressLine1
            "{{ADDR_2}}" -> profile.addressLine2
            "{{CITY}}" -> profile.city
            "{{STATE}}" -> profile.stateProvince
            "{{POSTAL}}" -> profile.postalCode
            "{{COUNTRY}}" -> profile.country
            "{{WEBSITE}}" -> profile.website
            "{{NOTES}}" -> profile.notes
            else -> customTokenMap(profile)[normalized]?.let { profile.customFields[it] }.orEmpty()
        }
        return raw.takeIf { it.isNotBlank() }
    }

    fun applyTransform(value: String, transform: String?): String {
        val cleanTransform = transform?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (cleanTransform.isEmpty() || cleanTransform == "null") return value
        return when (cleanTransform) {
            "trim" -> value.trim()
            "uppercase" -> value.uppercase(Locale.ROOT)
            "lowercase" -> value.lowercase(Locale.ROOT)
            "digits_only" -> value.filter { it.isDigit() }
            "strip_country_code" -> stripCountryCode(value)
            "first_name" -> extractFirstName(value)
            "last_name" -> extractLastName(value)
            "country_code_2" -> toCountryCode2(value)
            else -> value
        }
    }

    fun resolveTemplate(
        template: String,
        transform: String?,
        profile: AutofillProfile,
        allowLiteralValues: Boolean,
    ): String? {
        val raw = template.trim()
        if (raw.isEmpty()) return null

        var matchedAnyToken = false
        var hasMissingToken = false
        val replaced = TOKEN_REGEX.replace(raw) { match ->
            val token = "{{${match.groupValues[1].uppercase(Locale.ROOT)}}}"
            val resolved = valueForToken(token, profile)
            if (resolved != null) {
                matchedAnyToken = true
                resolved
            } else {
                hasMissingToken = true
                ""
            }
        }

        if (!allowLiteralValues) {
            if (!matchedAnyToken || hasMissingToken) return null
        }

        val transformed = applyTransform(replaced.trim(), transform).trim()
        return transformed.takeIf { it.isNotBlank() }
    }

    fun buildMatchPrompts(
        fields: List<ScannedFormField>,
        profile: AutofillProfile,
        privacyMode: AutofillPrivacyMode,
    ): Pair<String, String> {
        val safeFields = fields.filterNot {
            isForbiddenField(it.type, it.name, it.htmlId, it.autocomplete, it.placeholder, it.label)
        }
        val fieldsJson = JSONArray()
        for (field in safeFields) {
            val obj = JSONObject()
                .put("id", field.id)
                .put("tag", field.tag)
                .put("type", field.type)
                .put("name", field.name)
                .put("htmlId", field.htmlId)
                .put("autocomplete", field.autocomplete)
                .put("placeholder", field.placeholder)
                .put("label", field.label)
                .put("sectionHeading", field.sectionHeading)
                .put("currentValueLength", field.currentValueLength)
            if (field.options.isNotEmpty()) {
                val optionsArray = JSONArray()
                field.options.take(MAX_OPTIONS_IN_PROMPT).forEach { opt ->
                    optionsArray.put(JSONObject().put("value", opt.value).put("text", opt.text))
                }
                obj.put("options", optionsArray)
            }
            fieldsJson.put(obj)
        }

        val placeholdersJson = JSONArray()
        for (spec in buildPlaceholderCatalog(profile)) {
            placeholdersJson.put(
                JSONObject()
                    .put("token", spec.token)
                    .put("label", spec.label)
                    .put("lengthBucket", spec.lengthBucket)
                    .put("scriptHint", spec.scriptHint),
            )
        }

        val userPayload = JSONObject()
            .put("fields", fieldsJson)
            .put("placeholders", placeholdersJson)

        val systemPrompt = when (privacyMode) {
            AutofillPrivacyMode.DesensitizedOnly -> """
                You map web form fields to desensitized profile placeholder tokens.
                Return ONLY a JSON object: {"matches":[{"fieldId":"...","template":"...","transform":"..."}]}
                Rules:
                - Only match fields from the provided "fields" list using their exact "id".
                - Never output literal personal data. Use ONLY placeholder tokens from "placeholders" (e.g. "{{EMAIL}}") in "template", optionally combined with spaces or punctuation.
                - For <select> fields with "options", you may return the exact option "value" that matches the field semantics when no placeholder token applies.
                - Optional "transform": digits_only, strip_country_code, uppercase, lowercase, trim, first_name, last_name, country_code_2.
                - Skip fields that do not clearly match any available placeholder.
            """.trimIndent()
            AutofillPrivacyMode.AllowTextDrafting -> {
                userPayload.put("profile", buildDraftingProfileJson(profile))
                """
                    You map and draft values for web form fields using the user's profile.
                    Return ONLY a JSON object: {"matches":[{"fieldId":"...","template":"...","transform":"..."}]}
                    Rules:
                    - Only match fields from the provided "fields" list using their exact "id".
                    - Prefer placeholder tokens from "placeholders" for direct profile values, or write concise adapted text (such as open-ended textarea replies or split address lines) using "profile".
                    - For <select> fields with "options", return an exact option "value" from that field's options list.
                    - Optional "transform": digits_only, strip_country_code, uppercase, lowercase, trim, first_name, last_name, country_code_2.
                    - Skip fields you do not have enough information to fill accurately.
                """.trimIndent()
            }
        }

        return systemPrompt to userPayload.toString()
    }

    fun parseProposals(
        rawJson: String,
        fields: List<ScannedFormField>,
        profile: AutofillProfile,
        privacyMode: AutofillPrivacyMode,
    ): List<AutofillProposal> {
        val root = AiJsonExtractor.extractObject(rawJson) ?: return emptyList()
        val array = root.optJSONArray("matches")
            ?: root.optJSONArray("proposals")
            ?: root.optJSONArray("fields")
            ?: return emptyList()
        val safeFieldById = fields
            .filterNot { isForbiddenField(it.type, it.name, it.htmlId, it.autocomplete, it.placeholder, it.label) }
            .associateBy { it.id }
        val allowLiterals = privacyMode == AutofillPrivacyMode.AllowTextDrafting
        val seenIds = HashSet<String>()
        val result = mutableListOf<AutofillProposal>()

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val fieldId = item.optString("fieldId", "").ifBlank { item.optString("id", "") }.trim()
            if (fieldId.isEmpty() || fieldId in seenIds) continue
            val field = safeFieldById[fieldId] ?: continue

            val template = item.optString("template", "").ifBlank { item.optString("value", "") }.trim()
            if (template.isEmpty()) continue
            val transform = if (item.isNull("transform")) null else item.optString("transform", "").trim().takeIf { it.isNotEmpty() }
            val sourceToken = TOKEN_REGEX.find(template)?.let { "{{${it.groupValues[1].uppercase(Locale.ROOT)}}}" }.orEmpty()

            val resolvedValue = if (field.tag.equals("select", ignoreCase = true) && field.options.isNotEmpty()) {
                resolveSelectOptionValue(template, transform, field.options, profile, allowLiterals)
            } else {
                resolveTemplate(template, transform, profile, allowLiterals)
            } ?: continue

            seenIds += fieldId
            result += AutofillProposal(
                fieldId = field.id,
                fieldLabel = fieldDisplayLabel(field),
                fieldType = fieldDisplayType(field),
                proposedValue = resolvedValue,
                selected = true,
                sensitive = isSensitiveProposal(sourceToken, field),
                sourceToken = sourceToken,
            )
        }
        return result
    }

    private fun resolveSelectOptionValue(
        template: String,
        transform: String?,
        options: List<AutofillFieldOption>,
        profile: AutofillProfile,
        allowLiterals: Boolean,
    ): String? {
        val candidate = if (TOKEN_REGEX.containsMatchIn(template)) {
            resolveTemplate(template, transform, profile, allowLiterals) ?: return null
        } else {
            applyTransform(template, transform).trim()
        }
        val exact = options.firstOrNull { it.value == candidate }
            ?: options.firstOrNull { it.value.equals(candidate, ignoreCase = true) }
            ?: options.firstOrNull { it.text.trim().equals(candidate, ignoreCase = true) }
        return exact?.value
    }

    private fun buildDraftingProfileJson(profile: AutofillProfile): JSONObject {
        val json = JSONObject()
        fun putIfPresent(key: String, value: String) {
            if (value.isNotBlank()) json.put(key, value)
        }
        putIfPresent("fullName", profile.fullName)
        putIfPresent("email", profile.email)
        putIfPresent("phone", profile.phone)
        putIfPresent("organization", profile.organization)
        putIfPresent("jobTitle", profile.jobTitle)
        putIfPresent("addressLine1", profile.addressLine1)
        putIfPresent("addressLine2", profile.addressLine2)
        putIfPresent("city", profile.city)
        putIfPresent("stateProvince", profile.stateProvince)
        putIfPresent("postalCode", profile.postalCode)
        putIfPresent("country", profile.country)
        putIfPresent("website", profile.website)
        putIfPresent("notes", profile.notes)
        val nonBlankCustom = profile.customFields.filterValues { it.isNotBlank() }.toSortedMap()
        if (nonBlankCustom.isNotEmpty()) {
            val customJson = JSONObject()
            nonBlankCustom.forEach { (k, v) -> customJson.put(k, v) }
            json.put("customFields", customJson)
        }
        return json
    }

    private fun customTokenMap(profile: AutofillProfile): Map<String, String> {
        val sortedEntries = profile.customFields.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .sortedBy { it.key.lowercase(Locale.ROOT) }
        val result = LinkedHashMap<String, String>(sortedEntries.size)
        for ((key, _) in sortedEntries) {
            val base = NON_ALNUM_REGEX.replace(key.trim(), "_")
                .trim('_')
                .uppercase(Locale.ROOT)
                .ifEmpty { "FIELD" }
            var candidate = "{{CUSTOM_$base}}"
            var suffix = 2
            while (candidate in result) {
                candidate = "{{CUSTOM_${base}_$suffix}}"
                suffix++
            }
            result[candidate] = key
        }
        return result
    }

    private fun normalizeToken(token: String): String {
        val trimmed = token.trim()
        val inner = trimmed.removePrefix("{{").removeSuffix("}}").trim().uppercase(Locale.ROOT)
        return "{{$inner}}"
    }

    private fun lengthBucketOf(value: String): String {
        val len = value.trim().length
        return when {
            len <= 12 -> "short"
            len <= 40 -> "medium"
            else -> "long"
        }
    }

    private fun scriptHintOf(value: String): String {
        var hasCjk = false
        var hasAsciiLetter = false
        for (ch in value) {
            when {
                ch.code in 0x4E00..0x9FFF ||
                    ch.code in 0x3040..0x30FF ||
                    ch.code in 0xAC00..0xD7AF -> hasCjk = true
                ch in 'A'..'Z' || ch in 'a'..'z' -> hasAsciiLetter = true
            }
            if (hasCjk && hasAsciiLetter) return "MIXED"
        }
        return if (hasCjk) "CJK" else "ASCII"
    }

    private fun stripCountryCode(value: String): String {
        val trimmed = value.trim()
        val knownMatch = KNOWN_COUNTRY_DIAL_PREFIX.find(trimmed)
        if (knownMatch != null) {
            val rest = trimmed.substring(knownMatch.range.last + 1).trim()
            if (rest.count { it.isDigit() } >= 6) return rest
        }
        val genericMatch = GENERIC_COUNTRY_DIAL_PREFIX.find(trimmed)
        if (genericMatch != null) {
            val rest = trimmed.substring(genericMatch.range.last + 1).trim()
            if (rest.count { it.isDigit() } >= 6) return rest
        }
        return trimmed
    }

    private fun extractFirstName(value: String): String {
        val trimmed = value.trim()
        val parts = trimmed.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (parts.size >= 2) return parts.first()
        if (CJK_NAME_REGEX.matches(trimmed)) return trimmed.substring(1)
        return trimmed
    }

    private fun extractLastName(value: String): String {
        val trimmed = value.trim()
        val parts = trimmed.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (parts.size >= 2) return parts.last()
        if (CJK_NAME_REGEX.matches(trimmed)) return trimmed.substring(0, 1)
        return ""
    }

    private fun toCountryCode2(value: String): String {
        val trimmed = value.trim()
        val mapped = COUNTRY_CODE_MAP[trimmed.lowercase(Locale.ROOT)]
        if (mapped != null) return mapped
        return if (trimmed.length == 2 && trimmed.all { it in 'A'..'Z' || it in 'a'..'z' }) {
            trimmed.uppercase(Locale.ROOT)
        } else {
            trimmed
        }
    }

    private fun isSensitiveProposal(sourceToken: String, field: ScannedFormField): Boolean {
        if (sourceToken in SENSITIVE_STANDARD_TOKENS || sourceToken.startsWith("{{CUSTOM_")) return true
        val type = field.type.lowercase(Locale.ROOT)
        if (type == "email" || type == "tel") return true
        val haystack = listOf(field.name, field.htmlId, field.autocomplete, field.placeholder, field.label).joinToString(" ")
        return SENSITIVE_FIELD_REGEX.containsMatchIn(haystack)
    }

    private fun fieldDisplayLabel(field: ScannedFormField): String =
        field.label.ifBlank { field.placeholder }.ifBlank { field.name }.ifBlank { field.htmlId }.ifBlank { field.id }

    private fun fieldDisplayType(field: ScannedFormField): String = when {
        field.tag.equals("select", ignoreCase = true) -> "select"
        field.tag.equals("textarea", ignoreCase = true) -> "textarea"
        field.type.isNotBlank() -> field.type.lowercase(Locale.ROOT)
        else -> field.tag.lowercase(Locale.ROOT)
    }
}
