package com.demo.opencv.AI

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.Locale

/**
 * Real-time HTTP bridge between a live Bolna AI phone call (`send_context_to_vakyam` and
 * `wait_for_vakyam_reply` custom tools) and Vakyam's on-device eye-gaze / blink keyboard.
 *
 * Safeguards built in:
 * - Holds `/bolna/live-turn` and `/bolna/live-wait` for at most [HOLD_TIMEOUT_MS] (9.0 s), returning
 *   HTTP 200 `{"status": "still_typing"}` before Bolna's cloud tool timeout can ever fire.
 * - Tolerant JSON + fallback regex parser so unescaped quotes inside `%(question)s` never crash the turn.
 * - `/bolna/live-wait` automatically waits on the active turn without requiring the LLM to pass `turn_id`.
 * - Works over USB (`adb reverse tcp:8765 tcp:8765` / `adb forward tcp:8765 tcp:8765`) or via an external
 *   relay (`tools/bolna_live_relay.py` exposed through `cloudflared` or `ngrok`).
 * - Automatically expires stale turns after [STALE_TURN_TIMEOUT_MS] or when the call disconnects.
 */
class BolnaLiveBridge(
    private val clock: () -> Long = System::currentTimeMillis,
    private val onEta: ((EtaReport) -> Unit)? = null,
    private val onTurnArrived: ((LiveTurn) -> Unit)? = null,
) {

    /** What the listener said about coming, from `report_eta_to_vakyam`. */
    data class EtaReport(val minutes: Int?, val coming: Boolean?)

    /** The patient fell asleep: turns are not shown, and the agent is told to end the call kindly. */
    @Volatile var patientResting: Boolean = false
        private set

    /** The patient ended the call from the app: the agent is told so on its next tool call. */
    @Volatile var endedByPatient: Boolean = false
        private set

    @Volatile private var lastEtaId: String = ""

    fun setPatientState(resting: Boolean, ended: Boolean) {
        val changed = resting != patientResting || ended != endedByPatient
        patientResting = resting
        endedByPatient = ended
        if (resting || ended) clearStaleTurn()
        if (changed) postToExternalRelays("/bolna/state", linkedMapOf("resting" to resting, "ended" to ended))
    }

    /** Handles `POST /bolna/eta`. */
    fun reportEta(rawBody: String?, etaId: String = "eta-${clock()}"): Map<String, Any?> {
        if (etaId.isNotEmpty() && etaId == lastEtaId) return linkedMapOf("status" to "ok")
        lastEtaId = etaId
        val report = parseEta(rawBody)
        try {
            onEta?.invoke(report)
        } catch (e: Exception) {
            Log.w(TAG, "onEta listener failed", e)
        }
        return linkedMapOf("status" to "ok", "message" to "Shown on the patient's screen. Thank the listener.")
    }

    private fun refusal(): Map<String, Any?>? = when {
        endedByPatient -> linkedMapOf("status" to STATUS_ENDED, "message" to "The patient ended the call. Thank the listener and end the call.")
        patientResting -> linkedMapOf("status" to STATUS_RESTING, "message" to "The patient has fallen asleep. Tell the listener kindly and end the call.")
        else -> null
    }

    data class LiveTurnRequest(
        val question: String,
        val questionType: String,
        val callerName: String = "",
    )

    data class LiveTurn(
        val turnId: String,
        val question: String,
        val questionType: String,
        val callerName: String = "",
        val createdAtMs: Long,
        @Volatile var lastActivityAtMs: Long = createdAtMs,
        @Volatile var partialWords: String = "",
        @Volatile var status: String = STATUS_PENDING,
        @Volatile var patientReply: String? = null,
    )

    private val lock = Object()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var currentTurn: LiveTurn? = null
    @Volatile private var turnCounter: Long = 0L
    @Volatile private var lastDeliveredTurnId: String = ""
    @Volatile var externalRelayUrl: String = ""

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var relayPollJob: Job? = null

    fun hasPendingTurn(nowMs: Long = clock()): Boolean = synchronized(lock) {
        val turn = currentTurn ?: return false
        if (turn.status == STATUS_ANSWERED) return false
        if (nowMs - turn.lastActivityAtMs > STALE_TURN_TIMEOUT_MS) {
            currentTurn = null
            lock.notifyAll()
            return false
        }
        true
    }

    fun activeTurn(nowMs: Long = clock()): LiveTurn? = synchronized(lock) {
        if (hasPendingTurn(nowMs)) currentTurn else null
    }

    /** Starts a new live call turn and notifies Vakyam (`MainActivity` / `TextEntryManager`). */
    @JvmOverloads
    fun startTurn(
        question: String,
        questionType: String = QUESTION_TYPE_OPEN,
        callerName: String = "",
        turnIdOverride: String? = null,
        notifyListener: Boolean = true,
    ): LiveTurn {
        val cleanQuestion = question.trim()
        val normalizedType = normalizeQuestionType(questionType)
        val turn = synchronized(lock) {
            val existing = currentTurn
            if (turnIdOverride != null && existing != null && existing.turnId == turnIdOverride) {
                existing.lastActivityAtMs = clock()
                existing
            } else {
                val now = clock()
                val id = turnIdOverride?.takeIf { it.isNotBlank() } ?: "turn-${++turnCounter}-$now"
                val created = LiveTurn(
                    turnId = id,
                    question = cleanQuestion,
                    questionType = normalizedType,
                    callerName = callerName.trim(),
                    createdAtMs = now,
                    lastActivityAtMs = now,
                )
                currentTurn = created
                lock.notifyAll()
                created
            }
        }
        if (notifyListener && turn.turnId != lastDeliveredTurnId) {
            lastDeliveredTurnId = turn.turnId
            try {
                onTurnArrived?.invoke(turn)
            } catch (e: Exception) {
                Log.w(TAG, "onTurnArrived listener failed", e)
            }
        }
        return turn
    }

    /** Starts a new live call turn without blocking and returns its turnId. */
    @JvmOverloads
    fun submitTurnNonBlocking(question: String, questionType: String = QUESTION_TYPE_OPEN): String =
        startTurn(question, questionType).turnId

    /**
     * Handles `POST /bolna/live-turn` from Bolna's `send_context_to_vakyam` tool.
     * Holds for at most [holdTimeoutMs] (default 9.0 s) and returns either `answered` or `still_typing`.
     */
    @JvmOverloads
    fun submitAndAwaitTurn(rawBody: String?, holdTimeoutMs: Long = HOLD_TIMEOUT_MS): Map<String, Any?> {
        refusal()?.let { return it }
        val req = parseTurnRequest(rawBody)
            ?: return linkedMapOf("status" to "error", "message" to "Missing question parameter.")
        val turn = startTurn(req.question, req.questionType, req.callerName)
        return awaitTurnInternal(turn, holdTimeoutMs)
    }

    @JvmOverloads
    fun submitAndAwaitTurn(
        question: String,
        questionType: String,
        holdTimeoutMs: Long = HOLD_TIMEOUT_MS,
    ): Map<String, Any?> {
        refusal()?.let { return it }
        val clean = question.trim()
        if (clean.isEmpty()) return linkedMapOf("status" to "error", "message" to "Missing question parameter.")
        val turn = startTurn(clean, questionType)
        return awaitTurnInternal(turn, holdTimeoutMs)
    }

    /**
     * Handles `POST /bolna/live-wait` from Bolna's `wait_for_vakyam_reply` tool.
     * Automatically waits on the active turn without requiring `turn_id` from the LLM.
     */
    @JvmOverloads
    fun awaitExistingTurn(rawBody: String? = null, holdTimeoutMs: Long = HOLD_TIMEOUT_MS): Map<String, Any?> {
        refusal()?.let { return it }
        val requestedTurnId = BolnaJson.parseObject(rawBody)?.str("turn_id")?.trim().orEmpty()
        val turn = synchronized(lock) {
            val active = currentTurn
            when {
                active == null -> null
                requestedTurnId.isNotEmpty() && active.turnId != requestedTurnId -> active
                else -> active
            }
        } ?: return linkedMapOf(
            "status" to STATUS_IDLE,
            "message" to "No active question is pending on Vakyam.",
        )
        return awaitTurnInternal(turn, holdTimeoutMs)
    }

    private fun awaitTurnInternal(turn: LiveTurn, holdTimeoutMs: Long): Map<String, Any?> {
        val timeout = holdTimeoutMs.coerceIn(1L, HOLD_TIMEOUT_MS)
        val deadline = System.nanoTime() + timeout * 1_000_000L
        synchronized(lock) {
            turn.lastActivityAtMs = clock()
            while (currentTurn?.turnId == turn.turnId && turn.status != STATUS_ANSWERED) {
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0L) break
                try {
                    lock.wait(remainingMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            turn.lastActivityAtMs = clock()
            if (turn.status == STATUS_ANSWERED && !turn.patientReply.isNullOrBlank()) {
                val reply = turn.patientReply!!
                return linkedMapOf(
                    "status" to STATUS_ANSWERED,
                    "turn_id" to turn.turnId,
                    "question" to turn.question,
                    "patient_reply" to reply,
                    "instruction" to "Speak this patient reply aloud in plain spoken words WITHOUT any quotation marks or markdown: $reply Then ask the caller if they have another question, and DO NOT hang up the call.",
                )
            }
            turn.status = STATUS_STILL_TYPING
            return linkedMapOf(
                "status" to STATUS_STILL_TYPING,
                "turn_id" to turn.turnId,
                "question" to turn.question,
                "partial_words" to turn.partialWords,
                "message" to "Patient is still selecting words with their eyes on Vakyam. Call wait_for_vakyam_reply with wait='yes' immediately.",
            )
        }
    }

    /** Updates partial words selected so far by the patient so a 9s hold return includes progress. */
    fun updateProgress(partialWords: String) {
        val clean = partialWords.trim()
        val turnId = synchronized(lock) {
            val turn = currentTurn ?: return
            if (turn.status == STATUS_ANSWERED) return
            turn.partialWords = clean
            turn.lastActivityAtMs = clock()
            turn.turnId
        }
        postToExternalRelays("/bolna/progress", linkedMapOf("turn_id" to turnId, "partial_words" to clean))
    }

    /**
     * Completes the active turn with the patient's final sentence and wakes any waiting HTTP request.
     * Never accepts `"Generating..."` or blank strings.
     */
    fun completeTurn(patientReply: String?): Boolean {
        val clean = patientReply
            ?.replace("\"", "")
            ?.replace("'", "")
            ?.replace("“", "")
            ?.replace("”", "")
            ?.replace("`", "")
            ?.replace("*", "")
            ?.trim()
            .orEmpty()
        if (clean.isEmpty() || clean.equals(GENERATING, ignoreCase = true)) return false
        val completedTurn = synchronized(lock) {
            val turn = currentTurn ?: return false
            if (turn.status == STATUS_ANSWERED) return false
            if (clock() - turn.lastActivityAtMs > STALE_TURN_TIMEOUT_MS) {
                currentTurn = null
                lock.notifyAll()
                return false
            }
            turn.patientReply = clean
            turn.status = STATUS_ANSWERED
            turn.lastActivityAtMs = clock()
            lock.notifyAll()
            turn
        }
        postToExternalRelays(
            "/bolna/reply",
            linkedMapOf(
                "turn_id" to completedTurn.turnId,
                "question" to completedTurn.question,
                "patient_reply" to clean,
            ),
        )
        return true
    }

    /** Clears any open turn when the phone call disconnects or stops (Safeguard 13). */
    fun clearStaleTurn() {
        synchronized(lock) {
            currentTurn = null
            lock.notifyAll()
        }
        postToExternalRelays("/bolna/clear", mapOf("clear" to true))
    }

    fun pendingStatusPayload(): Map<String, Any?> = synchronized(lock) {
        val turn = activeTurn() ?: return linkedMapOf("status" to STATUS_IDLE, "source" to "android-device")
        linkedMapOf(
            "status" to turn.status,
            "turn_id" to turn.turnId,
            "question" to turn.question,
            "question_type" to turn.questionType,
            "partial_words" to turn.partialWords,
            "source" to "android-device",
        )
    }

    // ---------------------------------------------------------------- embedded server & relay poller

    @Synchronized
    fun start(configuredRelayUrl: String? = null) {
        externalRelayUrl = BolnaPayloads.normalizeBridgeBaseUrl(configuredRelayUrl)
        if (serverJob?.isActive != true) {
            serverJob = scope.launch { runEmbeddedServer() }
        }
        if (relayPollJob?.isActive != true) {
            relayPollJob = scope.launch { runExternalRelayPoller() }
        }
    }

    @Synchronized
    fun stop() {
        relayPollJob?.cancel()
        relayPollJob = null
        serverJob?.cancel()
        serverJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun runEmbeddedServer() {
        for (candidatePort in listOf(EMBEDDED_PORT, FALLBACK_PORT)) {
            try {
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(candidatePort))
                serverSocket = socket
                Log.i(TAG, "Embedded Bolna live bridge listening on port $candidatePort")
                while (scope.isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        if (socket.isClosed) break else continue
                    }
                    scope.launch { handleClientSocket(client) }
                }
                return
            } catch (e: Exception) {
                Log.d(TAG, "Port $candidatePort unavailable (${e.message}), trying fallback")
            }
        }
    }

    private fun handleClientSocket(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.ROOT)
            val path = parts[1].substringBefore('?')

            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("content-length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            }
            val body = if (contentLength > 0) {
                val chars = CharArray(contentLength.coerceAtMost(64 * 1024))
                var read = 0
                while (read < chars.size) {
                    val n = reader.read(chars, read, chars.size - read)
                    if (n <= 0) break
                    read += n
                }
                String(chars, 0, read)
            } else ""

            val responsePayload: Map<String, Any?> = when {
                method == "OPTIONS" -> emptyMap()
                path == "/health" -> linkedMapOf("ok" to true, "source" to "android-device")
                path == "/bolna/pending" -> pendingStatusPayload()
                method == "POST" && path == "/bolna/live-turn" -> submitAndAwaitTurn(body)
                method == "POST" && path == "/bolna/live-wait" -> awaitExistingTurn(body)
                method == "POST" && path == "/bolna/progress" -> {
                    val obj = BolnaJson.parseObject(body)
                    updateProgress(obj?.str("partial_words").orEmpty())
                    linkedMapOf("ok" to true)
                }
                method == "POST" && path == "/bolna/reply" -> {
                    val obj = BolnaJson.parseObject(body)
                    val ok = completeTurn(obj?.str("patient_reply"))
                    linkedMapOf("ok" to ok)
                }
                method == "POST" && path == "/bolna/clear" -> {
                    clearStaleTurn()
                    linkedMapOf("ok" to true)
                }
                method == "POST" && path == "/bolna/eta" -> reportEta(body)
                else -> linkedMapOf("status" to "not_found", "path" to path)
            }

            writeHttpResponse(client.getOutputStream(), 200, BolnaJson.write(responsePayload))
        }
    }

    private fun writeHttpResponse(out: OutputStream, statusCode: Int, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode OK\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n")
            append("Content-Length: ${bytes.size}\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private suspend fun runExternalRelayPoller() {
        while (scope.isActive) {
            try {
                for (base in candidateRelayUrls()) {
                    if (pollRelayPendingOnce(base)) break
                }
            } catch (_: Exception) {
            }
            delay(POLL_RELAY_MS)
        }
    }

    private fun candidateRelayUrls(): List<String> {
        val urls = LinkedHashSet<String>()
        // USB adb reverse tcp:8765 tcp:8765 forwards 127.0.0.1:8765 on the phone to the laptop's bolna_live_relay.py
        if (serverSocket?.localPort != DEFAULT_PORT) {
            urls += "http://127.0.0.1:$DEFAULT_PORT"
        }
        val configured = BolnaPayloads.normalizeBridgeBaseUrl(externalRelayUrl)
        if (configured.isNotEmpty()) urls += configured
        return urls.toList()
    }

    internal fun pollRelayPendingOnce(baseUrl: String): Boolean {
        val url = URL("$baseUrl/bolna/pending")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 1_200
            readTimeout = 1_500
            setRequestProperty("ngrok-skip-browser-warning", "true")
        }
        try {
            if (conn.responseCode !in 200..299) return false
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val obj = BolnaJson.parseObject(body) ?: return false
            if (obj.str("source") == "android-device") return false // never poll our own embedded socket
            obj.obj("eta")?.let { eta ->
                val id = eta.str("eta_id").orEmpty()
                if (id.isNotEmpty() && id != lastEtaId) reportEta(BolnaJson.write(eta), id)
            }
            val status = obj.str("status").orEmpty()
            if (patientResting || endedByPatient) return true
            if (status == STATUS_PENDING || status == STATUS_STILL_TYPING) {
                val question = obj.str("question")?.trim().orEmpty()
                val questionType = obj.str("question_type")?.trim().orEmpty().ifEmpty { QUESTION_TYPE_OPEN }
                val turnId = obj.str("turn_id")?.trim().orEmpty()
                val callerName = obj.str("caller_name")?.trim().orEmpty()
                val relayPartial = obj.str("partial_words")?.trim().orEmpty()
                if (question.isNotEmpty()) {
                    val effectiveTurnId = turnId.ifEmpty { "relay:${question.lowercase(Locale.ROOT)}" }
                    val turn = startTurn(
                        question = question,
                        questionType = questionType,
                        callerName = callerName,
                        turnIdOverride = effectiveTurnId,
                        notifyListener = true,
                    )
                    val reply = turn.patientReply
                    if (turn.status == STATUS_ANSWERED && !reply.isNullOrBlank()) {
                        postToRelayUrl(
                            baseUrl,
                            "/bolna/reply",
                            linkedMapOf(
                                "turn_id" to turn.turnId,
                                "question" to turn.question,
                                "patient_reply" to reply,
                            ),
                        )
                    } else if (turn.partialWords.isNotEmpty() && relayPartial != turn.partialWords) {
                        postToRelayUrl(
                            baseUrl,
                            "/bolna/progress",
                            linkedMapOf(
                                "turn_id" to turn.turnId,
                                "partial_words" to turn.partialWords,
                            ),
                        )
                    }
                }
            }
            return true
        } catch (_: Exception) {
            return false
        } finally {
            conn.disconnect()
        }
    }

    private fun postToRelayUrl(baseUrl: String, path: String, payload: Map<String, Any?>): Boolean {
        val json = BolnaJson.write(payload)
        return try {
            val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 1_500
                readTimeout = 2_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("ngrok-skip-browser-warning", "true")
            }
            try {
                conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun postToExternalRelays(path: String, payload: Map<String, Any?>) {
        val urls = candidateRelayUrls()
        if (urls.isEmpty()) return
        scope.launch {
            for (base in urls) {
                postToRelayUrl(base, path, payload)
            }
        }
    }

    companion object {
        private const val TAG = "BolnaLiveBridge"
        const val DEFAULT_PORT = 8765
        const val EMBEDDED_PORT = 8766
        const val FALLBACK_PORT = 8767
        /** Maximum HTTP hold window per request (9.0 s) so Bolna's cloud tool timeout (10–15 s) never fires. */
        const val HOLD_TIMEOUT_MS = 9_000L
        /** Auto-expires an unanswered turn if the call disconnected or was abandoned for 60 s. */
        const val STALE_TURN_TIMEOUT_MS = 60_000L
        private const val POLL_RELAY_MS = 350L
        private const val GENERATING = "Generating..."

        const val STATUS_PENDING = "pending"
        const val STATUS_STILL_TYPING = "still_typing"
        const val STATUS_ANSWERED = "answered"
        const val STATUS_IDLE = "idle"
        const val STATUS_RESTING = "patient_resting"
        const val STATUS_ENDED = "call_ended_by_patient"

        private val NOW_WORDS = setOf("now", "abhi", "turant", "right", "immediately", "fauran")
        private val YES_WORDS = setOf("yes", "y", "true", "haan", "ha", "han", "ji", "coming", "aa")
        private val NO_WORDS = setOf("no", "n", "false", "nahi", "nahin", "na", "cannot", "cant")

        /**
         * `{"minutes": "...", "coming": "..."}` as the agent filled it in: minutes may arrive as "10", "10 minutes",
         * "-1" or "abhi"; coming as yes/no in English or Hinglish. A time given without a clear yes counts as coming.
         */
        @JvmStatic
        fun parseEta(rawBody: String?): EtaReport {
            val obj = BolnaJson.parseObject(rawBody)
            val minutesText = (obj?.get("minutes")?.toString() ?: "").trim().lowercase(Locale.ROOT)
            val comingText = (obj?.get("coming")?.toString() ?: "").trim().lowercase(Locale.ROOT)
            val words = minutesText.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
            val minutes = Regex("-?\\d{1,4}").find(minutesText)?.value?.toIntOrNull()?.takeIf { it >= 0 }
                ?: if (words.any { it in NOW_WORDS }) 0 else null
            val comingWords = comingText.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
            val coming = when {
                comingWords.any { it in NO_WORDS } -> false
                comingWords.any { it in YES_WORDS } -> true
                minutes != null -> true
                else -> null
            }
            return EtaReport(if (coming == false) null else minutes, coming)
        }

        const val QUESTION_TYPE_OPEN = "open"
        const val QUESTION_TYPE_YES_NO = "yes_no"

        @JvmStatic
        fun normalizeQuestionType(raw: String?): String = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "yes_no", "yesno", "yes-no", "binary" -> QUESTION_TYPE_YES_NO
            else -> QUESTION_TYPE_OPEN
        }

        /**
         * Parses `{"question": "...", "question_type": "..."}` with a fallback regex extractor if
         * Bolna's Python `param % args` interpolation injected unescaped double quotes inside `question`
         * (Safeguard 8).
         */
        @JvmStatic
        fun parseTurnRequest(rawBody: String?): LiveTurnRequest? {
            val text = rawBody?.trim().orEmpty()
            if (text.isEmpty()) return null

            val parsed = BolnaJson.parseObject(text)
            if (parsed != null) {
                val q = (parsed.str("question") ?: parsed.str("context") ?: parsed.str("message"))?.trim().orEmpty()
                if (q.isEmpty()) return null
                val qType = normalizeQuestionType(parsed.str("question_type") ?: parsed.str("type"))
                val caller = parsed.str("caller_name")?.trim().orEmpty()
                return LiveTurnRequest(question = q, questionType = qType, callerName = caller)
            }

            // Fallback regex extraction when unescaped quotes inside `question` break strict RFC 8259 JSON
            val qTypeMatch = Regex(""""question_type"\s*:\s*"([^"]*)"""").find(text)
            val questionType = normalizeQuestionType(qTypeMatch?.groupValues?.get(1))

            val qBeforeType = Regex(
                """"question"\s*:\s*"(.*)"\s*,\s*"question_type"""",
                setOf(RegexOption.DOT_MATCHES_ALL),
            ).find(text)?.groupValues?.get(1)
            val qAtEnd = Regex(
                """"question"\s*:\s*"(.*)"\s*\}""",
                setOf(RegexOption.DOT_MATCHES_ALL),
            ).find(text)?.groupValues?.get(1)

            val extractedQuestion = (qBeforeType ?: qAtEnd)?.trim()?.trim('"').orEmpty()
            if (extractedQuestion.isEmpty()) return null
            return LiveTurnRequest(question = extractedQuestion, questionType = questionType)
        }

        @JvmStatic
        fun parseLiveTurnBody(rawBody: String?): Pair<String, String> {
            val req = parseTurnRequest(rawBody) ?: return "" to QUESTION_TYPE_OPEN
            return req.question to req.questionType
        }
    }
}
