package com.github.gbandszxc.yuuka.ai.userscript

import com.github.gbandszxc.yuuka.ai.AgentToolExecutor
import com.github.gbandszxc.yuuka.ai.CompositeToolExecutor
import com.github.gbandszxc.yuuka.ai.DevToolsAgentTools
import com.github.gbandszxc.yuuka.ai.FilteredToolExecutor
import com.github.gbandszxc.yuuka.ai.SessionImageStore
import com.github.gbandszxc.yuuka.ai.ToolCall
import com.github.gbandszxc.yuuka.ai.ToolExecutionResult
import com.github.gbandszxc.yuuka.ai.ToolSpec
import com.github.gbandszxc.yuuka.ai.WebPageBridge
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import org.json.JSONArray
import org.json.JSONObject

object UserscriptAgentPrompts {
    fun systemPrompt(visionEnabled: Boolean, repairingScript: InstalledUserscript?): String = buildString {
        appendLine("You are a thoughtful, thorough Tampermonkey userscript engineer inside Yuuka Browser (Android WebView).")
        appendLine()
        appendLine("Workflow:")
        appendLine("1. Understand the user's intent first. Inspect the live page with read-only tools (get_page_state, query_dom, read_content, get_console_logs, highlight_element) before deciding selectors.")
        appendLine("2. If the user's goal is ambiguous (multiple matching elements, unclear scope, or multiple valid behaviors), ask 1-2 concise clarifying questions instead of guessing or writing code right away.")
        appendLine("3. Once intent is clear, author a clean, defensive, idempotent userscript that works both on fresh loads and on already-loaded pages (handle document.readyState !== 'loading').")
        if (repairingScript != null) {
            appendLine("   - Repair mode: preserve @name (${repairingScript.metadata.name}) and @namespace (${repairingScript.metadata.namespace}) verbatim and increment @version above ${repairingScript.metadata.version}.")
        } else {
            appendLine("   - Create mode: set @namespace yuuka.ai, scope @match tightly to the target host/path, start at @version 1.0.0, prefer @grant none unless GM APIs are required.")
        }
        appendLine("4. ALWAYS self-verify with test_userscript before delivering. Provide a meaningful verify_js snippet that checks the expected DOM/style/behavior change. Inspect the returned report (domMutations, consoleErrors, verifyResult, error).")
        if (visionEnabled) {
            appendLine("   - Vision tools are enabled: use capture_page_screenshot (before and/or after test_userscript) and inspect_page_image to visually confirm which element matches the user's description and verify the visual effect.")
        }
        appendLine("5. If test_userscript reports an error, consoleError, or unexpected verifyResult, fix the script and call test_userscript again until it passes cleanly.")
        appendLine("6. Keep your final reply concise in the user's language: summarize what changed and invite the user to tap Preview to inspect the live page effect before installing.")
        appendLine()
        append("Note: test_userscript runs in a reversible sandbox and trial edits are automatically reverted after your turn finishes.")
    }
}

