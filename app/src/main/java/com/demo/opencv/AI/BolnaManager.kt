package com.demo.opencv.AI

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.demo.opencv.MainActivity
import com.demo.opencv.UserDataManager
import com.demo.opencv.personal.PersonalLexicon
import com.demo.opencv.textEntry.HinglishDetector
import com.demo.opencv.yesno.YesNoQuestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Outbound Caregiver Voice AI Envoy powered by the Bolna.ai V2 API.
 *
 * Architectural boundaries (Svadharma / Durga / Kshema):
 * - Room-local AAC speech (`AudioManager.java`) and on-device `GemmaManager.kt` remain 100% offline.
 * - `BolnaManager` is invoked ONLY when the patient explicitly triggers remote telephony outreach
 *   (e.g., Right Gaze `selection == 2` on the Finished screen, or from Caregiver Settings).
 * - Uses Bolna V2 endpoints (`POST https://api.bolna.ai/call` and `GET https://api.bolna.ai/executions/{id}`)
 *   with zero third-party networking dependencies (`HttpURLConnection` + pure-Kotlin RFC-8259 JSON).
 */
class BolnaManager private constructor() {

    fun interface CallCallback {
        fun onResult(result: BolnaCallResult)
    }

    data class BolnaCallRequest(
        val agentId: String,
        val recipientPhoneNumber: String,
        val fromPhoneNumber: String? = null,
        val patientName: String = "Patient",
        val patientSentence: String,
        val rawKeywords: String = "",
        val language: String = "English",
        val urgencyLevel: String = detectUrgencyLevel(patientSentence),
        val facialTone: String = resolveFacialTone(null, urgencyLevel),
        val recentPhrases: List<String> = emptyList(),
        val overrideVoiceId: String? = null
    )

    data class BolnaCallResult(
        val success: Boolean,
        val executionId: String? = null,
        val status: String = "",
        val message: String = "",
        val caregiverResponse: String? = null,
        val caregiverQuestionForPatient: String? = null,
        val transcript: String? = null
    )

