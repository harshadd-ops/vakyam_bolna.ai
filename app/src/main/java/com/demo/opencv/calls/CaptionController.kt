package com.demo.opencv.calls

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.demo.opencv.ContractInterface
import com.demo.opencv.R

/**
 * What someone said to the patient, in large text, before the reply options. It stays for [READ_MS] of
 * time the patient's eyes are open and on the phone, so a blink or a look away does not cost reading time,
 * and never longer than [MAX_MS]. A tap closes it early. Eye gestures select nothing while it shows.
 *
 * Create after setContentView and before the rest screen, which must cover it.
 */
class CaptionController(private val activity: AppCompatActivity, private val presenter: ContractInterface.Presenter) {

    private val main = Handler(Looper.getMainLooper())
    private val root: View = LayoutInflater.from(activity).inflate(R.layout.caption_overlay, null)
    private val title: TextView = root.findViewById(R.id.captionTitle)
    private val text: TextView = root.findViewById(R.id.captionText)
    private val time: ProgressBar = root.findViewById(R.id.captionTime)

    private var then: Runnable? = null
    private var shownAtMs = 0L
    private var lastTickMs = 0L
    @Volatile private var readMs = 0L
    @Volatile private var lastSampleMs = 0L

    @Volatile
    var isShowing = false
        private set

    private val tick = object : Runnable {
        override fun run() {
            if (!isShowing) return
            val now = SystemClock.elapsedRealtime()
            // No camera samples (camera busy or off): count plain time, or the caption would never close.
            if (now - lastSampleMs > NO_CAMERA_MS) readMs += now - lastTickMs
            lastTickMs = now
            time.progress = ((readMs.coerceAtMost(READ_MS) * 1000L) / READ_MS).toInt()
            if (readMs >= READ_MS || now - shownAtMs >= MAX_MS) dismiss() else main.postDelayed(this, TICK_MS)
        }
    }

    init {
        activity.addContentView(root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.setOnClickListener { dismiss() }
    }

    /** Main thread. [next] runs when the caption closes by itself or by a tap, not when [cancel]led. */
    fun show(heading: String, said: String, next: Runnable?) {
        main.removeCallbacks(tick)
        then = next
        title.text = heading
        text.text = said.trim().replaceFirstChar { it.uppercase() }
        time.progress = 0
        val now = SystemClock.elapsedRealtime()
        shownAtMs = now
        lastTickMs = now
        readMs = 0L
        lastSampleMs = 0L
        isShowing = true
        presenter.setInputBlocked(BLOCKER, true)
        root.visibility = View.VISIBLE
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(FADE_MS).start()
        main.postDelayed(tick, TICK_MS)
    }

    /** Camera thread: reading time only runs while the face is seen with open eyes. */
    fun onEyeSample(faceVisible: Boolean, eyesClosed: Boolean, nowMs: Long) {
        if (!isShowing) return
        val previous = lastSampleMs
        lastSampleMs = nowMs
        if (!faceVisible || eyesClosed) return
        if (previous > 0L) readMs += (nowMs - previous).coerceIn(0L, MAX_SAMPLE_GAP_MS)
    }

    /** Main thread: closes and goes on to the reply. */
    fun dismiss() {
        if (!isShowing) return
        val next = then
        hide()
        next?.run()
    }

    /** Main thread: closes without going on (the call ended, the patient fell asleep). */
    fun cancel() {
        if (!isShowing) return
        hide()
    }

    private fun hide() {
        isShowing = false
        then = null
        main.removeCallbacks(tick)
        presenter.setInputBlocked(BLOCKER, false)
        root.animate().cancel()
        root.visibility = View.GONE
    }

    private companion object {
        const val BLOCKER = "caption"
        const val READ_MS = 6_000L
        const val MAX_MS = 30_000L
        const val TICK_MS = 100L
        const val FADE_MS = 180L
        const val NO_CAMERA_MS = 1_500L
        const val MAX_SAMPLE_GAP_MS = 250L
    }
}
