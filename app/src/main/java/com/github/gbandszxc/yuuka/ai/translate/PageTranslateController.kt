package com.github.gbandszxc.yuuka.ai.translate

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiJsonExtractor
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.collectCompletion
import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.data.db.TranslationCacheEntity
import com.github.gbandszxc.yuuka.data.db.TranslationGlossaryEntity
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import com.github.gbandszxc.yuuka.data.repository.YuukaRepository
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class PageTranslateController internal constructor(
    private val scope: CoroutineScope,
    private val profileForRole: (AiModelRole) -> AiProviderProfile?,
    private val llmClient: AiStreamTransport,
    private val evalJs: suspend (tabId: String, script: String) -> String?,
    private val isIncognitoProvider: (tabId: String) -> Boolean,
    private val tabUrlProvider: (tabId: String) -> String?,
    private val cacheGet: suspend (List<String>) -> Map<String, TranslationCacheEntity>,
    private val cachePut: suspend (List<TranslationCacheEntity>) -> Unit,
    private val glossaryGet: suspend (String) -> List<TranslationGlossaryEntity>,
    private val glossaryUpsert: suspend (String, String, String) -> Unit,
    private val glossaryDelete: suspend (String) -> Unit,
    private val pollIntervalMs: Long,
) {
    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        llmClient: AiStreamTransport,
        evalJs: suspend (tabId: String, script: String) -> String?,
        isIncognitoProvider: (tabId: String) -> Boolean,
        tabUrlProvider: (tabId: String) -> String?,
        cacheGet: suspend (List<String>) -> Map<String, TranslationCacheEntity>,
        cachePut: suspend (List<TranslationCacheEntity>) -> Unit,
        glossaryGet: suspend (String) -> List<TranslationGlossaryEntity>,
        glossaryUpsert: suspend (String, String, String) -> Unit,
        glossaryDelete: suspend (String) -> Unit,
    ) : this(
        scope = scope,
        profileForRole = { role -> aiConfigs.states.value.profileFor(role) },
        llmClient = llmClient,
        evalJs = evalJs,
        isIncognitoProvider = isIncognitoProvider,
        tabUrlProvider = tabUrlProvider,
        cacheGet = cacheGet,
        cachePut = cachePut,
        glossaryGet = glossaryGet,
        glossaryUpsert = glossaryUpsert,
        glossaryDelete = glossaryDelete,
        pollIntervalMs = DEFAULT_POLL_INTERVAL_MS,
    )

    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        llmClient: AiStreamTransport,
        repository: YuukaRepository,
        tabManager: BrowserTabManager,
    ) : this(
        scope = scope,
        aiConfigs = aiConfigs,
        llmClient = llmClient,
        evalJs = { tabId, script -> tabManager.evaluateJs(tabId, script) },
        isIncognitoProvider = { tabId ->
            tabManager.tabs.value.firstOrNull { it.id == tabId }?.isIncognito == true
        },
        tabUrlProvider = { tabId ->
            tabManager.tabs.value.firstOrNull { it.id == tabId }?.url
        },
        cacheGet = { keys -> repository.getTranslationCache(keys) },
        cachePut = { entries -> repository.putTranslationCache(entries) },
        glossaryGet = { domain -> repository.getGlossaryForDomain(domain) },
        glossaryUpsert = { domain, source, target ->
            repository.upsertGlossaryTerm(domain, source, target, caseSensitive = false)
        },
        glossaryDelete = { id -> repository.deleteGlossaryTerm(id) },
    )

    private data class CachedBrief(
        val signature: String,
        val brief: TranslationBrief,
    )

    private val _tabStates = MutableStateFlow<Map<String, TabTranslateState>>(emptyMap())
    val tabStates: StateFlow<Map<String, TabTranslateState>> = _tabStates.asStateFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pass1Cache = ConcurrentHashMap<String, CachedBrief>()

    fun startOrResume(tabId: String) {
        startInternal(tabId, clearDomFirst = false, bypassCache = false)
    }

    private fun startInternal(tabId: String, clearDomFirst: Boolean, bypassCache: Boolean = false) {
        val current = ensureState(tabId)
        val existingJob = activeJobs[tabId]
        if (!clearDomFirst && existingJob?.isActive == true && current.active && current.phase != TranslatePhase.Error) {
            return
        }
        val useGlossaryPass = current.useGlossaryPass
        val pass2Profile = profileForRole(AiModelRole.Fast) ?: profileForRole(AiModelRole.Default)
        val pass1Profile = if (useGlossaryPass) {
            profileForRole(AiModelRole.Smart) ?: profileForRole(AiModelRole.Default)
        } else {
            pass2Profile
        }
        if (pass1Profile == null || pass2Profile == null) {
            if (clearDomFirst) {
                activeJobs.remove(tabId)?.cancel()
                scope.launch { evalJs(tabId, PageTranslateJs.clear()) }
            }
            updateState(tabId) {
                it.copy(
                    active = false,
                    phase = TranslatePhase.Error,
                    error = "No AI model configured",
                )
            }
            return
        }

        val url = tabUrlProvider(tabId).orEmpty()
        val host = PageTranslateCodec.normalizeHost(url)
        val targetLang = current.targetLang
        val displayMode = current.displayMode
        val stylePreset = current.stylePreset
        val colorTheme = current.colorTheme
        val translateScope = current.scope

        updateState(tabId) {
            it.copy(
                url = url,
                host = host,
                active = true,
                phase = if (useGlossaryPass) TranslatePhase.Pass1 else TranslatePhase.Pass2,
                brief = if (clearDomFirst) null else it.brief,
                translatedCount = if (clearDomFirst) 0 else it.translatedCount,
                totalCount = if (clearDomFirst) 0 else it.totalCount,
                error = null,
            )
        }

        val job = scope.launch {
            try {
                if (clearDomFirst) {
                    evalJs(tabId, PageTranslateJs.clear())
                }
                runTranslationLoop(
                    tabId = tabId,
                    url = url,
                    host = host,
                    targetLang = targetLang,
                    initialDisplayMode = displayMode,
                    initialStylePreset = stylePreset,
                    initialColorTheme = colorTheme,
                    initialScope = translateScope,
                    useGlossaryPass = useGlossaryPass,
                    bypassCache = bypassCache,
                    pass1Profile = pass1Profile,
                    pass2Profile = pass2Profile,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                updateState(tabId) {
                    it.copy(
                        active = false,
                        phase = TranslatePhase.Error,
                        error = e.message?.take(200).orEmpty().ifBlank { "Translation failed" },
                    )
                }
            } finally {
                val myJob = coroutineContext[Job]
                if (myJob != null) {
                    activeJobs.remove(tabId, myJob)
                }
            }
        }
        activeJobs.put(tabId, job)?.cancel()
    }

    private suspend fun runTranslationLoop(
        tabId: String,
        url: String,
        host: String,
        targetLang: TranslateTargetLang,
        initialDisplayMode: TranslateDisplayMode,
        initialStylePreset: TranslateStylePreset,
        initialColorTheme: TranslateColorTheme,
        initialScope: TranslateScope,
        useGlossaryPass: Boolean,
        bypassCache: Boolean,
        pass1Profile: AiProviderProfile,
        pass2Profile: AiProviderProfile,
    ) {
        val userGlossaryEntities = glossaryGet(host)
        val userGlossaryMap = userGlossaryEntities.associate { it.sourceTerm to it.targetTerm }
        val userGlossaryFp = PageTranslateCodec.glossaryFingerprint(userGlossaryMap)

        updateState(tabId) { it.copy(userGlossary = userGlossaryEntities) }

        val brief = if (!useGlossaryPass) {
            TranslationBrief(glossary = PageTranslateCodec.mergeGlossary(emptyMap(), userGlossaryMap))
        } else {
            val pass1Sig = "$url|${targetLang.code}|${pass1Profile.model}|$userGlossaryFp"
            val cached = pass1Cache[tabId]?.takeIf { it.signature == pass1Sig }
            if (cached != null) {
                cached.brief.copy(glossary = PageTranslateCodec.mergeGlossary(cached.brief.glossary, userGlossaryMap))
            } else {
                val sampleRaw = evalJs(tabId, PageTranslateJs.collectPass1Sample())
                val sampleJson = PageTranslateCodec.decodeJsString(sampleRaw)
                if (sampleJson == null) {
                    updateState(tabId) {
                        it.copy(active = false, phase = TranslatePhase.Error, error = ERROR_PAGE_UNAVAILABLE)
                    }
                    return
                }
                val (sysPrompt, userPrompt) = PageTranslateCodec.buildPass1Prompt(
                    sampleJson = sampleJson,
                    targetLang = targetLang,
                    userGlossary = userGlossaryMap,
                )
                val pass1Result = llmClient.collectCompletion(
                    profile = pass1Profile,
                    sessionId = "tr-p1-$tabId-${UUID.randomUUID().toString().take(8)}",
                    systemPrompt = sysPrompt,
                    messages = listOf(AgentMessage.User(id = "u-${UUID.randomUUID()}", text = userPrompt)),
                    options = TRANSLATE_REQUEST_OPTIONS,
                )
                addUsage(tabId, pass1Result.usage)
                val parsed = PageTranslateCodec.parseBriefJson(pass1Result.text, userGlossaryMap)
                pass1Cache[tabId] = CachedBrief(pass1Sig, parsed)
                parsed
            }
        }

        updateState(tabId) {
            it.copy(brief = brief, phase = TranslatePhase.Pass2)
        }

        val scanRaw = evalJs(
            tabId,
            PageTranslateJs.scanBlocks(initialDisplayMode, initialStylePreset, initialScope, initialColorTheme),
        )
        val scanObj = PageTranslateCodec.decodeJsObject(scanRaw)
        if (scanObj == null) {
            updateState(tabId) {
                it.copy(active = false, phase = TranslatePhase.Error, error = ERROR_PAGE_UNAVAILABLE)
            }
            return
        }
        updateState(tabId) {
            it.copy(
                totalCount = scanObj.optInt("total", it.totalCount),
                translatedCount = scanObj.optInt("translated", it.translatedCount),
            )
        }

        var isFirstBatch = true
        var emptyScanRetries = 0
        var nullEvalRetries = 0
        while (coroutineContext.isActive) {
            val latest = _tabStates.value[tabId] ?: return
            if (!latest.active) return

            val maxBlocks = if (isFirstBatch) FIRST_BATCH_MAX_BLOCKS else BATCH_MAX_BLOCKS
            val maxChars = if (isFirstBatch) FIRST_BATCH_MAX_CHARS else BATCH_MAX_CHARS
            val batchRaw = evalJs(tabId, PageTranslateJs.drainPriorityBatch(maxBlocks, maxChars))
            val batchObj = PageTranslateCodec.decodeJsObject(batchRaw)
            if (batchObj == null) {
                if (nullEvalRetries < 2) {
                    nullEvalRetries++
                    delay(pollIntervalMs)
                    continue
                }
                updateState(tabId) {
                    it.copy(
                        active = false,
                        phase = if (it.translatedCount > 0) TranslatePhase.Paused else TranslatePhase.Error,
                        error = if (it.translatedCount > 0) it.error else ERROR_PAGE_UNAVAILABLE,
                    )
                }
                return
            }
            nullEvalRetries = 0
            if (batchObj.optBoolean("fresh", false)) {
                updateState(tabId) {
                    it.copy(
                        active = false,
                        phase = TranslatePhase.Idle,
                        brief = null,
                        translatedCount = 0,
                        totalCount = 0,
                        error = null,
                    )
                }
                return
            }
            val total = batchObj.optInt("total", latest.totalCount)
            val translated = batchObj.optInt("translated", latest.translatedCount)
            val remaining = batchObj.optInt("remaining", 0)
            val items = parseBatchItems(batchObj)

            updateState(tabId) {
                it.copy(totalCount = total, translatedCount = translated)
            }

            if (items.isEmpty()) {
                if (remaining == 0) {
                    when {
                        translated > 0 -> {
                            emptyScanRetries = 0
                            updateState(tabId) {
                                if (it.phase == TranslatePhase.Ready) it else it.copy(phase = TranslatePhase.Ready)
                            }
                        }
                        total == 0 && latest.translatedCount > 0 -> {
                            updateState(tabId) {
                                it.copy(
                                    active = false,
                                    phase = TranslatePhase.Idle,
                                    brief = null,
                                    translatedCount = 0,
                                    totalCount = 0,
                                    error = null,
                                )
                            }
                            return
                        }
                        total == 0 -> {
                            if (emptyScanRetries < 1) {
                                emptyScanRetries++
                                delay(pollIntervalMs)
                                continue
                            }
                            updateState(tabId) {
                                it.copy(
                                    active = false,
                                    phase = TranslatePhase.Error,
                                    error = ERROR_NO_CONTENT,
                                )
                            }
                            return
                        }
                        else -> {
                            updateState(tabId) {
                                it.copy(
                                    active = false,
                                    phase = TranslatePhase.Error,
                                    error = ERROR_NO_TRANSLATIONS,
                                )
                            }
                            return
                        }
                    }
                }
                delay(pollIntervalMs)
                continue
            }

            isFirstBatch = false
            emptyScanRetries = 0
            updateState(tabId) {
                if (it.phase == TranslatePhase.Pass2) it else it.copy(phase = TranslatePhase.Pass2)
            }

            val currentBrief = _tabStates.value[tabId]?.brief ?: brief
            val glossaryFp = PageTranslateCodec.glossaryFingerprint(currentBrief.glossary)
            val keyById = items.associate { item ->
                item.id to PageTranslateCodec.cacheKey(
                    sourceText = item.text,
                    targetLang = targetLang.code,
                    model = pass2Profile.model,
                    glossaryFingerprint = glossaryFp,
                )
            }
            val useCacheRead = !bypassCache && !isIncognitoProvider(tabId)
            val cacheHits = if (useCacheRead) cacheGet(keyById.values.toList()) else emptyMap()
            val hitPairs = ArrayList<Pair<String, String>>()
            val misses = ArrayList<TranslateBlockItem>()

            for (item in items) {
                val entry = cacheHits[keyById[item.id]]
                if (entry != null) {
                    val sanitized = PageTranslateCodec.cleanTranslatedText(
                        PageTranslateCodec.sanitizeInlinePlaceholderResult(entry.translatedText, item.tagCount),
                    )
                    hitPairs.add(item.id to sanitized)
                } else {
                    misses.add(item)
                }
            }

            if (hitPairs.isNotEmpty()) {
                val live = _tabStates.value[tabId] ?: return
                if (!live.active) return
                val applyRaw = evalJs(
                    tabId,
                    PageTranslateJs.applyTranslations(hitPairs, live.displayMode, live.stylePreset, live.colorTheme),
                )
                PageTranslateCodec.decodeJsObject(applyRaw)?.let { obj ->
                    updateState(tabId) {
                        it.copy(
                            totalCount = obj.optInt("total", it.totalCount),
                            translatedCount = obj.optInt("translated", it.translatedCount),
                        )
                    }
                }
            }

            if (misses.isNotEmpty()) {
                val (sysPrompt, userPrompt) = PageTranslateCodec.buildPass2Prompt(
                    brief = currentBrief,
                    targetLang = targetLang,
                    blocks = misses,
                )
                streamPass2Batch(
                    tabId = tabId,
                    pass2Profile = pass2Profile,
                    sysPrompt = sysPrompt,
                    userPrompt = userPrompt,
                    misses = misses,
                    keyById = keyById,
                    currentBrief = currentBrief,
                    targetLang = targetLang,
                )
            }
        }
    }

    private suspend fun streamPass2Batch(
        tabId: String,
        pass2Profile: AiProviderProfile,
        sysPrompt: String,
        userPrompt: String,
        misses: List<TranslateBlockItem>,
        keyById: Map<String, String>,
        currentBrief: TranslationBrief,
        targetLang: TranslateTargetLang,
    ) {
        val missById = misses.associateBy { it.id }
        val appliedIds = ConcurrentHashMap.newKeySet<String>()
        val cacheEntries = ConcurrentLinkedQueue<TranslationCacheEntity>()
        val now = System.currentTimeMillis()
        val lineBuf = StringBuilder()

        fun emitTranslated(id: String, rawText: String, channel: Channel<Pair<String, String>>) {
            val item = missById[id] ?: return
            if (!appliedIds.add(id)) return
            val sanitized = PageTranslateCodec.cleanTranslatedText(
                PageTranslateCodec.sanitizeInlinePlaceholderResult(rawText, item.tagCount),
            )
            if (sanitized.isEmpty()) {
                appliedIds.remove(id)
                return
            }
            cacheEntries.add(
                TranslationCacheEntity(
                    cacheKey = requireNotNull(keyById[id]),
                    sourceLang = currentBrief.detectedLang,
                    targetLang = targetLang.code,
                    translatedText = sanitized,
                    updatedAt = now,
                    lastAccessedAt = now,
                ),
            )
            channel.trySend(id to sanitized)
        }

        coroutineScope {
            val channel = Channel<Pair<String, String>>(Channel.UNLIMITED)
            val consumerJob = launch {
                for (first in channel) {
                    val batch = ArrayList<Pair<String, String>>()
                    batch.add(first)
                    while (true) {
                        val next = channel.tryReceive().getOrNull() ?: break
                        batch.add(next)
                    }
                    val live = _tabStates.value[tabId] ?: break
                    if (!live.active) break
                    val applyRaw = evalJs(
                        tabId,
                        PageTranslateJs.applyTranslations(
                            items = batch,
                            displayMode = live.displayMode,
                            stylePreset = live.stylePreset,
                            colorTheme = live.colorTheme,
                        ),
                    )
                    PageTranslateCodec.decodeJsObject(applyRaw)?.let { obj ->
                        updateState(tabId) {
                            it.copy(
                                totalCount = obj.optInt("total", it.totalCount),
                                translatedCount = obj.optInt("translated", it.translatedCount),
                            )
                        }
                    }
                }
            }

            try {
                val pass2Result = llmClient.collectCompletion(
                    profile = pass2Profile,
                    sessionId = "tr-p2-$tabId-${UUID.randomUUID().toString().take(8)}",
                    systemPrompt = sysPrompt,
                    messages = listOf(AgentMessage.User(id = "u-${UUID.randomUUID()}", text = userPrompt)),
                    options = TRANSLATE_REQUEST_OPTIONS,
                    onTextDelta = { delta ->
                        lineBuf.append(delta)
                        while (true) {
                            val nl = lineBuf.indexOf("\n")
                            if (nl < 0) break
                            val line = lineBuf.substring(0, nl)
                            lineBuf.delete(0, nl + 1)
                            val parsed = PageTranslateCodec.parseJsonlLine(line, missById.keys)
                            if (parsed != null) {
                                emitTranslated(parsed.first, parsed.second, channel)
                            }
                        }
                    },
                )
                addUsage(tabId, pass2Result.usage)

                if (lineBuf.isNotEmpty()) {
                    val tail = lineBuf.toString()
                    lineBuf.setLength(0)
                    val parsed = PageTranslateCodec.parseJsonlLine(tail, missById.keys)
                    if (parsed != null) {
                        emitTranslated(parsed.first, parsed.second, channel)
                    }
                }

                val remainingIds = missById.keys - appliedIds
                if (remainingIds.isNotEmpty()) {
                    val fallbackMap = PageTranslateCodec.parsePass2Items(pass2Result.text, remainingIds)
                    for ((id, text) in fallbackMap) {
                        emitTranslated(id, text, channel)
                    }
                }
            } finally {
                channel.close()
            }
            consumerJob.join()
        }

        if (_tabStates.value[tabId]?.active != true) return

        val missingIds = misses.map { it.id }.filter { it !in appliedIds }
        if (missingIds.isNotEmpty()) {
            evalJs(tabId, PageTranslateJs.skipIds(missingIds))
        }

        if (cacheEntries.isNotEmpty() && !isIncognitoProvider(tabId)) {
            cachePut(cacheEntries.toList())
        }
    }

    fun setDisplayMode(tabId: String, mode: TranslateDisplayMode) {
        val updated = updateState(tabId) { it.copy(displayMode = mode) }
        if (updated.active || updated.translatedCount > 0) {
            scope.launch {
                evalJs(tabId, PageTranslateJs.setDisplayMode(mode, updated.stylePreset, updated.colorTheme))
            }
        }
    }

    fun setStylePreset(tabId: String, preset: TranslateStylePreset) {
        val updated = updateState(tabId) { it.copy(stylePreset = preset) }
        if (updated.active || updated.translatedCount > 0) {
            scope.launch {
                evalJs(tabId, PageTranslateJs.setDisplayMode(updated.displayMode, preset, updated.colorTheme))
            }
        }
    }

    fun setColorTheme(tabId: String, theme: TranslateColorTheme) {
        val updated = updateState(tabId) { it.copy(colorTheme = theme) }
        if (updated.active || updated.translatedCount > 0) {
            scope.launch {
                evalJs(tabId, PageTranslateJs.setDisplayMode(updated.displayMode, updated.stylePreset, theme))
            }
        }
    }

    fun setScope(tabId: String, scope: TranslateScope) {
        val current = ensureState(tabId)
        if (current.scope == scope) return
        val shouldRestart = current.active ||
            current.translatedCount > 0 ||
            current.phase == TranslatePhase.Ready ||
            current.phase == TranslatePhase.Pass1 ||
            current.phase == TranslatePhase.Pass2
        updateState(tabId) { it.copy(scope = scope, error = null) }
        if (shouldRestart) {
            retranslate(tabId)
        }
    }

    fun setUseGlossaryPass(tabId: String, enabled: Boolean) {
        updateState(tabId) { it.copy(useGlossaryPass = enabled) }
    }

    fun setTargetLang(tabId: String, lang: TranslateTargetLang) {
        val current = ensureState(tabId)
        if (current.targetLang == lang) return
        val shouldRestart = current.active || current.phase == TranslatePhase.Ready || current.phase == TranslatePhase.Pass1 || current.phase == TranslatePhase.Pass2
        updateState(tabId) {
            it.copy(targetLang = lang, error = null)
        }
        if (shouldRestart) {
            retranslate(tabId)
        }
    }

    fun retranslate(tabId: String) {
        pass1Cache.remove(tabId)
        startInternal(tabId, clearDomFirst = true, bypassCache = true)
    }

    fun stop(tabId: String) {
        activeJobs.remove(tabId)?.cancel()
        updateState(tabId) {
            if (!it.active && !it.isTranslating) {
                it
            } else {
                it.copy(
                    active = false,
                    phase = if (it.translatedCount > 0) TranslatePhase.Paused else TranslatePhase.Idle,
                )
            }
        }
    }

    fun clearTab(tabId: String) {
        activeJobs.remove(tabId)?.cancel()
        pass1Cache.remove(tabId)
        updateState(tabId) {
            it.copy(
                active = false,
                phase = TranslatePhase.Idle,
                brief = null,
                translatedCount = 0,
                totalCount = 0,
                error = null,
            )
        }
        scope.launch {
            evalJs(tabId, PageTranslateJs.clear())
        }
    }

    fun addGlossaryTerm(tabId: String, source: String, target: String) {
        val cleanSource = source.trim()
        val cleanTarget = target.trim()
        if (cleanSource.isEmpty() || cleanTarget.isEmpty()) return
        val state = ensureState(tabId)
        val host = state.host.ifBlank { PageTranslateCodec.normalizeHost(tabUrlProvider(tabId).orEmpty()) }
        scope.launch {
            glossaryUpsert(host, cleanSource, cleanTarget)
            refreshGlossaryState(tabId, host)
        }
    }

    fun deleteGlossaryTerm(tabId: String, termId: String) {
        val state = ensureState(tabId)
        val host = state.host.ifBlank { PageTranslateCodec.normalizeHost(tabUrlProvider(tabId).orEmpty()) }
        scope.launch {
            glossaryDelete(termId)
            refreshGlossaryState(tabId, host)
        }
    }

    fun onTabPageStarted(tabId: String, newUrl: String) {
        val existing = _tabStates.value[tabId] ?: return
        activeJobs.remove(tabId)?.cancel()
        pass1Cache.remove(tabId)
        val nextHost = PageTranslateCodec.normalizeHost(newUrl)
        val hostChanged = existing.host != nextHost
        updateState(tabId) {
            it.copy(
                url = newUrl,
                host = nextHost,
                active = false,
                phase = TranslatePhase.Idle,
                brief = null,
                userGlossary = if (hostChanged) emptyList() else it.userGlossary,
                translatedCount = 0,
                totalCount = 0,
                error = null,
            )
        }
        if (hostChanged) {
            scope.launch {
                val entries = glossaryGet(nextHost)
                updateState(tabId) { if (it.host == nextHost) it.copy(userGlossary = entries) else it }
            }
        }
    }

    fun onTabUrlChanged(tabId: String, newUrl: String) {
        val existing = _tabStates.value[tabId] ?: return
        val prevBase = existing.url.substringBefore('#')
        val nextBase = newUrl.substringBefore('#')
        if (prevBase == nextBase) {
            if (existing.url != newUrl) {
                updateState(tabId) { it.copy(url = newUrl) }
            }
            return
        }
        onTabPageStarted(tabId, newUrl)
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        for (id in tabIds) {
            activeJobs.remove(id)?.cancel()
            pass1Cache.remove(id)
        }
        _tabStates.update { it - tabIds }
    }

    fun clearAll() {
        val ids = (_tabStates.value.keys + activeJobs.keys + pass1Cache.keys).toSet()
        for (id in ids) {
            activeJobs.remove(id)?.cancel()
            pass1Cache.remove(id)
        }
        _tabStates.value = emptyMap()
    }

    suspend fun clearAllAndDom() {
        val ids = (_tabStates.value.keys + activeJobs.keys + pass1Cache.keys).toSet()
        val domTabIds = _tabStates.value.values
            .filter { it.active || it.translatedCount > 0 }
            .map { it.tabId }
        for (id in ids) {
            activeJobs.remove(id)?.cancel()
            pass1Cache.remove(id)
        }
        _tabStates.value = emptyMap()
        for (tabId in domTabIds) {
            runCatching { evalJs(tabId, PageTranslateJs.clear()) }
        }
    }

    private suspend fun refreshGlossaryState(tabId: String, host: String) {
        val entities = glossaryGet(host)
        val map = entities.associate { it.sourceTerm to it.targetTerm }
        updateState(tabId) { state ->
            val updatedBrief = state.brief?.let { brief ->
                brief.copy(glossary = PageTranslateCodec.mergeGlossary(brief.glossary, map))
            }
            state.copy(host = host, userGlossary = entities, brief = updatedBrief)
        }
        pass1Cache[tabId]?.let { cached ->
            pass1Cache[tabId] = cached.copy(
                brief = cached.brief.copy(glossary = PageTranslateCodec.mergeGlossary(cached.brief.glossary, map)),
            )
        }
    }

    private fun parseBatchItems(batchObj: JSONObject): List<TranslateBlockItem> {
        val array = batchObj.optJSONArray("items") ?: return emptyList()
        val items = ArrayList<TranslateBlockItem>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val text = obj.optString("text", "")
            val hash = obj.optString("hash", "")
            val tagCount = obj.optInt("tagCount", 0)
            if (id.isNotEmpty() && text.isNotEmpty()) {
                items.add(TranslateBlockItem(id = id, text = text, hash = hash, tagCount = tagCount))
            }
        }
        return items
    }

    private fun addUsage(tabId: String, delta: AiUsage?) {
        if (delta == null) return
        updateState(tabId) { it.copy(usage = (it.usage ?: AiUsage()) + delta) }
    }

    private fun ensureState(tabId: String): TabTranslateState {
        var resolved: TabTranslateState? = null
        _tabStates.update { map ->
            val existing = map[tabId]
            if (existing != null) {
                resolved = existing
                map
            } else {
                val url = tabUrlProvider(tabId).orEmpty()
                val created = TabTranslateState(
                    tabId = tabId,
                    url = url,
                    host = PageTranslateCodec.normalizeHost(url),
                )
                resolved = created
                map + (tabId to created)
            }
        }
        return requireNotNull(resolved)
    }

    private fun updateState(
        tabId: String,
        transform: (TabTranslateState) -> TabTranslateState,
    ): TabTranslateState {
        var result: TabTranslateState? = null
        _tabStates.update { map ->
            val current = map[tabId] ?: TabTranslateState(
                tabId = tabId,
                url = tabUrlProvider(tabId).orEmpty(),
                host = PageTranslateCodec.normalizeHost(tabUrlProvider(tabId).orEmpty()),
            )
            val updated = transform(current)
            result = updated
            if (updated === current && tabId in map) map else map + (tabId to updated)
        }
        return requireNotNull(result)
    }

    companion object {
        const val ERROR_NO_CONTENT = "ERR_NO_CONTENT"
        const val ERROR_NO_TRANSLATIONS = "ERR_NO_TRANSLATIONS"
        const val ERROR_PAGE_UNAVAILABLE = "ERR_PAGE_UNAVAILABLE"
        private const val FIRST_BATCH_MAX_BLOCKS = 6
        private const val FIRST_BATCH_MAX_CHARS = 1800
        private const val BATCH_MAX_BLOCKS = 12
        private const val BATCH_MAX_CHARS = 3200
        private const val DEFAULT_POLL_INTERVAL_MS = 500L
        private val TRANSLATE_REQUEST_OPTIONS = AiRequestOptions(
            temperature = 0.2,
            enablePromptCache = false,
            cacheKeyPrefix = null,
        )
    }
}