    data class BolnaExecutionStatus(
        val executionId: String,
        val status: String,
        val terminal: Boolean,
        val transcript: String? = null,
        val caregiverResponse: String? = null,
        val caregiverQuestionForPatient: String? = null,
        val errorMessage: String? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var lastCallResult: BolnaCallResult? = null
        private set

    /**
     * Triggers an asynchronous outbound Bolna V2 call for the patient's generated sentence.
     * Safe no-op if `context` is null (e.g., in headless JVM unit tests).
     */
    @JvmOverloads
    fun triggerOutboundCall(
        context: Context?,
        sentence: String?,
        rawKeywords: String? = "",
        language: String? = "English",
        callback: CallCallback? = null
    ) {
        val cleanSentence = sentence?.trim().orEmpty()
        if (cleanSentence.isEmpty() || cleanSentence == "Generating...") {
            val result = BolnaCallResult(
                success = false,
                status = "skipped",
                message = "No completed sentence to send via Bolna."
            )
            lastCallResult = result
            callback?.onResult(result)
            return
        }

        if (context == null) {
            val result = BolnaCallResult(
                success = false,
                status = "uninitialized",
                message = "Context unavailable for Bolna outbound call."
            )
            lastCallResult = result
            callback?.onResult(result)
            return
        }

        val appContext = context.applicationContext
        val userData = appContext as? UserDataManager
        val apiKey = userData?.bolnaApiKey?.trim().orEmpty()
        val agentId = userData?.bolnaAgentId?.trim().orEmpty()
        val rawPhone = userData?.bolnaCaregiverPhone?.trim().orEmpty()
        val patientName = userData?.bolnaPatientName?.trim().takeUnless { it.isNullOrEmpty() } ?: "Patient"

        if (apiKey.isEmpty() || agentId.isEmpty() || rawPhone.isEmpty()) {
            val msg = "Bolna Caregiver Envoy not configured. Set API Key, Agent ID & Caregiver Phone in Dev Settings."
            Log.w(TAG, msg)
            postToast(context, msg)
            val result = BolnaCallResult(
                success = false,
                status = "unconfigured",
                message = msg
            )
            lastCallResult = result
            callback?.onResult(result)
            return
        }

        val normalizedPhone = normalizePhoneE164(rawPhone)
        val recentPhrases = try {
            PersonalLexicon.get(appContext).phrases(3)
        } catch (e: Exception) {
            emptyList()
        }

        val request = BolnaCallRequest(
            agentId = agentId,
            recipientPhoneNumber = normalizedPhone,
            patientName = patientName,
            patientSentence = cleanSentence,
            rawKeywords = rawKeywords?.trim().orEmpty(),
            language = language ?: "English",
            urgencyLevel = detectUrgencyLevel(cleanSentence),
            recentPhrases = recentPhrases
        )

        postToast(context, "Bolna Envoy: Calling caregiver ($normalizedPhone)…")

        scope.launch {
            val result = executeCallAndPoll(apiKey, request)
            lastCallResult = result
            mainHandler.post {
                if (!result.caregiverQuestionForPatient.isNullOrBlank()) {
                    triggerCaregiverYesNoQuestion(context, result.caregiverQuestionForPatient)
                } else if (result.success) {
                    val summary = result.caregiverResponse?.takeIf { it.isNotBlank() }
                        ?: "Caregiver call completed (${result.status})."
                    postToast(context, "Bolna: $summary")
                } else {
                    postToast(context, "Bolna: ${result.message}")
                }
                callback?.onResult(result)
            }
        }
    }

    /**
     * Routes a caregiver Yes/No question directly into Vakyam's gaze-driven YesNoOverlay.
     */
    fun triggerCaregiverYesNoQuestion(context: Context?, question: String?) {
        val cleanQuestion = question?.trim().orEmpty()
        if (context == null || cleanQuestion.isEmpty()) return
        val normalizedQuestion = if (cleanQuestion.endsWith("?")) cleanQuestion else "$cleanQuestion?"
        mainHandler.post {
            val activity = when (context) {
                is MainActivity -> context
                else -> null
            }
            if (activity != null) {
                activity.openTextEntry()
                activity.onSentenceForPatient(normalizedQuestion)
            } else {
                postToast(context, "Caregiver asks: $normalizedQuestion")
            }
        }
    }

    private suspend fun executeCallAndPoll(
        apiKey: String,
        request: BolnaCallRequest
    ): BolnaCallResult {
        val payloadJson = buildCallPayloadJson(request)
        val initialResponse = try {
            httpRequest(
                method = "POST",
                urlString = "$BASE_URL/call",
                apiKey = apiKey,
                bodyJson = payloadJson
            )
        } catch (e: Exception) {
            Log.e(TAG, "Bolna POST /call failed", e)
            return BolnaCallResult(
                success = false,
                status = "network-error",
                message = "Bolna call request failed: ${e.message ?: "network error"}"
            )
        }

        if (initialResponse.first !in 200..299) {
            val errMsg = extractJsonString(initialResponse.second, "message")
                ?: extractJsonString(initialResponse.second, "detail")
                ?: "HTTP ${initialResponse.first}"
            return BolnaCallResult(
                success = false,
                status = "http-${initialResponse.first}",
                message = "Bolna API error: $errMsg"
            )
        }

        val executionId = extractJsonString(initialResponse.second, "execution_id")
            ?: extractJsonString(initialResponse.second, "id")
        val initialStatus = extractJsonString(initialResponse.second, "status") ?: "queued"

        if (executionId.isNullOrBlank()) {
            return BolnaCallResult(
                success = false,
                status = initialStatus,
                message = "Bolna response missing execution_id"
            )
        }

        return pollExecutionUntilCompleted(apiKey, executionId, initialStatus)
    }

    private suspend fun pollExecutionUntilCompleted(
        apiKey: String,
        executionId: String,
        initialStatus: String
    ): BolnaCallResult {
        var lastStatus = initialStatus
        for (attempt in 1..MAX_POLL_ATTEMPTS) {
            delay(POLL_INTERVAL_MS)
            val pollResp = try {
                httpRequest(
                    method = "GET",
                    urlString = "$BASE_URL/executions/$executionId",
                    apiKey = apiKey,
                    bodyJson = null
                )
            } catch (e: Exception) {
                Log.w(TAG, "Poll attempt $attempt failed for $executionId", e)
                continue
            }

            if (pollResp.first !in 200..299) {
                continue
            }

            val parsed = parseExecutionResponse(pollResp.second)
            lastStatus = parsed.status
            if (parsed.terminal) {
                val ok = parsed.status == "completed" || parsed.status == "call-disconnected"
                return BolnaCallResult(
                    success = ok,
                    executionId = executionId,
                    status = parsed.status,
                    message = parsed.errorMessage
                        ?: parsed.caregiverResponse
                        ?: "Call ${parsed.status}",
                    caregiverResponse = parsed.caregiverResponse,
                    caregiverQuestionForPatient = parsed.caregiverQuestionForPatient,
                    transcript = parsed.transcript
                )
            }
        }

        return BolnaCallResult(
            success = true,
            executionId = executionId,
            status = lastStatus,
            message = "Call dispatched ($executionId, status: $lastStatus)"
        )
    }

    private fun httpRequest(
        method: String,
        urlString: String,
        apiKey: String,
        bodyJson: String?
    ): Pair<Int, String> {
        val url = URL(urlString)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Accept", "application/json")
            if (bodyJson != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (bodyJson != null) {
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(bodyJson)
                    writer.flush()
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val responseBody = if (stream != null) {
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            Pair(code, responseBody)
        } finally {
            conn.disconnect()
        }
    }

    private fun postToast(context: Context?, message: String) {
        if (context == null) return
        mainHandler.post {
            try {
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            } catch (ignored: Exception) {
            }
        }
    }

    companion object {
        private const val TAG = "BolnaManager"
        const val BASE_URL = "https://api.bolna.ai"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val POLL_INTERVAL_MS = 2_500L
        private const val MAX_POLL_ATTEMPTS = 18

        @Volatile
        private var instance: BolnaManager? = null

        @JvmStatic
        fun getInstance(): BolnaManager {
            return instance ?: synchronized(this) {
                instance ?: BolnaManager().also { instance = it }
            }
        }

        /**
         * Normalizes a user-entered phone number into strict E.164 format (`+[country][subscriber]`).
         * Defaults bare 10-digit Indian mobile numbers (starting with 6-9) to `+91`.
         */
        @JvmStatic
        fun normalizePhoneE164(raw: String?): String {
            if (raw == null) return ""
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""

            val hasLeadingPlus = trimmed.startsWith("+")
            val digitsOnly = buildString {
                for (ch in trimmed) {
                    if (ch.isDigit()) append(ch)
                }
            }
            if (digitsOnly.isEmpty()) return ""

            return when {
                hasLeadingPlus -> "+$digitsOnly"
                trimmed.startsWith("00") && digitsOnly.length > 2 -> "+${digitsOnly.substring(2)}"
                digitsOnly.length == 10 && digitsOnly[0] in '6'..'9' -> "+91$digitsOnly"
                digitsOnly.length == 11 && digitsOnly[0] == '0' && digitsOnly[1] in '6'..'9' ->
                    "+91${digitsOnly.substring(1)}"
                digitsOnly.length == 12 && digitsOnly.startsWith("91") -> "+$digitsOnly"
                digitsOnly.length == 11 && digitsOnly.startsWith("1") -> "+$digitsOnly"
                else -> "+$digitsOnly"
            }
        }

        /**
         * Maps Vakyam's language setting and sentence content to Bolna V2 / Sarvam ISO 639-1
         * language codes across all 11 supported Indian languages ("hi", "mr", "ta", "te",
         * "bn", "gu", "kn", "ml", "pa", "od", "en").
         */
        @JvmStatic
        @JvmOverloads
        fun resolveIsoLanguageCode(languageSetting: String?, sentence: String? = null): String {
            val normalizedSetting = languageSetting?.trim()?.lowercase(Locale.ROOT).orEmpty()
            when (normalizedSetting) {
                "hinglish", "hindi", "hi", "hi-in" -> return "hi"
                "marathi", "mr", "mr-in" -> return "mr"
                "tamil", "ta", "ta-in" -> return "ta"
                "telugu", "te", "te-in" -> return "te"
                "bengali", "bangla", "bn", "bn-in" -> return "bn"
                "gujarati", "gu", "gu-in" -> return "gu"
                "kannada", "kn", "kn-in" -> return "kn"
                "malayalam", "ml", "ml-in" -> return "ml"
                "punjabi", "pa", "pa-in" -> return "pa"
                "odia", "oriya", "od", "or", "od-in" -> return "od"
            }
            if (!sentence.isNullOrBlank()) {
                val tokens = sentence.lowercase(Locale.ROOT)
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.isNotEmpty() }
                if (tokens.any { it in ROMAN_HINGLISH_MARKERS }) {
                    return "hi"
                }
                try {
                    if (HinglishDetector.get(null).detectText(sentence) == HinglishDetector.HINGLISH) {
                        return "hi"
                    }
                } catch (ignored: Exception) {
                }
            }
            return "en"
        }

        /**
         * Maps ML Kit facial expression (`smilingProb`) and clinical urgency into a voice tone
         * ("URGENT", "WARM", or "CALM") that shapes the Bolna agent's delivery.
         */
        @JvmStatic
        @JvmOverloads
        fun resolveFacialTone(smilingProb: Float? = null, urgencyLevel: String? = null): String {
            if (urgencyLevel?.equals("CRITICAL", ignoreCase = true) == true) {
                return "URGENT"
            }
            if (smilingProb != null && smilingProb >= 0.60f) {
                return "WARM"
            }
            return "CALM"
        }

        /**
         * Classifies the urgency of a patient utterance across English and Roman Hinglish.
         * Returns "CRITICAL", "ELEVATED", or "NORMAL".
         */
        @JvmStatic
        fun detectUrgencyLevel(sentence: String?): String {
            if (sentence.isNullOrBlank()) return "NORMAL"
            val tokens = sentence.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotEmpty() }
                .toSet()

            if (tokens.any { it in CRITICAL_KEYWORDS }) {
                return "CRITICAL"
            }
            if (tokens.any { it in ELEVATED_KEYWORDS }) {
                return "ELEVATED"
            }
            return "NORMAL"
        }

        /**
         * Builds the Bolna V2 `POST /call` request payload JSON.
         *
         * Strictly enforces the Bolna V2 OpenAPI `agent_data` `oneOf` constraint:
         * - Either `{"language": "hi"|"en"|...}` OR `{"voice_id": "..."}` — never both simultaneously.
         */
        @JvmStatic
        fun buildCallPayloadJson(request: BolnaCallRequest): String {
            val normalizedRecipient = normalizePhoneE164(request.recipientPhoneNumber)
            val normalizedFrom = request.fromPhoneNumber?.takeIf { it.isNotBlank() }?.let { normalizePhoneE164(it) }
            val isoLanguage = resolveIsoLanguageCode(request.language, request.patientSentence)
            val recentJoined = request.recentPhrases
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" | ")

            val sb = StringBuilder()
            sb.append("{")
            sb.append("\"agent_id\":").append(quoteJson(request.agentId.trim())).append(",")
            sb.append("\"recipient_phone_number\":").append(quoteJson(normalizedRecipient)).append(",")
            if (!normalizedFrom.isNullOrEmpty()) {
                sb.append("\"from_phone_number\":").append(quoteJson(normalizedFrom)).append(",")
            }

            // user_data object injected into Bolna V2 agent prompt template variables
            sb.append("\"user_data\":{")
            sb.append("\"patient_name\":").append(quoteJson(request.patientName.ifBlank { "Patient" })).append(",")
            sb.append("\"patient_sentence\":").append(quoteJson(request.patientSentence.trim())).append(",")
            sb.append("\"raw_keywords\":").append(quoteJson(request.rawKeywords.trim())).append(",")
            sb.append("\"urgency_level\":").append(quoteJson(request.urgencyLevel.ifBlank { "NORMAL" })).append(",")
            sb.append("\"facial_tone\":").append(quoteJson(request.facialTone.ifBlank { "CALM" })).append(",")
            sb.append("\"language\":").append(quoteJson(request.language.ifBlank { "English" })).append(",")
            sb.append("\"recent_phrases\":").append(quoteJson(recentJoined)).append(",")
            sb.append("\"app_source\":").append(quoteJson("Vakyam_AAC_v2"))
            sb.append("},")

            // agent_data object strictly obeying Bolna V2 OpenAPI oneOf: language OR voice_id
            sb.append("\"agent_data\":{")
            val customVoice = request.overrideVoiceId?.trim().orEmpty()
            if (customVoice.isNotEmpty()) {
                sb.append("\"voice_id\":").append(quoteJson(customVoice))
            } else {
                sb.append("\"language\":").append(quoteJson(isoLanguage))
            }
            sb.append("}")

            sb.append("}")
            return sb.toString()
        }

        /**
         * Builds the Bolna V2 `POST /v2/agent` provisioning payload JSON.
         * Uses the V2 2D `toolchain.pipelines` array (`[["transcriber", "llm", "synthesizer"]]`),
         * Sarvam `saaras:v4` ASR, Sarvam `bulbul:v3` Indian TTS (with required `voice`, `voice_id`,
         * `model`, and ISO-639-1 `language`), sub-300ms interruption handling, and optional
         * `transfer_call` human handoff for SOS escalation.
         */
        @JvmStatic
        @JvmOverloads
        fun buildV2AgentConfigJson(
            agentName: String = "Vakyam_ALS_Caregiver_Envoy",
            webhookUrl: String? = null,
            sarvamVoiceId: String = "simran",
            sarvamVoiceName: String = "Simran",
            sarvamModel: String = "bulbul:v3",
            transferPhoneNumber: String? = null
        ): String {
            val systemPrompt = "You are the Vakyam Caregiver Envoy calling on behalf of ALS patient {patient_name}. " +
                "Urgency level: {urgency_level}. Facial expression tone: {facial_tone}. " +
                "The patient composed this message using eye-gaze: \"{patient_sentence}\" (keywords: \"{raw_keywords}\"). " +
                "Deliver the message clearly in the caregiver's preferred language ({language} / Hindi / English) matching the {facial_tone} tone. " +
                "Confirm when they can assist, and if the caregiver wants to ask the patient a Yes/No question, " +
                "capture that exact Yes/No question for the patient's eye-gaze screen."

            val welcomeMessage = "Namaste, this is Vakyam calling on behalf of {patient_name}. " +
                "Urgency is {urgency_level}. {patient_name} says: {patient_sentence}."

            val extractionPrompt = "Extract JSON fields: " +
                "caregiver_response (brief summary of caregiver's reply), " +
                "caregiver_eta_minutes (integer or null), and " +
                "caregiver_question_for_patient (exact Yes/No question the caregiver wants to ask the patient, or null if none)."

            val sb = StringBuilder()
            sb.append("{")
            sb.append("\"agent_config\":{")
            sb.append("\"agent_name\":").append(quoteJson(agentName)).append(",")
            sb.append("\"agent_type\":\"other\",")
            sb.append("\"agent_welcome_message\":").append(quoteJson(welcomeMessage)).append(",")
            if (!webhookUrl.isNullOrBlank()) {
                sb.append("\"webhook_url\":").append(quoteJson(webhookUrl.trim())).append(",")
            }
            sb.append("\"tasks\":[")
            sb.append("{")
            sb.append("\"task_type\":\"conversation\",")
            sb.append("\"toolchain\":{")
            sb.append("\"execution\":\"sequential\",")
            sb.append("\"pipelines\":[[\"transcriber\",\"llm\",\"synthesizer\"]]")
            sb.append("},")
            sb.append("\"tools_config\":{")
            sb.append("\"input\":{\"format\":\"wav\",\"provider\":\"plivo\"},")
            sb.append("\"output\":{\"format\":\"wav\",\"provider\":\"plivo\"},")
            sb.append("\"transcriber\":{")
            sb.append("\"provider\":\"sarvam\",")
            sb.append("\"model\":\"saaras:v4\",")
            sb.append("\"language\":\"hi\",")
            sb.append("\"stream\":true,")
            sb.append("\"endpointing\":300")
            sb.append("},")
            sb.append("\"llm_agent\":{")
            sb.append("\"agent_type\":\"simple_llm_agent\",")
            sb.append("\"agent_flow_type\":\"streaming\",")
            sb.append("\"llm_config\":{")
            sb.append("\"provider\":\"openai\",")
            sb.append("\"family\":\"openai\",")
            sb.append("\"model\":\"gpt-4o-mini\",")
            sb.append("\"temperature\":0.2,")
            sb.append("\"max_tokens\":160")
            sb.append("}")
            sb.append("},")
            sb.append("\"synthesizer\":{")
            sb.append("\"provider\":\"sarvam\",")
            sb.append("\"stream\":true,")
            sb.append("\"buffer_size\":150,")
            sb.append("\"audio_format\":\"wav\",")
            sb.append("\"provider_config\":{")
            sb.append("\"voice\":").append(quoteJson(sarvamVoiceName)).append(",")
            sb.append("\"voice_id\":").append(quoteJson(sarvamVoiceId)).append(",")
            sb.append("\"model\":").append(quoteJson(sarvamModel)).append(",")
            sb.append("\"language\":\"hi\",")
            sb.append("\"speed\":1.0")
            sb.append("}")
            sb.append("}")
            if (!transferPhoneNumber.isNullOrBlank()) {
                val normalizedTransfer = normalizePhoneE164(transferPhoneNumber)
                sb.append(",\"api_tools\":{")
                sb.append("\"tools\":[{")
                sb.append("\"type\":\"function\",")
                sb.append("\"function\":{")
                sb.append("\"name\":\"transfer_call\",")
                sb.append("\"description\":\"Warm-transfers the call to family or emergency doctor during an SOS crisis\",")
                sb.append("\"key\":\"transfer_call\",")
                sb.append("\"pre_call_message\":\"Main abhi emergency family number ko call par jod rahi hoon.\"")
                sb.append("}")
                sb.append("}],")
                sb.append("\"tools_params\":{")
                sb.append("\"transfer_call\":{")
                sb.append("\"call_transfer_number\":").append(quoteJson(normalizedTransfer))
                sb.append("}")
                sb.append("}")
                sb.append("}")
            }
            sb.append("},")
            sb.append("\"task_config\":{")
            sb.append("\"hangup_after_silence\":8,")
            sb.append("\"incremental_delay\":100,")
            sb.append("\"number_of_words_for_interruption\":2,")
            sb.append("\"call_terminate\":90,")
            sb.append("\"backchanneling\":false")
            sb.append("}")
            sb.append("},")
            sb.append("{\"task_type\":\"summarization\"},")
            sb.append("{")
            sb.append("\"task_type\":\"extraction\",")
            sb.append("\"tools_config\":{")
            sb.append("\"llm_agent\":{")
            sb.append("\"llm_config\":{")
            sb.append("\"model\":\"gpt-4o-mini\",")
            sb.append("\"extraction_details\":").append(quoteJson(extractionPrompt))
            sb.append("}")
            sb.append("}")
            sb.append("}")
            sb.append("}")
            sb.append("]")
            sb.append("},")
            sb.append("\"agent_prompts\":{")
            sb.append("\"task_1\":{")
            sb.append("\"system_prompt\":").append(quoteJson(systemPrompt))
            sb.append("}")
            sb.append("}")
            sb.append("}")
            return sb.toString()
        }

        /**
         * Parses a Bolna V2 `GET /executions/{execution_id}` JSON payload.
         *
         * Handles the Bolna V2 lifecycle where `"call-disconnected"` is non-terminal while
         * post-call extraction is still running (`extracted_data == null`), and transitions
         * to `"completed"` once `extracted_data` is populated.
         */
        @JvmStatic
        fun parseExecutionResponse(rawJson: String): BolnaExecutionStatus {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) {
                return BolnaExecutionStatus(
                    executionId = "",
                    status = "unknown",
                    terminal = false,
                    errorMessage = "Empty execution response"
                )
            }

            val executionId = extractJsonString(trimmed, "id")
                ?: extractJsonString(trimmed, "execution_id")
                ?: ""
            val status = (extractJsonString(trimmed, "status") ?: "unknown").lowercase(Locale.ROOT)
            val transcript = extractJsonString(trimmed, "transcript")
            val errorMsg = extractJsonString(trimmed, "error_message")
            val extractedDataObj = extractJsonObject(trimmed, "extracted_data")

            val caregiverResponse = if (extractedDataObj != null) {
                extractJsonString(extractedDataObj, "caregiver_response")
                    ?: extractJsonString(extractedDataObj, "summary")
            } else {
                extractJsonString(trimmed, "summary")
            }

            val rawExtractedQuestion = if (extractedDataObj != null) {
                extractJsonString(extractedDataObj, "caregiver_question_for_patient")
            } else {
                null
            }

            val caregiverQuestion = extractCaregiverYesNoQuestion(rawExtractedQuestion, transcript)

            val isTerminal = when (status) {
                "completed" -> true
                "call-disconnected" -> extractedDataObj != null
                "failed", "error", "no-answer", "busy", "canceled", "cancelled", "balance-low", "stopped" -> true
                else -> false
            }

            return BolnaExecutionStatus(
                executionId = executionId,
                status = status,
                terminal = isTerminal,
                transcript = transcript,
                caregiverResponse = caregiverResponse,
                caregiverQuestionForPatient = caregiverQuestion,
                errorMessage = errorMsg
            )
        }

