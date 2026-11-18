package com.demo.opencv.AI

import com.demo.opencv.textEntry.TextEntryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FacialToneAndJsonTest {

    @Test
    fun aHeldSmileReadsWarm() {
        val t = FacialToneEstimator()
        var now = 0L
        repeat(20) { t.update(true, 0.9f, Float.NaN, now); now += 33 }
        assertEquals(FacialTone.WARM, t.current)
        repeat(30) { t.update(true, 0.05f, Float.NaN, now); now += 33 }
        assertEquals(FacialTone.CALM, t.current)
    }

    @Test
    fun aBrowPulledDownAgainstThePersonsOwnBaselineReadsUrgent() {
        val t = FacialToneEstimator()
        var now = 0L
        repeat(60) { t.update(true, 0.1f, 0.40f, now); now += 33 } // relaxed baseline
        assertEquals(FacialTone.CALM, t.current)
        repeat(20) { t.update(true, 0.1f, 0.25f, now); now += 33 } // furrowed
        assertEquals(FacialTone.URGENT, t.current)
        repeat(30) { t.update(true, 0.1f, 0.40f, now); now += 33 }
        assertEquals(FacialTone.CALM, t.current)
    }

    @Test
    fun aDifferentlyShapedFaceIsNotUrgentAtRest() {
        val t = FacialToneEstimator()
        var now = 0L
        repeat(100) { t.update(true, 0.1f, 0.18f, now); now += 33 } // low-set brows, but steady
        assertEquals(FacialTone.CALM, t.current)
    }

    @Test
    fun losingTheFaceForAWhileResets() {
        val t = FacialToneEstimator()
        repeat(20) { t.update(true, 0.9f, Float.NaN, it * 33L) }
        assertEquals(FacialTone.WARM, t.current)
        t.update(false, -1f, Float.NaN, 1_000)
        assertEquals(FacialTone.WARM, t.current) // a brief miss keeps it
        t.update(false, -1f, Float.NaN, 10_000)
        assertEquals(FacialTone.CALM, t.current)
    }

    @Test
    fun criticalSentencesAreUrgentAndToneCycles() {
        assertEquals(FacialTone.URGENT, FacialToneEstimator.suggest(FacialTone.WARM, "CRITICAL"))
        assertEquals(FacialTone.WARM, FacialToneEstimator.suggest(FacialTone.WARM, "ELEVATED"))
        assertEquals(listOf(FacialTone.CALM, FacialTone.URGENT, FacialTone.WARM),
            listOf(FacialTone.WARM.next(), FacialTone.CALM.next(), FacialTone.URGENT.next()))
        assertEquals(FacialTone.URGENT, FacialTone.fromName("urgent"))
        assertEquals(FacialTone.CALM, FacialTone.fromName(null))
    }

    @Test
    fun finishScreenAsksForSosAndIgnoresClosedEyesAndCallGazes() {
        val m = TextEntryManager()
        val sos = ArrayList<String?>()
        m.setSosRequester { sos += it }
        m.displays.finished = true
        val before = m.callTone()

        m.manageUserInput(3, true) // look up: Talk places no calls, so there is no call tone to change
        m.updateDisplays()
        assertEquals(before, m.callTone())
        assertFalse(m.displays.toneChosenByUser)
        assertTrue(m.displays.finished)

        m.manageUserInput(5, true) // eyes closed: resting, never an action here
        assertTrue(m.displays.finished)
        assertTrue(sos.isEmpty())

        m.manageUserInput(6, true) // look left-up: SOS request (confirmation comes next)
        assertEquals(1, sos.size)
        assertNull("no typed words: the default SOS message is used", sos[0])

        m.manageUserInput(2, false) // right: no longer calls; stays on the Finish screen
        assertTrue(m.displays.finished)
        m.manageUserInput(5, false) // right-up: back to typing
        assertFalse(m.displays.finished)
    }

    @Test
    fun jsonRoundTripsUnicodeEscapesAndNesting() {
        val value = linkedMapOf<String, Any?>(
            "hi" to "नमस्ते \"quoted\"\n\ttab",
            "n" to 3L, "d" to 0.25, "whole" to 1.0, "b" to true, "nil" to null,
            "list" to listOf(listOf("a", "b"), emptyMap<String, Any?>()),
        )
        val text = BolnaJson.write(value)
        assertTrue(text.contains("\"whole\":1.0"))
        assertEquals(value, BolnaJson.parse(text))
        assertEquals("é", (BolnaJson.parse("\"\\u00e9\"")))
        assertEquals(listOf(-12L, 1.5e3), BolnaJson.parse(" [ -12 , 1.5e3 ] "))
        assertNull(BolnaJson.parseObject("{\"a\":"))
        assertNull(BolnaJson.parseObject("[1]"))
        assertNull(BolnaJson.parseObject("{} trailing"))
    }
}
