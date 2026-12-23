package com.github.gbandszxc.yuuka.ai.autofill

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.StreamEvent
import com.github.gbandszxc.yuuka.ai.ToolSpec
import com.github.gbandszxc.yuuka.ai.wireText
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfile
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.data.repository.ProfileVaultState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

class SmartAutofillTest {
    private val sentinelProfile = AutofillProfile(
        id = "prof-1",
        label = "Personal",
        fullName = "SENTINEL_NAME",
        email = "sentinel@example.invalid",
        phone = "+86 138-0013-8000 SENTINEL_PHONE",
        organization = "SENTINEL_ORG",
        jobTitle = "SENTINEL_TITLE",
        addressLine1 = "SENTINEL_ADDR",
        addressLine2 = "SENTINEL_APT",
        city = "SENTINEL_CITY",
        stateProvince = "SENTINEL_STATE",
        postalCode = "SENTINEL_ZIP",
        country = "China",
        website = "https://sentinel.example.invalid",
        notes = "SENTINEL_NOTES",
        customFields = mapOf("student_id" to "SENTINEL_CUSTOM"),
    )

    private val aiProfile = AiProviderProfile(
        id = "ai-1",
        presetId = "custom",
        name = "Fast",
        protocol = AiApiProtocol.OpenAiChat,
        baseUrl = "https://api.example.com/v1",
        apiKey = "sk-test",
        model = "fast-model",
    )

    private val sampleFields = listOf(
        ScannedFormField("af1", "input", "text", "full_name", "name", "name", "Name", "Full Name", "Contact", 0),
        ScannedFormField("af2", "input", "tel", "phone", "phone", "tel", "Phone", "Phone Number", "Contact", 0),
        ScannedFormField("af3", "input", "email", "email", "email", "email", "Email", "Email", "Contact", 0),
        ScannedFormField(
            id = "af4",
            tag = "select",
            type = "select",
            name = "country",
            htmlId = "country",
            autocomplete = "country",
            placeholder = "",
            label = "Country",
            sectionHeading = "Address",
            currentValueLength = 0,
            options = listOf(
                AutofillFieldOption("US", "United States"),
                AutofillFieldOption("CN", "China"),
                AutofillFieldOption("JP", "Japan"),
            ),
        ),
        ScannedFormField("af5", "textarea", "textarea", "bio", "bio", "", "Tell us about you", "Bio", "About", 0),
    )

    @Test
    fun desensitizedPromptsNeverLeakRawPiiSentinels() {
        val (systemPrompt, userPrompt) = AutofillDesensitizer.buildMatchPrompts(
            fields = sampleFields,
            profile = sentinelProfile,
            privacyMode = AutofillPrivacyMode.DesensitizedOnly,
        )
        val combined = "$systemPrompt\n$userPrompt"
        val sentinels = listOf(
            "SENTINEL_NAME",
            "sentinel@example.invalid",
            "SENTINEL_PHONE",
            "SENTINEL_ORG",
            "SENTINEL_TITLE",
            "SENTINEL_ADDR",
            "SENTINEL_APT",
            "SENTINEL_CITY",
            "SENTINEL_STATE",
            "SENTINEL_ZIP",
            "sentinel.example.invalid",
            "SENTINEL_NOTES",
            "SENTINEL_CUSTOM",
        )
        for (sentinel in sentinels) {
            assertFalse(combined.contains(sentinel), "Prompt leaked sentinel: $sentinel")
        }
        assertTrue(userPrompt.contains("{{FULL_NAME}}"))
        assertTrue(userPrompt.contains("{{PHONE}}"))
        assertTrue(userPrompt.contains("{{ADDR_1}}"))
        assertTrue(userPrompt.contains("{{CUSTOM_STUDENT_ID}}"))

        val (_, draftUserPrompt) = AutofillDesensitizer.buildMatchPrompts(
            fields = sampleFields,
            profile = sentinelProfile,
            privacyMode = AutofillPrivacyMode.AllowTextDrafting,
        )
        assertTrue(draftUserPrompt.contains("SENTINEL_NAME"))
        assertTrue(draftUserPrompt.contains("SENTINEL_ADDR"))
        assertTrue(draftUserPrompt.contains("SENTINEL_CUSTOM"))
    }

