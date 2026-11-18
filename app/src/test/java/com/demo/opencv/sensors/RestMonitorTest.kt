package com.demo.opencv.sensors

import com.demo.opencv.sensors.RestMonitor.Event
import com.demo.opencv.sensors.RestMonitor.State
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class RestMonitorTest {

    private lateinit var monitor: RestMonitor
    private var t = 0L

    @Before
    fun setUp() {
        monitor = RestMonitor()
        t = 10_000L
    }

    /** Feeds frames every 100 ms for [ms] and returns the events that were not NONE. */
    private fun feed(ms: Long, face: Boolean = true, closed: Boolean = false, moving: Boolean = false): List<Event> {
        val events = ArrayList<Event>()
        val end = t + ms
        while (t < end) {
            t += 100L
            val e = monitor.update(face, closed, moving, t)
            if (e != Event.NONE) events.add(e)
        }
        return events
    }

    @Test
    fun eyesClosedForAMinuteIsRest() {
        assertEquals(emptyList<Event>(), feed(59_000L, closed = true))
        assertEquals(listOf(Event.FELL_ASLEEP), feed(2_000L, closed = true))
        assertEquals(State.RESTING, monitor.state)
    }

    @Test
    fun openingTheEyesBeforeAMinuteStartsTheCountAgain() {
        feed(50_000L, closed = true)
        feed(500L)
        assertEquals(emptyList<Event>(), feed(50_000L, closed = true))
        assertEquals(State.AWAKE, monitor.state)
    }

    @Test
    fun noFaceForAMinuteIsRest() {
        assertEquals(listOf(Event.FELL_ASLEEP), feed(61_000L, face = false))
    }

    @Test
    fun faceLostAfterThePhoneMovedIsNotSleep() {
        feed(1_000L, face = false, moving = true)
        assertEquals(listOf(Event.PHONE_MOVED), feed(90_000L, face = false))
        assertEquals(State.AWAKE, monitor.state)
    }

    @Test
    fun wakingNeedsThreeSecondsOfOpenEyes() {
        feed(61_000L, closed = true)
        assertEquals(emptyList<Event>(), feed(2_500L))
        assertEquals(listOf(Event.WOKE), feed(1_000L))
        assertEquals(State.WAKING, monitor.state)
    }

    @Test
    fun aBlinkWhileWakingDoesNotRestartTheCount() {
        feed(61_000L, closed = true)
        feed(2_000L)
        feed(200L, closed = true)
        assertEquals(listOf(Event.WOKE), feed(1_200L))
    }

    @Test
    fun aShortGlanceDuringSleepDoesNotWake() {
        feed(61_000L, closed = true)
        feed(1_000L)
        feed(5_000L, closed = true)
        assertEquals(State.RESTING, monitor.state)
    }

    @Test
    fun inputResumesOnlyAfterTheDeliberateLook() {
        feed(61_000L, closed = true)
        feed(4_000L)
        assertEquals(State.WAKING, monitor.state)
        monitor.confirmAwake()
        assertEquals(State.AWAKE, monitor.state)
    }

    @Test
    fun closingTheEyesAgainWhileWakingGoesBackToRest() {
        feed(61_000L, closed = true)
        feed(4_000L)
        assertEquals(listOf(Event.BACK_TO_SLEEP), feed(11_000L, closed = true))
        assertEquals(State.RESTING, monitor.state)
    }

    @Test
    fun restStartsWhenTheEyesFirstClosed() {
        val closedAt = t
        feed(61_000L, closed = true)
        assertEquals(closedAt + 100L, monitor.restStartedAtMs)
    }
}
