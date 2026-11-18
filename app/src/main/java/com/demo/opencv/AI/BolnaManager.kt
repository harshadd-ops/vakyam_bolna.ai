package com.demo.opencv.AI

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.demo.opencv.UserDataManager
import com.demo.opencv.personal.PersonalLexicon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Vakyam's voice beyond the room, through Bolna (https://api.bolna.ai).
 *
 * Boundaries: in-room speech and Gemma stay on the phone and offline. Nothing here runs unless the user
 * chooses a call by eye (Finish screen, SOS, answering a caregiver's question) or a caregiver turns on
 * inbound monitoring or uses the Settings buttons. Only the chosen sentence and a little call context
 * leave the phone.
 *
 * - Provisioning: Outbound + Inbound Envoy agents (`POST`/`PUT /v2/agent`) and their post-call
 *   extractions (`POST /dispositions/bulk`).
 * - Calls: `POST /call`, then `GET /executions/{id}` every 2 s, with every status change reported to
 *   [Listener]s (the call banner, the Yes/No screen).
 * - SOS: an urgent call with function calling (transfer to family, alert webhook); if the caregiver
 *   misses it, the emergency contact is dialled directly.
 * - Inbound: a phone behind CG-NAT cannot take webhooks, so the app polls the Inbound Envoy's executions.
 */
class BolnaManager internal constructor(
    private val httpTransport: BolnaTransport = HttpBolnaTransport(),
    private val poster: (Runnable) -> Unit = defaultPoster(),
    private val pollIntervalMs: Long = 2_000L,
    private val inboundIntervalMs: Long = 15_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Whether the hosted relay at a base URL answers `/health`; a conversation call needs it. */
    private val bridgeHealth: (String) -> Boolean = { relayAnswers(it) },
) {

    // ---------------------------------------------------------------- public types

    enum class Phase(val label: String, val live: Boolean) {
        DIALING("Placing call…", true),
        QUEUED("Queued", true),
        RINGING("Ringing", true),
        IN_PROGRESS("On call", true),
        WRAPPING_UP("Call ended, reading reply…", true),
        COMPLETED("Call finished", false),
        FAILED("Call failed", false),
    }

    /** One step of a call, delivered on the main thread. */
    data class CallUpdate(
        val kind: BolnaPayloads.CallKind,
        val inbound: Boolean,
        val phase: Phase,
        val executionId: String?,
        /** Who is being called, or who called. */
        val otherParty: String?,
        /** A line for the banner. */
        val message: String,
        /** What the other person replied, for the patient's screen. */
        val reply: String? = null,
        /** A yes/no question for the patient; the Yes/No screen opens for it. */
        val questionForPatient: String? = null,
        /** Where the patient's answer is phoned back. */
        val answerBackNumber: String? = null,
        val simulated: Boolean = false,
        val execution: BolnaExecution? = null,
        /** A live question asked during an active Bolna call via Custom Function (`send_context_to_vakyam`). */
        val liveQuestionForPatient: String? = null,
        /** `"open"` or `"yes_no"` for [liveQuestionForPatient]. */
        val liveQuestionType: String? = null,
        /** Unique turn ID for [liveQuestionForPatient]. */
        val liveTurnId: String? = null,
        /** The name of the person called, from Settings; null when not set. */
        val listenerName: String? = null,
        /** Minutes until the listener arrives (0 = now), from `report_eta_to_vakyam` or the post-call extraction. */
        val etaMinutes: Int? = null,
        /** Whether the listener said they will come; null when they have not said. */
        val coming: Boolean? = null,
        /** A conversation call went out as a one-way message because the live bridge was not reachable. */
        val downgraded: Boolean = false,
        /** Bolna's execution status (`no-answer`, `busy`, …) on finished calls, or a local reason on failures. */
        val status: String? = null,
    ) {
        val finished: Boolean get() = !phase.live
    }

    fun interface Listener {
        fun onCallUpdate(update: CallUpdate)
    }

    data class BolnaCallResult(
        val success: Boolean,
        val executionId: String? = null,
        val status: String = "",
        val message: String = "",
        val caregiverResponse: String? = null,
        val caregiverQuestionForPatient: String? = null,
        val transcript: String? = null,
    )

    fun interface CallCallback {
        fun onResult(result: BolnaCallResult)
    }

    data class Outcome(val ok: Boolean, val message: String)

    fun interface OutcomeCallback {
        fun onOutcome(outcome: Outcome)
    }

    /** A snapshot of the caregiver's Bolna settings. */
    data class Config(
        val apiKey: String,
        val agentId: String,
        val inboundAgentId: String = "",
        val caregiverPhone: String,
        val emergencyPhone: String = "",
        val fromPhone: String = "",
        val patientName: String = "Patient",
        val callLanguage: String = BolnaCatalog.DEFAULT_LANGUAGE,
        val voiceId: String = BolnaCatalog.DEFAULT_VOICE,
        val alertWebhookUrl: String = "",
        val liveBridgeUrl: String = "",
        val phoneNumberId: String = "",
        val replyByCall: Boolean = true,
        val demoMode: Boolean = false,
        val geminiApiKey: String = "",
        val caregiverName: String = "",
        val emergencyName: String = "",
    ) {
        /** The saved name for [phone] when it is the caregiver's or the emergency contact's number. */
        fun nameFor(phone: String?): String {
            val number = BolnaPayloads.normalizePhoneE164(phone)
            if (number.isEmpty()) return ""
            return when (number) {
                BolnaPayloads.normalizePhoneE164(caregiverPhone) -> caregiverName.trim()
                BolnaPayloads.normalizePhoneE164(emergencyPhone) -> emergencyName.trim()
                else -> ""
            }
        }

        val agentSettings: BolnaPayloads.AgentSettings
            get() = BolnaPayloads.AgentSettings(
                patientName = patientName, languageCode = callLanguage, voiceId = voiceId,
                emergencyPhone = emergencyPhone.ifBlank { null }, alertWebhookUrl = alertWebhookUrl.ifBlank { null },
                liveBridgeUrl = liveBridgeUrl.ifBlank { null },
            )

        /** What still has to be filled in before a call can be placed, or null when ready. */
        fun missingForCall(): String? = when {
            demoMode -> null
            apiKey.isBlank() -> "Bolna API key"
            agentId.isBlank() -> "Outbound agent (tap Provision agents)"
            BolnaPayloads.normalizePhoneE164(caregiverPhone).isEmpty() -> "Caregiver phone"
            else -> null
        }
    }

    /** Where settings come from and go to; [UserDataManager] in the app, a fake in tests. */
    interface Store {
        fun load(): Config
        fun saveAgentIds(outboundId: String, inboundId: String, fingerprint: String, dispositionsFor: String)
        fun dispositionsFor(): String
        fun inboundSeen(): String
        fun saveInboundSeen(value: String)
        fun recentPhrases(): List<String> = emptyList()
    }

    // ---------------------------------------------------------------- state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listeners = CopyOnWriteArrayList<Listener>()
    private val simulatedTransport by lazy { SimulatedBolnaTransport(clock) }

    internal val liveBridge = BolnaLiveBridge(
        clock = clock,
        onTurnArrived = { turn -> onLiveTurnFromBridge(turn) },
        onEta = { eta -> onEtaFromBridge(eta) },
    )

    @Volatile private var patientResting = false

    @Volatile var activeCall: CallUpdate? = null
        private set
    @Volatile private var activeJob: Job? = null
    @Volatile var lastCallResult: BolnaCallResult? = null
        private set
    @Volatile var lastUpdate: CallUpdate? = null
        private set

    private var inboundJob: Job? = null
    private val inboundLiveSeen = HashMap<String, String>() // execution id -> last status reported
    private var inboundBaselined = false

    fun addListener(listener: Listener) { if (!listeners.contains(listener)) listeners += listener }
    fun removeListener(listener: Listener) { listeners -= listener }

    fun isCallActive(): Boolean = activeCall != null

    fun hasPendingLiveTurn(): Boolean = liveBridge.hasPendingTurn()

    fun activeLiveTurn(): BolnaLiveBridge.LiveTurn? = liveBridge.activeTurn()

    private fun onLiveTurnFromBridge(turn: BolnaLiveBridge.LiveTurn) {
        val current = activeCall
        val update = CallUpdate(
            kind = current?.kind ?: BolnaPayloads.CallKind.MESSAGE,
            inbound = current?.inbound ?: false,
            phase = Phase.IN_PROGRESS,
            executionId = current?.executionId,
            otherParty = current?.otherParty,
            message = "On call · Caller asks: ${turn.question}",
            simulated = current?.simulated ?: false,
            execution = current?.execution,
            liveQuestionForPatient = turn.question,
            liveQuestionType = turn.questionType,
            liveTurnId = turn.turnId,
            listenerName = current?.listenerName,
        )
        emit(update)
    }

    private fun onEtaFromBridge(eta: BolnaLiveBridge.EtaReport) {
        val current = activeCall
        emit(CallUpdate(
            kind = current?.kind ?: BolnaPayloads.CallKind.ALERT,
            inbound = current?.inbound ?: false,
            phase = current?.phase?.takeIf { it.live } ?: Phase.IN_PROGRESS,
            executionId = current?.executionId,
            otherParty = current?.otherParty,
            message = when (eta.coming) {
                false -> "They cannot come right now."
                else -> eta.minutes?.let { if (it == 0) "Coming now." else "Coming in about $it min." } ?: "They are coming."
            },
            simulated = current?.simulated ?: false,
            execution = current?.execution,
            listenerName = current?.listenerName,
            etaMinutes = eta.minutes,
            coming = eta.coming,
        ))
    }

    /** Called as the patient falls asleep and wakes; a live call is told so on the agent's next tool call. */
    fun setPatientResting(resting: Boolean) {
        patientResting = resting
        liveBridge.setPatientState(resting, liveBridge.endedByPatient)
    }

    /**
     * The patient ended the call by eye. A queued call is cancelled; a connected one is closed by the agent,
     * which hears `call_ended_by_patient` on its next tool call and says goodbye.
     */
    fun endCallByPatient(context: Context?, callback: OutcomeCallback?) {
        liveBridge.setPatientState(patientResting, true)
        val store = storeFor(context) ?: return callback?.onOutcome(Outcome(true, "Ending the call.")) ?: Unit
        run({
            val call = activeCall
            if (call?.executionId == null || call.phase == Phase.IN_PROGRESS || call.phase == Phase.WRAPPING_UP) {
                Outcome(true, "Ending the call.")
            } else stopActiveCall(store)
        }, callback)
    }

    fun updateLiveTurnProgress(words: List<String>?) {
        if (words.isNullOrEmpty()) return
        liveBridge.updateProgress(words.joinToString(" ").trim())
    }

    @JvmOverloads
    fun completeLiveTurn(sentence: String?, callback: CallCallback? = null): Boolean {
        val clean = sentence?.trim().orEmpty()
        if (clean.isEmpty() || clean == GENERATING) return false
        val completed = liveBridge.completeTurn(clean)
        if (completed) {
            val current = activeCall
            emit(
                CallUpdate(
                    kind = current?.kind ?: BolnaPayloads.CallKind.REPLY,
                    inbound = current?.inbound ?: false,
                    phase = Phase.IN_PROGRESS,
                    executionId = current?.executionId,
                    otherParty = current?.otherParty,
                    message = "Replied on live call: $clean",
                    reply = clean,
                    simulated = current?.simulated ?: false,
                    execution = current?.execution,
                )
            )
            val result = BolnaCallResult(true, current?.executionId, "replied-live", "Replied on live call: $clean")
            lastCallResult = result
            if (callback != null) post { callback.onResult(result) }
        }
        return completed
    }

    @JvmOverloads
    fun completeLiveTurnYesNo(question: String, yes: Boolean, callback: CallCallback? = null): Boolean {
        val reply = com.demo.opencv.yesno.YesNoQuestion.buildContextualReply(question, yes)
        return completeLiveTurn(reply, callback)
    }

    /** Simulates a live mid-call question from the caller (for Settings test button or JVM tests). */
    @JvmOverloads
    fun simulateLiveCallTurn(question: String, questionType: String = "open"): String {
        return liveBridge.submitTurnNonBlocking(question, questionType)
    }

    fun clearLiveTurn() {
        liveBridge.clearStaleTurn()
    }

    fun startLiveBridge(context: Context?) {
        val store = storeFor(context)
        val url = store?.load()?.liveBridgeUrl.orEmpty()
        liveBridge.start(url)
    }

    fun stopLiveBridge() {
        liveBridge.stop()
    }

    private fun transport(config: Config): BolnaTransport = if (config.demoMode) simulatedTransport else httpTransport

    /** The scripted transport, for the Settings "Simulate incoming call" button. */
    fun simulator(): SimulatedBolnaTransport = simulatedTransport

    private fun emit(update: CallUpdate) {
        lastUpdate = update
        poster(Runnable { for (l in listeners) try { l.onCallUpdate(update) } catch (e: Exception) { Log.w(TAG, "listener failed", e) } })
    }

    private fun post(block: () -> Unit) = poster(Runnable(block))

    // ---------------------------------------------------------------- provisioning

    /**
     * Creates the Outbound and Inbound Envoy agents, or updates them in place, from the current settings,
     * and creates their post-call extractions once per agent. Saves the agent ids.
     */
    suspend fun provisionAgents(store: Store): Outcome {
        val config = store.load()
        if (config.apiKey.isBlank() && !config.demoMode) return Outcome(false, "Enter the Bolna API key first.")
        val t = transport(config)
        val settings = config.agentSettings
        val done = store.dispositionsFor().split(',').filter { it.isNotBlank() }.toMutableSet()
        return try {
            if (config.geminiApiKey.isNotBlank() && !config.demoMode) {
                try {
                    t.request(
                        "POST",
                        "/providers",
                        config.apiKey,
                        BolnaJson.write(linkedMapOf("provider_name" to "GOOGLE", "provider_value" to config.geminiApiKey.trim())),
                    )
                } catch (_: Exception) {
                }
            }
            val outbound = upsertAgent(t, config.apiKey, config.agentId, BolnaPayloads.outboundAgent(settings))
            if (outbound.first == null) return Outcome(false, "Outbound agent: ${outbound.second}")
            val inbound = upsertAgent(t, config.apiKey, config.inboundAgentId, BolnaPayloads.inboundAgent(settings))
            if (inbound.first == null) return Outcome(false, "Inbound agent: ${inbound.second}")
            val outId = outbound.first!!
            val inId = inbound.first!!
            val notes = ArrayList<String>()
            for ((id, isInbound) in listOf(outId to false, inId to true)) {
                if (id in done) continue
                val r = t.request("POST", "/dispositions/bulk", config.apiKey, BolnaJson.write(BolnaPayloads.dispositions(id, isInbound)))
                if (r.ok) done += id else notes += "extractions for ${if (isInbound) "inbound" else "outbound"} failed (${errorText(r)})"
            }
            store.saveAgentIds(outId, inId, settings.fingerprint(), done.joinToString(","))
            val language = BolnaCatalog.language(config.callLanguage).label
            val voice = BolnaCatalog.voice(config.voiceId).displayName
            val tools = buildList {
                if (BolnaPayloads.normalizePhoneE164(config.emergencyPhone).isNotEmpty()) add("transfer to family")
                if (config.alertWebhookUrl.isNotBlank()) add("SOS alert")
                if (config.liveBridgeUrl.isNotBlank()) add("live Vakyam context bridge")
            }.ifEmpty { listOf("no SOS tools: add an emergency contact") }
            Outcome(
                notes.isEmpty(),
                "Agents ${outbound.second}/${inbound.second}: $language, voice $voice, ${tools.joinToString(", ")}." +
                    if (notes.isEmpty()) "" else " Warning: ${notes.joinToString("; ")}",
            )
        } catch (e: IOException) {
            Outcome(false, "Network error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** (agent id, "created"/"updated") or (null, error). An id that no longer exists is created afresh. */
    private fun upsertAgent(t: BolnaTransport, apiKey: String, existingId: String, body: Map<String, Any?>): Pair<String?, String> {
        val json = BolnaJson.write(body)
        if (existingId.isNotBlank()) {
            val r = t.request("PUT", "/v2/agent/${existingId.trim()}", apiKey, json)
            if (r.ok) return existingId.trim() to "updated"
            if (r.code != 404) return null to errorText(r)
        }
        val r = t.request("POST", "/v2/agent", apiKey, json)
        if (!r.ok) return null to errorText(r)
        val id = BolnaJson.parseObject(r.body)?.str("agent_id") ?: return null to "no agent_id in reply"
        return id to "created"
    }

    /** `GET /v2/agent/{id}`: proves the key and the agent before a demo. */
    suspend fun verifyConnection(store: Store): Outcome {
        val config = store.load()
        if (config.apiKey.isBlank() && !config.demoMode) return Outcome(false, "No API key.")
        if (config.agentId.isBlank()) return Outcome(false, "No outbound agent yet: tap Provision agents.")
        return try {
            val r = transport(config).request("GET", "/v2/agent/${config.agentId}", config.apiKey)
            if (!r.ok) return Outcome(false, "Agent check failed: ${errorText(r)}")
            val name = BolnaJson.parseObject(r.body)?.str("agent_name") ?: config.agentId
            val stale = config.agentSettings.fingerprint() != (store as? FingerprintAware)?.savedFingerprint()
            Outcome(true, "Connected: $name" + if (stale) " (settings changed: tap Provision agents to apply)" else "")
        } catch (e: IOException) {
            Outcome(false, "Network error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    interface FingerprintAware { fun savedFingerprint(): String }

    /** `POST /inbound/setup`: the Inbound Envoy answers the Bolna number with this id. */
    suspend fun bindInboundNumber(store: Store): Outcome {
        val config = store.load()
        if (config.inboundAgentId.isBlank()) return Outcome(false, "Provision agents first.")
        val t = transport(config)
        return try {
            var numberId = config.phoneNumberId.trim()
            if (numberId.isEmpty()) {
                val list = t.request("GET", "/phone-numbers/all", config.apiKey)
                @Suppress("UNCHECKED_CAST")
                val numbers = (try { BolnaJson.parse(list.body) } catch (e: BolnaJson.ParseException) { null } as? List<Map<String, Any?>>).orEmpty()
                if (numbers.size != 1) {
                    return Outcome(false, if (numbers.isEmpty()) "No phone number on this Bolna account: buy one in the dashboard, then try again."
                        else "Several numbers: paste one id: " + numbers.joinToString { "${it.str("phone_number")}=${it.str("id")}" })
                }
                numberId = numbers[0].str("id").orEmpty()
            }
            val r = t.request("POST", "/inbound/setup", config.apiKey,
                BolnaJson.write(linkedMapOf("agent_id" to config.inboundAgentId, "phone_number_id" to numberId)))
            if (!r.ok) return Outcome(false, "Inbound setup failed: ${errorText(r)}")
            val number = BolnaJson.parseObject(r.body)?.str("phone_number") ?: numberId
            Outcome(true, "Calls to $number are now answered by the Inbound Envoy.")
        } catch (e: IOException) {
            Outcome(false, "Network error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    // ---------------------------------------------------------------- calls

    /** What the patient wants to say on a call. */
    data class CallSpec(
        val sentence: String,
        val rawKeywords: String = "",
        val typedLanguage: String = "English",
        val tone: FacialTone? = null,
        val kind: BolnaPayloads.CallKind = BolnaPayloads.CallKind.MESSAGE,
        /** Defaults to the caregiver's phone. */
        val recipient: String? = null,
        /** Greeted by name; blank uses the saved name for [recipient]. */
        val listenerName: String = "",
    )

    /**
     * Places a call and follows it to the end. Returns at once; progress goes to [Listener]s and the
     * final result to [callback] on the main thread. Only one call runs at a time.
     */
    fun placeCall(store: Store, spec: CallSpec, callback: CallCallback? = null) {
        val sentence = spec.sentence.trim()
        if (sentence.isEmpty() || sentence == GENERATING) {
            finishEarly(callback, "skipped", "No finished sentence to send yet.")
            return
        }
        val config = store.load()
        config.missingForCall()?.let {
            val msg = "Bolna is not set up: $it missing (Settings → Bolna)."
            emit(CallUpdate(spec.kind, false, Phase.FAILED, null, null, msg, status = STATUS_UNCONFIGURED))
            finishEarly(callback, STATUS_UNCONFIGURED, msg)
            return
        }
        synchronized(this) {
            if (activeCall != null) {
                finishEarly(callback, STATUS_ALREADY_ON, "A call is already in progress.")
                return
            }
            val recipient = BolnaPayloads.normalizePhoneE164(spec.recipient ?: config.caregiverPhone)
                .ifEmpty { if (config.demoMode) SIM_RECIPIENT else "" }
            val named = spec.copy(listenerName = spec.listenerName.trim().ifEmpty { config.nameFor(recipient) })
            liveBridge.setPatientState(patientResting, false)
            activeCall = CallUpdate(spec.kind, false, Phase.DIALING, null, recipient, Phase.DIALING.label,
                simulated = config.demoMode, listenerName = named.listenerName.ifEmpty { null })
            activeJob = scope.launch {
                val result = try {
                    runOutbound(store, config, named, recipient)
                } catch (e: Exception) {
                    Log.e(TAG, "call failed", e)
                    emit(CallUpdate(spec.kind, false, Phase.FAILED, null, recipient, e.message ?: "Call failed",
                        listenerName = named.listenerName.ifEmpty { null }, status = "error"))
                    BolnaCallResult(false, status = "error", message = e.message ?: "Call failed")
                } finally {
                    activeCall = null
                    activeJob = null
                }
                lastCallResult = result
                post { callback?.onResult(result) }
            }
        }
    }

    private fun finishEarly(callback: CallCallback?, status: String, message: String) {
        val result = BolnaCallResult(false, status = status, message = message)
        lastCallResult = result
        if (callback != null) post { callback.onResult(result) }
    }

    internal suspend fun runOutbound(store: Store, config: Config, spec: CallSpec, recipient: String): BolnaCallResult {
        val current = refreshAgentsIfStale(store, config)
        var callSpec = spec
        var downgraded = false
        if (spec.kind == BolnaPayloads.CallKind.CONVERSATION && !current.demoMode && !liveRelayReachable(current)) {
            callSpec = spec.copy(kind = BolnaPayloads.CallKind.MESSAGE)
            downgraded = true
        }
        val first = dialAndFollow(store, current, callSpec, recipient, downgraded)
        // SOS that nobody picked up: ring the emergency contact directly.
        val emergency = BolnaPayloads.normalizePhoneE164(current.emergencyPhone)
        val missed = first.status in setOf("no-answer", "busy", "failed", "canceled", "error", "network-error")
        if (spec.kind == BolnaPayloads.CallKind.SOS && missed && emergency.isNotEmpty() && emergency != recipient) {
            val next = callSpec.copy(listenerName = current.emergencyName.trim())
            emit(CallUpdate(spec.kind, false, Phase.DIALING, null, emergency,
                "Caregiver did not answer: calling the emergency contact", simulated = current.demoMode,
                listenerName = next.listenerName.ifEmpty { null }))
            return dialAndFollow(store, current, next, emergency)
        }
        return first
    }

    /** Agents provisioned with older settings or an older prompt are updated before dialling; failures keep the old ones. */
    private suspend fun refreshAgentsIfStale(store: Store, config: Config): Config {
        if (config.demoMode || config.apiKey.isBlank()) return config
        val saved = (store as? FingerprintAware)?.savedFingerprint() ?: return config
        if (saved.isBlank() || saved == config.agentSettings.fingerprint()) return config
        val outcome = try { provisionAgents(store) } catch (e: Exception) { Outcome(false, e.message ?: "failed") }
        if (!outcome.ok) Log.w(TAG, "re-provision before call failed: ${outcome.message}")
        return try { store.load() } catch (e: Exception) { config }
    }

    private fun liveRelayReachable(config: Config): Boolean {
        val url = BolnaPayloads.normalizeBridgeBaseUrl(config.liveBridgeUrl)
        if (url.isEmpty()) return false
        return try { bridgeHealth(url) } catch (e: Exception) { false }
    }

    private suspend fun dialAndFollow(
        store: Store, config: Config, spec: CallSpec, recipient: String, downgraded: Boolean = false,
    ): BolnaCallResult {
        val listener = spec.listenerName.ifEmpty { null }
        val t = transport(config)
        val sim = t.simulated
        val urgency = if (spec.kind == BolnaPayloads.CallKind.SOS) BolnaPayloads.URGENCY_CRITICAL else BolnaPayloads.detectUrgencyLevel(spec.sentence)
        val tone = spec.tone ?: FacialToneEstimator.suggest(FacialToneEstimator.shared.current, urgency)
        val request = BolnaPayloads.CallRequest(
            agentId = config.agentId.ifBlank { "sim-agent" },
            recipientPhoneNumber = recipient,
            fromPhoneNumber = config.fromPhone.ifBlank { null },
            patientName = config.patientName,
            patientSentence = spec.sentence.trim(),
            rawKeywords = spec.rawKeywords,
            typedLanguage = spec.typedLanguage,
            callLanguage = config.callLanguage,
            urgencyLevel = urgency,
            tone = tone,
            recentPhrases = try { store.recentPhrases().take(3) } catch (e: Exception) { emptyList() },
            kind = spec.kind,
            voiceIdOverride = if (tone == FacialTone.URGENT) BolnaCatalog.urgentVoiceFor(config.voiceId).id
                .takeIf { it != BolnaCatalog.voice(config.voiceId).id } else null,
            listenerName = spec.listenerName,
        )
        activeCall = CallUpdate(spec.kind, false, Phase.DIALING, null, recipient, "${Phase.DIALING.label} ${tone.label} tone",
            simulated = sim, listenerName = listener, downgraded = downgraded)
        emit(activeCall!!)

        val start = postCall(t, config.apiKey, request)
        if (start.executionId == null) {
            emit(CallUpdate(spec.kind, false, Phase.FAILED, null, recipient, start.error ?: "Call failed", simulated = sim,
                listenerName = listener, downgraded = downgraded, status = start.status))
            return BolnaCallResult(false, status = start.status, message = start.error ?: "Call failed")
        }
        val id = start.executionId
        activeCall = CallUpdate(spec.kind, false, Phase.QUEUED, id, recipient, Phase.QUEUED.label, simulated = sim,
            listenerName = listener, downgraded = downgraded)
        emit(activeCall!!)

        val exec = follow(t, config.apiKey, id) { e, phase ->
            val update = CallUpdate(spec.kind, false, phase, id, recipient, phaseMessage(phase, e), simulated = sim, execution = e,
                listenerName = listener, downgraded = downgraded)
            activeCall = update
            emit(update)
        }
        return finish(spec.kind, false, id, recipient, exec, sim, replyNumber = recipient, listener = listener, downgraded = downgraded)
    }

    private data class Start(val executionId: String?, val status: String, val error: String?)

    /**
     * `POST /call`, retried only when the request cannot have reached Bolna (no connection), when Bolna asks
     * to wait (429), or without the per-call voice if Bolna rejects it.
     */
    private suspend fun postCall(t: BolnaTransport, apiKey: String, request: BolnaPayloads.CallRequest): Start {
        var req = request
        var attempt = 0
        while (true) {
            attempt++
            val r = try {
                t.request("POST", "/call", apiKey, BolnaJson.write(BolnaPayloads.callPayload(req)))
            } catch (e: IOException) {
                if ((e is UnknownHostException || e is ConnectException) && attempt < 3) { delay(1_500L * attempt); continue }
                return Start(null, "network-error", "No connection to Bolna (${e.javaClass.simpleName}). Check the internet.")
            }
            if (r.ok) {
                val id = BolnaJson.parseObject(r.body)?.str("execution_id")
                return if (id.isNullOrBlank()) Start(null, "invalid", "Bolna did not return a call id.") else Start(id, "queued", null)
            }
            if (r.code == 429 && attempt < 3) {
                val wait = BolnaJson.parseObject(r.body)?.str("retry_after_seconds")?.toLongOrNull() ?: 3L
                delay(wait.coerceIn(1, 10) * 1_000L)
                continue
            }
            if (r.code == 400 && req.voiceIdOverride != null && r.body.contains("voice", ignoreCase = true)) {
                req = req.copy(voiceIdOverride = null)
                continue
            }
            return Start(null, "http-${r.code}", "Bolna refused the call: ${errorText(r)}")
        }
    }

    /** Polls until the call is over and its extractions are in (or time runs out), reporting each status change. */
    private suspend fun follow(
        t: BolnaTransport, apiKey: String, id: String, onPhase: (BolnaExecution, Phase) -> Unit,
    ): BolnaExecution? {
        var last: BolnaExecution? = null
        var lastPhase: Phase? = null
        var disconnectedAt = 0L
        val deadline = clock() + MAX_CALL_MS
        while (clock() < deadline) {
            delay(pollIntervalMs)
            val r = try { t.request("GET", "/executions/$id", apiKey) } catch (e: IOException) { continue }
            if (!r.ok) continue
            val e = BolnaExecution.parse(r.body)
            last = e
            if (e.terminal) {
                liveBridge.clearStaleTurn()
                return e
            }
            val phase = phaseFor(e.status)
            if (phase == Phase.WRAPPING_UP) {
                if (disconnectedAt == 0L) {
                    disconnectedAt = clock()
                    liveBridge.clearStaleTurn()
                } else if (clock() - disconnectedAt > MAX_WRAP_UP_MS) return e // extractions are late; use what we have
            }
            if (phase != lastPhase) {
                lastPhase = phase
                onPhase(e, phase)
            }
        }
        return last
    }

    private fun finish(
        kind: BolnaPayloads.CallKind, inbound: Boolean, id: String, other: String?,
        e: BolnaExecution?, sim: Boolean, replyNumber: String?,
        listener: String? = null, downgraded: Boolean = false,
    ): BolnaCallResult {
        liveBridge.clearStaleTurn()
        if (e == null || e.failed) {
            val why = when (e?.status) {
                null -> "Lost track of the call"
                "no-answer" -> "No answer"
                "busy" -> "Line busy"
                "balance-low" -> "Bolna balance too low"
                "stopped", "canceled", "cancelled" -> "Call stopped"
                else -> e.errorMessage ?: "Call ${e.status}"
            }
            emit(CallUpdate(kind, inbound, Phase.FAILED, id, other, why, simulated = sim, execution = e,
                listenerName = listener, downgraded = downgraded, status = e?.status ?: "unknown"))
            return BolnaCallResult(false, id, e?.status ?: "unknown", why, transcript = e?.transcript)
        }
        val reply = e.replyForPatient()
        val question = if (kind == BolnaPayloads.CallKind.REPLY) null else e.caregiverQuestionForPatient
        val who = if (inbound) e.callerName ?: e.fromNumber ?: "Caller" else "Caregiver"
        val message = when {
            reply != null -> "$who: $reply"
            e.transferred -> "Call transferred to the emergency contact."
            else -> "Call finished."
        }
        val coming = when (e.caregiverComing) {
            "YES" -> true
            "NO" -> false
            else -> if (e.etaMinutes != null) true else null
        }
        emit(CallUpdate(kind, inbound, Phase.COMPLETED, id, other, message, reply, question,
            replyNumber ?: e.otherPartyNumber, sim, e, listenerName = listener,
            etaMinutes = if (coming == false) null else e.etaMinutes, coming = coming, downgraded = downgraded, status = e.status))
        return BolnaCallResult(true, id, e.status, message, e.caregiverResponse ?: reply, question, e.transcript)
    }

    private fun phaseFor(status: String): Phase = when (status) {
        "queued", "scheduled", "rescheduled", "prepared" -> Phase.QUEUED
        "initiated", "ringing" -> Phase.RINGING
        "in-progress" -> Phase.IN_PROGRESS
        "call-disconnected" -> Phase.WRAPPING_UP
        "completed" -> Phase.COMPLETED
        else -> if (status in BolnaExecution.TERMINAL) Phase.FAILED else Phase.QUEUED
    }

    private fun phaseMessage(phase: Phase, e: BolnaExecution): String {
        if (phase == Phase.IN_PROGRESS) {
            val heard = e.transcript?.lines()?.lastOrNull { it.trim().startsWith("user:", ignoreCase = true) }
                ?.substringAfter(':')?.trim()
            if (!heard.isNullOrEmpty()) return "On call · they said: $heard"
        }
        return phase.label
    }

    /** Stops the active call: Bolna can cancel one that is queued; one already ringing ends by itself. */
    suspend fun stopActiveCall(store: Store): Outcome {
        liveBridge.clearStaleTurn()
        val call = activeCall ?: return Outcome(false, "No call in progress.")
        val id = call.executionId ?: return Outcome(false, "The call is still being placed.")
        val config = store.load()
        return try {
            val r = transport(config).request("POST", "/call/$id/stop", config.apiKey)
            if (r.ok) Outcome(true, "Call stopped.") else Outcome(false, "Could not stop: ${errorText(r)}")
        } catch (e: IOException) {
            Outcome(false, "Network error: ${e.message}")
        }
    }

    /** The patient's yes/no answer to a caregiver's question, phoned back to them. */
    fun sendAnswerBack(store: Store, question: String, yes: Boolean, toNumber: String?, callback: CallCallback? = null) {
        val config = store.load()
        val name = config.patientName
        val answer = if (yes) "YES" else "NO"
        val sentence = "You asked: \"${question.trim()}\" $name answered $answer, by looking ${if (yes) "left" else "right"} on the screen."
        placeCall(store, CallSpec(sentence, kind = BolnaPayloads.CallKind.REPLY, recipient = toNumber, tone = FacialTone.CALM), callback)
    }

    /** Shows a caregiver's question as if it came from a call (Settings test button, no network). */
    fun simulateCaregiverQuestion(question: String, answerBackNumber: String?) {
        val q = question.trim().let { if (it.endsWith("?")) it else "$it?" }
        emit(CallUpdate(BolnaPayloads.CallKind.MESSAGE, false, Phase.COMPLETED, null, answerBackNumber,
            "Caregiver asks: $q", null, q, answerBackNumber, simulated = true))
    }

    // ---------------------------------------------------------------- inbound

    /** Starts polling for calls to the patient's number while the app is open. Safe to call repeatedly. */
    @Synchronized
    fun startInboundMonitor(store: Store) {
        if (inboundJob?.isActive == true) return
        inboundJob = scope.launch {
            while (isActive) {
                try { pollInboundOnce(store) } catch (e: Exception) { Log.w(TAG, "inbound poll failed", e) }
                delay(inboundIntervalMs)
            }
        }
    }

    @Synchronized
    fun stopInboundMonitor() {
        inboundJob?.cancel()
        inboundJob = null
    }

    /** One look at the Inbound Envoy's recent calls. Calls already there when monitoring starts are not replayed. */
    internal suspend fun pollInboundOnce(store: Store): Int {
        val config = store.load()
        val inboundId = config.inboundAgentId.ifBlank { if (config.demoMode) "sim-inbound" else "" }
        if (inboundId.isBlank() || (config.apiKey.isBlank() && !config.demoMode)) return 0
        val t = transport(config)
        val now = clock()
        val path = "/v2/agent/$inboundId/executions?call_type=inbound&page_size=10" +
            "&from=${iso(now - 24 * 3600_000L)}&to=${iso(now + 60_000L)}"
        val r = try { t.request("GET", path, config.apiKey) } catch (e: IOException) { return 0 }
        if (!r.ok) return 0
        val items = BolnaExecution.parseList(r.body)
        val seen = store.inboundSeen().split(',').filter { it.isNotBlank() }.toMutableList()
        if (!inboundBaselined) {
            inboundBaselined = true
            if (seen.isEmpty()) {
                for (e in items) if (e.terminal) seen += e.executionId
                store.saveInboundSeen(seen.takeLast(50).joinToString(","))
            }
        }
        var surfaced = 0
        for (e in items.asReversed()) { // oldest first
            if (e.executionId.isBlank() || e.executionId in seen) continue
            if (!e.terminal) {
                val phase = phaseFor(e.status)
                if (inboundLiveSeen[e.executionId] != e.status) {
                    inboundLiveSeen[e.executionId] = e.status
                    val who = e.fromNumber ?: "someone"
                    val msg = if (phase == Phase.WRAPPING_UP) "Call from $who ended, reading their message…"
                        else "Incoming call from $who: Vakyam is answering for you"
                    emit(CallUpdate(BolnaPayloads.CallKind.MESSAGE, true, phase, e.executionId, e.fromNumber, msg,
                        simulated = t.simulated, execution = e))
                }
                continue
            }
            seen += e.executionId
            inboundLiveSeen.remove(e.executionId)
            finish(BolnaPayloads.CallKind.MESSAGE, true, e.executionId, e.fromNumber, e, t.simulated, e.fromNumber)
            surfaced++
        }
        store.saveInboundSeen(seen.takeLast(50).joinToString(","))
        return surfaced
    }

    // ---------------------------------------------------------------- app wiring

    /** [Store] over the app's [UserDataManager]. */
    class AppStore(private val app: UserDataManager) : Store, FingerprintAware {
        override fun load() = Config(
            apiKey = app.effectiveBolnaApiKey,
            agentId = app.effectiveBolnaAgentId,
            inboundAgentId = app.effectiveBolnaInboundAgentId,
            caregiverPhone = app.effectiveBolnaCaregiverPhone,
            emergencyPhone = app.effectiveBolnaEmergencyPhone,
            fromPhone = app.bolnaFromPhone,
            patientName = app.bolnaPatientName,
            callLanguage = app.bolnaCallLanguage,
            voiceId = app.bolnaVoiceId,
            alertWebhookUrl = app.bolnaAlertWebhookUrl,
            liveBridgeUrl = app.effectiveBolnaLiveBridgeUrl,
            phoneNumberId = app.bolnaPhoneNumberId,
            replyByCall = app.isBolnaReplyByCall,
            demoMode = app.isBolnaDemoMode,
            geminiApiKey = app.effectiveGeminiApiKey,
            caregiverName = app.bolnaCaregiverName,
            emergencyName = app.bolnaEmergencyName,
        )

        override fun saveAgentIds(outboundId: String, inboundId: String, fingerprint: String, dispositionsFor: String) {
            app.bolnaAgentId = outboundId
            app.bolnaInboundAgentId = inboundId
            app.bolnaAgentFingerprint = fingerprint
            app.bolnaDispositionsFor = dispositionsFor
        }

        override fun dispositionsFor(): String =
            listOf(app.bolnaDispositionsFor, com.demo.opencv.BuildConfig.BOLNA_AGENT_ID, com.demo.opencv.BuildConfig.BOLNA_INBOUND_AGENT_ID)
                .flatMap { it.split(',') }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",")

        override fun inboundSeen(): String = app.bolnaInboundSeen
        override fun saveInboundSeen(value: String) { app.bolnaInboundSeen = value }
        override fun savedFingerprint(): String = app.bolnaAgentFingerprint.ifBlank {
            if (app.effectiveBolnaAgentId.isNotBlank()) {
                BolnaPayloads.AgentSettings(
                    patientName = "Patient",
                    languageCode = BolnaCatalog.DEFAULT_LANGUAGE,
                    voiceId = BolnaCatalog.DEFAULT_VOICE,
                    emergencyPhone = app.effectiveBolnaEmergencyPhone.ifBlank { null },
                    liveBridgeUrl = app.effectiveBolnaLiveBridgeUrl.ifBlank { null },
                ).fingerprint()
            } else ""
        }
        override fun recentPhrases(): List<String> = try { PersonalLexicon.get(app).phrases(3) } catch (e: Exception) { emptyList() }
    }

    /** The [Store] for a context, or null without the app's [UserDataManager] (JVM tests). */
    fun storeFor(context: Context?): Store? = (context?.applicationContext as? UserDataManager)?.let { AppStore(it) }

    /** Runs a suspend action off the main thread and hands its outcome back on it. */
    fun run(action: suspend () -> Outcome, callback: OutcomeCallback?) {
        scope.launch {
            val outcome = try { action() } catch (e: Exception) { Outcome(false, e.message ?: "Failed") }
            post { callback?.onOutcome(outcome) }
        }
    }

    fun provisionAgents(context: Context?, callback: OutcomeCallback?) {
        val store = storeFor(context) ?: return callback?.onOutcome(Outcome(false, "Not available")) ?: Unit
        run({ provisionAgents(store) }, callback)
    }

    fun verifyConnection(context: Context?, callback: OutcomeCallback?) {
        val store = storeFor(context) ?: return callback?.onOutcome(Outcome(false, "Not available")) ?: Unit
        run({ verifyConnection(store) }, callback)
    }

    fun bindInboundNumber(context: Context?, callback: OutcomeCallback?) {
        val store = storeFor(context) ?: return callback?.onOutcome(Outcome(false, "Not available")) ?: Unit
        run({ bindInboundNumber(store) }, callback)
    }

    fun stopActiveCall(context: Context?, callback: OutcomeCallback?) {
        val store = storeFor(context) ?: return callback?.onOutcome(Outcome(false, "Not available")) ?: Unit
        run({ stopActiveCall(store) }, callback)
    }

    /**
     * The Finish screen's Look Right: calls the caregiver with the sentence. [tone] is the one the user
     * confirmed; null takes the face's current suggestion.
     */
    @JvmOverloads
    fun triggerOutboundCall(
        context: Context?,
        sentence: String?,
        rawKeywords: String? = "",
        language: String? = "English",
        callback: CallCallback? = null,
        tone: FacialTone? = null,
    ) {
        val clean = sentence?.trim().orEmpty()
        if (clean.isEmpty() || clean == GENERATING) {
            if (context != null) emit(CallUpdate(BolnaPayloads.CallKind.MESSAGE, false, Phase.FAILED, null, null,
                "The sentence is not ready yet: wait for it, then look right again."))
            val result = BolnaCallResult(false, status = "skipped", message = "No finished sentence to send yet.")
            lastCallResult = result
            callback?.onResult(result)
            return
        }
        if (hasPendingLiveTurn() && completeLiveTurn(clean, callback)) {
            return
        }
        val store = storeFor(context)
        if (store == null) {
            val result = BolnaCallResult(false, status = "uninitialized", message = "Context unavailable for Bolna call.")
            lastCallResult = result
            callback?.onResult(result)
            return
        }
        placeCall(store, CallSpec(clean, rawKeywords.orEmpty(), language ?: "English", tone), callback)
    }

    /** SOS by eye, after the user confirmed it on the Yes/No screen. */
    @JvmOverloads
    fun triggerSos(context: Context?, sentence: String?, callback: CallCallback? = null) {
        val store = storeFor(context) ?: return
        val config = store.load()
        val text = sentence?.trim()?.takeUnless { it.isEmpty() || it == GENERATING }
            ?: "${config.patientName} needs help urgently. Please come now or call a doctor."
        placeCall(store, CallSpec(text, "SOS", tone = FacialTone.URGENT, kind = BolnaPayloads.CallKind.SOS), callback)
    }

    /**
     * A call the patient chose by eye from Home (CONVERSATION) or Quick chat (ALERT, SOS) to [recipient].
     * [sentence] is what Bolna says: for ALERT the patient's condition in the call language, for CONVERSATION
     * the one-way message used if live talk is unavailable.
     */
    fun placePatientCall(
        context: Context?,
        kind: BolnaPayloads.CallKind,
        sentence: String,
        recipient: String?,
        callback: CallCallback?,
    ) {
        val store = storeFor(context)
        if (store == null) {
            finishEarly(callback, "uninitialized", "Context unavailable for Bolna call.")
            return
        }
        val tone = when (kind) {
            BolnaPayloads.CallKind.SOS -> FacialTone.URGENT
            BolnaPayloads.CallKind.CONVERSATION -> FacialTone.CALM
            else -> null
        }
        placeCall(store, CallSpec(sentence, kind.name, tone = tone, kind = kind, recipient = recipient), callback)
    }

    fun sendAnswerBack(context: Context?, question: String, yes: Boolean, toNumber: String?) {
        val store = storeFor(context) ?: return
        if (!store.load().replyByCall) return
        sendAnswerBack(store, question, yes, toNumber, null)
    }

    fun startInboundMonitor(context: Context?) {
        val store = storeFor(context) ?: return
        val config = store.load()
        if ((context?.applicationContext as? UserDataManager)?.isBolnaInboundMonitor == true &&
            (config.inboundAgentId.isNotBlank() || config.demoMode)) {
            startInboundMonitor(store)
        } else {
            stopInboundMonitor()
        }
    }

    /** Settings test button: shows a caregiver question with no network. */
    fun triggerCaregiverYesNoQuestion(context: Context?, question: String?) {
        if (question.isNullOrBlank()) return
        val number = storeFor(context)?.load()?.caregiverPhone
        simulateCaregiverQuestion(question, number?.ifBlank { null })
    }

    companion object {
        private const val TAG = "BolnaManager"
        const val BASE_URL = HttpBolnaTransport.BASE_URL
        private const val GENERATING = "Generating..."
        private const val SIM_RECIPIENT = "+919800000000"
        private const val MAX_CALL_MS = 6 * 60_000L
        private const val MAX_WRAP_UP_MS = 90_000L
        const val STATUS_UNCONFIGURED = "unconfigured"
        const val STATUS_NETWORK = "network-error"
        const val STATUS_ALREADY_ON = "already-active"

        /** `GET {base}/health` within two seconds. */
        internal fun relayAnswers(baseUrl: String): Boolean {
            val conn = (java.net.URL("$baseUrl/health").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2_000
                readTimeout = 2_000
                setRequestProperty("ngrok-skip-browser-warning", "true")
            }
            return try { conn.responseCode in 200..299 } catch (e: IOException) { false } finally { conn.disconnect() }
        }

        @Volatile
        private var instance: BolnaManager? = null

        @JvmStatic
        fun getInstance(): BolnaManager = instance ?: synchronized(this) { instance ?: BolnaManager().also { instance = it } }

        private fun defaultPoster(): (Runnable) -> Unit {
            val handler = try { Looper.getMainLooper()?.let { Handler(it) } } catch (e: Throwable) { null }
            return if (handler != null) { r -> handler.post(r) } else { r -> r.run() }
        }

        internal fun errorText(r: BolnaTransport.Response): String {
            val obj = BolnaJson.parseObject(r.body)
            val detail = obj?.get("detail")
            val text = obj?.str("message")
                ?: (detail as? String)
                ?: (detail as? List<*>)?.firstOrNull()?.let { (it as? Map<*, *>)?.get("msg")?.toString() }
                ?: r.body.take(160).ifBlank { null }
            return "HTTP ${r.code}" + (text?.let { ": $it" } ?: "")
        }

        private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

        // Pure helpers kept on BolnaManager for existing callers.
        @JvmStatic fun normalizePhoneE164(raw: String?): String = BolnaPayloads.normalizePhoneE164(raw)
        @JvmStatic fun detectUrgencyLevel(sentence: String?): String = BolnaPayloads.detectUrgencyLevel(sentence)
        @JvmStatic @JvmOverloads
        fun resolveIsoLanguageCode(languageSetting: String?, sentence: String? = null): String =
            BolnaPayloads.resolveIsoLanguageCode(languageSetting, sentence)
    }
}
