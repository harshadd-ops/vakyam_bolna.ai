package com.demo.opencv.AI

import com.demo.opencv.UserDataManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/** End-to-end call flows against the scripted transport and hand-made Bolna replies. */
class BolnaManagerTest {

    private class FakeStore(var config: BolnaManager.Config) : BolnaManager.Store, BolnaManager.FingerprintAware {
        var fingerprint = ""
        var dispositions = ""
        var seen = ""
        override fun load() = config
        override fun saveAgentIds(outboundId: String, inboundId: String, fingerprint: String, dispositionsFor: String) {
            config = config.copy(agentId = outboundId, inboundAgentId = inboundId)
            this.fingerprint = fingerprint
            dispositions = dispositionsFor
        }
        override fun dispositionsFor() = dispositions
        override fun inboundSeen() = seen
        override fun saveInboundSeen(value: String) { seen = value }
        override fun savedFingerprint() = fingerprint
        override fun recentPhrases() = listOf("Mujhe paani chahiye.")
    }

    /** Records requests and answers them from a script. */
    private class ScriptedTransport(val handler: (method: String, path: String, body: String?) -> BolnaTransport.Response) : BolnaTransport {
        override val simulated = false
        val requests = ArrayList<Triple<String, String, String?>>()
        override fun request(method: String, path: String, apiKey: String, body: String?): BolnaTransport.Response {
            requests += Triple(method, path, body)
            return handler(method, path, body)
        }
    }

    private fun steppingClock(stepMs: Long = 700): () -> Long {
        val t = AtomicLong(1_000_000)
        return { t.addAndGet(stepMs) }
    }

    private fun manager(transport: BolnaTransport = HttpBolnaTransport(), clock: () -> Long = steppingClock()) =
        BolnaManager(transport, poster = { it.run() }, pollIntervalMs = 1, inboundIntervalMs = 1, clock = clock)

    private val demoConfig = BolnaManager.Config(
        apiKey = "", agentId = "", caregiverPhone = "9876543210", emergencyPhone = "+919811111111",
        patientName = "Rajesh", demoMode = true,
    )

    @Test
    fun simulatedCallWalksEveryPhaseAndBringsBackTheCaregiversQuestion() = runBlocking {
        val m = manager()
        val updates = ArrayList<BolnaManager.CallUpdate>()
        m.addListener { updates += it }
        val store = FakeStore(demoConfig)

        val result = m.runOutbound(store, store.config, BolnaManager.CallSpec("Mujhe paani chahiye.", "paani"), "+919876543210")

        assertTrue(result.success)
        assertEquals("completed", result.status)
        assertEquals("Kya aapko garam paani chahiye?", result.caregiverQuestionForPatient)
        val phases = updates.map { it.phase }.distinct()
        assertEquals(
            listOf(BolnaManager.Phase.DIALING, BolnaManager.Phase.QUEUED, BolnaManager.Phase.RINGING,
                BolnaManager.Phase.IN_PROGRESS, BolnaManager.Phase.WRAPPING_UP, BolnaManager.Phase.COMPLETED),
            phases,
        )
        val last = updates.last()
        assertTrue(last.simulated)
        assertTrue(last.finished)
        assertEquals("Kya aapko garam paani chahiye?", last.questionForPatient)
        assertEquals("+919876543210", last.answerBackNumber)
        assertTrue(last.reply!!.startsWith("She is coming in 2 minutes"))
    }

    @Test
    fun replyCallsNeverAskThePatientAnotherQuestion() = runBlocking {
        val m = manager()
        val updates = ArrayList<BolnaManager.CallUpdate>()
        m.addListener { updates += it }
        val store = FakeStore(demoConfig)
        m.runOutbound(store, store.config,
            BolnaManager.CallSpec("Rajesh answered YES", kind = BolnaPayloads.CallKind.REPLY), "+919876543210")
        assertNull(updates.last().questionForPatient)
        assertEquals(BolnaManager.Phase.COMPLETED, updates.last().phase)
    }

