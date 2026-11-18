package com.demo.opencv.sensors

/**
 * Notices when the patient has fallen asleep and when they are awake again, from the same per-frame face
 * and eye readings the gaze input uses. Feed it from one thread.
 *
 * - Eyes closed, or no face, for [restAfterMs] is rest. A face lost because the phone was moved is not:
 *   that is reported once as [Event.PHONE_MOVED] so the caregiver can point the phone back.
 * - Waking needs the eyes open on a visible face for [wakeAfterMs]; a blink while waking does not restart
 *   the count. Even then input stays off ([State.WAKING]) until the patient makes one deliberate look and
 *   the app calls [confirmAwake], so a drowsy patient does not select by accident.
 * - Closing the eyes again for [backToSleepMs] while waking goes straight back to rest.
 */
class RestMonitor @JvmOverloads constructor(
    private val restAfterMs: Long = 60_000L,
    private val wakeAfterMs: Long = 3_000L,
    private val backToSleepMs: Long = 10_000L,
    private val repositionAfterMs: Long = 20_000L,
    private val blinkGapMs: Long = 500L,
) {
    enum class State { AWAKE, RESTING, WAKING }
    enum class Event { NONE, FELL_ASLEEP, WOKE, BACK_TO_SLEEP, PHONE_MOVED }

    var state: State = State.AWAKE
        private set

    /** When the current (or last) rest began. */
    var restStartedAtMs: Long = 0L
        private set

    private var absentSinceMs = -1L
    private var openSinceMs = -1L
    private var lastOpenMs = -1L
    private var movedAtMs = -1L
    private var movedReported = false

    fun update(faceVisible: Boolean, eyesClosed: Boolean, phoneMoving: Boolean, nowMs: Long): Event {
        val awake = faceVisible && !eyesClosed
        return when (state) {
            State.AWAKE -> whileAwake(awake, faceVisible, phoneMoving, nowMs)
            State.RESTING -> whileResting(awake, nowMs)
            State.WAKING -> whileWaking(awake, nowMs)
        }
    }

    /** The patient made a deliberate look after waking: input can resume. */
    fun confirmAwake() {
        if (state != State.WAKING) return
        state = State.AWAKE
        clearTimers()
    }

    /** Back to awake with no history, e.g. when calibration starts or the caregiver wakes the screen by touch. */
    fun reset() {
        state = State.AWAKE
        clearTimers()
    }

    fun restedForMs(nowMs: Long): Long = if (restStartedAtMs == 0L) 0L else (nowMs - restStartedAtMs).coerceAtLeast(0L)

    private fun whileAwake(awake: Boolean, faceVisible: Boolean, phoneMoving: Boolean, nowMs: Long): Event {
        if (awake) {
            clearTimers()
            return Event.NONE
        }
        if (phoneMoving && !faceVisible) {
            // Someone is handling the phone: the missing face says nothing about sleep
            movedAtMs = nowMs
            movedReported = false
            absentSinceMs = nowMs
            return Event.NONE
        }
        if (absentSinceMs < 0L) absentSinceMs = nowMs
        if (!faceVisible && movedAtMs >= 0L) {
            if (!movedReported && nowMs - movedAtMs >= repositionAfterMs) {
                movedReported = true
                return Event.PHONE_MOVED
            }
            return Event.NONE
        }
        if (nowMs - absentSinceMs >= restAfterMs) {
            state = State.RESTING
            restStartedAtMs = absentSinceMs
            openSinceMs = -1L
            return Event.FELL_ASLEEP
        }
        return Event.NONE
    }

    private fun whileResting(awake: Boolean, nowMs: Long): Event {
        if (!awake) {
            if (openSinceMs >= 0L && nowMs - lastOpenMs > blinkGapMs) openSinceMs = -1L
            return Event.NONE
        }
        if (openSinceMs < 0L) openSinceMs = nowMs
        lastOpenMs = nowMs
        if (nowMs - openSinceMs < wakeAfterMs) return Event.NONE
        state = State.WAKING
        absentSinceMs = -1L
        return Event.WOKE
    }

    private fun whileWaking(awake: Boolean, nowMs: Long): Event {
        if (awake) {
            absentSinceMs = -1L
            return Event.NONE
        }
        if (absentSinceMs < 0L) absentSinceMs = nowMs
        if (nowMs - absentSinceMs < backToSleepMs) return Event.NONE
        state = State.RESTING
        openSinceMs = -1L
        return Event.BACK_TO_SLEEP
    }

    private fun clearTimers() {
        absentSinceMs = -1L
        openSinceMs = -1L
        lastOpenMs = -1L
        movedAtMs = -1L
        movedReported = false
    }
}
