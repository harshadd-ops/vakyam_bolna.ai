package com.demo.opencv.AI

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/** How the Bolna client reaches `api.bolna.ai`. Implementations throw [IOException] when the network fails. */
interface BolnaTransport {
    data class Response(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
    }

    /** True for the scripted demo transport: every screen that shows its calls labels them SIMULATED. */
    val simulated: Boolean

    @Throws(IOException::class)
    fun request(method: String, path: String, apiKey: String, body: String? = null): Response
}

/** The real thing: one HttpURLConnection per request, no third-party HTTP stack. */
class HttpBolnaTransport(private val baseUrl: String = BASE_URL) : BolnaTransport {
    override val simulated = false

    override fun request(method: String, path: String, apiKey: String, body: String?): BolnaTransport.Response {
        val conn = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { s -> BufferedReader(InputStreamReader(s, StandardCharsets.UTF_8)).use { it.readText() } }.orEmpty()
            return BolnaTransport.Response(code, text)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val BASE_URL = "https://api.bolna.ai"
    }
}

/**
 * A scripted Bolna for demos without a network (and for tests). A call it "places" goes queued → ringing →
 * in-progress → call-disconnected → completed over about 18 seconds, and the caregiver replies with a
 * yes/no question, so the whole loop can be shown. It never dials anyone; the app labels it SIMULATED.
 */
class SimulatedBolnaTransport(private val clock: () -> Long = System::currentTimeMillis) : BolnaTransport {
    override val simulated = true

    private data class SimCall(val id: String, val startedAt: Long, val kind: String, val inbound: Boolean, val to: String, val from: String)

    private val calls = LinkedHashMap<String, SimCall>()
    private var counter = 0
    private val stopped = HashSet<String>()

    /** Starts a pretend incoming call to the patient's number (Settings → Simulate incoming call). */
    @Synchronized
    fun simulateIncomingCall(fromNumber: String = "+919800000001"): String {
        val id = "sim-in-${++counter}"
        calls[id] = SimCall(id, clock(), "INBOUND", true, "+918000000000", fromNumber)
        return id
    }

    @Synchronized
    override fun request(method: String, path: String, apiKey: String, body: String?): BolnaTransport.Response {
        val route = path.substringBefore('?')
        return when {
            method == "POST" && route == "/providers" ->
                BolnaTransport.Response(200, """{"message":"successful","status":"added"}""")
            method == "GET" && route == "/providers" ->
                BolnaTransport.Response(200, """{"providers":[],"providers_data":null}""")
            method == "POST" && route == "/v2/agent" ->
                BolnaTransport.Response(201, """{"agent_id":"sim-agent-${++counter}","state":"created"}""")
            method == "PUT" && route.startsWith("/v2/agent/") ->
                BolnaTransport.Response(200, """{"agent_id":"${route.removePrefix("/v2/agent/")}","state":"updated"}""")
            method == "GET" && route.matches(Regex("/v2/agent/[^/]+/executions")) -> listInbound()
            method == "GET" && route.startsWith("/v2/agent/") ->
                BolnaTransport.Response(200, """{"id":"${route.removePrefix("/v2/agent/")}","agent_name":"Vakyam Envoy (simulated)","agent_status":"processed"}""")
            method == "POST" && route == "/dispositions/bulk" ->
                BolnaTransport.Response(201, """{"message":"Dispositions created successfully","ids":["sim-d1","sim-d2","sim-d3","sim-d4"]}""")
            method == "POST" && route == "/inbound/setup" ->
                BolnaTransport.Response(200, """{"url":"https://sim","phone_number":"+918000000000","id":"sim-number"}""")
            method == "GET" && route == "/phone-numbers/all" ->
                BolnaTransport.Response(200, """[{"id":"sim-number","phone_number":"+918000000000","telephony_provider":"plivo"}]""")
            method == "POST" && route == "/call" -> placeCall(body)
            method == "POST" && route.matches(Regex("/call/[^/]+/stop")) -> {
                val id = route.removePrefix("/call/").removeSuffix("/stop")
                stopped += id
                BolnaTransport.Response(200, """{"message":"done","status":"stopped","execution_id":"$id"}""")
            }
            method == "GET" && route.startsWith("/executions/") -> {
                val call = calls[route.removePrefix("/executions/")]
                    ?: return BolnaTransport.Response(404, """{"message":"Execution not found"}""")
                BolnaTransport.Response(200, BolnaJson.write(executionJson(call)))
            }
            else -> BolnaTransport.Response(404, """{"message":"Not simulated: $method $route"}""")
        }
    }