    @Test
    fun provisioningCreatesBothAgentsThenUpdatesWithoutDuplicatingExtractions() = runBlocking {
        var agents = 0
        val t = ScriptedTransport { method, path, _ ->
            when {
                method == "POST" && path == "/v2/agent" -> BolnaTransport.Response(201, """{"agent_id":"agent-${++agents}","state":"created"}""")
                method == "PUT" -> BolnaTransport.Response(200, """{"state":"updated"}""")
                path == "/dispositions/bulk" -> BolnaTransport.Response(201, """{"ids":["a"]}""")
                else -> BolnaTransport.Response(404, "")
            }
        }
        val m = manager(t)
        val store = FakeStore(demoConfig.copy(apiKey = "bn-test", demoMode = false))

        val first = m.provisionAgents(store)
        assertTrue(first.message, first.ok)
        assertEquals("agent-1", store.config.agentId)
        assertEquals("agent-2", store.config.inboundAgentId)
        assertEquals(2, t.requests.count { it.second == "/dispositions/bulk" })
        assertEquals(store.config.agentSettings.fingerprint(), store.fingerprint)

        val outboundBody = BolnaJson.parseObject(t.requests.first { it.second == "/v2/agent" }.third)!!
        assertEquals("{opening_line}", outboundBody.obj("agent_config")!!.str("agent_welcome_message"))

        t.requests.clear()
        val second = m.provisionAgents(store)
        assertTrue(second.ok)
        assertEquals(listOf("PUT", "PUT"), t.requests.filter { it.second.startsWith("/v2/agent") }.map { it.first })
        assertEquals(0, t.requests.count { it.second == "/dispositions/bulk" })
    }

    @Test
    fun provisioningSyncsGoogleGeminiProviderWhenGeminiKeyIsPresent() = runBlocking {
        var agents = 0
        val t = ScriptedTransport { method, path, _ ->
            when {
                method == "POST" && path == "/providers" -> BolnaTransport.Response(200, """{"provider_id":"prov-1"}""")
                method == "POST" && path == "/v2/agent" -> BolnaTransport.Response(201, """{"agent_id":"agent-${++agents}","state":"created"}""")
                path == "/dispositions/bulk" -> BolnaTransport.Response(201, """{"ids":["a"]}""")
                else -> BolnaTransport.Response(404, "")
            }
        }
        val m = manager(t)
        val store = FakeStore(demoConfig.copy(apiKey = "bn-test", geminiApiKey = "AQ.test-gemini", demoMode = false))
        val res = m.provisionAgents(store)
        assertTrue(res.message, res.ok)
        val providerReq = t.requests.firstOrNull { it.second == "/providers" }
        assertNotNull("Expected POST /providers for GOOGLE Gemini key", providerReq)
        val providerBody = BolnaJson.parseObject(providerReq!!.third)!!
        assertEquals("GOOGLE", providerBody.str("provider_name"))
        assertEquals("AQ.test-gemini", providerBody.str("provider_value"))
    }

    @Test
    fun provisioningRecreatesAnAgentDeletedFromTheDashboard() = runBlocking {
        val t = ScriptedTransport { method, path, _ ->
            when {
                method == "PUT" -> BolnaTransport.Response(404, """{"message":"Agent not found"}""")
                method == "POST" && path == "/v2/agent" -> BolnaTransport.Response(201, """{"agent_id":"fresh","state":"created"}""")
                else -> BolnaTransport.Response(201, "{}")
            }
        }
        val store = FakeStore(demoConfig.copy(apiKey = "bn", demoMode = false, agentId = "gone", inboundAgentId = "gone2"))
        assertTrue(manager(t).provisionAgents(store).ok)
        assertEquals("fresh", store.config.agentId)
    }

    @Test
    fun missedSosEscalatesToTheEmergencyContact() = runBlocking {
        val dialled = ArrayList<String>()
        val t = ScriptedTransport { method, path, body ->
            when {
                method == "POST" && path == "/call" -> {
                    val to = BolnaJson.parseObject(body)!!.str("recipient_phone_number")!!
                    dialled += to
                    BolnaTransport.Response(200, """{"status":"queued","execution_id":"exec-${dialled.size}"}""")
                }
                path == "/executions/exec-1" -> BolnaTransport.Response(200, """{"id":"exec-1","status":"no-answer"}""")
                path == "/executions/exec-2" -> BolnaTransport.Response(200,
                    """{"id":"exec-2","status":"completed","extracted_data":{"Vakyam":{"caregiver_response":{"subjective":"Calling an ambulance now.","objective":null,"status":"completed"}}}}""")
                else -> BolnaTransport.Response(404, "")
            }
        }
        val m = manager(t)
        val store = FakeStore(demoConfig.copy(apiKey = "bn", agentId = "agent", demoMode = false))
        val result = m.runOutbound(store, store.config,
            BolnaManager.CallSpec("Help", tone = FacialTone.URGENT, kind = BolnaPayloads.CallKind.SOS), "+919876543210")

        assertEquals(listOf("+919876543210", "+919811111111"), dialled)
        assertTrue(result.success)
        assertEquals("Calling an ambulance now.", result.caregiverResponse)
        val sosBody = BolnaJson.parseObject(t.requests.first { it.second == "/call" }.third)!!
        assertEquals("CRITICAL", sosBody.obj("user_data")!!.str("urgency_level"))
        assertEquals("SOS", sosBody.obj("user_data")!!.str("message_kind"))
        assertEquals("shreya", sosBody.obj("agent_data")!!.str("voice_id"))
    }

