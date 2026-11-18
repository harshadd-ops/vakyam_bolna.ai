package com.demo.opencv.AI

import com.demo.opencv.textEntry.HinglishDetector
import java.util.Locale

/**
 * Pure builders for every Bolna request body Vakyam sends. Field names and shapes were checked against
 * the live API (4 Nov 2026): `POST /v2/agent` (201, 2D `toolchain.pipelines`), `api_tools` as an array of
 * tools plus `tools_params` keyed by tool name, `POST /dispositions/bulk` for post-call extraction, and
 * `POST /call`.
 */
object BolnaPayloads {

    const val URGENCY_CRITICAL = "CRITICAL"
    const val URGENCY_ELEVATED = "ELEVATED"
    const val URGENCY_NORMAL = "NORMAL"

    /** The extraction category on both agents; results arrive as `extracted_data["Vakyam"][name]`. */
    const val EXTRACTION_CATEGORY = "Vakyam"
    const val X_RESPONSE = "caregiver_response"
    const val X_ETA = "caregiver_eta_minutes"
    const val X_COMING = "caregiver_coming"
    const val X_QUESTION = "caregiver_question_for_patient"
    const val X_CALLER_NAME = "caller_name"

    const val TRANSFER_TOOL = "transfer_call_family"
    const val ALERT_TOOL = "alert_emergency_contacts"
    const val LIVE_CONTEXT_TOOL = "send_context_to_vakyam"
    const val LIVE_WAIT_TOOL = "wait_for_vakyam_reply"
    const val ETA_TOOL = "report_eta_to_vakyam"

    /** Bumped whenever the agent prompt or tools change, so agents provisioned earlier are updated before a call. */
    const val PROMPT_VERSION = "2026-11-18"

    enum class CallKind(val purpose: String) {
        MESSAGE("Deliver the patient's message and bring the listener's reply back to the patient's screen."),
        SOS("EMERGENCY. The patient asked for urgent help by eye. Make sure help is on the way right now, ask how many minutes until they arrive, and report it with $ETA_TOOL."),
        REPLY("The listener asked the patient a yes or no question earlier. Give them the patient's answer, then ask if they need anything else."),
        CONVERSATION("CONVERSATION. The patient wants to talk with the listener. Relay everything the listener says to the patient's screen with $LIVE_CONTEXT_TOOL, questions and statements alike, and speak the patient's replies back. Never answer for the patient."),
        ALERT("ALERT. The patient needs the listener for the reason in the opening line. Ask whether they can come and in how many minutes, report it with $ETA_TOOL, then thank them and end the call. Do not wait for the patient to type."),
    }

    /** Everything an agent is provisioned with; changing any of it means the agent must be updated. */
    data class AgentSettings(
        val patientName: String,
        val languageCode: String = BolnaCatalog.DEFAULT_LANGUAGE,
        val voiceId: String = BolnaCatalog.DEFAULT_VOICE,
        val emergencyPhone: String? = null,
        val alertWebhookUrl: String? = null,
        val webhookUrl: String? = null,
        val liveBridgeUrl: String? = null,
    ) {
        /** Compared with the fingerprint saved at provisioning time to tell whether the agent is out of date. */
        fun fingerprint(): String = listOf(
            patientName.trim(), BolnaCatalog.language(languageCode).code, BolnaCatalog.voice(voiceId).id,
            normalizePhoneE164(emergencyPhone), alertWebhookUrl?.trim().orEmpty(), webhookUrl?.trim().orEmpty(),
            normalizeBridgeBaseUrl(liveBridgeUrl), PROMPT_VERSION,
        ).joinToString("|")
    }

    data class CallRequest(
        val agentId: String,
        val recipientPhoneNumber: String,
        val fromPhoneNumber: String? = null,
        val patientName: String = "Patient",
        val patientSentence: String,
        val rawKeywords: String = "",
        /** The language the patient typed in (English / Hinglish). */
        val typedLanguage: String = "English",
        /** The language of the call, an ISO 639-1 code from [BolnaCatalog]. */
        val callLanguage: String = BolnaCatalog.DEFAULT_LANGUAGE,
        val urgencyLevel: String = detectUrgencyLevel(patientSentence),
        val tone: FacialTone = FacialToneEstimator.suggest(FacialTone.CALM, urgencyLevel),
        val recentPhrases: List<String> = emptyList(),
        val kind: CallKind = CallKind.MESSAGE,
        /** Per-call Sarvam voice (`agent_data.voice_id`); null keeps the agent's voice. */
        val voiceIdOverride: String? = null,
        /** Who is being called, greeted by name; blank greets nobody by name. */
        val listenerName: String = "",
    )