    @Test
    fun resolveTemplateAndTransformsWorkLocally() {
        val profile = AutofillProfile(
            id = "p",
            label = "Work",
            fullName = "Ada Lovelace",
            phone = "+86 138-0013-8000",
            country = "China",
            city = "London",
            addressLine1 = "12 St James",
        )
        assertEquals(
            "8613800138000",
            AutofillDesensitizer.resolveTemplate("{{PHONE}}", "digits_only", profile, allowLiteralValues = false),
        )
        assertEquals(
            "138-0013-8000",
            AutofillDesensitizer.resolveTemplate("{{PHONE}}", "strip_country_code", profile, allowLiteralValues = false),
        )
        assertEquals(
            "13800138000",
            AutofillDesensitizer.applyTransform("+8613800138000", "strip_country_code"),
        )
        assertEquals(
            "LONDON",
            AutofillDesensitizer.resolveTemplate("{{CITY}}", "uppercase", profile, allowLiteralValues = false),
        )
        assertEquals(
            "Ada",
            AutofillDesensitizer.resolveTemplate("{{FULL_NAME}}", "first_name", profile, allowLiteralValues = false),
        )
        assertEquals(
            "Lovelace",
            AutofillDesensitizer.resolveTemplate("{{FULL_NAME}}", "last_name", profile, allowLiteralValues = false),
        )
        assertEquals(
            "CN",
            AutofillDesensitizer.resolveTemplate("{{COUNTRY}}", "country_code_2", profile, allowLiteralValues = false),
        )
        assertNull(
            AutofillDesensitizer.resolveTemplate("literal text", null, profile, allowLiteralValues = false),
        )
        assertNull(
            AutofillDesensitizer.resolveTemplate("{{EMAIL}}", null, profile, allowLiteralValues = false),
        )
        assertEquals(
            "Drafted bio",
            AutofillDesensitizer.resolveTemplate("Drafted bio", null, profile, allowLiteralValues = true),
        )
    }

