package com.demo.opencv.textEntry

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Typing through the real TextEntryManager with the shipped word lists, as the patient does with their eyes. */
class ContextWordPredictionTest {

    private val assets = BlurryInput.AssetSource { File(HinglishDetectorTest.ASSETS, it).inputStream() }

    private fun manager() = TextEntryManager().apply {
        blurryInput.initialize("English", assets, HinglishDetectorTest.assetLexicon())
        LLMEnabled = false
    }

    // Letter mode: ABCDEF = 4, GHIJKLM = 5, NOPQRST = 1, UVWXYZ = 2
    private fun TextEntryManager.typeGroupsOf(word: String, groups: Int = Int.MAX_VALUE) {
        val inputFor = mapOf('0' to 4, '1' to 5, '2' to 1, '3' to 2)
        blurryInput.processWord(word).take(groups).forEach { manageUserInput(inputFor.getValue(it), false) }
    }

    private fun TextEntryManager.firstPage(): List<String> {
        val options = getDisplays().Options
        return listOf(options[8], options[9], options[6]) // word slots 1, 2, 3 in letter mode
    }

    @Test
    fun riceIsFirstForAFoodQuestion() {
        for (groups in 1..4) {
            val m = manager()
            m.updateContext("What do you want to eat?")
            m.typeGroupsOf("rice", groups)
            assertEquals("after $groups letters: ${m.firstPage()}", "rice", m.firstPage()[0])
        }
    }

    @Test
    fun parkIsFirstForAPlaceQuestion() {
        for (groups in 1..4) {
            val m = manager()
            m.updateContext("Where do you want to go?")
            m.typeGroupsOf("park", groups)
            assertEquals("after $groups letters: ${m.firstPage()}", "park", m.firstPage()[0])
        }
    }

    @Test
    fun withoutContextTheOldOrderIsKept() {
        val m = manager()
        m.typeGroupsOf("rice")
        assertFalse(m.firstPage().toString(), "rice" in m.firstPage())
        assertTrue("rice" in m.wordPredictions) // still reachable on a later page
    }

    @Test
    fun contextHeardAfterTypingReordersTheFirstPage() {
        val m = manager()
        m.typeGroupsOf("rice", 2)
        assertFalse("rice" in m.firstPage())
        m.updateContext("What do you want to eat?")
        assertEquals("rice", m.firstPage()[0])
    }

    @Test
    fun aNewQuestionDropsTheOldLlmWords() {
        val m = manager()
        m.updateContext("What do you want to eat?")
        m.llmContextWords = listOf("biryani")
        m.updateContext("What do you want to eat?") // same question again, e.g. reopening the screen
        assertTrue("biryani" in m.blurryInput.contextWords)
        m.updateContext("Where do you want to go?")
        assertFalse("biryani" in m.blurryInput.contextWords)
        assertEquals("park", m.blurryInput.contextWords.first())
        m.updateContext("")
        assertTrue(m.blurryInput.contextWords.isEmpty())
    }

    @Test
    fun updateContextSwitchesIdleKeyboardToWordModeWithZeroLetterContextWords() {
        val m = TextEntryManager().apply {
            blurryInput.initialize("English", assets, HinglishDetectorTest.assetLexicon())
            LLMEnabled = true
        }
        val notifications = ArrayList<String>()
        m.setDisplayUpdateListener { data -> notifications.add(data.context) }

        m.updateContext("aapko khane me kya chahiye?")
        assertEquals("Should auto-switch to WordMode (0) when idle", 0, m.mode)
        val wordModeSlots = listOf(m.getDisplays().Options[4], m.getDisplays().Options[5], m.getDisplays().Options[1])
        assertEquals(listOf("khana", "chawal", "rice"), wordModeSlots)
        assertTrue(notifications.last().contains("aapko khane me kya chahiye?"))

        // Selecting "khana" (slot 0 -> gaze input 4) keeps remaining context words ("chawal", "rice", "sabzi") on Page 1!
        m.manageUserInput(4, false)
        assertEquals("khana", m.current.words.trim())
        val afterFirstWordSlots = listOf(m.getDisplays().Options[4], m.getDisplays().Options[5], m.getDisplays().Options[1])
        assertEquals(listOf("chawal", "rice", "sabzi"), afterFirstWordSlots)
    }

    @Test
    fun cwpBroadcastUpdatesIdleKeyboardInWordModeAndNotifiesListener() {
        val m = TextEntryManager().apply {
            blurryInput.initialize("English", assets, HinglishDetectorTest.assetLexicon())
            LLMEnabled = true
        }
        var notifiedCount = 0
        m.setDisplayUpdateListener { notifiedCount++ }

        val customQuestion = "Which subject is your favorite?"
        m.updateContext(customQuestion)
        val countAfterContext = notifiedCount
        m.receiveBroadcastMessage("CWP-comedy, thriller, drama, action", customQuestion)

        assertTrue(notifiedCount > countAfterContext)
        assertEquals(0, m.mode)
        val wordModeSlots = listOf(m.getDisplays().Options[4], m.getDisplays().Options[5], m.getDisplays().Options[1])
        assertEquals(listOf("comedy", "thriller", "drama"), wordModeSlots)
    }

    @Test
    fun resolveFinalSentenceNeverReturnsGeneratingAndCompletesLiveTurn() {
        val bolna = com.demo.opencv.AI.BolnaManager.getInstance()
        try {
            val m = TextEntryManager().apply {
                blurryInput.initialize("English", assets, HinglishDetectorTest.assetLexicon())
                LLMEnabled = true
                sentenceResolveTimeoutMs = 50L
            }
            var lastFinishedFlag: Boolean? = null
            m.setDisplayUpdateListener { data -> lastFinishedFlag = data.finished }

            bolna.simulateLiveCallTurn("aapko khane me kya chahiye?", "open")
            m.updateContext("aapko khane me kya chahiye?")
            m.current.addWord("roti")
            m.current.Sentence = "Generating..."
            m.openFinished()
            assertTrue(m.keyboardData.finished)

            // Even if Sentence is stuck at "Generating...", callViaBolna resolves to fallback, completes live turn, and auto-dismisses Finish screen
            m.callViaBolna()
            assertFalse("Generating... must never be left or sent", m.current.Sentence == "Generating...")
            assertEquals("Mujhe roti chahiye.", m.current.Sentence)
            assertFalse("Pending live turn must be completed", bolna.hasPendingLiveTurn())
            assertFalse("Finish screen must auto-dismiss after live call reply via callViaBolna", m.keyboardData.finished)
            assertEquals(false, lastFinishedFlag)
            assertEquals("replied-live", bolna.lastCallResult?.status)

            // Also verify utterText() auto-dismisses Finish screen when completing a pending live turn
            bolna.simulateLiveCallTurn("aur kuch chahiye?", "open")
            m.openFinished()
            assertTrue(m.keyboardData.finished)
            m.utterText()
            assertFalse("Pending live turn must be completed by utterText", bolna.hasPendingLiveTurn())
            assertFalse("Finish screen must auto-dismiss after live call reply via utterText", m.keyboardData.finished)
            assertEquals(false, lastFinishedFlag)
        } finally {
            bolna.clearLiveTurn()
        }
    }
}