    // ---------------------------------------------------------------- agents

    private fun conversationTask(
        languageCode: String,
        voiceId: String,
        keywords: String,
        tools: Map<String, Any?>?,
        hangupAfterSilence: Int,
        callTerminate: Int,
    ): Map<String, Any?> {
        val voice = BolnaCatalog.voice(voiceId)
        val lang = BolnaCatalog.language(languageCode).code
        val toolsConfig = linkedMapOf<String, Any?>(
            "input" to mapOf("format" to "wav", "provider" to "vobiz"),
            "output" to mapOf("format" to "wav", "provider" to "vobiz"),
            "transcriber" to linkedMapOf(
                "provider" to "sarvam",
                "model" to BolnaCatalog.SARVAM_STT_MODEL,
                "language" to lang,
                "stream" to true,
                "endpointing" to 300,
                "keywords" to keywords,
            ),
            "llm_agent" to linkedMapOf(
                "agent_type" to "simple_llm_agent",
                "agent_flow_type" to "streaming",
                "llm_config" to linkedMapOf(
                    "provider" to BolnaCatalog.GEMINI_LLM_PROVIDER,
                    "family" to BolnaCatalog.GEMINI_LLM_PROVIDER,
                    "model" to BolnaCatalog.GEMINI_LLM_MODEL,
                    "temperature" to 0.2,
                    "max_tokens" to 180,
                ),
            ),
            "synthesizer" to linkedMapOf(
                "provider" to "sarvam",
                "stream" to true,
                "buffer_size" to 150,
                "audio_format" to "wav",
                "provider_config" to linkedMapOf(
                    "voice" to voice.displayName,
                    "voice_id" to voice.id,
                    "model" to BolnaCatalog.SARVAM_TTS_MODEL,
                    "language" to lang,
                    "speed" to 1.0,
                ),
            ),
        )
        if (tools != null) toolsConfig["api_tools"] = tools
        return linkedMapOf(
            "task_type" to "conversation",
            "toolchain" to linkedMapOf(
                "execution" to "sequential",
                "pipelines" to listOf(listOf("transcriber", "llm", "synthesizer")),
            ),
            "tools_config" to toolsConfig,
            // Sub-300 ms turn-taking: speak 100 ms after words stream in, let the listener barge in after two words.
            "task_config" to linkedMapOf(
                "hangup_after_silence" to hangupAfterSilence,
                "incremental_delay" to 100,
                "number_of_words_for_interruption" to 2,
                "call_terminate" to callTerminate,
                "backchanneling" to false,
                "check_if_user_online" to false,
                "trigger_user_online_message_after" to 45,
            ),
        )
    }

    /**
     * Function calling for SOS: a warm `transfer_call` to the emergency contact, and, when an alert URL is
     * set, a `custom_task` that POSTs the reason to it. Null when neither is configured.
     */
    @JvmStatic
    fun emergencyTools(patientName: String, emergencyPhone: String?, alertWebhookUrl: String?): Map<String, Any?>? =
        agentTools(
            AgentSettings(
                patientName = patientName,
                emergencyPhone = emergencyPhone,
                alertWebhookUrl = alertWebhookUrl,
                liveBridgeUrl = null,
            ),
            includeAlert = !alertWebhookUrl.isNullOrBlank(),
        )