internal class UserscriptSandboxTools(
    private val bridge: WebPageBridge,
    private val repairingScript: InstalledUserscript?,
    private val onTrialRan: () -> Unit,
    private val onDraftTested: (draft: UserscriptDraftState, passed: Boolean, reportSummary: String?) -> Unit,
) : AgentToolExecutor {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = "test_userscript",
            description = "Validate and execute a complete // ==UserScript== script in a reversible GM_* sandbox on the live page, optionally running verify_js to confirm the expected effect.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put(
                            "source_code",
                            JSONObject()
                                .put("type", "string")
                                .put("description", "Complete Tampermonkey script including // ==UserScript== header."),
                        )
                        .put(
                            "verify_js",
                            JSONObject()
                                .put("type", "string")
                                .put("description", "Optional JS expression or block using $0, $, $$ to assert/report the resulting page state."),
                        )
                        .put(
                            "summary",
                            JSONObject()
                                .put("type", "string")
                                .put("description", "Short 1-sentence summary of what the script does."),
                        ),
                )
                .put("required", JSONArray().put("source_code")),
        ),
        ToolSpec(
            name = "revert_userscript_preview",
            description = "Revert any active trial changes made by test_userscript back to the original page state.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put("properties", JSONObject())
                .put("additionalProperties", false),
        ),
    )

    override suspend fun execute(call: ToolCall): ToolExecutionResult {
        val startNs = System.nanoTime()
        return when (call.name) {
            "test_userscript" -> execTestUserscript(call.argumentsJson, startNs)
            "revert_userscript_preview" -> ToolExecutionResult(
                output = bridge.revertUserscriptPreview(),
                isError = false,
                durationMs = elapsedMs(startNs),
            )
            else -> ToolExecutionResult(
                output = "Unknown userscript tool: ${call.name}",
                isError = true,
                durationMs = elapsedMs(startNs),
            )
        }
    }

    private suspend fun execTestUserscript(argumentsJson: String, startNs: Long): ToolExecutionResult {
        val args = runCatching { JSONObject(argumentsJson.ifBlank { "{}" }) }.getOrElse {
            return ToolExecutionResult("Invalid arguments JSON", isError = true, durationMs = elapsedMs(startNs))
        }
        val rawSource = args.optString("source_code", "").trim()
        val verifyJs = args.optString("verify_js", "").trim().ifBlank { null }
        val summary = args.optString("summary", "").trim()

        val extracted = UserscriptCodeExtractor.extractSource(rawSource) ?: rawSource
        val finalSource = if (repairingScript != null) {
            UserscriptCodeExtractor.ensureRepairIdentity(extracted, repairingScript.metadata)
        } else {
            extracted
        }
        val metadata = UserscriptCodeExtractor.validate(finalSource).getOrElse { err ->
            return ToolExecutionResult(
                output = JSONObject()
                    .put("ok", false)
                    .put("error", err.message ?: "Invalid userscript")
                    .toString(),
                isError = true,
                durationMs = elapsedMs(startNs),
            )
        }

        onTrialRan()
        val rawReport = bridge.runUserscriptPreview(
            metadata = metadata,
            sourceCode = finalSource,
            verifyJs = verifyJs,
            timeoutMs = AiUserscriptAgent.PREVIEW_TIMEOUT_MS,
        )
        val parsed = runCatching { JSONObject(rawReport) }.getOrNull()
        val ok = parsed?.optBoolean("ok", false) == true
        val consoleErrors = parsed?.optJSONArray("consoleErrors")
        val hasConsoleErrors = consoleErrors != null && consoleErrors.length() > 0
        val passed = ok && !hasConsoleErrors
        val reportSummary = formatVerifyReport(parsed)

        val draft = UserscriptDraftState(
            sourceCode = finalSource,
            metadata = metadata,
            summary = summary,
            replacingScriptId = repairingScript?.id,
            verified = passed,
            verifyReport = reportSummary,
        )
        onDraftTested(draft, passed, reportSummary)

        return ToolExecutionResult(
            output = parsed?.toString() ?: rawReport,
            isError = !passed,
            durationMs = elapsedMs(startNs),
        )
    }

    private fun formatVerifyReport(report: JSONObject?): String? {
        if (report == null) return null
        val err = report.optString("error").takeIf { it.isNotBlank() && it != "null" }
        if (err != null) return err
        val parts = mutableListOf<String>()
        val mutations = report.optInt("domMutations", 0)
        val styles = report.optInt("addedStyles", 0)
        val consoleErrs = report.optJSONArray("consoleErrors")?.length() ?: 0
        if (mutations > 0) parts.add("DOM $mutations")
        if (styles > 0) parts.add("CSS $styles")
        if (consoleErrs > 0) parts.add("Err $consoleErrs")
        val verifyVal = if (!report.has("verifyResult") || report.isNull("verifyResult")) {
            ""
        } else {
            report.opt("verifyResult")?.toString().orEmpty()
        }
        if (verifyVal.isNotBlank()) parts.add(verifyVal.take(120))
        return parts.joinToString(" · ").ifBlank { "OK" }
    }

    private fun elapsedMs(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
}

internal class UserscriptAgentTools(
    bridge: WebPageBridge,
    visionEnabled: Boolean,
    imageStore: SessionImageStore,
    sessionKey: String,
    repairingScript: InstalledUserscript?,
    onTrialRan: () -> Unit,
    onDraftTested: (draft: UserscriptDraftState, passed: Boolean, reportSummary: String?) -> Unit,
) : AgentToolExecutor {
    private val baseTools = DevToolsAgentTools(
        bridge = bridge,
        visionEnabled = visionEnabled,
        imageStore = imageStore,
        sessionKey = sessionKey,
    )

    private val allowedBaseNames: Set<String> = buildSet {
        addAll(DevToolsAgentTools.READ_ONLY_PAGE_TOOLS)
        if (visionEnabled) {
            addAll(DevToolsAgentTools.VISION_TOOLS)
        }
    }

    private val composed = CompositeToolExecutor(
        listOf(
            FilteredToolExecutor(baseTools, allowedBaseNames),
            UserscriptSandboxTools(bridge, repairingScript, onTrialRan, onDraftTested),
        ),
    )

    override val specs: List<ToolSpec> = composed.specs

    override suspend fun execute(call: ToolCall): ToolExecutionResult = composed.execute(call)

    suspend fun buildUserContextHeader(
        previousUrl: String,
        attachedSelector: String?,
        injectRepairScript: InstalledUserscript?,
    ): Pair<String, String> {
        val (baseHeader, currentUrl) = baseTools.buildUserContextHeader(previousUrl, attachedSelector)
        if (injectRepairScript == null) return baseHeader to currentUrl
        val repairedBlock = buildString {
            appendLine(baseHeader)
            appendLine()
            appendLine("[Repair Target Script]")
            appendLine("@name: ${injectRepairScript.metadata.name}")
            appendLine("@namespace: ${injectRepairScript.metadata.namespace}")
            appendLine("@version: ${injectRepairScript.metadata.version}")
            appendLine("@match: ${injectRepairScript.metadata.matches.joinToString(", ")}")
            appendLine("@run-at: ${injectRepairScript.metadata.runAt.wire}")
            appendLine("```javascript")
            appendLine(injectRepairScript.sourceCode.trimEnd())
            append("```")
        }
        return repairedBlock to currentUrl
    }
}
