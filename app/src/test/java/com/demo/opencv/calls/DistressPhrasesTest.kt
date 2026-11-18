package com.demo.opencv.calls

import com.demo.opencv.AI.HelpStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DistressPhrasesTest {

    @After
    fun clearHelp() = HelpStatus.clear()

    @Test
    fun theEightChosenPhrasesOfferACallAndNothingElseDoes() {
        val offered = mutableListOf<String>()
        for (category in 1..5) for (index in 1..5) {
            if (DistressPhrases.find(category, index) != null) offered += "${category}_$index"
        }
        assertEquals(listOf("1_3", "2_4", "3_1", "3_2", "5_1", "5_2", "5_3", "5_4"), offered)
    }

    @Test
    fun extremePainAndHospitalAreEmergencies() {
        assertTrue(DistressPhrases.find(5, 2)!!.sos)
        assertTrue(DistressPhrases.find(5, 4)!!.sos)
        assertFalse(DistressPhrases.find(5, 1)!!.sos)
        assertFalse(DistressPhrases.find(3, 2)!!.sos)
    }

    @Test
    fun bolnaSaysItInTheThirdPersonInTheCallLanguage() {
        val pain = DistressPhrases.find(5, 1)!!
        assertEquals("Rajesh is in pain.", DistressPhrases.sentence(pain, "en", "Rajesh"))
        assertEquals("Rajesh को दर्द हो रहा है।", DistressPhrases.sentence(pain, "hi", " Rajesh "))
        assertEquals("Patient is in pain.", DistressPhrases.sentence(pain, "en", "  "))
    }

    @Test
    fun helpStatusFollowsTheCallAndKeepsTheSentence() {
        val now = 1_000_000L
        HelpStatus.calling("Priya", "Rajesh is cold.", now)
        assertEquals(HelpStatus.Phase.CALLING, HelpStatus.current!!.phase)

        HelpStatus.coming("Priya", 10, now)
        val coming = HelpStatus.current!!
        assertEquals("Rajesh is cold.", coming.sentence)
        assertEquals(10, coming.minutesLeft(now))
        assertEquals(1, coming.minutesLeft(now + 9 * 60_000L + 1))
        assertEquals(0, coming.minutesLeft(now + 11 * 60_000L))
        assertFalse(coming.isOverdue(now + 14 * 60_000L))
        assertTrue(coming.isOverdue(now + 15 * 60_000L))

        HelpStatus.notComing("Priya", now)
        assertNull(HelpStatus.current!!.minutesLeft(now))
        assertFalse(HelpStatus.current!!.isOverdue(now + 60 * 60_000L))
        assertEquals("Rajesh is cold.", HelpStatus.current!!.sentence)
    }

    @Test
    fun comingWithoutATimeIsOverdueAfterTwentyMinutes() {
        val now = 5_000_000L
        HelpStatus.coming("Amit", null, now)
        assertNull(HelpStatus.current!!.minutesLeft(now))
        assertFalse(HelpStatus.current!!.isOverdue(now + 19 * 60_000L))
        assertTrue(HelpStatus.current!!.isOverdue(now + 20 * 60_000L))

        HelpStatus.coming("Amit", 99_999, now) // nonsense from a misheard answer: coming, no time
        assertNull(HelpStatus.current!!.minutesLeft(now))
    }

    @Test
    fun listenersHearEveryChangeUntilRemoved() {
        val seen = mutableListOf<HelpStatus.Phase?>()
        val listener = HelpStatus.Listener { seen += it?.phase }
        HelpStatus.addListener(listener)
        HelpStatus.calling("Priya", "", 0L)
        HelpStatus.clear()
        HelpStatus.removeListener(listener)
        HelpStatus.calling("Priya", "", 0L)
        assertEquals(listOf(HelpStatus.Phase.CALLING, null), seen)
    }
}