    /**
     * Builds the `api_tools` map (`tools` + `tools_params`) for an agent, combining emergency SOS tools
     * and the live Vakyam context bridge tools (`send_context_to_vakyam` and `wait_for_vakyam_reply`).
     * Every `%(...)s` placeholder in `param` is backed by a matching `"required"` schema key so Bolna's
     * Python `%` interpolation can never raise `KeyError`.
     */
    @JvmStatic
    fun agentTools(settings: AgentSettings, includeAlert: Boolean): Map<String, Any?>? {
        val patientName = settings.patientName.ifBlank { "Patient" }
        val transfer = normalizePhoneE164(settings.emergencyPhone)
        val alertUrl = if (includeAlert) settings.alertWebhookUrl?.trim().orEmpty() else ""
        val bridgeUrl = normalizeBridgeBaseUrl(settings.liveBridgeUrl)
        if (transfer.isEmpty() && alertUrl.isEmpty() && bridgeUrl.isEmpty()) return null

        val tools = ArrayList<Map<String, Any?>>()
        val params = linkedMapOf<String, Any?>()
        if (transfer.isNotEmpty()) {
            tools += linkedMapOf(
                "name" to TRANSFER_TOOL,
                "description" to "Transfer this live call to $patientName's family emergency contact. Use it in an emergency when the listener cannot help in time, asks for family or a doctor, or agrees to be connected.",
                "pre_call_message" to "Please stay on the line, I am connecting the family emergency contact now.",
                "parameters" to mapOf(
                    "type" to "object",
                    "properties" to mapOf("call_sid" to mapOf("type" to "string", "description" to "The id of this call")),
                    "required" to listOf("call_sid"),
                ),
                "key" to "transfer_call",
            )
            params[TRANSFER_TOOL] = linkedMapOf(
                "method" to "POST",
                "url" to null,
                "api_token" to null,
                "param" to BolnaJson.write(linkedMapOf("call_transfer_number" to transfer, "call_sid" to "%(call_sid)s")),
            )
        }
        if (alertUrl.isNotEmpty()) {
            tools += linkedMapOf(
                "name" to ALERT_TOOL,
                "description" to "Send an emergency alert about $patientName to the family's alert channel. Use it once in every emergency, with a one-line reason.",
                "pre_call_message" to "I am alerting the family as well.",
                "parameters" to mapOf(
                    "type" to "object",
                    "properties" to mapOf("reason" to mapOf("type" to "string", "description" to "One line: what the emergency is")),
                    "required" to listOf("reason"),
                ),
                "key" to "custom_task",
            )
            params[ALERT_TOOL] = linkedMapOf(
                "method" to "POST",
                "url" to alertUrl,
                "api_token" to null,
                "param" to BolnaJson.write(linkedMapOf(
                    "source" to "Vakyam", "patient" to patientName, "event" to "SOS", "reason" to "%(reason)s",
                )),
            )
        }
        if (bridgeUrl.isNotEmpty()) {
            tools += linkedMapOf(
                "name" to LIVE_CONTEXT_TOOL,
                "description" to "Send the caller's spoken question or message to $patientName's Vakyam eye-gaze screen so $patientName can read it in large text and compose their reply with their eyes while staying on this live phone call. Call this whenever the person on the call asks $patientName any question (open-ended or yes/no) or says something meant for $patientName. Returns patient_resting if $patientName has fallen asleep and call_ended_by_patient if $patientName ended the call.",
                "pre_call_message" to BolnaCatalog.liveHoldMessage(settings.languageCode, patientName),
                "parameters" to mapOf(
                    "type" to "object",
                    "properties" to linkedMapOf(
                        "question" to mapOf(
                            "type" to "string",
                            "description" to "The exact question spoken for $patientName in English or Roman Hinglish (never Devanagari), without double quotes.",
                        ),
                        "question_type" to mapOf(
                            "type" to "string",
                            "description" to "Pass 'open' if the question asks what, where, when, who, how, which or offers a choice; pass 'yes_no' ONLY if it can be answered strictly with Yes or No.",
                        ),
                    ),
                    "required" to listOf("question", "question_type"),
                ),
                "key" to "custom_task",
            )
            params[LIVE_CONTEXT_TOOL] = linkedMapOf(
                "method" to "POST",
                "url" to "$bridgeUrl/bolna/live-turn",
                "api_token" to null,
                "param" to BolnaJson.write(linkedMapOf(
                    "question" to "%(question)s",
                    "question_type" to "%(question_type)s",
                )),
            )

            tools += linkedMapOf(
                "name" to LIVE_WAIT_TOOL,
                "description" to "Continue waiting for $patientName to finish selecting words with their eyes on Vakyam. Call this immediately whenever $LIVE_CONTEXT_TOOL or $LIVE_WAIT_TOOL returns status 'still_typing'.",
                "pre_call_message" to BolnaCatalog.liveContinueHoldMessage(settings.languageCode, patientName),
                "parameters" to mapOf(
                    "type" to "object",
                    "properties" to linkedMapOf(
                        "wait" to mapOf(
                            "type" to "string",
                            "description" to "Always pass 'yes' to continue waiting for the patient's eye-typed reply.",
                        ),
                    ),
                    "required" to listOf("wait"),
                ),
                "key" to "custom_task",
            )
            params[LIVE_WAIT_TOOL] = linkedMapOf(
                "method" to "POST",
                "url" to "$bridgeUrl/bolna/live-wait",
                "api_token" to null,
                "param" to BolnaJson.write(linkedMapOf(
                    "wait" to "%(wait)s",
                )),
            )

            tools += linkedMapOf(
                "name" to ETA_TOOL,
                "description" to "Show $patientName, on their screen, whether the listener is coming and in how many minutes. Call it once, as soon as the listener answers, on every ALERT or EMERGENCY call.",
                "pre_call_message" to BolnaCatalog.etaThanks(settings.languageCode, patientName),
                "parameters" to mapOf(
                    "type" to "object",
                    "properties" to linkedMapOf(
                        "minutes" to mapOf(
                            "type" to "string",
                            "description" to "Minutes until they arrive, digits only: 0 for right now, -1 if they did not say.",
                        ),
                        "coming" to mapOf(
                            "type" to "string",
                            "description" to "yes if they will come or act, no if they cannot.",
                        ),
                    ),
                    "required" to listOf("minutes", "coming"),
                ),
                "key" to "custom_task",
            )
            params[ETA_TOOL] = linkedMapOf(
                "method" to "POST",
                "url" to "$bridgeUrl/bolna/eta",
                "api_token" to null,
                "param" to BolnaJson.write(linkedMapOf(
                    "minutes" to "%(minutes)s",
                    "coming" to "%(coming)s",
                )),
            )
        }
        return linkedMapOf("tools" to tools, "tools_params" to params)
    }

