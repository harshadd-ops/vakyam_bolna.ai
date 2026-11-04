package com.demo.opencv.AI

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BolnaExecutionTest {

    /** Shape returned by the live `POST /v2/agent/{id}/dispositions/test` for our extractions (trimmed). */
    private val completed = """
        {
          "id": "exec-002", "status": "completed",
          "transcript": "assistant: Namaste, Rajesh needs water.\nuser: Haan main do minute mein aa rahi hoon. Kya aapko garam paani chahiye?",
          "summary": "The caregiver will come in two minutes.",
          "telephony_data": {"call_type": "outbound", "to_number": "+919876543210", "from_number": "+918000000000"},
          "extracted_data": {
            "Vakyam": {
              "caregiver_response": {"subjective": "She will arrive in two minutes.", "objective": null, "confidence": 0.95, "status": "completed"},
              "caregiver_eta_minutes": {"subjective": "2", "objective": null, "validation": {"is_valid": true}, "status": "completed"},
              "caregiver_coming": {"subjective": null, "objective": "YES", "status": "completed"},
              "caregiver_question_for_patient": {"subjective": "Kya aapko garam paani chahiye?", "objective": null, "status": "completed"}
            }
          }
        }
    """.trimIndent()

    @Test
    fun readsNestedExtractions() {
        val e = BolnaExecution.parse(completed)
        assertEquals("exec-002", e.executionId)
        assertTrue(e.terminal)
        assertTrue(e.answered)
        assertEquals("She will arrive in two minutes.", e.caregiverResponse)
        assertEquals(2, e.etaMinutes)
        assertEquals("YES", e.caregiverComing)
        assertEquals("Kya aapko garam paani chahiye?", e.caregiverQuestionForPatient)
        assertEquals("+919876543210", e.otherPartyNumber)
        assertEquals("She will arrive in two minutes. (about 2 min)", e.replyForPatient())
    }

    @Test
    fun stillReadsTheOlderFlatShape() {
        val e = BolnaExecution.parse("""{"id":"x","status":"completed","extracted_data":{"caregiver_response":"Coming now","caregiver_question_for_patient":"Should I bring warm water?"}}""")
        assertEquals("Coming now", e.caregiverResponse)
        assertEquals("Should I bring warm water?", e.caregiverQuestionForPatient)
    }

    @Test
    fun naAndSkippedResultsAreIgnoredButNoIsKept() {
        val e = BolnaExecution.parse("""{"id":"x","status":"completed","extracted_data":{"Vakyam":{
            "caregiver_response":{"subjective":"NA","status":"completed"},
            "caregiver_question_for_patient":{"subjective":"NA."},
            "caregiver_coming":{"objective":"NO"},
            "caregiver_eta_minutes":{"subjective":"","status":"skipped","status_reason":"no_user_turn"}}}}""")
        assertNull(e.caregiverResponse)
        assertNull(e.caregiverQuestionForPatient)
        assertNull(e.etaMinutes)
        assertEquals("NO", e.caregiverComing)
        assertEquals("They said they cannot come right now.", e.replyForPatient())
    }

    @Test
    fun callDisconnectedIsNotTerminal() {
        val e = BolnaExecution.parse("""{"id":"e","status":"call-disconnected","extracted_data":null}""")
        assertFalse(e.terminal)
        assertTrue(BolnaExecution.parse("""{"id":"e","status":"no-answer"}""").failed)
        assertFalse(BolnaExecution.parse("""{"id":"e","status":"in-progress"}""").terminal)
        assertEquals("unknown", BolnaExecution.parse("not json").status)
    }

    @Test
    fun aNonYesNoExtractedQuestionFallsBackToTheTranscript() {
        val q = BolnaExecution.extractCaregiverYesNoQuestion(
            "What do you want to eat?",
            "assistant: Do you hear me?\nuser: Yes. Kya aapko garam paani chahiye?\nassistant: I will ask him.",
        )
        assertEquals("Kya aapko garam paani chahiye?", q)
        assertNull(BolnaExecution.extractCaregiverYesNoQuestion("none", "assistant: Is that okay?"))
        // Live extraction on a Marathi call returned this; YesNoQuestion alone does not know Marathi.
        assertEquals("Tumhala garam paani pahije ka?",
            BolnaExecution.extractCaregiverYesNoQuestion("Tumhala garam paani pahije ka?", null))
        assertNull(BolnaExecution.extractCaregiverYesNoQuestion("Kay khayla pahije?", null))
        assertNull(BolnaExecution.extractCaregiverYesNoQuestion("Kya chahiye?", null))
    }

    @Test
    fun listsInboundExecutions() {
        val list = BolnaExecution.parseList("""{"page_number":1,"has_more":false,"data":[
            {"id":"a","status":"in-progress","telephony_data":{"call_type":"inbound","from_number":"+919822222222"}},
            {"id":"b","status":"completed","telephony_data":{"call_type":"inbound","from_number":"+919833333333"}}]}""")
        assertEquals(listOf("a", "b"), list.map { it.executionId })
        assertEquals("+919822222222", list[0].otherPartyNumber)
        assertEquals(1, BolnaExecution.parseList("""[{"id":"z","status":"queued"}]""").size)
        assertTrue(BolnaExecution.parseList("oops").isEmpty())
    }
}
