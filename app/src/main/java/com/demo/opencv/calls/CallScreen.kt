package com.demo.opencv.calls

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.demo.opencv.R

/** The full-screen view of a call the patient placed. [PatientCalls] decides what it says. */
internal class CallScreen(activity: AppCompatActivity, onEndTapped: () -> Unit) {

    private val root: View = LayoutInflater.from(activity).inflate(R.layout.call_screen, null)
    private val endTarget: View = root.findViewById(R.id.callEndTarget)
    private val endLabel: TextView = root.findViewById(R.id.callEndLabel)
    private val initial: TextView = root.findViewById(R.id.callInitial)
    private val name: TextView = root.findViewById(R.id.callName)
    private val status: TextView = root.findViewById(R.id.callStatus)
    private val lastCard: View = root.findViewById(R.id.callLastCard)
    private val lastLabel: TextView = root.findViewById(R.id.callLastLabel)
    private val lastText: TextView = root.findViewById(R.id.callLastText)
    private val replyLabel: View = root.findViewById(R.id.callReplyLabel)
    private val replyText: TextView = root.findViewById(R.id.callReplyText)
    private val notice: TextView = root.findViewById(R.id.callNotice)

    val isShowing: Boolean get() = root.visibility == View.VISIBLE

    init {
        activity.addContentView(root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        endTarget.setOnClickListener { onEndTapped() }
    }

    /** A new call to [person]: everything from the last one is cleared. */
    fun reset(person: String, waiting: String) {
        name.text = person
        initial.text = person.trim().firstOrNull()?.uppercaseChar()?.toString() ?: ""
        status.text = ""
        lastLabel.text = ""
        lastText.text = waiting
        lastText.alpha = 0.7f
        replyLabel.visibility = View.GONE
        replyText.visibility = View.GONE
        notice.visibility = View.GONE
        endTarget.isEnabled = true
        endTarget.isActivated = false
        endLabel.alpha = 1f
        lastCard.visibility = View.VISIBLE
    }

    fun setStatus(text: String) {
        status.text = text
    }

    fun setHeard(label: String, said: String) {
        lastLabel.text = label
        lastText.text = said
        lastText.alpha = 1f
        replyLabel.visibility = View.GONE
        replyText.visibility = View.GONE
    }

    fun setReply(said: String) {
        replyText.text = said
        replyLabel.visibility = View.VISIBLE
        replyText.visibility = View.VISIBLE
    }

    fun setNotice(text: String?) {
        notice.text = text
        notice.visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    /** The end target fills with the looking colour while the patient looks up. */
    fun setAimedAtEnd(aimed: Boolean) {
        if (endTarget.isActivated == aimed) return
        endTarget.isActivated = aimed
        endLabel.setTextColor(ContextCompat.getColor(endLabel.context, if (aimed) R.color.vk_on_select else R.color.vk_ink))
    }

    fun setEnded(text: String) {
        status.text = text
        setAimedAtEnd(false)
        endTarget.isEnabled = false
        endLabel.alpha = 0.5f
    }

    fun show() {
        if (isShowing) return
        root.visibility = View.VISIBLE
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(FADE_MS).start()
    }

    fun hide() {
        root.animate().cancel()
        root.visibility = View.GONE
    }

    private companion object {
        const val FADE_MS = 200L
    }
}