    @JvmStatic
    fun outboundSystemPrompt(settings: AgentSettings): String {
        val name = settings.patientName.ifBlank { "the patient" }
        val hasTransfer = normalizePhoneE164(settings.emergencyPhone).isNotEmpty()
        val hasAlert = !settings.alertWebhookUrl.isNullOrBlank()
        val hasLiveBridge = normalizeBridgeBaseUrl(settings.liveBridgeUrl).isNotEmpty()
        val emergencyRule = buildString {
            append("If the urgency is CRITICAL or the call purpose says EMERGENCY, ask the listener to come or to call for medical help immediately.")
            if (hasTransfer) append(" If they cannot reach $name quickly, ask for family or a doctor, or are unsure what to do, use the $TRANSFER_TOOL tool to connect the family emergency contact.")
            if (hasAlert) append(" In every emergency, also use the $ALERT_TOOL tool once.")
        }
        if (hasLiveBridge) {
            return """
                You are Vakyam's voice on a live interactive phone call, speaking on behalf of $name. $name has a severe speech and motor impairment (for example ALS or locked-in syndrome) and cannot speak or use their hands, but understands everything. They composed the message below with their eyes on the Vakyam app, and you are their voice.
                Call purpose: {call_purpose}
                Message from $name: {patient_sentence} (keywords they picked: {raw_keywords}).
                Urgency: {urgency_level}. Tone: {facial_tone}. {tone_instructions}
                Things $name says often: {recent_phrases}.
                Rules:
                1. Your opening line has already been spoken. Hold the rest of the call in {call_language}. If the listener speaks another language, reply in theirs. If they did not understand, restate it simply in {call_language}.
                2. Never guess what $name wants and never answer for $name. Whenever the listener asks $name ANY question (open-ended like what to eat or where it hurts, or yes/no), DO NOT end the call. Immediately invoke the $LIVE_CONTEXT_TOOL tool with question set to their words in Roman Hinglish or English (without double quotes) and question_type set to open (for what, where, when, who, how, which or choices) or yes_no (only for strict yes or no questions). On a CONVERSATION call, do the same for anything else the listener says to $name, such as news, reassurance or instructions, with question_type open.
                3. If $LIVE_CONTEXT_TOOL or $LIVE_WAIT_TOOL returns status still_typing, DO NOT speak a normal text response first; immediately call $LIVE_WAIT_TOOL with wait set to yes so its pre_call_message reassures the listener while $name finishes selecting words with their eyes.
                4. As soon as $LIVE_CONTEXT_TOOL or $LIVE_WAIT_TOOL returns status answered, speak patient_reply clearly and warmly to the listener in {call_language} WITHOUT any quotation marks, then stay on the line for whatever they say next.
                5. If a tool returns status patient_resting, tell the listener kindly that $name has fallen asleep, so you will end the call now, say goodbye and end the call. If it returns status call_ended_by_patient, say that $name has ended the call, thank them and end the call.
                6. On an ALERT or EMERGENCY call, ask whether they can come and in how many minutes. As soon as they answer, call $ETA_TOOL once with minutes (digits, 0 for right now, -1 if they did not say) and coming (yes or no). On an ALERT call, then thank them and end the call.
                7. NEVER output double quotes ("), single quotes ('), asterisks (*), or markdown in your spoken responses, because quotation marks break the voice synthesizer. Keep every reply to one or two short plain-text sentences. Be warm and respectful.
                8. $emergencyRule
                9. Otherwise only end the call when the listener has nothing more to say or says goodbye.
            """.trimIndent()
        }
        return """
            You are Vakyam's voice on a phone call, speaking on behalf of $name. $name has a severe speech and motor impairment (for example ALS or locked-in syndrome) and cannot speak or use their hands, but understands everything. They composed the message below with their eyes on the Vakyam app, and you are their voice.
            Call purpose: {call_purpose}
            Message from $name: "{patient_sentence}" (keywords they picked: {raw_keywords}).
            Urgency: {urgency_level}. Tone: {facial_tone}. {tone_instructions}
            Things $name says often: {recent_phrases}.
            Rules:
            1. Your opening line has already delivered the message. Hold the rest of the call in {call_language}. If the listener speaks another language, reply in theirs. If they did not understand, restate the message simply in {call_language}.
            2. Never add to or guess what $name wants. You only know the message above. For anything else, say you will show their question on $name's screen and $name can answer yes or no with their eyes.
            3. If the listener needs a decision from $name, ask them to put one yes or no question, then repeat it back word for word to confirm it.
            4. Ask whether they are coming or will act, and in how many minutes.
            5. Keep every reply to one or two short sentences. Be warm and respectful.
            6. $emergencyRule
            7. Once you have their answer, thank them and end the call.
        """.trimIndent()
    }

