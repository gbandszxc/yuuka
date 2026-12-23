package com.github.gbandszxc.yuuka.ai.autofill

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.collectCompletion
import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import com.github.gbandszxc.yuuka.data.repository.ProfileVaultState
import com.github.gbandszxc.yuuka.data.repository.ProfileVaultStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

class SmartAutofillController internal constructor(
    private val scope: CoroutineScope,
    private val aiConfigState: () -> AiConfigState,
    private val profileVaultState: () -> ProfileVaultState,
    private val llmClient: AiStreamTransport,
    private val evalJs: suspend (tabId: String, script: String) -> String?,
) {
    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        profileVault: ProfileVaultStore,
        llmClient: AiStreamTransport,
        evalJs: suspend (tabId: String, script: String) -> String?,
    ) : this(
        scope = scope,
        aiConfigState = { aiConfigs.states.value },
        profileVaultState = { profileVault.states.value },
        llmClient = llmClient,
        evalJs = evalJs,
    )

    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        profileVault: ProfileVaultStore,
        llmClient: AiStreamTransport,
        tabManager: BrowserTabManager,
    ) : this(
        scope = scope,
        aiConfigs = aiConfigs,
        profileVault = profileVault,
        llmClient = llmClient,
        evalJs = tabManager::evaluateJs,
    )

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _tabStates = MutableStateFlow<Map<String, TabAutofillState>>(emptyMap())
    val tabStates: StateFlow<Map<String, TabAutofillState>> = _tabStates.asStateFlow()

    fun selectProfile(tabId: String, profileId: String) {
        activeJobs.remove(tabId)?.cancel()
        updateTab(tabId) {
            it.copy(
                selectedProfileId = profileId,
                proposals = emptyList(),
                isScanning = false,
                isApplying = false,
                appliedCount = null,
                error = null,
            )
        }
    }

    fun setPrivacyMode(tabId: String, mode: AutofillPrivacyMode) {
        val current = _tabStates.value[tabId]
        if (current?.privacyMode == mode) return
        activeJobs.remove(tabId)?.cancel()
        updateTab(tabId) {
            it.copy(
                privacyMode = mode,
                proposals = emptyList(),
                isScanning = false,
                isApplying = false,
                appliedCount = null,
                error = null,
            )
        }
    }

    fun scanAndMatch(tabId: String) {
        activeJobs.remove(tabId)?.cancel()
        val aiState = aiConfigState()
        val aiProfile = aiState.profileFor(AiModelRole.Fast) ?: aiState.profileFor(AiModelRole.Default)
        if (aiProfile == null) {
            updateTab(tabId) { it.copy(isScanning = false, error = ERROR_NO_MODEL) }
            return
        }

        val vaultState = profileVaultState()
        val currentTab = _tabStates.value[tabId]
        val chosenProfile = currentTab?.selectedProfileId
            ?.let { id -> vaultState.profiles.firstOrNull { it.id == id } }
            ?: vaultState.defaultProfile
        if (chosenProfile == null) {
            updateTab(tabId) { it.copy(isScanning = false, error = ERROR_NO_PROFILE) }
            return
        }

        val privacyMode = currentTab?.privacyMode ?: AutofillPrivacyMode.DesensitizedOnly
        updateTab(tabId) {
            it.copy(
                selectedProfileId = chosenProfile.id,
                privacyMode = privacyMode,
                proposals = emptyList(),
                isScanning = true,
                isApplying = false,
                appliedCount = null,
                error = null,
            )
        }

        val jobRef = arrayOfNulls<Job>(1)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val rawScan = evalJs(tabId, SmartAutofillJs.scanScript())
                val scanned = parseScanResult(rawScan)
                if (scanned == null) {
                    if (isCurrentJob(tabId, jobRef[0])) {
                        updateTab(tabId) { it.copy(isScanning = false, error = ERROR_SCAN_UNAVAILABLE) }
                    }
                    return@launch
                }

                val safeFields = scanned.fields.filterNot {
                    AutofillDesensitizer.isForbiddenField(
                        type = it.type,
                        name = it.name,
                        htmlId = it.htmlId,
                        autocomplete = it.autocomplete,
                        placeholder = it.placeholder,
                        label = it.label,
                    )
                }
                if (safeFields.isEmpty()) {
                    if (isCurrentJob(tabId, jobRef[0])) {
                        updateTab(tabId) {
                            it.copy(
                                url = scanned.url.ifBlank { it.url },
                                scannedFields = emptyList(),
                                proposals = emptyList(),
                                isScanning = false,
                                error = ERROR_NO_FIELDS,
                            )
                        }
                    }
                    return@launch
                }

                updateTab(tabId) {
                    if (!isCurrentJob(tabId, jobRef[0])) it
                    else it.copy(url = scanned.url.ifBlank { it.url }, scannedFields = safeFields)
                }

                val (systemPrompt, userPrompt) = AutofillDesensitizer.buildMatchPrompts(
                    fields = safeFields,
                    profile = chosenProfile,
                    privacyMode = privacyMode,
                )
                val completion = llmClient.collectCompletion(
                    profile = aiProfile,
                    sessionId = "af-${UUID.randomUUID().toString().replace("-", "")}",
                    systemPrompt = systemPrompt,
                    messages = listOf(AgentMessage.User("af-user", userPrompt)),
                    options = AiRequestOptions(
                        temperature = 0.0,
                        enablePromptCache = false,
                        cacheKeyPrefix = null,
                    ),
                )
                coroutineContext.ensureActive()

                val proposals = AutofillDesensitizer.parseProposals(
                    rawJson = completion.text,
                    fields = safeFields,
                    profile = chosenProfile,
                    privacyMode = privacyMode,
                )
                if (isCurrentJob(tabId, jobRef[0])) {
                    updateTab(tabId) {
                        it.copy(
                            proposals = proposals,
                            isScanning = false,
                            usage = completion.usage,
                            error = if (proposals.isEmpty()) ERROR_NO_MATCHES else null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isCurrentJob(tabId, jobRef[0])) {
                    updateTab(tabId) {
                        it.copy(
                            isScanning = false,
                            error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: ERROR_SCAN_UNAVAILABLE,
                        )
                    }
                }
            } finally {
                val started = jobRef[0]
                if (started != null) activeJobs.remove(tabId, started)
            }
        }
        jobRef[0] = job
        activeJobs[tabId] = job
        job.start()
    }

    fun toggleProposal(tabId: String, fieldId: String) {
        updateTab(tabId) { state ->
            state.copy(
                appliedCount = null,
                proposals = state.proposals.map { proposal ->
                    if (proposal.fieldId == fieldId) proposal.copy(selected = !proposal.selected) else proposal
                },
            )
        }
    }

    fun updateProposalValue(tabId: String, fieldId: String, value: String) {
        updateTab(tabId) { state ->
            state.copy(
                appliedCount = null,
                proposals = state.proposals.map { proposal ->
                    if (proposal.fieldId == fieldId) proposal.copy(proposedValue = value) else proposal
                },
            )
        }
    }

    fun applySelected(tabId: String) {
        val current = _tabStates.value[tabId] ?: return
        if (current.isApplying || current.isScanning) return
        val selected = current.proposals.filter { it.selected && it.proposedValue.isNotBlank() }
        if (selected.isEmpty()) return

        val assignments = JSONArray()
        for (proposal in selected) {
            assignments.put(JSONObject().put("id", proposal.fieldId).put("value", proposal.proposedValue))
        }

        activeJobs.remove(tabId)?.cancel()
        updateTab(tabId) { it.copy(isApplying = true, appliedCount = null, error = null) }

        val jobRef = arrayOfNulls<Job>(1)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val raw = evalJs(tabId, SmartAutofillJs.applyScript(assignments.toString()))
                val applied = parseApplyResult(raw)
                if (isCurrentJob(tabId, jobRef[0])) {
                    updateTab(tabId) {
                        if (applied == null) {
                            it.copy(isApplying = false, error = ERROR_APPLY_FAILED)
                        } else {
                            it.copy(isApplying = false, appliedCount = applied, error = null)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isCurrentJob(tabId, jobRef[0])) {
                    updateTab(tabId) { it.copy(isApplying = false, error = ERROR_APPLY_FAILED) }
                }
            } finally {
                val started = jobRef[0]
                if (started != null) activeJobs.remove(tabId, started)
            }
        }
        jobRef[0] = job
        activeJobs[tabId] = job
        job.start()
    }

    fun onTabPageStarted(tabId: String, newUrl: String) {
        if (tabId !in _tabStates.value) return
        activeJobs.remove(tabId)?.cancel()
        updateTab(tabId) {
            it.copy(
                url = newUrl,
                scannedFields = emptyList(),
                proposals = emptyList(),
                isScanning = false,
                isApplying = false,
                appliedCount = null,
                error = null,
            )
        }
    }

    fun onTabUrlChanged(tabId: String, newUrl: String) {
        val existing = _tabStates.value[tabId] ?: return
        if (existing.url.isBlank()) return
        if (existing.url.substringBefore('#') == newUrl.substringBefore('#')) return
        onTabPageStarted(tabId, newUrl)
    }

    fun clearTab(tabId: String) {
        activeJobs.remove(tabId)?.cancel()
        _tabStates.update { it - tabId }
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        for (id in tabIds) {
            activeJobs.remove(id)?.cancel()
        }
        _tabStates.update { it - tabIds }
    }

    fun clearAll() {
        for (id in activeJobs.keys.toList()) {
            activeJobs.remove(id)?.cancel()
        }
        _tabStates.value = emptyMap()
    }

    private fun isCurrentJob(tabId: String, job: Job?): Boolean =
        job != null && activeJobs[tabId] === job

    private fun updateTab(tabId: String, transform: (TabAutofillState) -> TabAutofillState) {
        _tabStates.update { map ->
            val current = map[tabId] ?: TabAutofillState(tabId = tabId)
            map + (tabId to transform(current))
        }
    }

    private data class ScanPayload(
        val url: String,
        val fields: List<ScannedFormField>,
    )

    private fun parseScanResult(raw: String?): ScanPayload? {
        val unwrapped = decodeJsResult(raw) ?: return null
        return runCatching {
            when (val node = JSONTokener(unwrapped).nextValue()) {
                is JSONObject -> {
                    val url = node.optString("url", "")
                    val fields = parseFieldsArray(node.optJSONArray("fields") ?: JSONArray())
                    ScanPayload(url = url, fields = fields)
                }
                is JSONArray -> ScanPayload(url = "", fields = parseFieldsArray(node))
                else -> null
            }
        }.getOrNull()
    }

    private fun parseFieldsArray(array: JSONArray): List<ScannedFormField> {
        val fields = ArrayList<ScannedFormField>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isEmpty()) continue
            val optionsArray = obj.optJSONArray("options")
            val options = if (optionsArray == null) {
                emptyList()
            } else {
                buildList(optionsArray.length()) {
                    for (j in 0 until optionsArray.length()) {
                        val opt = optionsArray.optJSONObject(j) ?: continue
                        add(
                            AutofillFieldOption(
                                value = opt.optString("value", ""),
                                text = opt.optString("text", ""),
                            ),
                        )
                    }
                }
            }
            fields += ScannedFormField(
                id = id,
                tag = obj.optString("tag", ""),
                type = obj.optString("type", ""),
                name = obj.optString("name", ""),
                htmlId = obj.optString("htmlId", ""),
                autocomplete = obj.optString("autocomplete", ""),
                placeholder = obj.optString("placeholder", ""),
                label = obj.optString("label", ""),
                sectionHeading = obj.optString("sectionHeading", ""),
                currentValueLength = obj.optInt("currentValueLength", 0),
                options = options,
            )
        }
        return fields
    }

    private fun parseApplyResult(raw: String?): Int? {
        val unwrapped = decodeJsResult(raw) ?: return null
        return runCatching {
            val obj = JSONObject(unwrapped)
            if (obj.has("applied")) obj.optInt("applied", 0) else null
        }.getOrNull()
    }

    // WebView.evaluateJavascript returns a JSON-encoded string literal when JS returns JSON.stringify(...).
    private fun decodeJsResult(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            when (val token = JSONTokener(raw).nextValue()) {
                is String -> token
                is JSONObject, is JSONArray -> raw
                else -> null
            }
        }.getOrNull()
    }

    companion object {
        const val ERROR_NO_MODEL = "NO_MODEL"
        const val ERROR_NO_PROFILE = "NO_PROFILE"
        const val ERROR_SCAN_UNAVAILABLE = "SCAN_UNAVAILABLE"
        const val ERROR_NO_FIELDS = "NO_FIELDS"
        const val ERROR_NO_MATCHES = "NO_MATCHES"
        const val ERROR_APPLY_FAILED = "APPLY_FAILED"
    }
}