    @Test
    fun ordinaryMissedCallDoesNotEscalate() = runBlocking {
        val t = ScriptedTransport { method, path, _ ->
            if (method == "POST") BolnaTransport.Response(200, """{"execution_id":"e1"}""")
            else BolnaTransport.Response(200, """{"id":"e1","status":"busy"}""")
        }
        val m = manager(t)
        val updates = ArrayList<BolnaManager.CallUpdate>()
        m.addListener { updates += it }
        val store = FakeStore(demoConfig.copy(apiKey = "bn", agentId = "agent", demoMode = false))
        val result = m.runOutbound(store, store.config, BolnaManager.CallSpec("I want water"), "+919876543210")
        assertFalse(result.success)
        assertEquals(1, t.requests.count { it.second == "/call" })
        assertEquals("Line busy", updates.last().message)
    }

    @Test
    fun rejectedVoiceIsRetriedWithoutTheOverride() = runBlocking {
        var calls = 0
        val t = ScriptedTransport { method, _, body ->
            if (method == "POST") {
                calls++
                if (BolnaJson.parseObject(body)!!.containsKey("agent_data"))
                    BolnaTransport.Response(400, """{"message":"Provided voice is not available for the provider"}""")
                else BolnaTransport.Response(200, """{"execution_id":"e9"}""")
            } else BolnaTransport.Response(200, """{"id":"e9","status":"completed"}""")
        }
        val store = FakeStore(demoConfig.copy(apiKey = "bn", agentId = "agent", demoMode = false))
        val result = manager(t).runOutbound(store, store.config,
            BolnaManager.CallSpec("Please come", tone = FacialTone.URGENT), "+919876543210")
        assertTrue(result.success)
        assertEquals(2, calls)
    }

    @Test
    fun callDisconnectedWaitsForCompletedExtractions() = runBlocking {
        var polls = 0
        val t = ScriptedTransport { method, _, _ ->
            if (method == "POST") BolnaTransport.Response(200, """{"execution_id":"e2"}""")
            else {
                polls++
                if (polls < 3) BolnaTransport.Response(200, """{"id":"e2","status":"call-disconnected","extracted_data":null}""")
                else BolnaTransport.Response(200, """{"id":"e2","status":"completed","extracted_data":{"Vakyam":{"caregiver_question_for_patient":{"subjective":"Should I call the doctor?","status":"completed"}}}}""")
            }
        }
        val store = FakeStore(demoConfig.copy(apiKey = "bn", agentId = "agent", demoMode = false))
        val result = manager(t).runOutbound(store, store.config, BolnaManager.CallSpec("I have pain"), "+919876543210")
        assertEquals(3, polls)
        assertEquals("Should I call the doctor?", result.caregiverQuestionForPatient)
    }

    @Test
    fun inboundMonitorSkipsOldCallsAndSurfacesNewOnes() = runBlocking {
        val m = manager()
        val updates = ArrayList<BolnaManager.CallUpdate>()
        m.addListener { updates += it }
        val store = FakeStore(demoConfig)
        val sim = m.simulator()

        val old = sim.simulateIncomingCall("+919800000001")
        repeat(40) { m.pollInboundOnce(store) } // finishes the old call while... it was seen live; let it complete
        updates.clear()
        store.seen = old // as if it was shown before

        sim.simulateIncomingCall("+919822222222")
        var surfaced = 0
        repeat(60) { surfaced += m.pollInboundOnce(store) }
        assertEquals(1, surfaced)
        val done = updates.last()
        assertTrue(done.inbound)
        assertTrue(done.finished)
        assertEquals("+919822222222", done.answerBackNumber)
        assertEquals("Kya main aate hue aapke liye dawai le aaun?", done.questionForPatient)
        assertTrue(updates.any { it.phase.live })
    }

