package com.demo.opencv.AI

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/** Calls the patient starts by eye: talk (CONVERSATION), help (ALERT), and the bridge states behind them. */
class BolnaPatientCallsTest {

    private class FakeStore(var config: BolnaManager.Config, var fingerprint: String = "") :
        BolnaManager.Store, BolnaManager.FingerprintAware {
        override fun load() = config
        override fun saveAgentIds(outboundId: String, inboundId: String, fingerprint: String, dispositionsFor: String) {
            config = config.copy(agentId = outboundId, inboundAgentId = inboundId)
            this.fingerprint = fingerprint
        }
        override fun dispositionsFor() = ""
        override fun inboundSeen() = ""
        override fun saveInboundSeen(value: String) {}
        override fun savedFingerprint() = fingerprint
    }

    private class ScriptedTransport(val handler: (method: String, path: String, body: String?) -> BolnaTransport.Response) : BolnaTransport {
        override val simulated = false
        val requests = ArrayList<Triple<String, String, String?>>()
        override fun request(method: String, path: String, apiKey: String, body: String?): BolnaTransport.Response {
            requests += Triple(method, path, body)
            return handler(method, path, body)
        }
    }

    private fun clock(): () -> Long {
        val t = AtomicLong(1_000_000)
        return { t.addAndGet(700) }
    }

    private fun manager(t: BolnaTransport, relayUp: Boolean) =
        BolnaManager(t, poster = { it.run() }, pollIntervalMs = 1, inboundIntervalMs = 1, clock = clock(), bridgeHealth = { relayUp })

    private val config = BolnaManager.Config(
        apiKey = "bn", agentId = "agent", caregiverPhone = "9876543210", emergencyPhone = "+919811111111",
        patientName = "Rajesh", liveBridgeUrl = "https://relay.example.com", caregiverName = "Priya", emergencyName = "Amit",
    )

    private fun completedCall(extracted: String = "null") = ScriptedTransport { method, path, _ ->
        when {
            method == "POST" && path == "/call" -> BolnaTransport.Response(200, """{"execution_id":"e1"}""")
            else -> BolnaTransport.Response(200, """{"id":"e1","status":"completed","extracted_data":$extracted}""")
        }
    }

    private fun userData(t: ScriptedTransport): Map<String, Any?> =
        BolnaJson.parseObject(t.requests.first { it.second == "/call" }.third)!!.obj("user_data")!!

    // ---------------------------------------------------------------- opening lines

    @Test
    fun conversationOpeningSaysThePatientWantsToTalkInHindiAndEnglish() {
        val hi = BolnaCatalog.conversationOpening("hi", "Rajesh", "Priya")
        assertTrue(hi, hi.contains("Priya जी"))
        assertTrue(hi, hi.contains("Rajesh आपसे बात करना चाहते हैं"))
        val en = BolnaCatalog.conversationOpening("en", "Rajesh", "")
        assertTrue(en, en.startsWith("Hello, this is Vakyam calling for Rajesh."))
        assertTrue(en, en.contains("would like to talk to you"))
    }

    @Test
    fun alertOpeningCarriesTheConditionAndAsksHowSoon() {
        val en = BolnaCatalog.alertOpening("en", "Rajesh", "Priya", "Rajesh is in pain.")
        assertEquals("Hello Priya, this is Vakyam calling for Rajesh. Rajesh is in pain. Can you come, and in how many minutes?", en)
        val hi = BolnaCatalog.alertOpening("hi", "Rajesh", "", "Rajesh को दर्द हो रहा है।")
        assertTrue(hi, hi.contains("Rajesh को दर्द हो रहा है।"))
        assertTrue(hi, hi.contains("कितने मिनट में"))
    }

    // ---------------------------------------------------------------- agent and call payloads

    @Test
    fun agentGetsTheEtaToolAndPromptVersionChangesTheFingerprint() {
        val settings = BolnaPayloads.AgentSettings(patientName = "Rajesh", liveBridgeUrl = "https://relay.example.com")
        val json = BolnaJson.write(BolnaPayloads.outboundAgent(settings))
        assertTrue(json.contains(BolnaPayloads.ETA_TOOL))
        assertTrue(json.contains("https://relay.example.com/bolna/eta"))
        assertTrue(json.contains("patient_resting"))
        assertTrue(settings.fingerprint().endsWith(BolnaPayloads.PROMPT_VERSION))
    }

