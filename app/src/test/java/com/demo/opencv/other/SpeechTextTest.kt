package com.demo.opencv.other

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeechTextTest {

    @Test
    fun nothingToSayIsNull() {
        assertNull(SpeechText.shape(null))
        assertNull(SpeechText.shape("   "))
        assertNull(SpeechText.shape("Generating..."))
        assertNull(SpeechText.shape("..."))
    }

    @Test
    fun aSentenceGetsAFullStopToEndOn() {
        assertEquals("I need water.", SpeechText.shape("  I need water "))
        assertEquals("Are you coming?", SpeechText.shape("Are you coming?"))
    }

    @Test
    fun theLlmLabelAndMarkupAreNotRead() {
        assertEquals("Mujhe paani chahiye.", SpeechText.shape("LLM (Hinglish): *Mujhe paani chahiye*"))
    }

    @Test
    fun trailingDotsBecomeAPauseNotAWord() {
        assertEquals("Wait, I am thinking.", SpeechText.shape("Wait... I am thinking..."))
        assertEquals("Salt and pepper.", SpeechText.shape("Salt & pepper"))
    }
}