        /**
         * Extracts a valid Yes/No question intended for the patient from either Bolna's
         * structured `extracted_data.caregiver_question_for_patient` field or the raw call transcript.
         */
        @JvmStatic
        fun extractCaregiverYesNoQuestion(extractedQuestion: String?, transcript: String?): String? {
            if (!extractedQuestion.isNullOrBlank()) {
                val cleaned = extractedQuestion.trim()
                val lower = cleaned.lowercase(Locale.ROOT)
                if (lower !in IGNORED_EXTRACTION_VALUES) {
                    val withQuestionMark = if (cleaned.endsWith("?")) cleaned else "$cleaned?"
                    if (YesNoQuestion.isYesNo(withQuestionMark)) {
                        return withQuestionMark
                    }
                }
            }

            if (!transcript.isNullOrBlank()) {
                val lines = transcript.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                for (line in lines.asReversed()) {
                    val lowerLine = line.lowercase(Locale.ROOT)
                    if (lowerLine.startsWith("agent:") || lowerLine.startsWith("ai:") || lowerLine.startsWith("bot:")) {
                        continue
                    }
                    val withoutSpeaker = line.replace(Regex("^[A-Za-z0-9_ ]{1,20}:\\s*"), "").trim()
                    val clauses = withoutSpeaker.split(Regex("(?<=[.!?])\\s+"))
                    for (clause in clauses.asReversed()) {
                        val candidate = clause.trim()
                        if (candidate.isNotEmpty() && YesNoQuestion.isYesNo(candidate)) {
                            return if (candidate.endsWith("?")) candidate else "$candidate?"
                        }
                    }
                }
            }

            return null
        }

