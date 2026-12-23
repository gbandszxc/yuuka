package com.github.gbandszxc.yuuka.ai.userscript

import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser

enum class AiUserscriptMode(val wireId: String) {
    Create("create"),
    Repair("repair"),
}

data class GeneratedUserscriptDraft(
    val sourceCode: String,
    val metadata: UserscriptMetadata,
    val summary: String,
    val replacingScriptId: String? = null,
)

data class TabUserscriptAiState(
    val tabId: String,
    val url: String = "",
    val mode: AiUserscriptMode = AiUserscriptMode.Create,
    val prompt: String = "",
    val selectedRepairScriptId: String? = null,
    val isRunning: Boolean = false,
    val statusMessage: String = "",
    val draft: GeneratedUserscriptDraft? = null,
    val editableCode: String = "",
    val previewed: Boolean = false,
    val previewResult: String? = null,
    val installedMessage: String? = null,
    val error: String? = null,
    val usage: AiUsage? = null,
)

object UserscriptCodeExtractor {
    private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>")
    private val FENCE_BLOCK_REGEX = Regex("(?s)```[^\\r\\n]*\\r?\\n(.*?)```")
    private val HEADER_START_REGEX = Regex("(?m)^\\s*//\\s*==UserScript==\\s*$")
    private val HEADER_END_REGEX = Regex("(?m)^\\s*//\\s*==/UserScript==\\s*$")
    private val LINE_HEADER_START_REGEX = Regex("^\\s*//\\s*==UserScript==\\s*$")
    private val LINE_HEADER_END_REGEX = Regex("^\\s*//\\s*==/UserScript==\\s*$")
    private val META_TAG_REGEX = Regex("^\\s*//\\s*@([^\\s]+)(?:\\s+(.*))?$")
    private val VERSION_CORE_REGEX = Regex("^[vV]?(\\d+(?:\\.\\d+)*)(?:[-+].*)?$")
    private val BLANK_LINES_REGEX = Regex("\\n{3,}")
    private val SUMMARY_MAX_CHARS = 240

    fun extractSource(raw: String): String? {
        val cleaned = normalizeText(THINK_BLOCK_REGEX.replace(raw, ""))
        if (cleaned.isBlank()) return null

        for (match in FENCE_BLOCK_REGEX.findAll(cleaned)) {
            val body = match.groupValues[1].trim()
            if (hasHeaderBlock(body)) return body
        }

        val startMatch = HEADER_START_REGEX.find(cleaned) ?: return null
        val endMatch = HEADER_END_REGEX.find(cleaned, startIndex = startMatch.range.last + 1) ?: return null
        if (endMatch.range.first <= startMatch.range.first) return null
        return cleaned.substring(startMatch.range.first).trim()
    }

    fun extractSummary(raw: String): String {
        val withoutThink = normalizeText(THINK_BLOCK_REGEX.replace(raw, ""))
        val hasFence = FENCE_BLOCK_REGEX.containsMatchIn(withoutThink)
        val prose = if (hasFence) {
            FENCE_BLOCK_REGEX.replace(withoutThink, "\n")
        } else {
            val headerStart = HEADER_START_REGEX.find(withoutThink)
            if (headerStart != null) withoutThink.substring(0, headerStart.range.first) else withoutThink
        }
        val collapsed = BLANK_LINES_REGEX.replace(
            prose.lines().joinToString("\n") { it.trim() },
            "\n\n",
        ).trim()
        if (collapsed.length <= SUMMARY_MAX_CHARS) return collapsed
        return collapsed.take(SUMMARY_MAX_CHARS - 1).trimEnd() + "…"
    }

    fun stripMetadataForPreview(sourceCode: String): String {
        val body = extractBodyAfterHeader(sourceCode).trim()
        if (body.isEmpty()) return ""
        return "(function() {\n$body\n})()"
    }

    fun bumpPatchVersion(version: String): String {
        val trimmed = version.trim()
        val core = VERSION_CORE_REGEX.matchEntire(trimmed)?.groupValues?.get(1) ?: return "1.0.1"
        val parts = core.split('.')
        return when (parts.size) {
            1 -> "${parts[0]}.0.1"
            2 -> "${parts[0]}.${parts[1]}.1"
            else -> {
                val last = parts.last().toBigIntegerOrNull() ?: return "1.0.1"
                (parts.dropLast(1) + (last + java.math.BigInteger.ONE).toString()).joinToString(".")
            }
        }
    }

