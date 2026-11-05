package com.demo.opencv.AI

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Request bodies, in the shapes the live Bolna API accepted on 4 Nov 2026. */
class BolnaPayloadsTest {

    private val settings = BolnaPayloads.AgentSettings(
        patientName = "Rajesh", languageCode = "mr", voiceId = "shubh",
        emergencyPhone = "98111 11111", alertWebhookUrl = "https://ntfy.sh/vakyam-family",
    )

    @Suppress("UNCHECKED_CAST")
    private fun task(agent: Map<String, Any?>): Map<String, Any?> =
        (agent.obj("agent_config")!!.list("tasks")!!.single() as Map<String, Any?>)

    @Test
    fun outboundAgentUsesSarvamInTheCallLanguageWith2dPipelines() {
        val agent = BolnaJson.parseObject(BolnaJson.write(BolnaPayloads.outboundAgent(settings)))!!
        val task = task(agent)
        assertEquals("conversation", task.str("task_type"))
        assertEquals(listOf(listOf("transcriber", "llm", "synthesizer")), task.obj("toolchain")!!.list("pipelines"))

        val tools = task.obj("tools_config")!!
        val transcriber = tools.obj("transcriber")!!
        assertEquals("sarvam", transcriber.str("provider"))
        assertEquals("saaras:v4", transcriber.str("model"))
        assertEquals("mr", transcriber.str("language"))
        assertEquals(300L, transcriber["endpointing"])

        val voice = tools.obj("synthesizer")!!.obj("provider_config")!!
        assertEquals("Shubh", voice.str("voice"))
        assertEquals("shubh", voice.str("voice_id"))
        assertEquals("bulbul:v3", voice.str("model"))
        assertEquals("mr", voice.str("language"))
        assertEquals("bulbul:v4-flash", BolnaCatalog.SARVAM_TTS_FLASH_MODEL)

        val llm = tools.obj("llm_agent")!!.obj("llm_config")!!
        assertEquals("google", llm.str("provider"))
        assertEquals("google", llm.str("family"))
        assertEquals("gemini-2.5-flash", llm.str("model"))

        val taskConfig = task.obj("task_config")!!
        assertEquals(100L, taskConfig["incremental_delay"])
        assertEquals(2L, taskConfig["number_of_words_for_interruption"])
        assertEquals(120L, taskConfig["call_terminate"])
        assertEquals("{opening_line}", agent.obj("agent_config")!!.str("agent_welcome_message"))
        assertFalse("the retired extraction task must not be sent", BolnaJson.write(agent).contains("\"extraction\""))
    }

    @Test
    fun everyLanguageGivesAPlainIsoCodeNeverALocale() {
        for (lang in BolnaCatalog.LANGUAGES) {
            val task = task(BolnaJson.parseObject(BolnaJson.write(BolnaPayloads.outboundAgent(settings.copy(languageCode = lang.code))))!!)
            val code = task.obj("tools_config")!!.obj("transcriber")!!.str("language")!!
            assertEquals(lang.code, code)
            assertFalse(code.contains("-"))
            assertTrue(lang.greeting.contains("{name}") && lang.inboundGreeting.contains("{name}"))
        }
        assertEquals(11, BolnaCatalog.LANGUAGES.size)
        assertEquals(16, BolnaCatalog.VOICES.size)
    }

    @Test
    fun sosToolsAreATransferAndACustomTaskWithPrintfParams() {
        val tools = BolnaPayloads.emergencyTools("Rajesh", "98111 11111", "https://ntfy.sh/x")!!
        @Suppress("UNCHECKED_CAST")
        val list = tools["tools"] as List<Map<String, Any?>>
        assertEquals(listOf("transfer_call", "custom_task"), list.map { it.str("key") })
        val params = tools.obj("tools_params")!!
        val transfer = BolnaJson.parseObject(params.obj(BolnaPayloads.TRANSFER_TOOL)!!.str("param"))!!
        assertEquals("+919811111111", transfer.str("call_transfer_number"))
        assertEquals("%(call_sid)s", transfer.str("call_sid"))
        val alert = params.obj(BolnaPayloads.ALERT_TOOL)!!
        assertEquals("https://ntfy.sh/x", alert.str("url"))
        assertTrue(alert.str("param")!!.contains("%(reason)s"))
        assertFalse(alert.str("param")!!.contains("{reason}"))

        assertNull(BolnaPayloads.emergencyTools("Rajesh", "", ""))
        assertEquals(1, (BolnaPayloads.emergencyTools("Rajesh", "+919811111111", null)!!["tools"] as List<*>).size)
    }

