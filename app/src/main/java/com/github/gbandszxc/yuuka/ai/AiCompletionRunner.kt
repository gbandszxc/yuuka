package com.github.gbandszxc.yuuka.ai

import org.json.JSONArray
import org.json.JSONObject

data class AiCompletionResult(
    val text: String,
    val reasoning: String,
    val usage: AiUsage?,
)

suspend fun AiStreamTransport.collectCompletion(
    profile: AiProviderProfile,
    sessionId: String,
    systemPrompt: String,
    messages: List<AgentMessage>,
    options: AiRequestOptions = AiRequestOptions(
        enablePromptCache = false,
        cacheKeyPrefix = null,
    ),
    onTextDelta: suspend (String) -> Unit = {},
): AiCompletionResult {
    val text = StringBuilder()
    val reasoning = StringBuilder()
    var usage: AiUsage? = null
    stream(
        profile = profile,
        sessionId = sessionId,
        systemPrompt = systemPrompt,
        tools = emptyList(),
        messages = messages,
        options = options,
    ) { event ->
        when (event) {
            is StreamEvent.TextDelta -> {
                text.append(event.text)
                onTextDelta(event.text)
            }
            is StreamEvent.ReasoningDelta -> reasoning.append(event.text)
            is StreamEvent.Usage -> usage = (usage ?: AiUsage()) + event.usage
            is StreamEvent.ThinkingSignatureDelta,
            is StreamEvent.ToolCallDelta,
            is StreamEvent.Finished,
            -> Unit
        }
    }
    return AiCompletionResult(
        text = text.toString(),
        reasoning = reasoning.toString(),
        usage = usage,
    )
}

object AiJsonExtractor {
    private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>")
    private val OUTER_FENCE_REGEX = Regex("^```(?:[a-zA-Z0-9_-]+\\s)?\\s*([\\s\\S]*?)\\s*```$")

    fun stripThinkingAndFences(raw: String): String {
        val withoutThinking = THINK_BLOCK_REGEX.replace(raw, "").trim()
        val match = OUTER_FENCE_REGEX.matchEntire(withoutThinking)
        return (match?.groupValues?.get(1) ?: withoutThinking).trim()
    }

    fun extractObject(raw: String): JSONObject? {
        val cleaned = stripThinkingAndFences(raw)
        if (cleaned.isEmpty()) return null
        if (cleaned.startsWith('{') && cleaned.endsWith('}')) {
            runCatching { return JSONObject(cleaned) }
        }
        return extractFirstParsed(cleaned, '{', '}') { JSONObject(it) }
    }

    fun extractArray(raw: String): JSONArray? {
        val cleaned = stripThinkingAndFences(raw)
        if (cleaned.isEmpty()) return null
        if (cleaned.startsWith('[') && cleaned.endsWith(']')) {
            runCatching { return JSONArray(cleaned) }
        }
        return extractFirstParsed(cleaned, '[', ']') { JSONArray(it) }
    }

    private fun <T> extractFirstParsed(
        text: String,
        open: Char,
        close: Char,
        parse: (String) -> T,
    ): T? {
        var searchFrom = 0
        while (searchFrom < text.length) {
            val start = text.indexOf(open, startIndex = searchFrom)
            if (start < 0) return null
            val candidate = sliceBalanced(text, start, open, close) ?: run {
                searchFrom = start + 1
                continue
            }
            runCatching { return parse(candidate) }
            searchFrom = start + 1
        }
        return null
    }

    private fun sliceBalanced(text: String, start: Int, open: Char, close: Char): String? {
        var depth = 1
        var inString = false
        var escaped = false
        for (index in start + 1 until text.length) {
            val ch = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return text.substring(start, index + 1)
                }
            }
        }
        return null
    }
}
