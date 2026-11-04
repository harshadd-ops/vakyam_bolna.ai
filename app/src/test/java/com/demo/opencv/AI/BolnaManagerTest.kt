package com.demo.opencv.AI

import com.demo.opencv.UserDataManager
import com.demo.opencv.textEntry.TextEntryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BolnaManagerTest {

    @Test
    fun testNormalizePhoneE164HandlesIndianAndInternationalFormats() {
        assertEquals("+919876543210", BolnaManager.normalizePhoneE164("9876543210"))
        assertEquals("+919876543210", BolnaManager.normalizePhoneE164("09876543210"))
        assertEquals("+919876543210", BolnaManager.normalizePhoneE164("91 98765-43210"))
        assertEquals("+919876543210", BolnaManager.normalizePhoneE164("+91 (987) 654-3210"))
        assertEquals("+14155552671", BolnaManager.normalizePhoneE164("+1 415-555-2671"))
        assertEquals("+447911123456", BolnaManager.normalizePhoneE164("00447911123456"))
        assertEquals("", BolnaManager.normalizePhoneE164(""))
        assertEquals("", BolnaManager.normalizePhoneE164(null))
    }

    @Test
    fun testResolveIsoLanguageCodeMapsEnglishHinglishAndAllIndianLanguages() {
        assertEquals("en", BolnaManager.resolveIsoLanguageCode("English", "I want to read a book."))
        assertEquals("hi", BolnaManager.resolveIsoLanguageCode("Hinglish", "I want water."))
        assertEquals("hi", BolnaManager.resolveIsoLanguageCode("Hindi", "Hello"))
        assertEquals("hi", BolnaManager.resolveIsoLanguageCode("English", "Mujhe paani chahiye"))
        assertEquals("mr", BolnaManager.resolveIsoLanguageCode("Marathi", "Mala paani pahije"))
        assertEquals("ta", BolnaManager.resolveIsoLanguageCode("Tamil", "Thanneer vendum"))
        assertEquals("te", BolnaManager.resolveIsoLanguageCode("Telugu", "Manchi neellu kavali"))
        assertEquals("bn", BolnaManager.resolveIsoLanguageCode("Bengali", "Aamar jol chai"))
        assertEquals("gu", BolnaManager.resolveIsoLanguageCode("Gujarati", "Mane paani joiye"))
        assertEquals("kn", BolnaManager.resolveIsoLanguageCode("Kannada", "Nanage neeru beku"))
        assertEquals("ml", BolnaManager.resolveIsoLanguageCode("Malayalam", "Enikku vellam venam"))
        assertEquals("pa", BolnaManager.resolveIsoLanguageCode("Punjabi", "Mainu paani chahida"))
        assertEquals("od", BolnaManager.resolveIsoLanguageCode("Odia", "Mate pani dorkar"))
    }

    @Test
    fun testResolveFacialToneMapsExpressionAndUrgency() {
        assertEquals("URGENT", BolnaManager.resolveFacialTone(0.8f, "CRITICAL"))
        assertEquals("WARM", BolnaManager.resolveFacialTone(0.75f, "NORMAL"))
        assertEquals("CALM", BolnaManager.resolveFacialTone(0.20f, "NORMAL"))
        assertEquals("CALM", BolnaManager.resolveFacialTone(null, "ELEVATED"))
    }

    @Test
    fun testDetectUrgencyLevelClassifiesCriticalElevatedAndNormal() {
        assertEquals("CRITICAL", BolnaManager.detectUrgencyLevel("I feel extreme pain in my chest."))
        assertEquals("CRITICAL", BolnaManager.detectUrgencyLevel("Mujhe bahut zyada dard ho raha hai aur dawai chahiye."))
        assertEquals("CRITICAL", BolnaManager.detectUrgencyLevel("Caregiver, the phone is overheating. Please unplug the charger."))
        assertEquals("ELEVATED", BolnaManager.detectUrgencyLevel("Mujhe paani peena hai."))
        assertEquals("ELEVATED", BolnaManager.detectUrgencyLevel("I want to go to the bathroom."))
        assertEquals("NORMAL", BolnaManager.detectUrgencyLevel("I want to listen to music."))
        assertEquals("NORMAL", BolnaManager.detectUrgencyLevel(""))
        assertEquals("NORMAL", BolnaManager.detectUrgencyLevel(null))
    }

    @Test
    fun testBuildCallPayloadJsonMatchesBolnaV2SchemaWithLanguageAgentData() {
        val request = BolnaManager.BolnaCallRequest(
            agentId = "agent-uuid-1234",
            recipientPhoneNumber = "9876543210",
            fromPhoneNumber = "+918012345678",
            patientName = "Rajesh",
            patientSentence = "Mujhe paani chahiye.",
            rawKeywords = "paani, chahiye",
            language = "Hinglish",
            urgencyLevel = BolnaManager.detectUrgencyLevel("Mujhe paani chahiye."),
            recentPhrases = listOf("Mujhe paani chahiye.", "Main theek hoon.")
        )

        val json = BolnaManager.buildCallPayloadJson(request)

        assertEquals("agent-uuid-1234", BolnaManager.extractJsonString(json, "agent_id"))
        assertEquals("+919876543210", BolnaManager.extractJsonString(json, "recipient_phone_number"))
        assertEquals("+918012345678", BolnaManager.extractJsonString(json, "from_phone_number"))

        val userDataObj = BolnaManager.extractJsonObject(json, "user_data")
        assertNotNull(userDataObj)
        assertEquals("Rajesh", BolnaManager.extractJsonString(userDataObj!!, "patient_name"))
        assertEquals("Mujhe paani chahiye.", BolnaManager.extractJsonString(userDataObj, "patient_sentence"))
        assertEquals("paani, chahiye", BolnaManager.extractJsonString(userDataObj, "raw_keywords"))
        assertEquals("ELEVATED", BolnaManager.extractJsonString(userDataObj, "urgency_level"))
        assertEquals("CALM", BolnaManager.extractJsonString(userDataObj, "facial_tone"))
        assertEquals("Hinglish", BolnaManager.extractJsonString(userDataObj, "language"))
        assertEquals("Mujhe paani chahiye. | Main theek hoon.", BolnaManager.extractJsonString(userDataObj, "recent_phrases"))
        assertEquals("Vakyam_AAC_v2", BolnaManager.extractJsonString(userDataObj, "app_source"))

        val agentDataObj = BolnaManager.extractJsonObject(json, "agent_data")
        assertNotNull(agentDataObj)
        assertEquals("hi", BolnaManager.extractJsonString(agentDataObj!!, "language"))
        assertNull("agent_data must obey oneOf (language OR voice_id, never both)", BolnaManager.extractJsonString(agentDataObj, "voice_id"))
    }

    @Test
    fun testBuildCallPayloadJsonHonorsAgentDataOneOfVoiceIdRule() {
        val request = BolnaManager.BolnaCallRequest(
            agentId = "agent-uuid-5678",
            recipientPhoneNumber = "+919876543210",
            patientSentence = "I need my medicine now.",
            language = "English",
            overrideVoiceId = "rohan"
        )

        val json = BolnaManager.buildCallPayloadJson(request)
        val agentDataObj = BolnaManager.extractJsonObject(json, "agent_data")
        assertNotNull(agentDataObj)
        assertEquals("rohan", BolnaManager.extractJsonString(agentDataObj!!, "voice_id"))
        assertNull("agent_data must omit language when voice_id is provided", BolnaManager.extractJsonString(agentDataObj, "language"))
    }

    @Test
    fun testBuildV2AgentConfigJsonUses2DPipelinesAndSarvamBulbulV3() {
        val json = BolnaManager.buildV2AgentConfigJson(
            agentName = "Vakyam_Test_Envoy",
            webhookUrl = "https://example.org/bolna/webhook",
            sarvamVoiceId = "simran",
            sarvamVoiceName = "Simran",
            sarvamModel = "bulbul:v3",
            transferPhoneNumber = "9876543210"
        )

        assertTrue(json.contains("\"agent_name\":\"Vakyam_Test_Envoy\""))
        assertTrue(json.contains("\"webhook_url\":\"https://example.org/bolna/webhook\""))
        assertTrue("Bolna V2 requires a 2D array for toolchain.pipelines", json.contains("\"pipelines\":[[\"transcriber\",\"llm\",\"synthesizer\"]]"))
        assertTrue(json.contains("\"provider\":\"sarvam\""))
        assertTrue(json.contains("\"model\":\"saaras:v4\""))
        assertTrue(json.contains("\"language\":\"hi\""))
        assertTrue(json.contains("\"model\":\"bulbul:v3\""))
        assertTrue(json.contains("\"voice\":\"Simran\""))
        assertTrue(json.contains("\"voice_id\":\"simran\""))
        assertTrue(json.contains("\"call_transfer_number\":\"+919876543210\""))
        assertTrue(json.contains("\"incremental_delay\":100"))
        assertTrue(json.contains("\"number_of_words_for_interruption\":2"))
        assertTrue(json.contains("\"task_type\":\"summarization\""))
        assertTrue(json.contains("\"task_type\":\"extraction\""))
    }

    @Test
    fun testParseExecutionResponseHandlesNonTerminalCallDisconnectedWithoutExtractedData() {
        val disconnectedPendingExtraction = """
            {
              "id": "exec-001",
              "status": "call-disconnected",
              "transcript": "Agent: Namaste, Rajesh needs water.\nUser: Okay I am coming.",
              "extracted_data": null
            }
        """.trimIndent()

        val status = BolnaManager.parseExecutionResponse(disconnectedPendingExtraction)
        assertEquals("exec-001", status.executionId)
        assertEquals("call-disconnected", status.status)
        assertFalse("call-disconnected with null extracted_data must remain non-terminal until extraction finishes", status.terminal)
    }

    @Test
    fun testParseExecutionResponseExtractsCaregiverResponseAndYesNoQuestionWhenCompleted() {
        val completedJson = """
            {
              "id": "exec-002",
              "status": "completed",
              "transcript": "Agent: Rajesh says he needs water.\nCaregiver: I am bringing it in two minutes. Should I bring warm water?",
              "extracted_data": {
                "caregiver_response": "Caregiver is bringing water in 2 minutes.",
                "caregiver_eta_minutes": 2,
                "caregiver_question_for_patient": "Should I bring warm water?"
              }
            }
        """.trimIndent()

        val status = BolnaManager.parseExecutionResponse(completedJson)
        assertEquals("exec-002", status.executionId)
        assertEquals("completed", status.status)
        assertTrue(status.terminal)
        assertEquals("Caregiver is bringing water in 2 minutes.", status.caregiverResponse)
        assertEquals("Should I bring warm water?", status.caregiverQuestionForPatient)
    }

    @Test
    fun testExtractCaregiverYesNoQuestionFallsBackToTranscriptAndIgnoresAgentLines() {
        val transcript = """
            Agent: Do you hear me clearly?
            Caregiver: Yes I hear you. Kya aapko garam paani chahiye?
            Agent: Thank you, I will ask the patient.
        """.trimIndent()

        val extracted = BolnaManager.extractCaregiverYesNoQuestion("none", transcript)
        assertEquals("Kya aapko garam paani chahiye?", extracted)
    }

    @Test
    fun testTriggerOutboundCallGracefullyHandlesNullContextAndGeneratingPlaceholder() {
        val manager = BolnaManager.getInstance()

        var callbackResult: BolnaManager.BolnaCallResult? = null
        manager.triggerOutboundCall(null, "Generating...", "water", "English") {
            callbackResult = it
        }
        val skipped = callbackResult
        assertNotNull(skipped)
        assertFalse(skipped!!.success)
        assertEquals("skipped", skipped.status)

        var nullCtxResult: BolnaManager.BolnaCallResult? = null
        manager.triggerOutboundCall(null, "I want water.", "water", "English") {
            nullCtxResult = it
        }
        val uninit = nullCtxResult
        assertNotNull(uninit)
        assertFalse(uninit!!.success)
        assertEquals("uninitialized", uninit.status)
    }

    @Test
    fun testParseExecutionResponseTerminalErrorAndInProgressStates() {
        val inProgress = BolnaManager.parseExecutionResponse("""{"id":"exec-10","status":"in-progress"}""")
        assertEquals("in-progress", inProgress.status)
        assertFalse(inProgress.terminal)

        val noAnswer = BolnaManager.parseExecutionResponse("""{"id":"exec-11","status":"no-answer","error_message":"Recipient did not pick up"}""")
        assertEquals("no-answer", noAnswer.status)
        assertTrue(noAnswer.terminal)
        assertEquals("Recipient did not pick up", noAnswer.errorMessage)
    }

    @Test
    fun testTextEntryManagerFinishedModeRightGazeInvokesBolnaWithoutLeavingFinishedScreen() {
        val manager = TextEntryManager()
        manager.displays.finished = true

        // Input 2 (Right Gaze / Call via Bolna) must keep finished = true
        manager.manageUserInput(2, false)
        assertTrue(manager.displays.finished)

        // Input 5 (Right-Up Gaze / Back) returns to typing
        manager.manageUserInput(5, false)
        assertFalse(manager.displays.finished)
    }

    @Test
    fun testUserDataManagerBolnaSettingsPersistInMemoryWithoutDataStore() {
        val udm = UserDataManager()
        assertEquals("", udm.bolnaApiKey)
        assertEquals("", udm.bolnaAgentId)
        assertEquals("", udm.bolnaCaregiverPhone)
        assertEquals("Patient", udm.bolnaPatientName)

        udm.bolnaApiKey = "  bn-live-secret-key  "
        udm.bolnaAgentId = "  agent-123  "
        udm.bolnaCaregiverPhone = " +919876543210 "
        udm.bolnaPatientName = "  Aarav  "

        assertEquals("bn-live-secret-key", udm.bolnaApiKey)
        assertEquals("agent-123", udm.bolnaAgentId)
        assertEquals("+919876543210", udm.bolnaCaregiverPhone)
        assertEquals("Aarav", udm.bolnaPatientName)
    }
}
