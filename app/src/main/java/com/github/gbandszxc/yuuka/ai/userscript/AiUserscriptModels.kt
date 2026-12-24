package com.github.gbandszxc.yuuka.ai.userscript

import com.github.gbandszxc.yuuka.ai.AgentImageAttachment
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser

data class UserscriptDraftState(
    val sourceCode: String,
    val metadata: UserscriptMetadata,
    val summary: String = "",
    val replacingScriptId: String? = null,
    val verified: Boolean = false,
    val verifyReport: String? = null,
    val installedVersionLabel: String? = null,
)

data class UserscriptChatSessionState(
    val tabId: String,
    val sessionId: String,
    val messages: List<AgentMessage> = emptyList(),
    val running: Boolean = false,
    val attachedElementLabel: String? = null,
    val attachedElementSelector: String? = null,
    val pendingImages: List<AgentImageAttachment> = emptyList(),
    val targetRepairScriptId: String? = null,
    val targetRepairScriptName: String? = null,
    val lastInjectedRepairScriptId: String? = null,
    val draft: UserscriptDraftState? = null,
    val editableCode: String = "",
    val totalUsage: AiUsage = AiUsage(),
    val lastPageUrl: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val title: String = "",
) {
    val displayTitle: String
        get() = title.ifBlank {
            messages.firstOrNull { it is AgentMessage.User }
                ?.let { (it as AgentMessage.User).text.trim().lineSequence().firstOrNull().orEmpty() }
                .orEmpty()
        }

    val turnCount: Int
        get() = messages.count { it is AgentMessage.User }
}

data class TabUserscriptAiState(
    val tabId: String,
    val activeSessionId: String,
    val sessions: List<UserscriptChatSessionState>,
    val previewActive: Boolean = false,
    val previewSessionId: String? = null,
    val previewScriptName: String? = null,
    val previewError: String? = null,
) {
    val activeSession: UserscriptChatSessionState
        get() = sessions.firstOrNull { it.sessionId == activeSessionId } ?: sessions.last()

    val historySessions: List<UserscriptChatSessionState>
        get() = sessions.filter { it.messages.isNotEmpty() || it.draft != null }
            .sortedByDescending { it.updatedAt }

    val hasOtherSavedSessions: Boolean
        get() = historySessions.any { it.sessionId != activeSession.sessionId }

    fun finalizeSessionStopped(sessionId: String): TabUserscriptAiState =
        updateSession(sessionId) { session ->
            val settled = session.messages.map { msg ->
                if (msg is AgentMessage.Assistant && msg.isStreaming) msg.copy(isStreaming = false) else msg
            }
            session.copy(running = false, messages = settled)
        }

    fun evictedSessionIdsForNewSession(): List<String> {
        val current = activeSession
        if (current.messages.isEmpty() && !current.running && current.pendingImages.isEmpty() && current.draft == null) {
            return emptyList()
        }
        val kept = sessions.filter {
            it.sessionId == current.sessionId || it.messages.isNotEmpty() || it.draft != null
        }
        if (kept.size < MAX_SESSIONS_PER_TAB) return emptyList()
        val evictCount = kept.size - MAX_SESSIONS_PER_TAB + 1
        return kept.sortedBy { it.updatedAt }.take(evictCount).map { it.sessionId }
    }

    fun startNewSession(newSessionId: String, now: Long): TabUserscriptAiState {
        val current = activeSession
        if (current.messages.isEmpty() && !current.running && current.pendingImages.isEmpty() && current.draft == null) {
            return this
        }
        val stopped = finalizeSessionStopped(current.sessionId)
        val kept = stopped.sessions.filter {
            it.sessionId == current.sessionId || it.messages.isNotEmpty() || it.draft != null
        }
        val trimmed = if (kept.size >= MAX_SESSIONS_PER_TAB) {
            val evictCount = kept.size - MAX_SESSIONS_PER_TAB + 1
            val toEvict = kept.sortedBy { it.updatedAt }.take(evictCount).mapTo(HashSet()) { it.sessionId }
            kept.filterNot { it.sessionId in toEvict }
        } else {
            kept
        }
        val fresh = UserscriptChatSessionState(
            tabId = tabId,
            sessionId = newSessionId,
            createdAt = now,
            updatedAt = now,
        )
        return copy(activeSessionId = newSessionId, sessions = trimmed + fresh)
    }

    fun selectSession(targetSessionId: String): TabUserscriptAiState {
        if (sessions.none { it.sessionId == targetSessionId }) return this
        val kept = sessions.filter {
            it.sessionId == targetSessionId || it.messages.isNotEmpty() || it.running || it.draft != null
        }
        return copy(activeSessionId = targetSessionId, sessions = kept)
    }

    fun deleteSession(targetSessionId: String, fallbackSessionId: String, now: Long): TabUserscriptAiState? {
        val remaining = sessions.filterNot { it.sessionId == targetSessionId }
        if (remaining.isEmpty()) return null
        val clearPreview = previewSessionId == targetSessionId
        val nextActiveId = if (activeSessionId == targetSessionId) {
            remaining.maxByOrNull { it.updatedAt }?.sessionId ?: fallbackSessionId
        } else {
            activeSessionId
        }
        return copy(
            activeSessionId = nextActiveId,
            sessions = remaining,
            previewActive = if (clearPreview) false else previewActive,
            previewSessionId = if (clearPreview) null else previewSessionId,
            previewScriptName = if (clearPreview) null else previewScriptName,
            previewError = if (clearPreview) null else previewError,
        )
    }

    fun updateSession(
        sessionId: String,
        transform: (UserscriptChatSessionState) -> UserscriptChatSessionState,
    ): TabUserscriptAiState {
        val index = sessions.indexOfFirst { it.sessionId == sessionId }
        if (index < 0) return this
        val updated = transform(sessions[index])
        if (updated === sessions[index]) return this
        val next = sessions.toMutableList()
        next[index] = updated
        return copy(sessions = next)
    }

    companion object {
        const val MAX_SESSIONS_PER_TAB = 20

        fun initial(tabId: String, sessionId: String, now: Long = System.currentTimeMillis()): TabUserscriptAiState {
            val session = UserscriptChatSessionState(
                tabId = tabId,
                sessionId = sessionId,
                createdAt = now,
                updatedAt = now,
            )
            return TabUserscriptAiState(
                tabId = tabId,
                activeSessionId = sessionId,
                sessions = listOf(session),
            )
        }
    }
}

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

    fun extractBodyForPreview(sourceCode: String): String =
        extractBodyAfterHeader(sourceCode).trim()

    fun stripMetadataForPreview(sourceCode: String): String {
        val body = extractBodyForPreview(sourceCode)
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