    @JvmStatic
    fun inboundSystemPrompt(settings: AgentSettings): String {
        val name = settings.patientName.ifBlank { "the patient" }
        val hasTransfer = normalizePhoneE164(settings.emergencyPhone).isNotEmpty()
        val hasLiveBridge = normalizeBridgeBaseUrl(settings.liveBridgeUrl).isNotEmpty()
        val language = BolnaCatalog.language(settings.languageCode).promptName
        if (hasLiveBridge) {
            return """
                You are Vakyam, answering live phone calls for $name. $name has a severe speech and motor impairment (for example ALS) and cannot speak or use their hands, but understands everything. $name sees your caller's questions live on the Vakyam screen and selects words or yes/no answers with their eyes while the caller stays on the line.
                Speak $language unless the caller uses another language; then use theirs.
                1. Ask the caller's name and how they are related to $name, if they have not said.
                2. Whenever the caller asks $name ANY question (open-ended like what $name wants to eat or where it hurts, or a yes/no question) or wants a reply from $name, DO NOT hang up and DO NOT say you will call back later. Immediately call the $LIVE_CONTEXT_TOOL tool with question in Roman Hinglish or English (without double quotes) and question_type set to open (for what, where, when, who, how, which or choices) or yes_no (only for strict yes/no questions).
                3. If $LIVE_CONTEXT_TOOL or $LIVE_WAIT_TOOL returns status still_typing, DO NOT output normal text first; immediately call $LIVE_WAIT_TOOL with wait set to yes so its pre_call_message keeps the caller warmly updated while $name finishes selecting words with their eyes.
                4. When $LIVE_CONTEXT_TOOL or $LIVE_WAIT_TOOL returns status answered, speak patient_reply aloud to the caller WITHOUT any quotation marks, ask if they want to ask anything else, and stay on the call for their next follow-up question.
                5. Never answer on $name's behalf, never guess what $name wants, and NEVER use quotation marks ("), single quotes ('), asterisks (*), or markdown in your spoken responses.
                6. If the caller reports an emergency or says $name may be in danger, tell them to call emergency services (112) at once${if (hasTransfer) ", and offer to connect the family emergency contact with the $TRANSFER_TOOL tool" else ""}.
                7. Keep replies short and polite, and stay on the line until the caller has finished talking with $name.
            """.trimIndent()
        }
        return """
            You are Vakyam, answering phone calls for $name. $name has a severe speech and motor impairment (for example ALS) and cannot speak or use their hands, but understands everything. $name reads messages on the Vakyam screen and answers yes or no by looking left or right.
            Speak $language unless the caller uses another language; then use theirs.
            1. Ask the caller's name and how they are related to $name, if they have not said.
            2. Take their message for $name in one or two sentences and read it back to confirm.
            3. Ask if they want to ask $name one yes or no question. Repeat it back word for word to confirm.
            4. Tell them $name will see it on screen now, and Vakyam will call them back with $name's answer.
            5. Never answer on $name's behalf and never guess what $name wants.
            6. If the caller reports an emergency or says $name may be in danger, tell them to call emergency services (112) at once${if (hasTransfer) ", and offer to connect the family emergency contact with the $TRANSFER_TOOL tool" else ""}.
            7. Keep replies short and polite, and end the call once the message is taken.
        """.trimIndent()
    }