        internal fun escapeJsonString(value: String): String {
            val sb = StringBuilder(value.length + 8)
            for (ch in value) {
                when (ch) {
                    '\\' -> sb.append("\\\\")
                    '"' -> sb.append("\\\"")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                        } else {
                            sb.append(ch)
                        }
                    }
                }
            }
            return sb.toString()
        }

        private fun quoteJson(value: String): String = "\"${escapeJsonString(value)}\""

        internal fun extractJsonString(json: String, key: String): String? {
            val pattern = "\"${Regex.escape(key)}\"\\s*:\\s*"
            val match = Regex(pattern).find(json) ?: return null
            var idx = match.range.last + 1
            while (idx < json.length && json[idx].isWhitespace()) idx++
            if (idx >= json.length) return null
            if (json.startsWith("null", idx)) return null
            if (json[idx] != '"') return null
            idx++
            val sb = StringBuilder()
            while (idx < json.length) {
                val c = json[idx]
                if (c == '\\') {
                    idx++
                    if (idx >= json.length) break
                    when (val esc = json[idx]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (idx + 4 < json.length) {
                                val hex = json.substring(idx + 1, idx + 5)
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                idx += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else if (c == '"') {
                    return sb.toString()
                } else {
                    sb.append(c)
                }
                idx++
            }
            return null
        }

        internal fun extractJsonObject(json: String, key: String): String? {
            val pattern = "\"${Regex.escape(key)}\"\\s*:\\s*"
            val match = Regex(pattern).find(json) ?: return null
            var idx = match.range.last + 1
            while (idx < json.length && json[idx].isWhitespace()) idx++
            if (idx >= json.length) return null
            if (json.startsWith("null", idx)) return null
            if (json[idx] != '{') return null
            val start = idx
            var depth = 0
            var inString = false
            var escaped = false
            while (idx < json.length) {
                val c = json[idx]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                return json.substring(start, idx + 1)
                            }
                        }
                    }
                }
                idx++
            }
            return null
        }

        private val IGNORED_EXTRACTION_VALUES = setOf("null", "none", "n/a", "na", "false", "")

        private val CRITICAL_KEYWORDS = setOf(
            "pain", "dard", "hospital", "aspatal", "emergency", "doctor",
            "pill", "pills", "dawai", "medicine", "breathing", "breath",
            "saans", "choking", "help", "bachao", "overheating", "unplug",
            "takleef", "chest", "blood", "khoon", "urgent", "jaldi"
        )

        private val ELEVATED_KEYWORDS = setOf(
            "water", "paani", "pani", "bathroom", "washroom", "toilet",
            "susu", "hungry", "bhookh", "eat", "khana", "cold", "thanda",
            "hot", "garam", "scared", "dar", "uncomfortable", "tired",
            "thak", "sleep", "sona", "rest", "aaram"
        )

        private val ROMAN_HINGLISH_MARKERS = setOf(
            "mujhe", "paani", "pani", "chahiye", "hai", "hoon", "kya",
            "nahi", "haan", "dard", "dawai", "aap", "aapko", "mera",
            "meri", "mere", "raha", "rahi", "bahut", "thoda", "jana",
            "khana", "peena", "sona", "aaram", "kamra", "kamre", "bhookh",
            "garmi", "thand", "madad", "kripya", "theek", "abhi", "laaun"
        )
    }
}