    fun ensureRepairIdentity(sourceCode: String, existing: UserscriptMetadata): String {
        val candidate = UserscriptMetadataParser.parse(sourceCode) ?: return sourceCode
        val normalized = normalizeText(sourceCode)
        val lines = normalized.split('\n').toMutableList()
        val startIdx = lines.indexOfFirst { LINE_HEADER_START_REGEX.matches(it) }
        val endIdx = if (startIdx >= 0) {
            (startIdx + 1 until lines.size).firstOrNull { LINE_HEADER_END_REGEX.matches(lines[it]) } ?: -1
        } else {
            -1
        }
        if (startIdx < 0 || endIdx < 0) return sourceCode

        val targetVersion = if (UserscriptMetadataParser.compareVersions(candidate.version, existing.version) > 0) {
            candidate.version
        } else {
            bumpPatchVersion(existing.version)
        }

        val nameLine = "// @name         ${existing.name}"
        val namespaceLine = if (existing.namespace.isNotBlank()) "// @namespace    ${existing.namespace}" else null
        val versionLine = "// @version      $targetVersion"

        val headerContent = mutableListOf<String>()
        var wroteName = false
        var wroteNamespace = false
        var wroteVersion = false

        for (i in (startIdx + 1) until endIdx) {
            val line = lines[i]
            val key = META_TAG_REGEX.matchEntire(line)?.groupValues?.get(1)?.lowercase()
            when (key) {
                "name" -> {
                    if (!wroteName) {
                        headerContent.add(nameLine)
                        wroteName = true
                    }
                }
                "namespace" -> {
                    if (namespaceLine != null && !wroteNamespace) {
                        headerContent.add(namespaceLine)
                        wroteNamespace = true
                    }
                }
                "version" -> {
                    if (!wroteVersion) {
                        headerContent.add(versionLine)
                        wroteVersion = true
                    }
                }
                else -> headerContent.add(line)
            }
        }

        var insertPos = 0
        if (!wroteName) {
            headerContent.add(insertPos, nameLine)
            insertPos++
        } else {
            insertPos = headerContent.indexOfFirst { it == nameLine } + 1
        }
        if (namespaceLine != null && !wroteNamespace) {
            headerContent.add(insertPos, namespaceLine)
            insertPos++
        }
        if (!wroteVersion) {
            headerContent.add(insertPos, versionLine)
        }

        val rebuilt = buildList(lines.size + 4) {
            addAll(lines.subList(0, startIdx + 1))
            addAll(headerContent)
            addAll(lines.subList(endIdx, lines.size))
        }
        return rebuilt.joinToString("\n")
    }

    fun validate(sourceCode: String): Result<UserscriptMetadata> = runCatching {
        val metadata = UserscriptMetadataParser.parse(sourceCode)
            ?: throw IllegalArgumentException("Missing Tampermonkey metadata header")
        val body = extractBodyAfterHeader(sourceCode)
        if (!hasExecutableCode(body)) {
            throw IllegalArgumentException("Userscript body is empty")
        }
        metadata
    }

    private fun normalizeText(raw: String): String =
        raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')

    private fun hasHeaderBlock(text: String): Boolean {
        val start = HEADER_START_REGEX.find(text) ?: return false
        val end = HEADER_END_REGEX.find(text, startIndex = start.range.last + 1) ?: return false
        return end.range.first > start.range.first
    }

    private fun extractBodyAfterHeader(sourceCode: String): String {
        val normalized = normalizeText(sourceCode)
        val start = HEADER_START_REGEX.find(normalized)
        val end = if (start != null) {
            HEADER_END_REGEX.find(normalized, startIndex = start.range.last + 1)
        } else {
            HEADER_END_REGEX.find(normalized)
        }
        return if (end != null) normalized.substring(end.range.last + 1) else normalized
    }

    private fun hasExecutableCode(body: String): Boolean {
        var i = 0
        val n = body.length
        while (i < n) {
            val ch = body[i]
            val next = if (i + 1 < n) body[i + 1] else '\u0000'
            when {
                ch.isWhitespace() -> i++
                ch == '/' && next == '/' -> {
                    val nl = body.indexOf('\n', i + 2)
                    i = if (nl < 0) n else nl + 1
                }
                ch == '/' && next == '*' -> {
                    val close = body.indexOf("*/", i + 2)
                    if (close < 0) return false
                    i = close + 2
                }
                else -> return true
            }
        }
        return false
    }
}