    @Test
    fun promptsOnlyUseKnownCallVariables() {
        val allowed = setOf("call_purpose", "patient_sentence", "raw_keywords", "urgency_level", "facial_tone",
            "tone_instructions", "recent_phrases", "call_language")
        val used = Regex("\\{([a-z_]+)\\}").findAll(BolnaPayloads.outboundSystemPrompt(settings)).map { it.groupValues[1] }.toSet()
        assertEquals(allowed, used)
        val payloadKeys = BolnaPayloads.callPayload(BolnaPayloads.CallRequest("a", "9876543210", patientSentence = "Hi"))
            .obj("user_data")!!.keys
        assertTrue("every prompt variable is filled on every call", payloadKeys.containsAll(used))
        // The inbound agent has no per-call data, so its prompt and greeting carry no variables at all.
        assertFalse(BolnaPayloads.inboundSystemPrompt(settings).contains("{"))
        assertFalse(BolnaPayloads.inboundAgent(settings).obj("agent_config")!!.str("agent_welcome_message")!!.contains("{"))
    }

    @Test
    fun dispositionsAskForTheReplyTheQuestionAndTheEta() {
        val body = BolnaPayloads.dispositions("agent-1", inbound = false)
        assertEquals("agent-1", body.str("agent_id"))
        @Suppress("UNCHECKED_CAST")
        val items = body["dispositions"] as List<Map<String, Any?>>
        assertEquals(listOf("caregiver_response", "caregiver_question_for_patient", "caregiver_coming", "caregiver_eta_minutes"),
            items.map { it.str("name") })
        assertTrue(items.all { it.str("category") == "Vakyam" })
        val coming = items.first { it.str("name") == "caregiver_coming" }
        assertEquals(true, coming["is_objective"])
        assertEquals(3, (coming["objective_options"] as List<*>).size)
        assertEquals("numeric", items.last().str("subjective_type"))
        assertEquals(5, (BolnaPayloads.dispositions("agent-2", inbound = true)["dispositions"] as List<*>).size)
    }

    @Test
    fun callPayloadCarriesTheSentenceAndNeverSendsAgentDataLanguage() {
        val request = BolnaPayloads.CallRequest(
            agentId = " agent-uuid ", recipientPhoneNumber = "9876543210", fromPhoneNumber = "+918012345678",
            patientName = "Rajesh", patientSentence = " Mujhe paani chahiye. ", rawKeywords = "paani, chahiye",
            typedLanguage = "Hinglish", callLanguage = "ta", tone = FacialTone.WARM,
            recentPhrases = listOf("Mujhe paani chahiye.", " ", "Main theek hoon."),
        )
        val json = BolnaJson.parseObject(BolnaJson.write(BolnaPayloads.callPayload(request)))!!
        assertEquals("agent-uuid", json.str("agent_id"))
        assertEquals("+919876543210", json.str("recipient_phone_number"))
        assertEquals("+918012345678", json.str("from_phone_number"))
        assertNull("language would 400 on a single-language agent", json["agent_data"])

        val user = json.obj("user_data")!!
        assertEquals("Mujhe paani chahiye.", user.str("patient_sentence"))
        assertEquals("ELEVATED", user.str("urgency_level"))
        assertEquals("WARM", user.str("facial_tone"))
        assertEquals(FacialTone.WARM.promptInstructions, user.str("tone_instructions"))
        assertEquals("Mujhe paani chahiye. | Main theek hoon.", user.str("recent_phrases"))
        assertEquals("Tamil", user.str("call_language"))
        assertEquals("MESSAGE", user.str("message_kind"))
        assertTrue(user.str("opening_line")!!.startsWith("வணக்கம்"))
        assertTrue(user.str("opening_line")!!.contains("Rajesh"))
        assertTrue(user.str("opening_line")!!.endsWith("Mujhe paani chahiye."))
    }