    @Test
    fun inboundBaselineDoesNotReplayCallsFromBeforeMonitoring() = runBlocking {
        val clock = steppingClock(5_000)
        val m = manager(clock = clock)
        val sim = m.simulator()
        sim.simulateIncomingCall()
        clock(); clock(); clock(); clock(); clock() // well past completion
        val store = FakeStore(demoConfig)
        assertEquals(0, m.pollInboundOnce(store))
        assertTrue(store.seen.isNotEmpty())
    }

    @Test
    fun unconfiguredCallFailsWithAClearMessage() {
        val m = manager()
        val updates = ArrayList<BolnaManager.CallUpdate>()
        m.addListener { updates += it }
        var result: BolnaManager.BolnaCallResult? = null
        m.placeCall(FakeStore(BolnaManager.Config(apiKey = "", agentId = "", caregiverPhone = "")),
            BolnaManager.CallSpec("I want water")) { result = it }
        assertEquals("unconfigured", result!!.status)
        assertTrue(updates.single().message.contains("Bolna API key"))
    }

    @Test
    fun generatingPlaceholderAndNullContextAreSafeNoOps() {
        val manager = BolnaManager.getInstance()
        var skipped: BolnaManager.BolnaCallResult? = null
        manager.triggerOutboundCall(null, "Generating...", "water", "English", { skipped = it })
        assertEquals("skipped", skipped!!.status)

        var uninitialised: BolnaManager.BolnaCallResult? = null
        manager.triggerOutboundCall(null, "I want water.", "water", "English", { uninitialised = it })
        assertEquals("uninitialized", uninitialised!!.status)
    }

    @Test
    fun configReportsWhatIsMissing() {
        assertEquals("Bolna API key", BolnaManager.Config("", "a", caregiverPhone = "9876543210").missingForCall())
        assertTrue(BolnaManager.Config("bn", "", caregiverPhone = "9876543210").missingForCall()!!.startsWith("Outbound agent"))
        assertEquals("Caregiver phone", BolnaManager.Config("bn", "a", caregiverPhone = "").missingForCall())
        assertNull(BolnaManager.Config("bn", "a", caregiverPhone = "9876543210").missingForCall())
        assertNull(BolnaManager.Config("", "", caregiverPhone = "", demoMode = true).missingForCall())
    }

    @Test
    fun errorTextReadsBolnaAndValidationErrors() {
        assertEquals("HTTP 400: bad voice", BolnaManager.errorText(BolnaTransport.Response(400, """{"message":"bad voice"}""")))
        assertEquals("HTTP 422: field required",
            BolnaManager.errorText(BolnaTransport.Response(422, """{"detail":[{"msg":"field required"}]}""")))
        assertEquals("HTTP 500", BolnaManager.errorText(BolnaTransport.Response(500, "")))
    }

    @Test
    fun userDataManagerBolnaSettingsWorkWithoutDataStore() {
        val udm = UserDataManager()
        assertEquals("", udm.bolnaApiKey)
        assertEquals("Patient", udm.bolnaPatientName)
        assertEquals("hi", udm.bolnaCallLanguage)
        assertEquals("simran", udm.bolnaVoiceId)
        assertTrue(udm.isBolnaReplyByCall)
        assertFalse(udm.isBolnaInboundMonitor)
        assertFalse(udm.isBolnaDemoMode)

        udm.bolnaApiKey = "  bn-secret  "
        udm.geminiApiKey = "  AQ.gemini-secret  "
        udm.bolnaAgentId = "  agent-out-1  "
        udm.bolnaInboundAgentId = "  agent-in-1  "
        udm.bolnaPatientName = "  Aarav  "
        udm.bolnaCallLanguage = " mr "
        udm.bolnaEmergencyPhone = "+919811111111"
        udm.isBolnaDemoMode = true
        assertEquals("bn-secret", udm.bolnaApiKey)
        assertEquals("bn-secret", udm.effectiveBolnaApiKey)
        assertEquals("AQ.gemini-secret", udm.geminiApiKey)
        assertEquals("AQ.gemini-secret", udm.effectiveGeminiApiKey)
        assertEquals("agent-out-1", udm.effectiveBolnaAgentId)
        assertEquals("agent-in-1", udm.effectiveBolnaInboundAgentId)
        assertEquals("Aarav", udm.bolnaPatientName)
        assertEquals("mr", udm.bolnaCallLanguage)
        assertTrue(udm.isBolnaDemoMode)

        val config = BolnaManager.AppStore(udm).load()
        assertEquals("mr", config.callLanguage)
        assertEquals("AQ.gemini-secret", config.geminiApiKey)
        assertEquals("agent-out-1", config.agentId)
        assertEquals("agent-in-1", config.inboundAgentId)
        assertEquals("+919811111111", config.emergencyPhone)
        assertNotNull(config.agentSettings)
    }

