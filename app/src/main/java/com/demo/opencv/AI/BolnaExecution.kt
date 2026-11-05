package com.demo.opencv.AI

import com.demo.opencv.yesno.YesNoQuestion
import java.util.Locale

/**
 * One Bolna call (`GET /executions/{id}`, or an item of `GET /v2/agent/{id}/executions`), reduced to what
 * the patient's screen needs.
 *
 * Lifecycle: queued → initiated → ringing → in-progress → call-disconnected → completed (or no-answer,
 * busy, failed, …). `call-disconnected` is NOT terminal: extracted data and the recording arrive a few
 * seconds later, with `completed`.
 */
data class BolnaExecution(
    val executionId: String,
    val status: String,
    val terminal: Boolean,
    val callType: String? = null,
    val fromNumber: String? = null,
    val toNumber: String? = null,
    val createdAt: String? = null,
    val transcript: String? = null,
    val summary: String? = null,
    val caregiverResponse: String? = null,
    val caregiverQuestionForPatient: String? = null,
    val caregiverComing: String? = null,
    val etaMinutes: Int? = null,
    val callerName: String? = null,
    val transferred: Boolean = false,
    val errorMessage: String? = null,
) {
    val answered: Boolean get() = status == "completed" || status == "call-disconnected"
    val failed: Boolean get() = terminal && !answered

    /** The other person's phone number, for calling them back. */
    val otherPartyNumber: String? get() = if (callType == "inbound") fromNumber else toNumber

    /** What to show the patient about the reply, or null when there is nothing to show. */
    fun replyForPatient(): String? {
        val response = caregiverResponse?.takeUnless { it.isBlank() } ?: summary?.takeUnless { it.isBlank() || isPlaceholderSummary(it) }
        val eta = etaMinutes?.let { if (it == 0) "coming now" else "about $it min" }
        return when {
            response != null && eta != null && !response.contains(Regex("\\d")) -> "$response ($eta)"
            response != null -> response
            caregiverComing == "YES" -> "They are coming" + (eta?.let { " ($it)" } ?: "") + "."
            caregiverComing == "NO" -> "They said they cannot come right now."
            else -> null
        }
    }

    companion object {
        val TERMINAL = setOf("completed", "no-answer", "busy", "failed", "canceled", "cancelled", "stopped", "error", "balance-low")
        val LIVE = setOf("initiated", "ringing", "in-progress")

        private val IGNORED_VALUES = setOf("", "na", "n/a", "none", "null", "nil", "-", "not applicable", "not mentioned")

        @JvmStatic
        fun parse(rawJson: String?): BolnaExecution {
            val root = BolnaJson.parseObject(rawJson)
                ?: return BolnaExecution("", "unknown", false, errorMessage = "Unreadable execution response")
            return from(root)
        }

        @JvmStatic
        fun from(root: Map<String, Any?>): BolnaExecution {
            val status = (root.str("status") ?: "unknown").lowercase(Locale.ROOT)
            val extracted = root.obj("extracted_data")
            val telephony = root.obj("telephony_data")
            val transcript = root.str("transcript")
            val question = extractCaregiverYesNoQuestion(extracted?.let { extractionValue(it, BolnaPayloads.X_QUESTION) }, transcript)
            val etaText = extracted?.let { extractionValue(it, BolnaPayloads.X_ETA) }
            return BolnaExecution(
                executionId = root.str("id") ?: root.str("execution_id") ?: "",
                status = status,
                terminal = status in TERMINAL,
                callType = telephony?.str("call_type")?.lowercase(Locale.ROOT),
                fromNumber = telephony?.str("from_number") ?: root.str("user_number")?.takeIf { telephony?.str("call_type") == "inbound" },
                toNumber = telephony?.str("to_number"),
                createdAt = root.str("created_at"),
                transcript = transcript,
                summary = root.str("summary"),
                caregiverResponse = extracted?.let { extractionValue(it, BolnaPayloads.X_RESPONSE) },
                caregiverQuestionForPatient = question,
                caregiverComing = extracted?.let { extractionValue(it, BolnaPayloads.X_COMING) }?.uppercase(Locale.ROOT),
                etaMinutes = etaText?.let { Regex("\\d{1,3}").find(it)?.value?.toIntOrNull() },
                callerName = extracted?.let { extractionValue(it, BolnaPayloads.X_CALLER_NAME) },
                transferred = root["transfer_call_data"].let { it != null && it != false && !(it is Map<*, *> && it.isEmpty()) },
                errorMessage = root.str("error_message"),
            )
        }

        /** Items of `GET /v2/agent/{id}/executions` (`{"data": [...]}`) or a bare array. */
        @JvmStatic
        fun parseList(rawJson: String?): List<BolnaExecution> {
            if (rawJson.isNullOrBlank()) return emptyList()
            val parsed = try { BolnaJson.parse(rawJson) } catch (e: BolnaJson.ParseException) { return emptyList() }
            val items: List<Any?> = when (parsed) {
                is List<*> -> parsed
                is Map<*, *> -> (parsed["data"] as? List<*>) ?: emptyList<Any?>()
                else -> emptyList<Any?>()
            }
            @Suppress("UNCHECKED_CAST")
            return items.mapNotNull { (it as? Map<String, Any?>)?.let(::from) }
        }

        /**
         * One extraction result. Current shape: `extracted_data[category][name] = {objective, subjective, status}`;
         * the older flat shape `extracted_data[name] = value` is still read for calls made before the change.
         */
        @JvmStatic
        fun extractionValue(extracted: Map<String, Any?>, name: String): String? {
            fun clean(v: Any?): String? = v?.toString()?.trim()?.takeUnless { it.lowercase(Locale.ROOT).trimEnd('.') in IGNORED_VALUES }
            fun fromResult(result: Map<String, Any?>): String? {
                if (result.str("status") == "skipped") return null
                return clean(result["objective"]) ?: clean(result["subjective"])
            }
            extracted[name]?.let { flat ->
                @Suppress("UNCHECKED_CAST")
                return if (flat is Map<*, *>) fromResult(flat as Map<String, Any?>) else clean(flat)
            }
            val preferred = extracted.obj(BolnaPayloads.EXTRACTION_CATEGORY)?.obj(name)
            if (preferred != null) return fromResult(preferred)
            for (category in extracted.values) {
                @Suppress("UNCHECKED_CAST")
                val result = (category as? Map<String, Any?>)?.obj(name) ?: continue
                return fromResult(result)
            }
            return null
        }

        /**
         * A yes/no question for the patient: the extracted one when it is a real yes/no question, else the
         * last yes/no question the other person (not the agent) asked in the transcript.
         */
        @JvmStatic
        fun extractCaregiverYesNoQuestion(extractedQuestion: String?, transcript: String?): String? {
            val cleaned = extractedQuestion?.trim().orEmpty()
            if (cleaned.isNotEmpty() && cleaned.lowercase(Locale.ROOT).trimEnd('.', '?') !in IGNORED_VALUES) {
                val asked = if (cleaned.endsWith("?")) cleaned else "$cleaned?"
                // YesNoQuestion knows English and Hinglish only. The extraction was asked for yes/no questions
                // alone, so in other languages (Marathi "…pahije ka?") it is trusted unless it opens with a
                // question word that wants a longer answer.
                if (!wasSpokenOnlyByAgent(asked, transcript) && (YesNoQuestion.isYesNo(asked) || !opensWithQuestionWord(asked))) return asked
            }
            if (transcript.isNullOrBlank()) return null
            for (line in transcript.lines().map { it.trim() }.filter { it.isNotEmpty() }.asReversed()) {
                val lower = line.lowercase(Locale.ROOT)
                if (AGENT_PREFIXES.any { lower.startsWith(it) }) continue
                val words = line.replace(Regex("^[A-Za-z0-9_ ]{1,20}:\\s*"), "").trim()
                for (clause in words.split(Regex("(?<=[.!?])\\s+")).asReversed()) {
                    val candidate = clause.trim()
                    if (candidate.isNotEmpty() && YesNoQuestion.isYesNo(candidate)) {
                        return if (candidate.endsWith("?")) candidate else "$candidate?"
                    }
                }
            }
            return null
        }

        private val AGENT_PREFIXES = listOf("assistant:", "agent:", "ai:", "bot:")

        private fun wasSpokenOnlyByAgent(question: String, transcript: String?): Boolean {
            if (transcript.isNullOrBlank()) return false
            val target = question.trim().trimEnd('?', '.', '!').lowercase(Locale.ROOT)
            if (target.isEmpty()) return false
            var inAgent = false
            var inUser = false
            for (raw in transcript.lines()) {
                val line = raw.trim().lowercase(Locale.ROOT)
                if (line.isEmpty()) continue
                val isAgent = AGENT_PREFIXES.any { line.startsWith(it) }
                if (line.contains(target)) {
                    if (isAgent) inAgent = true else inUser = true
                }
            }
            return inAgent && !inUser
        }

        private val QUESTION_WORDS = setOf(
            "what", "when", "where", "who", "whom", "whose", "why", "which", "how",
            "kaun", "kab", "kahan", "kaha", "kaise", "kyun", "kyon", "kitna", "kitne", "kitni", "konsa", "kaunsa",
            "kay", "kuthe", "kevha", "kasa", "kashi", "kon", // Marathi: what, where, when, how, who
        )

        private fun opensWithQuestionWord(q: String): Boolean {
            val words = q.lowercase(Locale.ROOT).split(Regex("[^a-z']+")).filter { it.isNotEmpty() }
            if (words.size < 2) return true // too short to be a real question
            return words.first() in QUESTION_WORDS || (words.first() == "kya" && words[1] in setOf("chahiye", "hua", "hai"))
        }

        /** Bolna's placeholder summary for calls where the other person never spoke. */
        private fun isPlaceholderSummary(s: String): Boolean {
            val lower = s.lowercase(Locale.ROOT)
            return lower.contains("no user") || lower.contains("did not speak") || lower.contains("no conversation")
        }
    }
}