    @Test
    fun voiceOverrideIsTheOnlyAgentDataAndSosOpensWithTheEmergencyWord() {
        val request = BolnaPayloads.CallRequest("a", "+919876543210", patientSentence = "Help me",
            callLanguage = "hi", kind = BolnaPayloads.CallKind.SOS, voiceIdOverride = "shreya")
        val json = BolnaPayloads.callPayload(request)
        assertEquals(mapOf("voice_id" to "shreya"), json["agent_data"])
        assertTrue(json.obj("user_data")!!.str("opening_line")!!.startsWith("इमरजेंसी!"))
        assertEquals("shreya", BolnaCatalog.urgentVoiceFor("simran").id)
        assertEquals("ratan", BolnaCatalog.urgentVoiceFor("amit").id)
    }

    @Test
    fun fingerprintChangesWithAnythingTheAgentIsBuiltFrom() {
        val base = settings.fingerprint()
        assertEquals(base, settings.copy(emergencyPhone = "+919811111111").fingerprint())
        assertTrue(base != settings.copy(languageCode = "ta").fingerprint())
        assertTrue(base != settings.copy(voiceId = "priya").fingerprint())
        assertTrue(base != settings.copy(patientName = "Aarav").fingerprint())
    }

    @Test
    fun phoneNumbersNormaliseToE164() {
        assertEquals("+919876543210", BolnaPayloads.normalizePhoneE164("9876543210"))
        assertEquals("+919876543210", BolnaPayloads.normalizePhoneE164("09876543210"))
        assertEquals("+919876543210", BolnaPayloads.normalizePhoneE164("91 98765-43210"))
        assertEquals("+919876543210", BolnaPayloads.normalizePhoneE164("+91 (987) 654-3210"))
        assertEquals("+14155552671", BolnaPayloads.normalizePhoneE164("+1 415-555-2671"))
        assertEquals("+447911123456", BolnaPayloads.normalizePhoneE164("00447911123456"))
        assertEquals("", BolnaPayloads.normalizePhoneE164(""))
        assertEquals("", BolnaPayloads.normalizePhoneE164(null))
        assertEquals("", BolnaPayloads.normalizePhoneE164("abc"))
    }

    @Test
    fun urgencyAndLanguageDetection() {
        assertEquals("CRITICAL", BolnaPayloads.detectUrgencyLevel("I feel extreme pain in my chest."))
        assertEquals("CRITICAL", BolnaPayloads.detectUrgencyLevel("Mujhe saans lene mein takleef hai"))
        assertEquals("ELEVATED", BolnaPayloads.detectUrgencyLevel("Mujhe paani peena hai."))
        assertEquals("NORMAL", BolnaPayloads.detectUrgencyLevel("I want to listen to music."))
        assertEquals("NORMAL", BolnaPayloads.detectUrgencyLevel(null))
        assertEquals("hi", BolnaManager.resolveIsoLanguageCode("English", "Mujhe paani chahiye"))
        assertEquals("en", BolnaManager.resolveIsoLanguageCode("English", "I want to read a book."))
        assertEquals("od", BolnaManager.resolveIsoLanguageCode("Odia"))
        assertNotNull(BolnaCatalog.language("xx")) // unknown codes fall back, never crash
        assertEquals("hi", BolnaCatalog.language("xx").code)
    }