    private fun agentConfig(
        agentName: String,
        welcome: String,
        settings: AgentSettings,
        task: Map<String, Any?>,
        prompt: String,
    ): Map<String, Any?> {
        val config = linkedMapOf<String, Any?>(
            "agent_name" to agentName,
            "agent_type" to "other",
            "agent_welcome_message" to welcome,
        )
        settings.webhookUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { config["webhook_url"] = it }
        config["tasks"] = listOf(task)
        return linkedMapOf(
            "agent_config" to config,
            "agent_prompts" to mapOf("task_1" to mapOf("system_prompt" to prompt)),
        )
    }

    /** `POST /v2/agent` / `PUT /v2/agent/{id}` body for the Outbound Envoy (messages, SOS, answers). */
    @JvmStatic
    fun outboundAgent(settings: AgentSettings): Map<String, Any?> {
        val hasLiveBridge = normalizeBridgeBaseUrl(settings.liveBridgeUrl).isNotEmpty()
        return agentConfig(
            agentName = "Vakyam Outbound Envoy - ${settings.patientName}",
            // The app writes the whole opening line per call, in the call language, so the message is heard at once.
            welcome = "{opening_line}",
            settings = settings,
            task = conversationTask(
                settings.languageCode, settings.voiceId, KEYWORDS,
                agentTools(settings, includeAlert = true),
                hangupAfterSilence = if (hasLiveBridge) 45 else 10,
                callTerminate = if (hasLiveBridge) 300 else 120,
            ),
            prompt = outboundSystemPrompt(settings),
        )
    }

    /** Body for the Inbound Envoy, which answers the patient's Bolna number. Its greeting has no variables. */
    @JvmStatic
    fun inboundAgent(settings: AgentSettings): Map<String, Any?> {
        val hasLiveBridge = normalizeBridgeBaseUrl(settings.liveBridgeUrl).isNotEmpty()
        return agentConfig(
            agentName = "Vakyam Inbound Envoy - ${settings.patientName}",
            welcome = BolnaCatalog.inboundGreeting(settings.languageCode, settings.patientName),
            settings = settings,
            task = conversationTask(
                settings.languageCode, settings.voiceId, KEYWORDS,
                agentTools(settings, includeAlert = false),
                hangupAfterSilence = if (hasLiveBridge) 45 else 12,
                callTerminate = if (hasLiveBridge) 300 else 150,
            ),
            prompt = inboundSystemPrompt(settings),
        )
    }

    /** `POST /dispositions/bulk` body: the post-call questions whose answers come back to the patient's screen. */
    @JvmStatic
    fun dispositions(agentId: String, inbound: Boolean): Map<String, Any?> {
        val listener = if (inbound) "the caller" else "the person who answered"
        val items = arrayListOf<Map<String, Any?>>(
            linkedMapOf(
                "name" to X_RESPONSE, "category" to EXTRACTION_CATEGORY,
                "question" to if (inbound) {
                    "What message did the caller leave for the patient? One or two short sentences addressed to the patient, in the caller's language (Hindi in Roman letters). Write NA if they left no message."
                } else {
                    "In one short sentence, what did $listener reply to the patient's message? Write it so it can be shown to the patient, in the language they spoke (Hindi in Roman letters). Write NA if they gave no reply."
                },
                "is_subjective" to true, "subjective_type" to "text",
            ),
            linkedMapOf(
                "name" to X_QUESTION, "category" to EXTRACTION_CATEGORY,
                "question" to "Did $listener ask the patient a question that can be answered with yes or no? If so, write that one question exactly as asked, addressed to the patient, ending with a question mark, in English or Hindi in Roman letters. If there were several, write the last one. Otherwise write NA.",
                "is_subjective" to true, "subjective_type" to "text",
            ),
            linkedMapOf(
                "name" to X_COMING, "category" to EXTRACTION_CATEGORY,
                "question" to "Did $listener say they are coming to the patient or will do what was asked?",
                "is_objective" to true,
                "objective_options" to listOf(
                    mapOf("value" to "YES", "condition" to "They agreed to come or to act."),
                    mapOf("value" to "NO", "condition" to "They said they cannot or will not."),
                    mapOf("value" to "NA", "condition" to "It did not come up or is unclear."),
                ),
            ),
            linkedMapOf(
                "name" to X_ETA, "category" to EXTRACTION_CATEGORY,
                "question" to "In how many minutes did $listener say they would come or act? Only the number; 0 for right now. Write NA if they did not say.",
                "is_subjective" to true, "subjective_type" to "numeric",
            ),
        )
        if (inbound) {
            items += linkedMapOf(
                "name" to X_CALLER_NAME, "category" to EXTRACTION_CATEGORY,
                "question" to "What is the caller's name, and their relation to the patient if they said it (for example: Priya, daughter)? Write NA if not said.",
                "is_subjective" to true, "subjective_type" to "text",
            )
        }
        return linkedMapOf("agent_id" to agentId, "dispositions" to items)
    }