    @Test
    fun conversationCallGoesOutLiveWithTheListenersName() = runBlocking {
        val t = completedCall()
        val updates = ArrayList<BolnaManager.CallUpdate>()
        val m = manager(t, relayUp = true).apply { addListener { updates += it } }
        val store = FakeStore(config)
        m.runOutbound(store, config, BolnaManager.CallSpec("Rajesh wants to talk to you.", kind = BolnaPayloads.CallKind.CONVERSATION,
            listenerName = "Priya"), "+919876543210")

        val data = userData(t)
        assertEquals("CONVERSATION", data.str("message_kind"))
        assertEquals("Priya", data.str("listener_name"))
        assertTrue(data.str("opening_line")!!.contains("Priya"))
        assertFalse(updates.any { it.downgraded })
        assertEquals("Priya", updates.last().listenerName)
    }

    @Test
    fun conversationFallsBackToAMessageWhenTheRelayIsDown() = runBlocking {
        val t = completedCall()
        val updates = ArrayList<BolnaManager.CallUpdate>()
        val m = manager(t, relayUp = false).apply { addListener { updates += it } }
        val store = FakeStore(config)
        m.runOutbound(store, config, BolnaManager.CallSpec("Rajesh wants to talk to you. Please come or call back.",
            kind = BolnaPayloads.CallKind.CONVERSATION), "+919876543210")

        assertEquals("MESSAGE", userData(t).str("message_kind"))
        assertTrue(updates.isNotEmpty() && updates.all { it.downgraded })
    }

    @Test
    fun alertReadsComingAndEtaFromThePostCallExtraction() = runBlocking {
        val t = completedCall("""{"Vakyam":{"caregiver_coming":{"subjective":"yes","status":"completed"},"caregiver_eta_minutes":{"subjective":"10 minutes","status":"completed"}}}""")
        val updates = ArrayList<BolnaManager.CallUpdate>()
        val m = manager(t, relayUp = true).apply { addListener { updates += it } }
        m.runOutbound(FakeStore(config), config, BolnaManager.CallSpec("Rajesh is in pain.", kind = BolnaPayloads.CallKind.ALERT),
            "+919876543210")

        val last = updates.last()
        assertEquals(BolnaManager.Phase.COMPLETED, last.phase)
        assertEquals(true, last.coming)
        assertEquals(10, last.etaMinutes)
        assertEquals("ALERT", userData(t).str("message_kind"))
    }

    @Test
    fun missedCallReportsItsStatusForTheFailureMessage() = runBlocking {
        val t = ScriptedTransport { method, _, _ ->
            if (method == "POST") BolnaTransport.Response(200, """{"execution_id":"e1"}""")
            else BolnaTransport.Response(200, """{"id":"e1","status":"no-answer"}""")
        }
        val updates = ArrayList<BolnaManager.CallUpdate>()
        val m = manager(t, relayUp = true).apply { addListener { updates += it } }
        m.runOutbound(FakeStore(config), config, BolnaManager.CallSpec("Rajesh is cold.", kind = BolnaPayloads.CallKind.ALERT),
            "+919876543210")
        assertEquals(BolnaManager.Phase.FAILED, updates.last().phase)
        assertEquals("no-answer", updates.last().status)
        assertEquals(1, t.requests.count { it.second == "/call" })
    }

    @Test
    fun placeCallGreetsTheSavedNameForTheNumber() {
        assertEquals("Priya", config.nameFor("9876543210"))
        assertEquals("Amit", config.nameFor("+91 98111 11111"))
        assertEquals("", config.nameFor("+919000000000"))
    }

    @Test
    fun staleAgentsAreReprovisionedBeforeDialling() = runBlocking {
        val t = ScriptedTransport { method, path, _ ->
            when {
                method == "PUT" -> BolnaTransport.Response(200, """{"state":"updated"}""")
                method == "POST" && path == "/v2/agent" -> BolnaTransport.Response(201, """{"agent_id":"in-1"}""")
                method == "POST" && path == "/call" -> BolnaTransport.Response(200, """{"execution_id":"e1"}""")
                method == "POST" -> BolnaTransport.Response(201, "{}")
                else -> BolnaTransport.Response(200, """{"id":"e1","status":"completed"}""")
            }
        }
        val store = FakeStore(config, fingerprint = "old-prompt")
        manager(t, relayUp = true).runOutbound(store, config, BolnaManager.CallSpec("Hello"), "+919876543210")

        val agentWrite = t.requests.indexOfFirst { it.first == "PUT" && it.second == "/v2/agent/agent" }
        val dial = t.requests.indexOfFirst { it.second == "/call" }
        assertTrue("agent updated before the call", agentWrite in 0 until dial)
        assertEquals(config.agentSettings.fingerprint(), store.fingerprint)
    }

