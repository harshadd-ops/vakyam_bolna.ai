package com.demo.opencv.AI

/** How the Bolna voice should sound on a call. */
enum class FacialTone(val label: String, val promptInstructions: String) {
    WARM(
        "Warm",
        "The patient looked happy while composing this. Sound warm, friendly and relaxed.",
    ),
    CALM(
        "Calm",
        "Speak calmly, clearly and at an even pace, like a considerate family member.",
    ),
    URGENT(
        "Urgent",
        "The patient looked distressed or the message is urgent. Speak firmly and clearly, get to the point, and ask the listener to act now.",
    );

    fun next(): FacialTone = entries[(ordinal + 1) % entries.size]

    companion object {
        @JvmStatic
        fun fromName(name: String?): FacialTone =
            entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: CALM
    }
}

/**
 * Reads a tone from the face, from ML Kit's per-frame classification and contours (no extra model):
 *
 * - smile: `Face.getSmilingProbability()`, smoothed. A held smile reads WARM.
 * - brow: distance from the eyebrow-bottom contour to the eye contour, over eye width. A brow pulled
 *   down toward the eye is a common sign of pain or distress. People's brows sit differently, so it is
 *   compared with this person's own slow-moving baseline, never a fixed number.
 *
 * Many people with ALS have little facial movement, so the result is only a suggestion: the Finish
 * screen shows it and the user confirms or changes it before a call is placed. Not thread safe; feed
 * it from the camera thread and read [current] from anywhere.
 */
class FacialToneEstimator(
    private val warmSmile: Float = 0.6f,
    private val furrowRatio: Float = 0.82f,
    private val fastAlpha: Float = 0.25f,
    private val baselineAlpha: Float = 0.01f,
    private val minFramesForBrow: Int = 45,
    private val faceTimeoutMs: Long = 3_000L,
) {
    private var smile = Float.NaN
    private var brow = Float.NaN
    private var browBaseline = Float.NaN
    private var browFrames = 0
    private var lastFaceMs = Long.MIN_VALUE

    @Volatile
    var current: FacialTone = FacialTone.CALM
        private set

    /** Smoothed smile probability 0..1, NaN before any face. */
    val smileLevel: Float get() = smile

    /**
     * One camera frame. [smilingProbability] and [browEyeRatio] are NaN (or negative for the smile) when
     * ML Kit could not score them.
     */
    fun update(faceDetected: Boolean, smilingProbability: Float, browEyeRatio: Float, nowMs: Long): FacialTone {
        if (!faceDetected) {
            if (lastFaceMs != Long.MIN_VALUE && nowMs - lastFaceMs > faceTimeoutMs) reset()
            return current
        }
        lastFaceMs = nowMs
        if (!smilingProbability.isNaN() && smilingProbability >= 0f) {
            smile = if (smile.isNaN()) smilingProbability else smile + fastAlpha * (smilingProbability - smile)
        }
        if (!browEyeRatio.isNaN() && browEyeRatio > 0f) {
            brow = if (brow.isNaN()) browEyeRatio else brow + fastAlpha * (browEyeRatio - brow)
            // The baseline only learns from relaxed frames, so a long frown does not become "normal".
            if (browBaseline.isNaN()) {
                browBaseline = browEyeRatio
            } else if (brow >= browBaseline * furrowRatio) {
                browBaseline += baselineAlpha * (browEyeRatio - browBaseline)
            }
            browFrames++
        }
        current = classify()
        return current
    }

    private fun classify(): FacialTone {
        val smiling = !smile.isNaN() && smile >= warmSmile
        val furrowed = browFrames >= minFramesForBrow && !brow.isNaN() && !browBaseline.isNaN() &&
            brow < browBaseline * furrowRatio
        return when {
            furrowed && !smiling -> FacialTone.URGENT
            smiling -> FacialTone.WARM
            else -> FacialTone.CALM
        }
    }

    fun reset() {
        smile = Float.NaN
        brow = Float.NaN
        browBaseline = Float.NaN
        browFrames = 0
        lastFaceMs = Long.MIN_VALUE
        current = FacialTone.CALM
    }

    companion object {
        /** The estimator the camera pipeline feeds and the Finish screen reads. */
        @JvmField
        val shared = FacialToneEstimator()

        /** The tone to suggest for a call: an urgent message is urgent whatever the face shows. */
        @JvmStatic
        fun suggest(face: FacialTone, urgencyLevel: String?): FacialTone =
            if (urgencyLevel.equals(BolnaPayloads.URGENCY_CRITICAL, ignoreCase = true)) FacialTone.URGENT else face
    }
}