    @Test
    fun liveBridgeToolsHaveStrictRequiredListsAndPreCallHoldMessages() {
        val withBridge = settings.copy(liveBridgeUrl = "https://vakyam-demo.trycloudflare.com/")
        val outbound = BolnaJson.parseObject(BolnaJson.write(BolnaPayloads.outboundAgent(withBridge)))!!
        val inbound = BolnaJson.parseObject(BolnaJson.write(BolnaPayloads.inboundAgent(withBridge)))!!

        for (agent in listOf(outbound, inbound)) {
            val apiTools = task(agent).obj("tools_config")!!.obj("api_tools")!!
            @Suppress("UNCHECKED_CAST")
            val toolsList = apiTools["tools"] as List<Map<String, Any?>>
            val names = toolsList.mapNotNull { it.str("name") }
            assertTrue(BolnaPayloads.LIVE_CONTEXT_TOOL in names)
            assertTrue(BolnaPayloads.LIVE_WAIT_TOOL in names)

            val sendTool = toolsList.first { it.str("name") == BolnaPayloads.LIVE_CONTEXT_TOOL }
            val sendRequired = sendTool.obj("parameters")!!.list("required")!!
            assertEquals("Every %(...)s placeholder in param must be required to prevent KeyError",
                listOf("question", "question_type"), sendRequired)
            assertTrue(sendTool.str("pre_call_message")!!.contains("Rajesh"))

            val waitTool = toolsList.first { it.str("name") == BolnaPayloads.LIVE_WAIT_TOOL }
            val waitRequired = waitTool.obj("parameters")!!.list("required")!!
            assertEquals(listOf("wait"), waitRequired)
            assertTrue(waitTool.str("pre_call_message")!!.contains("Rajesh"))

            val params = apiTools.obj("tools_params")!!
            val sendParam = params.obj(BolnaPayloads.LIVE_CONTEXT_TOOL)!!
            assertEquals("https://vakyam-demo.trycloudflare.com/bolna/live-turn", sendParam.str("url"))
            assertEquals("POST", sendParam.str("method"))
            assertTrue(sendParam.str("param")!!.contains("%(question)s"))
            assertTrue(sendParam.str("param")!!.contains("%(question_type)s"))

            val waitParam = params.obj(BolnaPayloads.LIVE_WAIT_TOOL)!!
            assertEquals("https://vakyam-demo.trycloudflare.com/bolna/live-wait", waitParam.str("url"))
            assertEquals("POST", waitParam.str("method"))
            assertTrue(waitParam.str("param")!!.contains("%(wait)s"))
        }

        // Prompts with liveBridgeUrl must still use only known call variables and zero '{' in inbound prompt
        val allowed = setOf("call_purpose", "patient_sentence", "raw_keywords", "urgency_level", "facial_tone",
            "tone_instructions", "recent_phrases", "call_language")
        val used = Regex("\\{([a-z_]+)\\}").findAll(BolnaPayloads.outboundSystemPrompt(withBridge)).map { it.groupValues[1] }.toSet()
        assertEquals(allowed, used)
        assertFalse(BolnaPayloads.inboundSystemPrompt(withBridge).contains("{"))
        assertTrue(withBridge.fingerprint() != settings.fingerprint())
    }

    @Test
    fun normalizeBridgeBaseUrlAndCurlGenerator() {
        assertEquals(
            "https://demo.ngrok-free.app",
            BolnaPayloads.normalizeBridgeBaseUrl("https://demo.ngrok-free.app/bolna/live-turn/")
        )
        assertEquals(
            "https://demo.ngrok-free.app",
            BolnaPayloads.normalizeBridgeBaseUrl("https://demo.ngrok-free.app/bolna/live-wait")
        )
        val curl = BolnaPayloads.generateCurlCommands("https://demo.ngrok-free.app")
        assertTrue(curl.contains("https://demo.ngrok-free.app/bolna/live-turn"))
        assertTrue(curl.contains("https://demo.ngrok-free.app/bolna/live-wait"))
        assertTrue(curl.contains("%(question)s"))
        assertTrue(curl.contains("%(question_type)s"))
        assertTrue(curl.contains("%(wait)s"))
    }
}