    @Test
    fun extractCaregiverYesNoQuestionIgnoresQuestionSpokenOnlyByAgent() {
        val transcript = """
            assistant: Namaste, main Vakyam bol rahi hoon, Patient ki taraf se.
            user: आधे घंटे में, आधे घंटे में।
            assistant: Kya aap aa rahe hain?
        """.trimIndent()
        assertNull(BolnaExecution.extractCaregiverYesNoQuestion("Kya aap aa rahe hain?", transcript))

        val transcriptWithUserQuestion = """
            assistant: Namaste, main Vakyam bol rahi hoon, Patient ki taraf se.
            user: Haan, main aa raha hoon. Kya aapko garam paani chahiye?
        """.trimIndent()
        assertEquals(
            "Kya aapko garam paani chahiye?",
            BolnaExecution.extractCaregiverYesNoQuestion("Kya aapko garam paani chahiye?", transcriptWithUserQuestion)
        )
    }

    @Test
    fun liveBridgeReturnsStillTypingAfterHoldWindowAndAnsweredWhenPatientCompletes() {
        val receivedQuestions = ArrayList<String>()
        val bridge = BolnaLiveBridge { turn -> receivedQuestions += turn.question }

        val firstHold = bridge.submitAndAwaitTurn("aapko khane me kya chahiye?", "open", holdTimeoutMs = 40L)
        assertEquals("still_typing", firstHold["status"])
        assertEquals(listOf("aapko khane me kya chahiye?"), receivedQuestions)
        assertTrue(bridge.hasPendingTurn())

        bridge.updateProgress("roti")
        val secondHold = bridge.awaitExistingTurn(holdTimeoutMs = 30L)
        assertEquals("still_typing", secondHold["status"])
        assertEquals("roti", secondHold["partial_words"])

        Thread {
            Thread.sleep(25L)
            bridge.completeTurn("Mujhe roti aur dal khani hai.")
        }.start()

        val thirdHold = bridge.awaitExistingTurn(holdTimeoutMs = 1_000L)
        assertEquals("answered", thirdHold["status"])
        assertEquals("Mujhe roti aur dal khani hai.", thirdHold["patient_reply"])
        assertFalse(bridge.hasPendingTurn())
    }

    @Test
    fun liveBridgeToleratesUnescapedQuotesInQuestionBody() {
        val rawWithUnescapedQuotes = """{"question": "Doctor asked "kya dard hai" right now?", "question_type": "open"}"""
        val (question, qType) = BolnaLiveBridge.parseLiveTurnBody(rawWithUnescapedQuotes)
        assertTrue(question.contains("kya dard hai"))
        assertEquals("open", qType)
    }

    @Test
    fun triggerOutboundCallDuringActiveCallCompletesPendingLiveTurnInsteadOfReturningBusy() {
        val singleton = BolnaManager.getInstance()
        try {
            singleton.simulateLiveCallTurn("aapko khane me kya chahiye?", "open")
            assertTrue(singleton.hasPendingLiveTurn())

            var callbackResult: BolnaManager.BolnaCallResult? = null
            singleton.triggerOutboundCall(
                null,
                "Mujhe roti aur dal khani hai.",
                "roti, dal",
                "Hinglish",
                { callbackResult = it }
            )
            assertNotNull(callbackResult)
            assertTrue(callbackResult!!.success)
            assertEquals("replied-live", callbackResult!!.status)
            assertFalse(singleton.hasPendingLiveTurn())
        } finally {
            singleton.clearLiveTurn()
        }
    }