    private fun placeCall(body: String?): BolnaTransport.Response {
        val payload = BolnaJson.parseObject(body) ?: return BolnaTransport.Response(400, """{"message":"Invalid JSON"}""")
        val to = payload.str("recipient_phone_number").orEmpty()
        if (!to.startsWith("+")) return BolnaTransport.Response(400, """{"message":"recipient_phone_number must be E.164"}""")
        val kind = payload.obj("user_data")?.str("message_kind") ?: "MESSAGE"
        val id = "sim-exec-${++counter}"
        calls[id] = SimCall(id, clock(), kind, false, to, "+918000000000")
        return BolnaTransport.Response(200, """{"message":"done","status":"queued","execution_id":"$id"}""")
    }

    private fun listInbound(): BolnaTransport.Response {
        val data = calls.values.filter { it.inbound }.reversed().map { executionJson(it) }
        return BolnaTransport.Response(200, BolnaJson.write(linkedMapOf(
            "page_number" to 1, "page_size" to data.size, "total" to data.size, "has_more" to false, "data" to data,
        )))
    }

    private fun executionJson(call: SimCall): Map<String, Any?> {
        val elapsed = clock() - call.startedAt
        val status = when {
            call.id in stopped -> "stopped"
            elapsed < 2_000 -> "queued"
            elapsed < 5_000 -> "ringing"
            elapsed < 15_000 -> "in-progress"
            elapsed < 18_000 -> "call-disconnected"
            else -> "completed"
        }
        val (reply, question, transcriptLine) = when (call.kind) {
            "SOS" -> Triple(
                "I am coming right now and calling the doctor.",
                "Kya aapko saans lene mein takleef ho rahi hai?",
                "user: Main abhi aa rahi hoon, doctor ko bhi bula rahi hoon. Kya aapko saans lene mein takleef ho rahi hai?",
            )
            "REPLY" -> Triple("Okay, understood. I will take care of it.", null, "user: Theek hai, samajh gayi.")
            "INBOUND" -> Triple(
                "Priya called: she will reach home by 7 pm.",
                "Kya main aate hue aapke liye dawai le aaun?",
                "user: Main Priya bol rahi hoon, saat baje tak ghar aa jaungi. Kya main aate hue unke liye dawai le aaun?",
            )
            else -> Triple(
                "She is coming in 2 minutes.",
                "Kya aapko garam paani chahiye?",
                "user: Haan, main do minute mein aa rahi hoon. Kya aapko garam paani chahiye?",
            )
        }
        val done = status == "completed"
        val extracted: Map<String, Any?>? = if (!done) null else mapOf(
            BolnaPayloads.EXTRACTION_CATEGORY to linkedMapOf(
                BolnaPayloads.X_RESPONSE to result(subjective = reply),
                BolnaPayloads.X_QUESTION to result(subjective = question ?: "NA"),
                BolnaPayloads.X_COMING to result(objective = if (call.kind == "INBOUND") "NA" else "YES"),
                BolnaPayloads.X_ETA to result(subjective = if (call.kind == "INBOUND") "NA" else if (call.kind == "SOS") "0" else "2"),
                BolnaPayloads.X_CALLER_NAME to result(subjective = if (call.inbound) "Priya, daughter" else "NA"),
            ),
        )
        return linkedMapOf(
            "id" to call.id,
            "status" to status,
            "transcript" to if (elapsed >= 8_000) "assistant: (simulated call)\n$transcriptLine" else null,
            "summary" to if (done) reply else null,
            "extracted_data" to extracted,
            "created_at" to "2026-11-04T10:00:00Z",
            "telephony_data" to mapOf(
                "call_type" to if (call.inbound) "inbound" else "outbound",
                "to_number" to call.to,
                "from_number" to call.from,
                "provider" to "simulated",
            ),
        )
    }

    private fun result(subjective: String? = null, objective: String? = null) = linkedMapOf(
        "subjective" to subjective, "objective" to objective, "confidence" to 0.95, "status" to "completed",
    )
}
