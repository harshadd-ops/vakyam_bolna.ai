package com.demo.opencv.rest

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.demo.opencv.ContractInterface
import com.demo.opencv.other.SpeechService
import com.demo.opencv.sensors.FrameRateGovernor
import com.demo.opencv.sensors.RestMonitor
import java.text.DateFormat
import java.util.Date

/**
 * What the app does when the patient falls asleep, and how it comes back.
 *
 * Eyes closed (or face gone) for a minute: the screen goes dark with a dim warm frame, eye input stops,
 * ordinary speech is held back and the camera slows to 10 fps. Eyes open for three seconds: "Welcome back,
 * look up to continue". The look up (or a caregiver's tap) brings everything back; after a long rest the
 * patient starts again from Home with an empty text box.
 *
 * Create after setContentView. [onSample] is called from the camera thread for every processed frame.
 */
class RestController(
    private val activity: AppCompatActivity,
    private val presenter: ContractInterface.Presenter,
    private val host: Host
) {

    interface Host {
        /** The frame governor, capped while resting. */
        fun frameGovernor(): FrameRateGovernor?
        /** Called on the main thread when the screen goes dark. */
        fun onRestStarted()
        /** Called on the main thread once the patient is back; [restedMs] is how long the rest lasted. */
        fun onAwake(restedMs: Long)
        /** The camera lost the face just after the phone was moved: someone should point it back. */
        fun onPhoneMoved()
    }

    private val main = Handler(Looper.getMainLooper())
    private val monitor = RestMonitor()
    private val overlay = RestOverlay(activity) { wakeByTouch() }
    private var wakingSinceMs = -1L

    /** False on screens where closed eyes are expected or someone else is at the phone (calibration, settings). */
    @Volatile var allowed: Boolean = true
        set(value) {
            field = value
            if (!value) main.post { if (!allowed) forceAwake() }
        }

    @Volatile var isResting: Boolean = false
        private set

    init {
        activity.addContentView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** Camera thread. [gesture] is DetectionOutput.gestureOutput. */
    fun onSample(faceVisible: Boolean, eyesClosed: Boolean, phoneMoving: Boolean, gesture: Int, calibrated: Boolean, nowMs: Long) {
        if (!allowed) return
        var event: RestMonitor.Event
        var confirmed = false
        var restedMs = 0L
        synchronized(monitor) {
            event = monitor.update(faceVisible, eyesClosed, phoneMoving, nowMs)
            if (event == RestMonitor.Event.FELL_ASLEEP) restStartedMs = monitor.restStartedAtMs
            if (event == RestMonitor.Event.WOKE) wakingSinceMs = nowMs
            if (monitor.state == RestMonitor.State.WAKING) {
                // Uncalibrated, no look can be read: three seconds of open eyes is all the app can ask for.
                val lookedUp = gesture == GAZE_UP && nowMs - wakingSinceMs >= SETTLE_MS
                if (!calibrated || lookedUp) {
                    confirmed = true
                    restedMs = monitor.restedForMs(nowMs)
                    monitor.confirmAwake()
                }
            }
        }
        if (event == RestMonitor.Event.NONE && !confirmed) return
        main.post { handle(event, confirmed, restedMs) }
    }

    @Volatile private var restStartedMs = -1L

    private fun handle(event: RestMonitor.Event, confirmed: Boolean, restedMs: Long) {
        if (activity.isFinishing || activity.isDestroyed) return
        when (event) {
            RestMonitor.Event.FELL_ASLEEP -> enterRest()
            RestMonitor.Event.WOKE -> showWaking()
            RestMonitor.Event.BACK_TO_SLEEP -> overlay.showResting(sinceLabel())
            RestMonitor.Event.PHONE_MOVED -> host.onPhoneMoved()
            RestMonitor.Event.NONE -> {}
        }
        if (confirmed) leaveRest(restedMs)
    }

    private fun enterRest() {
        if (isResting) return
        Log.i(TAG, "patient resting")
        isResting = true
        presenter.setRestPaused(true)
        SpeechService.get(activity).apply { quiet = true; stop() }
        host.frameGovernor()?.capFps = RESTING_FPS
        host.onRestStarted()
        overlay.showResting(sinceLabel())
        overlay.bringToFront() // the Yes/No screen raises itself when it opens
        setBrightness(RESTING_BRIGHTNESS)
    }

    private fun showWaking() {
        if (!isResting) return
        overlay.showWaking()
        setBrightness(WAKING_BRIGHTNESS)
    }

    private fun leaveRest(restedMs: Long) {
        if (!isResting) return
        Log.i(TAG, "patient awake after ${restedMs / 1000}s")
        isResting = false
        overlay.hide()
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        host.frameGovernor()?.capFps = FrameRateGovernor.SOURCE_FPS
        SpeechService.get(activity).quiet = false
        presenter.setRestPaused(false)
        host.onAwake(restedMs)
    }

    private fun wakeByTouch() {
        val restedMs = synchronized(monitor) {
            val rested = monitor.restedForMs(SystemClock.elapsedRealtime())
            monitor.reset()
            rested
        }
        leaveRest(restedMs)
    }

    /** Main thread: a screen where rest does not apply has opened. */
    private fun forceAwake() {
        synchronized(monitor) { monitor.reset() }
        if (isResting) leaveRest(0L)
    }

    private fun sinceLabel(): String {
        val startedElapsed = restStartedMs
        if (startedElapsed < 0L) return ""
        val wall = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - startedElapsed)
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(wall))
    }

    /** The ring light also sets brightness; while resting this value wins. */
    private fun setBrightness(value: Float) {
        val params = activity.window.attributes
        params.screenBrightness = value
        activity.window.attributes = params
    }

    private companion object {
        const val TAG = "Rest"
        const val GAZE_UP = 3
        const val SETTLE_MS = 600L // a look already under way when "Welcome back" appeared does not count
        const val RESTING_FPS = FrameRateGovernor.MIN_FPS
        const val RESTING_BRIGHTNESS = 0.06f
        const val WAKING_BRIGHTNESS = 0.35f
    }
}