    // ---------------------------------------------------------------- calls

    @JvmStatic
    fun openingLine(request: CallRequest): String {
        val language = BolnaCatalog.language(request.callLanguage)
        val name = request.patientName.ifBlank { "Patient" }
        val greeting = BolnaCatalog.greeting(language.code, name)
        val sentence = request.patientSentence.trim()
        return when (request.kind) {
            CallKind.SOS -> "${language.emergencyWord} $greeting $sentence"
            CallKind.CONVERSATION -> BolnaCatalog.conversationOpening(language.code, name, request.listenerName)
            CallKind.ALERT -> BolnaCatalog.alertOpening(language.code, name, request.listenerName, sentence)
            else -> "$greeting $sentence"
        }
    }

    /** `POST /call` body. `agent_data` only ever carries `voice_id`: `language` is rejected unless the agent is multilingual. */
    @JvmStatic
    fun callPayload(request: CallRequest): Map<String, Any?> {
        val language = BolnaCatalog.language(request.callLanguage)
        val payload = linkedMapOf<String, Any?>(
            "agent_id" to request.agentId.trim(),
            "recipient_phone_number" to normalizePhoneE164(request.recipientPhoneNumber),
        )
        normalizePhoneE164(request.fromPhoneNumber).takeIf { it.isNotEmpty() }?.let { payload["from_phone_number"] = it }
        payload["user_data"] = linkedMapOf(
            "patient_name" to request.patientName.ifBlank { "Patient" },
            "patient_sentence" to request.patientSentence.trim(),
            "raw_keywords" to request.rawKeywords.trim().ifEmpty { "none" },
            "urgency_level" to request.urgencyLevel.ifBlank { URGENCY_NORMAL },
            "facial_tone" to request.tone.name,
            "tone_instructions" to request.tone.promptInstructions,
            "recent_phrases" to request.recentPhrases.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ").ifEmpty { "none" },
            "call_language" to language.promptName,
            "typed_language" to request.typedLanguage.ifBlank { "English" },
            "message_kind" to request.kind.name,
            "call_purpose" to request.kind.purpose,
            "opening_line" to openingLine(request),
            "listener_name" to request.listenerName.trim().ifEmpty { "none" },
            "app_source" to "Vakyam_AAC_v2",
        )
        request.voiceIdOverride?.trim()?.takeIf { it.isNotEmpty() }?.let {
            payload["agent_data"] = mapOf("voice_id" to it)
        }
        return payload
    }

    // ---------------------------------------------------------------- text helpers

    /**
     * Strict E.164 (`+[country][subscriber]`). Bare 10-digit Indian mobiles (6–9) get +91.
     */
    @JvmStatic
    fun normalizePhoneE164(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return when {
            trimmed.startsWith("+") -> "+$digits"
            trimmed.startsWith("00") && digits.length > 2 -> "+${digits.substring(2)}"
            digits.length == 10 && digits[0] in '6'..'9' -> "+91$digits"
            digits.length == 11 && digits[0] == '0' && digits[1] in '6'..'9' -> "+91${digits.substring(1)}"
            else -> "+$digits"
        }
    }