    @Test
    fun isForbiddenFieldRejectsPasswordsHiddenOtpCaptchaChineseAndCards() {
        assertTrue(AutofillDesensitizer.isForbiddenField("password", "user", "u", "", "", "Password"))
        assertTrue(AutofillDesensitizer.isForbiddenField("hidden", "csrf", "c", "", "", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("file", "avatar", "a", "", "", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("submit", "go", "g", "", "", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("button", "b", "b", "", "", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("image", "img", "i", "", "", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("reset", "rst", "r", "", "", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("text", "otp", "otp", "", "", "Code"))
        assertTrue(AutofillDesensitizer.isForbiddenField("text", "code", "code", "one-time-code", "", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("text", "captcha_in", "cap", "", "Enter captcha", ""))
        assertTrue(AutofillDesensitizer.isForbiddenField("text", "vcode", "vcode", "", "请输入验证码", "短信验证码"))
        assertTrue(AutofillDesensitizer.isForbiddenField("text", "card", "c1", "cc-number", "", "Card number"))
        assertTrue(AutofillDesensitizer.isForbiddenField("text", "cvv", "c2", "", "CVV", "Security code"))

        assertFalse(AutofillDesensitizer.isForbiddenField("text", "full_name", "name", "name", "Your name", "Name"))
        assertFalse(AutofillDesensitizer.isForbiddenField("email", "email", "email", "email", "Email", "Email"))
        assertFalse(AutofillDesensitizer.isForbiddenField("tel", "phone", "phone", "tel", "Phone", "Phone"))
    }

    @Test
    fun parseProposalsValidatesSelectOptionsAndBlocksHallucinatedLiteralsInDesensitizedMode() {
        val rawResponse = """
            ```json
            {
              "matches": [
                {"fieldId": "af1", "template": "{{FULL_NAME}}"},
                {"fieldId": "af2", "template": "{{PHONE}}", "transform": "digits_only"},
                {"fieldId": "af3", "template": "hallucinated@bad.example"},
                {"fieldId": "af4", "template": "CN"},
                {"fieldId": "af5", "template": "Hello from drafting mode"}
              ]
            }
            ```
        """.trimIndent()

        val desensitized = AutofillDesensitizer.parseProposals(
            rawJson = rawResponse,
            fields = sampleFields,
            profile = sentinelProfile,
            privacyMode = AutofillPrivacyMode.DesensitizedOnly,
        )
        assertEquals(listOf("af1", "af2", "af4"), desensitized.map { it.fieldId })
        assertEquals("SENTINEL_NAME", desensitized.first { it.fieldId == "af1" }.proposedValue)
        assertTrue(desensitized.first { it.fieldId == "af2" }.sensitive)
        assertEquals("CN", desensitized.first { it.fieldId == "af4" }.proposedValue)

        val invalidSelect = AutofillDesensitizer.parseProposals(
            rawJson = """{"matches":[{"fieldId":"af4","template":"ZZ"}]}""",
            fields = sampleFields,
            profile = sentinelProfile,
            privacyMode = AutofillPrivacyMode.AllowTextDrafting,
        )
        assertTrue(invalidSelect.isEmpty())

        val drafted = AutofillDesensitizer.parseProposals(
            rawJson = rawResponse,
            fields = sampleFields,
            profile = sentinelProfile,
            privacyMode = AutofillPrivacyMode.AllowTextDrafting,
        )
        assertEquals(listOf("af1", "af2", "af3", "af4", "af5"), drafted.map { it.fieldId })
        assertEquals("Hello from drafting mode", drafted.first { it.fieldId == "af5" }.proposedValue)
    }

    @Test
    fun controllerScansMatchesTogglesEditsAndAppliesSelected() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var capturedPrompt = ""
            var capturedOptions: AiRequestOptions? = null
            var appliedAssignmentsJson = ""

            val scanPayload = JSONObject()
                .put("url", "https://example.org/signup")
                .put(
                    "fields",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("id", "af1")
                                .put("tag", "input")
                                .put("type", "text")
                                .put("name", "full_name")
                                .put("label", "Full Name"),
                        )
                        .put(
                            JSONObject()
                                .put("id", "af2")
                                .put("tag", "input")
                                .put("type", "email")
                                .put("name", "email")
                                .put("label", "Email"),
                        )
                        .put(
                            JSONObject()
                                .put("id", "af_otp")
                                .put("tag", "input")
                                .put("type", "text")
                                .put("name", "otp")
                                .put("label", "验证码"),
                        ),
                )

            val fakeTransport = object : AiStreamTransport {
                override suspend fun stream(
                    profile: AiProviderProfile,
                    sessionId: String,
                    systemPrompt: String,
                    tools: List<ToolSpec>,
                    messages: List<AgentMessage>,
                    options: AiRequestOptions,
                    onEvent: suspend (StreamEvent) -> Unit,
                ) {
                    capturedOptions = options
                    capturedPrompt = systemPrompt + "\n" + messages.filterIsInstance<AgentMessage.User>().joinToString("\n") { it.wireText() }
                    onEvent(
                        StreamEvent.TextDelta(
                            """{"matches":[{"fieldId":"af1","template":"{{FULL_NAME}}"},{"fieldId":"af2","template":"{{EMAIL}}"},{"fieldId":"af_otp","template":"{{PHONE}}"}]}""",
                        ),
                    )
                    onEvent(StreamEvent.Usage(AiUsage(inputTokens = 100, outputTokens = 25)))
                    onEvent(StreamEvent.Finished("stop"))
                }
            }

            val controller = SmartAutofillController(
                scope = scope,
                aiConfigState = { AiConfigState(account = "acc", profiles = listOf(aiProfile), activeProfileId = aiProfile.id) },
                profileVaultState = { ProfileVaultState(account = "acc", profiles = listOf(sentinelProfile), defaultProfileId = sentinelProfile.id) },
                llmClient = fakeTransport,
                evalJs = { _, script ->
                    if (script.contains("scanForms()")) {
                        JSONObject.quote(scanPayload.toString())
                    } else {
                        appliedAssignmentsJson = script
                        JSONObject.quote("""{"applied":1}""")
                    }
                },
            )

            controller.scanAndMatch("tab-1")
            val matched = withTimeout(2_000L) {
                controller.tabStates.first { map ->
                    val st = map["tab-1"]
                    st != null && !st.isScanning && st.proposals.isNotEmpty()
                }["tab-1"]!!
            }

            assertFalse(capturedPrompt.contains("SENTINEL_NAME"))
            assertFalse(capturedPrompt.contains("sentinel@example.invalid"))
            assertFalse(capturedPrompt.contains("af_otp"))
            assertEquals(false, capturedOptions?.enablePromptCache)
            assertNull(capturedOptions?.cacheKeyPrefix)
            assertEquals(0.0, capturedOptions?.temperature)
            assertEquals("https://example.org/signup", matched.url)
            assertEquals(listOf("af1", "af2"), matched.proposals.map { it.fieldId })
            assertEquals(AiUsage(inputTokens = 100, outputTokens = 25), matched.usage)

            controller.toggleProposal("tab-1", "af2")
            controller.updateProposalValue("tab-1", "af1", "Edited Name")
            controller.applySelected("tab-1")

            val appliedState = withTimeout(2_000L) {
                controller.tabStates.first { map ->
                    val st = map["tab-1"]
                    st != null && !st.isApplying && st.appliedCount != null
                }["tab-1"]!!
            }

            assertEquals(1, appliedState.appliedCount)
            assertTrue(appliedAssignmentsJson.contains("Edited Name"))
            assertFalse(appliedAssignmentsJson.contains("sentinel@example.invalid"))

            controller.removeTabs(setOf("tab-1"))
            assertNull(controller.tabStates.value["tab-1"])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun controllerReportsMissingModelOrProfileWithoutCallingLlm() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var llmCalls = 0
            val transport = object : AiStreamTransport {
                override suspend fun stream(
                    profile: AiProviderProfile,
                    sessionId: String,
                    systemPrompt: String,
                    tools: List<ToolSpec>,
                    messages: List<AgentMessage>,
                    options: AiRequestOptions,
                    onEvent: suspend (StreamEvent) -> Unit,
                ) {
                    llmCalls++
                }
            }
            val noModelController = SmartAutofillController(
                scope = scope,
                aiConfigState = { AiConfigState(account = "acc") },
                profileVaultState = { ProfileVaultState(account = "acc", profiles = listOf(sentinelProfile)) },
                llmClient = transport,
                evalJs = { _, _ -> null },
            )
            noModelController.scanAndMatch("t1")
            assertEquals(SmartAutofillController.ERROR_NO_MODEL, noModelController.tabStates.value["t1"]?.error)

            val noProfileController = SmartAutofillController(
                scope = scope,
                aiConfigState = { AiConfigState(account = "acc", profiles = listOf(aiProfile), activeProfileId = aiProfile.id) },
                profileVaultState = { ProfileVaultState(account = "acc") },
                llmClient = transport,
                evalJs = { _, _ -> null },
            )
            noProfileController.scanAndMatch("t2")
            assertEquals(SmartAutofillController.ERROR_NO_PROFILE, noProfileController.tabStates.value["t2"]?.error)
            assertEquals(0, llmCalls)
        } finally {
            scope.cancel()
        }
    }
}
