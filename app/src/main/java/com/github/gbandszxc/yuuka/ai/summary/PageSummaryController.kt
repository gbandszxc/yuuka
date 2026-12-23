package com.github.gbandszxc.yuuka.ai.summary

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.collectCompletion
import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PageSummaryController internal constructor(
    private val scope: CoroutineScope,
    private val profileProvider: () -> AiProviderProfile?,
    private val llmClient: AiStreamTransport,
    private val evalJs: suspend (tabId: String, script: String) -> String?,
    private val languageTagProvider: () -> String,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        llmClient: AiStreamTransport,
        evalJs: suspend (tabId: String, script: String) -> String?,
        languageTagProvider: () -> String,
    ) : this(
        scope = scope,
        profileProvider = {
            val state = aiConfigs.states.value
            state.profileFor(AiModelRole.Smart) ?: state.profileFor(AiModelRole.Default)
        },
        llmClient = llmClient,
        evalJs = evalJs,
        languageTagProvider = languageTagProvider,
    )

    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        llmClient: AiStreamTransport,
        tabManager: BrowserTabManager,
        languageTagProvider: () -> String,
    ) : this(
        scope = scope,
        aiConfigs = aiConfigs,
        llmClient = llmClient,
        evalJs = { tabId, script -> tabManager.evaluateJs(tabId, script) },
        languageTagProvider = languageTagProvider,
    )

    private val _tabStates = MutableStateFlow<Map<String, TabSummaryState>>(emptyMap())
    val tabStates: StateFlow<Map<String, TabSummaryState>> = _tabStates.asStateFlow()

    private val snapshots = ConcurrentHashMap<String, PageSummarySnapshot>()
    private val summaryJobs = ConcurrentHashMap<String, Job>()
    private val qaJobs = ConcurrentHashMap<String, Job>()
    private val summaryRuns = ConcurrentHashMap<String, Long>()
    private val qaRuns = ConcurrentHashMap<String, Long>()
    private val runSeq = AtomicLong(0L)

    fun summarize(
        tabId: String,
        mode: SummaryMode? = null,
        forceRefresh: Boolean = false,
    ) {
        val profile = profileProvider()
        val existing = _tabStates.value[tabId]
        val requestedMode = mode ?: existing?.mode ?: SummaryMode.Auto
        if (profile == null) {
            if (mode != null) {
                updateTab(tabId) { it.copy(mode = requestedMode) }
            }
            return
        }

        summaryJobs.remove(tabId)?.cancel()
        qaJobs.remove(tabId)?.cancel()
        val runId = runSeq.incrementAndGet()
        summaryRuns[tabId] = runId
        qaRuns.remove(tabId)

        updateTab(tabId) { prev ->
            prev.copy(
                mode = requestedMode,
                isStreaming = true,
                error = null,
                qaTurns = prev.qaTurns.map { if (it.isStreaming) it.copy(isStreaming = false) else it },
            )
        }

        var launched: Job? = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val raw = evalJs(tabId, PageSummaryJs.buildExtractScript())
                val snapshot = PageSummaryJs.parseSnapshotJson(raw)
                if (snapshot == null || snapshot.blocks.isEmpty()) {
                    if (summaryRuns[tabId] == runId) {
                        updateTab(tabId) {
                            it.copy(
                                isStreaming = false,
                                error = "No readable content found",
                            )
                        }
                    }
                    return@launch
                }

                val previousState = _tabStates.value[tabId]
                val resolvedEffective = if (requestedMode == SummaryMode.Auto) {
                    snapshot.detectedKind
                } else {
                    requestedMode
                }
                val previousEffective = previousState?.effectiveMode
                val canReuse = !forceRefresh &&
                    previousState != null &&
                    previousState.url == snapshot.url &&
                    previousState.summaryMarkdown.isNotBlank() &&
                    previousState.error == null &&
                    previousEffective == resolvedEffective

                snapshots[tabId] = snapshot
                if (canReuse) {
                    if (summaryRuns[tabId] == runId) {
                        updateTab(tabId) {
                            it.copy(
                                url = snapshot.url,
                                mode = requestedMode,
                                detectedKind = snapshot.detectedKind,
                                isStreaming = false,
                                error = null,
                            )
                        }
                    }
                    return@launch
                }

                val validAnchors = snapshot.blocks.mapTo(HashSet()) { it.anchorId }
                if (summaryRuns[tabId] == runId) {
                    updateTab(tabId) { prev ->
                        prev.copy(
                            url = snapshot.url,
                            mode = requestedMode,
                            detectedKind = snapshot.detectedKind,
                            summaryMarkdown = "",
                            citations = emptyList(),
                            isStreaming = true,
                            usage = null,
                            error = null,
                            qaTurns = emptyList(),
                        )
                    }
                }

                val (systemPrompt, userPrompt) = SummaryPrompts.buildSummaryPrompts(
                    snapshot = snapshot,
                    effectiveMode = resolvedEffective,
                    languageTag = languageTagProvider(),
                )
                val sessionId = "sum_${newToken()}"
                val textBuf = StringBuilder()
                var lastEmit = 0L

                val result = llmClient.collectCompletion(
                    profile = profile,
                    sessionId = sessionId,
                    systemPrompt = systemPrompt,
                    messages = listOf(AgentMessage.User(id = "usr-${newToken()}", text = userPrompt)),
                    options = AiRequestOptions(
                        maxTokens = SUMMARY_MAX_TOKENS,
                        temperature = SUMMARY_TEMPERATURE,
                        enablePromptCache = true,
                        cacheKeyPrefix = CACHE_KEY_PREFIX,
                    ),
                    onTextDelta = { delta ->
                        if (summaryRuns[tabId] != runId) return@collectCompletion
                        textBuf.append(delta)
                        val now = nowMs()
                        if (now - lastEmit >= STREAM_THROTTLE_MS) {
                            lastEmit = now
                            val partial = textBuf.toString()
                            val citations = SummaryCitationParser.extractCitations(partial, validAnchors)
                            updateTab(tabId) { prev ->
                                prev.copy(
                                    summaryMarkdown = partial,
                                    citations = citations,
                                    isStreaming = true,
                                )
                            }
                        }
                    },
                )

                if (summaryRuns[tabId] == runId) {
                    val finalText = result.text.ifEmpty { textBuf.toString() }
                    val citations = SummaryCitationParser.extractCitations(finalText, validAnchors)
                    updateTab(tabId) { prev ->
                        prev.copy(
                            summaryMarkdown = finalText,
                            citations = citations,
                            isStreaming = false,
                            usage = result.usage,
                            error = null,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                if (summaryRuns[tabId] == runId) {
                    updateTab(tabId) { it.copy(isStreaming = false) }
                }
                throw ce
            } catch (e: Exception) {
                if (summaryRuns[tabId] == runId) {
                    updateTab(tabId) {
                        it.copy(
                            isStreaming = false,
                            error = formatError(e),
                        )
                    }
                }
            } finally {
                launched?.let { summaryJobs.remove(tabId, it) }
            }
        }
        launched = job
        summaryJobs[tabId] = job
        job.start()
    }

    fun askFollowUp(tabId: String, question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return
        val profile = profileProvider() ?: return

        qaJobs.remove(tabId)?.cancel()
        val runId = runSeq.incrementAndGet()
        qaRuns[tabId] = runId

        val turnId = "qa-${newToken()}"
        val currentState = _tabStates.value[tabId]
        val priorTurns = currentState?.qaTurns
            ?.map { if (it.isStreaming) it.copy(isStreaming = false) else it }
            .orEmpty()

        updateTab(tabId) { prev ->
            prev.copy(
                qaTurns = priorTurns + SummaryQaTurn(
                    id = turnId,
                    question = trimmed,
                    isStreaming = true,
                ),
            )
        }

        var launched: Job? = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val snapshot = snapshots[tabId] ?: run {
                    val raw = evalJs(tabId, PageSummaryJs.buildExtractScript())
                    PageSummaryJs.parseSnapshotJson(raw)?.also { snapshots[tabId] = it }
                }
                if (snapshot == null || snapshot.blocks.isEmpty()) {
                    if (qaRuns[tabId] == runId) {
                        updateQaTurn(tabId, turnId) {
                            it.copy(isStreaming = false, error = "No readable content found")
                        }
                    }
                    return@launch
                }

                val latestState = _tabStates.value[tabId]
                val effectiveMode = latestState?.effectiveMode ?: snapshot.detectedKind
                val summaryMarkdown = latestState?.summaryMarkdown.orEmpty()
                val validAnchors = snapshot.blocks.mapTo(HashSet()) { it.anchorId }

                val (systemPrompt, userPrompt) = SummaryPrompts.buildQaPrompts(
                    snapshot = snapshot,
                    effectiveMode = effectiveMode,
                    summaryMarkdown = summaryMarkdown,
                    previousTurns = priorTurns,
                    question = trimmed,
                    languageTag = languageTagProvider(),
                )
                val sessionId = "sumqa_${newToken()}"
                val textBuf = StringBuilder()
                var lastEmit = 0L

                val result = llmClient.collectCompletion(
                    profile = profile,
                    sessionId = sessionId,
                    systemPrompt = systemPrompt,
                    messages = listOf(AgentMessage.User(id = "usr-${newToken()}", text = userPrompt)),
                    options = AiRequestOptions(
                        maxTokens = QA_MAX_TOKENS,
                        temperature = SUMMARY_TEMPERATURE,
                        enablePromptCache = true,
                        cacheKeyPrefix = CACHE_KEY_PREFIX,
                    ),
                    onTextDelta = { delta ->
                        if (qaRuns[tabId] != runId) return@collectCompletion
                        textBuf.append(delta)
                        val now = nowMs()
                        if (now - lastEmit >= STREAM_THROTTLE_MS) {
                            lastEmit = now
                            val partial = textBuf.toString()
                            val citations = SummaryCitationParser.extractCitations(partial, validAnchors)
                            updateQaTurn(tabId, turnId) { turn ->
                                turn.copy(
                                    answer = partial,
                                    citations = citations,
                                    isStreaming = true,
                                )
                            }
                        }
                    },
                )

                if (qaRuns[tabId] == runId) {
                    val finalText = result.text.ifEmpty { textBuf.toString() }
                    val citations = SummaryCitationParser.extractCitations(finalText, validAnchors)
                    updateTab(tabId) { prev ->
                        val updatedUsage = mergeUsage(prev.usage, result.usage)
                        prev.copy(
                            usage = updatedUsage,
                            qaTurns = prev.qaTurns.map { turn ->
                                if (turn.id == turnId) {
                                    turn.copy(
                                        answer = finalText,
                                        citations = citations,
                                        isStreaming = false,
                                        error = null,
                                    )
                                } else {
                                    turn
                                }
                            },
                        )
                    }
                }
            } catch (ce: CancellationException) {
                if (qaRuns[tabId] == runId) {
                    updateQaTurn(tabId, turnId) { it.copy(isStreaming = false) }
                }
                throw ce
            } catch (e: Exception) {
                if (qaRuns[tabId] == runId) {
                    updateQaTurn(tabId, turnId) {
                        it.copy(isStreaming = false, error = formatError(e))
                    }
                }
            } finally {
                launched?.let { qaJobs.remove(tabId, it) }
            }
        }
        launched = job
        qaJobs[tabId] = job
        job.start()
    }

    suspend fun jumpToCitation(tabId: String, anchorId: String): Boolean {
        if (!PageSummaryJs.isValidAnchorId(anchorId)) return false
        val raw = evalJs(tabId, PageSummaryJs.buildHighlightScript(anchorId))
        return PageSummaryJs.parseBooleanResult(raw)
    }

    fun cancel(tabId: String) {
        summaryRuns.remove(tabId)
        qaRuns.remove(tabId)
        summaryJobs.remove(tabId)?.cancel()
        qaJobs.remove(tabId)?.cancel()
        _tabStates.update { map ->
            val current = map[tabId] ?: return@update map
            map + (
                tabId to current.copy(
                    isStreaming = false,
                    qaTurns = current.qaTurns.map { if (it.isStreaming) it.copy(isStreaming = false) else it },
                )
            )
        }
    }

    fun onTabUrlChanged(tabId: String, newUrl: String) {
        val existing = _tabStates.value[tabId] ?: return
        if (existing.url.isBlank()) return
        if (existing.url.substringBefore('#') == newUrl.substringBefore('#')) return
        removeTabs(setOf(tabId))
    }

    fun trimMemory(keepTabId: String?) {
        snapshots.keys.removeAll { it != keepTabId }
    }

    fun clearTab(tabId: String) {
        removeTabs(setOf(tabId))
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        for (id in tabIds) {
            summaryRuns.remove(id)
            qaRuns.remove(id)
            summaryJobs.remove(id)?.cancel()
            qaJobs.remove(id)?.cancel()
            snapshots.remove(id)
        }
        _tabStates.update { it - tabIds }
    }

    fun clearAll() {
        val ids = (_tabStates.value.keys + snapshots.keys + summaryJobs.keys + qaJobs.keys).toSet()
        removeTabs(ids)
    }

    private fun updateTab(tabId: String, transform: (TabSummaryState) -> TabSummaryState) {
        _tabStates.update { map ->
            val base = map[tabId] ?: TabSummaryState(tabId = tabId)
            val updated = transform(base)
            if (updated === base) map else map + (tabId to updated)
        }
    }

    private fun updateQaTurn(tabId: String, turnId: String, transform: (SummaryQaTurn) -> SummaryQaTurn) {
        updateTab(tabId) { prev ->
            prev.copy(
                qaTurns = prev.qaTurns.map { turn ->
                    if (turn.id == turnId) transform(turn) else turn
                },
            )
        }
    }

    private fun mergeUsage(current: AiUsage?, delta: AiUsage?): AiUsage? = when {
        current == null -> delta
        delta == null -> current
        else -> current + delta
    }

    private fun formatError(error: Exception): String =
        error.message?.trim()?.take(300)?.ifBlank { null }
            ?: error::class.simpleName
            ?: "Request failed"

    private fun newToken(): String = UUID.randomUUID().toString().replace("-", "")

    private companion object {
        const val STREAM_THROTTLE_MS = 45L
        const val SUMMARY_MAX_TOKENS = 2048
        const val QA_MAX_TOKENS = 1536
        const val SUMMARY_TEMPERATURE = 0.2
        const val CACHE_KEY_PREFIX = "yuuka-sum"
    }
}