    @Test
    fun staleLiveTurnIsClearedOnCallDisconnectOrAfter60Seconds() = runBlocking {
        var nowMs = 1_000L
        val m = manager(clock = { nowMs })
        m.simulateLiveCallTurn("What do you want to eat?", "open")
        assertTrue(m.hasPendingLiveTurn())

        nowMs += BolnaLiveBridge.STALE_TURN_TIMEOUT_MS + 1_000L
        assertFalse("Stale turn older than 60s must auto-expire", m.hasPendingLiveTurn())

        // Also verify call completion clears any active live turn
        val t = ScriptedTransport { method, _, _ ->
            if (method == "POST") BolnaTransport.Response(200, """{"execution_id":"e-live"}""")
            else BolnaTransport.Response(200, """{"id":"e-live","status":"completed"}""")
        }
        val m2 = manager(t)
        m2.simulateLiveCallTurn("Do you need water?", "yes_no")
        assertTrue(m2.hasPendingLiveTurn())
        val store = FakeStore(demoConfig.copy(apiKey = "bn", agentId = "agent", demoMode = false))
        m2.runOutbound(store, store.config, BolnaManager.CallSpec("Hello"), "+919876543210")
        assertFalse("Ending a call must clear any pending live turn", m2.hasPendingLiveTurn())
    }

    @Test
    fun pollRelayPendingOnceAutomaticallyRepostsProgressAndReplyWhenPacketsWereDropped() {
        val arrivedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val repostedProgress = java.util.concurrent.CopyOnWriteArrayList<String>()
        val repostedReplies = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = java.net.ServerSocket(0)
        val serverThread = Thread {
            try {
                repeat(5) {
                    val client = server.accept()
                    client.use { sock ->
                        sock.soTimeout = 2_000
                        val reader = sock.getInputStream().bufferedReader(Charsets.UTF_8)
                        val reqLine = reader.readLine() ?: return@use
                        var contentLen = 0
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("content-length:", ignoreCase = true)) {
                                contentLen = line.substringAfter(':').trim().toIntOrNull() ?: 0
                            }
                        }
                        val body = if (contentLen > 0) {
                            val buf = CharArray(contentLen)
                            var r = 0
                            while (r < contentLen) {
                                val n = reader.read(buf, r, contentLen - r)
                                if (n <= 0) break
                                r += n
                            }
                            String(buf, 0, r)
                        } else ""

                        val jsonResp = when {
                            reqLine.startsWith("POST /bolna/progress") -> {
                                repostedProgress += body
                                """{"ok":true}"""
                            }
                            reqLine.startsWith("POST /bolna/reply") -> {
                                repostedReplies += body
                                """{"ok":true}"""
                            }
                            else -> {
                                """{"status":"still_typing","turn_id":"turn-drop-1","question":"aapko khane me kya chahiye?","question_type":"open","partial_words":"","source":"python-relay"}"""
                            }
                        }
                        val bytes = jsonResp.toByteArray(Charsets.UTF_8)
                        val http = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().write(http.toByteArray(Charsets.UTF_8))
                        sock.getOutputStream().write(bytes)
                        sock.getOutputStream().flush()
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            val bridge = BolnaLiveBridge { arrivedCount.incrementAndGet() }

            // Poll #1 discovers the pending turn and notifies Vakyam listener once
            assertTrue(bridge.pollRelayPendingOnce(baseUrl))
            assertEquals(1, arrivedCount.get())
            assertTrue(bridge.hasPendingTurn())

            // Patient selects a word locally (simulating a dropped initial /bolna/progress POST)
            bridge.updateProgress("roti")
            assertEquals(0, repostedProgress.size)

            // Poll #2 sees relay still has empty partial_words -> immediately re-POSTs /bolna/progress
            assertTrue(bridge.pollRelayPendingOnce(baseUrl))
            assertEquals(1, arrivedCount.get())
            assertEquals("Expected automatic /bolna/progress retry on poll", 1, repostedProgress.size)
            assertEquals("roti", BolnaJson.parseObject(repostedProgress.single())!!.str("partial_words"))

            // Patient completes turn locally (without externalRelayUrl set, simulating a dropped first /bolna/reply POST)
            assertTrue(bridge.completeTurn("Mujhe roti aur dal khani hai."))
            assertEquals(0, repostedReplies.size)

            // Poll #3 sees relay still in still_typing for turn-drop-1 -> immediately re-POSTs /bolna/reply
            assertTrue(bridge.pollRelayPendingOnce(baseUrl))
            assertEquals("Must not re-trigger onTurnArrived for already delivered turn", 1, arrivedCount.get())
            assertEquals("Expected automatic /bolna/reply retry on poll", 1, repostedReplies.size)
            val parsedReply = BolnaJson.parseObject(repostedReplies.single())!!
            assertEquals("turn-drop-1", parsedReply.str("turn_id"))
            assertEquals("Mujhe roti aur dal khani hai.", parsedReply.str("patient_reply"))
        } finally {
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }
}