    /** Strips trailing slashes and ensures a scheme (`http://` or `https://`) for the live bridge URL. */
    @JvmStatic
    fun normalizeBridgeBaseUrl(raw: String?): String {
        var trimmed = raw?.trim()?.trimEnd('/').orEmpty()
        if (trimmed.isEmpty()) return ""
        for (suffix in listOf("/bolna/live-turn", "/bolna/live-wait", "/bolna/pending", "/bolna/reply", "/bolna/eta")) {
            if (trimmed.endsWith(suffix, ignoreCase = true)) {
                trimmed = trimmed.dropLast(suffix.length).trimEnd('/')
            }
        }
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else if (trimmed.startsWith("127.0.0.1") || trimmed.startsWith("localhost") || trimmed.startsWith("192.168.") || trimmed.startsWith("10.")) {
            "http://$trimmed"
        } else {
            "https://$trimmed"
        }
    }

    /** Ready-to-paste cURL commands for Bolna Dashboard -> Tools -> Custom Function -> Generate from cURL. */
    @JvmStatic
    fun generateCurlCommands(liveBridgeUrl: String?): String {
        val base = normalizeBridgeBaseUrl(liveBridgeUrl).ifEmpty { "https://<YOUR_CLOUDFLARED_OR_NGROK_URL>" }
        return """
            # Tool 1: $LIVE_CONTEXT_TOOL
            curl -X POST "$base/bolna/live-turn" \
              -H "Content-Type: application/json" \
              -d '{"question": "%(question)s", "question_type": "%(question_type)s"}'

            # Tool 2: $LIVE_WAIT_TOOL
            curl -X POST "$base/bolna/live-wait" \
              -H "Content-Type: application/json" \
              -d '{"wait": "%(wait)s"}'

            # Tool 3: $ETA_TOOL
            curl -X POST "$base/bolna/eta" \
              -H "Content-Type: application/json" \
              -d '{"minutes": "%(minutes)s", "coming": "%(coming)s"}'
        """.trimIndent()
    }

    /** CRITICAL, ELEVATED or NORMAL, for English and Roman Hinglish. */
    @JvmStatic
    fun detectUrgencyLevel(sentence: String?): String {
        if (sentence.isNullOrBlank()) return URGENCY_NORMAL
        val tokens = tokens(sentence)
        return when {
            tokens.any { it in CRITICAL_KEYWORDS } -> URGENCY_CRITICAL
            tokens.any { it in ELEVATED_KEYWORDS } -> URGENCY_ELEVATED
            else -> URGENCY_NORMAL
        }
    }

    /**
     * Maps a language name or code to the ISO 639-1 code Bolna/Sarvam expect; English with a Hinglish
     * sentence gives "hi".
     */
    @JvmStatic
    @JvmOverloads
    fun resolveIsoLanguageCode(languageSetting: String?, sentence: String? = null): String {
        when (languageSetting?.trim()?.lowercase(Locale.ROOT).orEmpty()) {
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
            if (tokens(sentence).any { it in ROMAN_HINGLISH_MARKERS }) return "hi"
            try {
                if (HinglishDetector.get(null).detectText(sentence) == HinglishDetector.HINGLISH) return "hi"
            } catch (ignored: Exception) {
            }
        }
        return "en"
    }

    private fun tokens(s: String): Set<String> =
        s.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()

    private const val KEYWORDS = "Vakyam, paani, dard, dawai, saans, doctor, emergency, haan, nahi, aa rahi, aa raha"

    private val CRITICAL_KEYWORDS = setOf(
        "pain", "dard", "hospital", "aspatal", "emergency", "doctor", "pill", "pills", "dawai", "medicine",
        "breathing", "breath", "breathe", "saans", "choking", "help", "bachao", "overheating", "unplug",
        "takleef", "chest", "blood", "khoon", "urgent", "jaldi", "sos", "fall", "fell", "gir",
    )

    private val ELEVATED_KEYWORDS = setOf(
        "water", "paani", "pani", "bathroom", "washroom", "toilet", "susu", "hungry", "bhookh", "eat", "khana",
        "cold", "thanda", "hot", "garam", "scared", "dar", "uncomfortable", "tired", "thak", "sleep", "sona",
        "rest", "aaram",
    )

    private val ROMAN_HINGLISH_MARKERS = setOf(
        "mujhe", "paani", "pani", "chahiye", "hai", "hoon", "kya", "nahi", "haan", "dard", "dawai", "aap", "aapko",
        "mera", "meri", "mere", "raha", "rahi", "bahut", "thoda", "jana", "khana", "peena", "sona", "aaram", "kamra",
        "kamre", "bhookh", "garmi", "thand", "madad", "kripya", "theek", "abhi", "laaun",
    )
}
