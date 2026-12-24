package com.github.gbandszxc.yuuka.ai

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object AiModelCapabilities {
    private val remoteHints = ConcurrentHashMap<String, Boolean>()

    private val NON_VISION_PATTERNS = listOf(
        "embed",
        "rerank",
        "tts",
        "whisper",
        "moderation",
        "dall-e",
        "imagen",
        "flux",
        "deepseek-chat",
        "deepseek-reasoner",
        "deepseek-coder",
        "deepseek-r1",
        "deepseek-v2",
        "deepseek-v3",
        "o1-mini",
        "o1-preview",
        "o3-mini",
        "gpt-3.5",
        "qwen-coder",
    )

    private val VISION_PATTERNS = listOf(
        "gpt-4o",
        "chatgpt-4o",
        "gpt-4.1",
        "gpt-4.5",
        "gpt-5",
        "o1",
        "o3",
        "o4",
        "claude-3",
        "claude-4",
        "claude-sonnet",
        "claude-opus",
        "claude-haiku",
        "gemini-1.5",
        "gemini-2",
        "gemini-3",
        "gemini-flash",
        "gemini-pro-vision",
        "qwen-vl",
        "qwen2-vl",
        "qwen2.5-vl",
        "qwen3-vl",
        "qwen3.5",
        "qwen3.8",
        "glm-4v",
        "glm-4.5v",
        "glm-4.6v",
        "glm-5",
        "kimi-vl",
        "kimi-k2.5",
        "kimi-k3",
        "pixtral",
        "llava",
        "internvl",
        "minicpm-v",
        "grok-2-vision",
        "grok-3",
        "grok-4",
        "llama-4",
        "step-1v",
        "doubao-vision",
        "doubao-1-5-vision",
        "yi-vision",
        "vision",
        "-vl",
        "_vl",
    )

    fun recordRemoteHint(modelId: String, supported: Boolean) {
        val key = normalizeModelKey(modelId)
        if (key.isEmpty()) return
        remoteHints[key] = supported
        val raw = modelId.trim().lowercase(Locale.ROOT)
        if (raw.isNotEmpty()) remoteHints[raw] = supported
    }

    fun remoteHint(modelId: String): Boolean? {
        val raw = modelId.trim().lowercase(Locale.ROOT)
        if (raw.isEmpty()) return null
        return remoteHints[raw] ?: remoteHints[normalizeModelKey(modelId)]
    }

    fun clearRemoteHintsForTesting() {
        remoteHints.clear()
    }

    fun supportsVision(modelId: String, explicitOverride: Boolean? = null): Boolean {
        if (explicitOverride != null) return explicitOverride
        remoteHint(modelId)?.let { return it }
        return inferFromModelId(modelId)
    }

    fun inferFromModelId(modelId: String): Boolean {
        val key = normalizeModelKey(modelId)
        if (key.isEmpty()) return false
        if (NON_VISION_PATTERNS.any { key.contains(it) }) return false
        return VISION_PATTERNS.any { key.contains(it) }
    }

    private fun normalizeModelKey(modelId: String): String =
        modelId.trim().lowercase(Locale.ROOT).substringAfterLast('/')
}
