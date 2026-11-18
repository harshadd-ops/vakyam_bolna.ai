package com.demo.opencv.AI

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Help the patient asked for from Quick chat, shown on Home until someone arrives: who was called,
 * whether they are coming, and in how many minutes. Times are wall-clock milliseconds.
 */
object HelpStatus {

    enum class Phase { CALLING, COMING, NOT_COMING }

    data class State(
        val name: String,
        val phase: Phase,
        /** When they said they would arrive, or -1 when they did not say. */
        val etaAtMs: Long = -1L,
        val sinceMs: Long,
        /** The sentence the patient chose, so a follow-up call can repeat it. */
        val sentence: String = "",
    ) {
        fun minutesLeft(nowMs: Long): Int? {
            if (phase != Phase.COMING || etaAtMs < 0L) return null
            val left = etaAtMs - nowMs
            return if (left <= 0L) 0 else ((left + 59_999L) / 60_000L).toInt()
        }

        /** Five minutes past the time they gave, or twenty with no time given, and still not here. */
        fun isOverdue(nowMs: Long): Boolean = when {
            phase != Phase.COMING -> false
            etaAtMs >= 0L -> nowMs - etaAtMs >= OVERDUE_GRACE_MS
            else -> nowMs - sinceMs >= OVERDUE_NO_ETA_MS
        }
    }

    fun interface Listener {
        fun onHelpStatus(state: State?)
    }

    const val OVERDUE_GRACE_MS = 5 * 60_000L
    const val OVERDUE_NO_ETA_MS = 20 * 60_000L
    private const val MAX_ETA_MINUTES = 24 * 60

    @Volatile
    var current: State? = null
        private set

    private val listeners = CopyOnWriteArrayList<Listener>()

    fun addListener(l: Listener) { listeners.addIfAbsent(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    @JvmStatic
    fun calling(name: String, sentence: String, nowMs: Long) =
        set(State(name, Phase.CALLING, sinceMs = nowMs, sentence = sentence))

    /** [minutes] null or out of range means "coming" with no time given. */
    @JvmStatic
    fun coming(name: String, minutes: Int?, nowMs: Long) {
        val eta = minutes?.takeIf { it in 0..MAX_ETA_MINUTES }?.let { nowMs + it * 60_000L } ?: -1L
        set(State(name, Phase.COMING, eta, nowMs, current?.sentence.orEmpty()))
    }

    @JvmStatic
    fun notComing(name: String, nowMs: Long) =
        set(State(name, Phase.NOT_COMING, sinceMs = nowMs, sentence = current?.sentence.orEmpty()))

    @JvmStatic
    fun clear() = set(null)

    private fun set(state: State?) {
        current = state
        for (l in listeners) l.onHelpStatus(state)
    }
}