    @Test
    fun currentAgentsAreNotTouched() = runBlocking {
        val t = completedCall()
        val store = FakeStore(config, fingerprint = config.agentSettings.fingerprint())
        manager(t, relayUp = true).runOutbound(store, config, BolnaManager.CallSpec("Hello"), "+919876543210")
        assertFalse(t.requests.any { it.second.startsWith("/v2/agent") })
    }

    // ---------------------------------------------------------------- bridge

    @Test
    fun etaIsParsedFromWhateverTheAgentFillsIn() {
        assertEquals(BolnaLiveBridge.EtaReport(10, true), BolnaLiveBridge.parseEta("""{"minutes":"10 minutes","coming":"yes"}"""))
        assertEquals(BolnaLiveBridge.EtaReport(0, true), BolnaLiveBridge.parseEta("""{"minutes":"abhi","coming":"haan"}"""))
        assertEquals(BolnaLiveBridge.EtaReport(15, true), BolnaLiveBridge.parseEta("""{"minutes":"15","coming":""}"""))
        assertEquals(BolnaLiveBridge.EtaReport(null, true), BolnaLiveBridge.parseEta("""{"minutes":"-1","coming":"yes"}"""))
        assertEquals(BolnaLiveBridge.EtaReport(null, false), BolnaLiveBridge.parseEta("""{"minutes":"20","coming":"nahi"}"""))
        assertEquals(BolnaLiveBridge.EtaReport(null, null), BolnaLiveBridge.parseEta("garbage"))
    }

    @Test
    fun etaReportsReachTheAppOncePerId() {
        val reports = ArrayList<BolnaLiveBridge.EtaReport>()
        val bridge = BolnaLiveBridge(onEta = { reports += it })
        bridge.reportEta("""{"minutes":"5","coming":"yes"}""", "eta-1")
        bridge.reportEta("""{"minutes":"5","coming":"yes"}""", "eta-1")
        assertEquals(listOf(BolnaLiveBridge.EtaReport(5, true)), reports)
    }

    @Test
    fun etaDuringACallReachesListenersWithTheCallsKind() {
        val updates = ArrayList<BolnaManager.CallUpdate>()
        val m = manager(completedCall(), relayUp = true).apply { addListener { updates += it } }
        m.liveBridge.reportEta("""{"minutes":"now","coming":"yes"}""")
        assertEquals(0, updates.single().etaMinutes)
        assertEquals(true, updates.single().coming)
    }

    @Test
    fun restingOrEndingTellsTheAgentInsteadOfHolding() {
        val shown = ArrayList<String>()
        val bridge = BolnaLiveBridge { shown += it.question }
        bridge.setPatientState(resting = true, ended = false)
        assertEquals(BolnaLiveBridge.STATUS_RESTING, bridge.submitAndAwaitTurn("Kaise ho?", "open", 20L)["status"])
        assertTrue(shown.isEmpty())

        bridge.setPatientState(resting = false, ended = true)
        assertEquals(BolnaLiveBridge.STATUS_ENDED, bridge.awaitExistingTurn(null, 20L)["status"])

        bridge.setPatientState(resting = false, ended = false)
        assertNotEquals(BolnaLiveBridge.STATUS_ENDED, bridge.submitAndAwaitTurn("Kaise ho?", "open", 20L)["status"])
        assertEquals(listOf("Kaise ho?"), shown)
    }

    @Test
    fun aNewCallClearsTheEndedFlag() {
        val m = manager(completedCall(), relayUp = true)
        m.liveBridge.setPatientState(resting = false, ended = true)
        m.placeCall(FakeStore(config.copy(demoMode = true)), BolnaManager.CallSpec("Hello"))
        assertFalse(m.liveBridge.endedByPatient)
    }

    @Test
    fun asecondCallWhileOneIsOnIsRefusedAsAlreadyOnNotAsBusy() {
        val m = manager(completedCall(), relayUp = true)
        val store = FakeStore(config.copy(demoMode = true))
        m.placeCall(store, BolnaManager.CallSpec("Hello"))
        var second: BolnaManager.BolnaCallResult? = null
        m.placeCall(store, BolnaManager.CallSpec("Hello again")) { second = it }
        assertEquals(BolnaManager.STATUS_ALREADY_ON, second?.status)
        assertNull(second?.executionId)
    }
}
