package com.demo.opencv.yesno

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.demo.opencv.ContractInterface
import com.demo.opencv.R

enum class Answer { YES, NO }

/**
 * A spoken yes or no. When the sentence said or typed to the patient in Type is a yes/no question
 * ([YesNoQuestion]), this screen takes over: the patient looks left for yes or right for no and
 * the phone says the answer, or looks up to go back to typing. Create one per Activity after
 * setContentView, feed it the gaze gestures, and close() it in onPause.
 */
class YesNoController(private val activity: AppCompatActivity, private val presenter: ContractInterface.Presenter) {

    private val main = Handler(Looper.getMainLooper())
    private val overlay = YesNoOverlay(activity, object : YesNoOverlay.Listener {
        override fun onWordTapped(answer: Answer) = accept(answer, "touch")
        override fun onBackTapped() = close()
    })
    private val backToClose = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = close()
    }
    private val closeTask = Runnable { close() }
    private val noAnswerTask = Runnable {
        answered = true
        overlay.showResult(null)
        main.postDelayed(closeTask, RESULT_MS)
    }
    private var openedAtMs = 0L
    private var answered = false
    private var chosen: Answer? = null
    private var currentQuestion: String = ""
    private var choice = Choice()
    private var onAnswer: AnswerListener? = null
    private var onDismiss: Runnable? = null

    /** Told the patient's answer, after it is spoken: phone it back, or go ahead with an SOS. */
    fun interface AnswerListener {
        fun onAnswer(answer: Answer)
    }

    /**
     * What the two sides say when they are not Yes and No (two people to call, End call / Stay), a line under
     * each, how long to wait, and whether the phone speaks the answer.
     */
    class Choice @JvmOverloads constructor(
        val yes: String? = null,
        val no: String? = null,
        val yesDetail: String? = null,
        val noDetail: String? = null,
        val back: String? = null,
        val timeoutMs: Long = NO_ANSWER_MS,
        val speakAnswer: Boolean = true,
    )

    @Volatile
    var isOpen = false
        private set

    init {
        activity.addContentView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        activity.onBackPressedDispatcher.addCallback(activity, backToClose)
    }

    /**
     * Main thread. [question] is shown between the two answers. A question that arrives while another is
     * open replaces it (a caregiver's question on a call matters more than an old one on screen).
     */
    @JvmOverloads
    fun open(question: String, listener: AnswerListener? = null) {
        if (isOpen && listener == null) return
        ask(question, Choice(), listener, null)
    }

    /**
     * Main thread. Like [open], with the sides described by [choice]. [dismissed] runs if the screen closes
     * without an answer: the patient looked up, nobody answered in time, or something more urgent replaced it.
     */
    fun ask(question: String, choice: Choice, listener: AnswerListener?, dismissed: Runnable?) {
        if (isOpen) close()
        currentQuestion = question
        this.choice = choice
        onAnswer = listener
        onDismiss = dismissed
        presenter.setGazeInputPaused(true) // the look that answers must not also type or pick a phrase
        answered = false
        chosen = null
        openedAtMs = SystemClock.elapsedRealtime()
        overlay.show(question, choice.yes, choice.no, choice.yesDetail, choice.noDetail, choice.back)
        backToClose.isEnabled = true
        isOpen = true
        main.postDelayed(noAnswerTask, choice.timeoutMs)
    }

    /** Main thread. */
    fun close() {
        if (!isOpen) return
        isOpen = false
        onAnswer = null
        val dismissed = onDismiss.takeIf { chosen == null }
        onDismiss = null
        main.removeCallbacks(closeTask)
        main.removeCallbacks(noAnswerTask)
        backToClose.isEnabled = false
        overlay.hide()
        presenter.setGazeInputPaused(false)
        try {
            dismissed?.run()
        } catch (e: Exception) {
            Log.w(TAG, "dismiss listener failed", e)
        }
    }

    /** Any thread. [gazeType] is DetectionOutput.gestureOutput: the same left and right the other screens select with. */
    fun onGesture(gazeType: Int) {
        if (!isOpen) return
        if (gazeType != GAZE_UP && gazeType !in LEFT && gazeType !in RIGHT) return
        val now = SystemClock.elapsedRealtime()
        main.post {
            // A look already under way when the screen opened belongs to whatever was on screen before.
            if (now - openedAtMs < SETTLE_MS) return@post
            when (gazeType) {
                GAZE_UP -> if (!answered) close()
                in LEFT -> accept(Answer.YES, "eyes")
                else -> accept(Answer.NO, "eyes")
            }
        }
    }

    private fun accept(answer: Answer, source: String) {
        if (!isOpen || answered) return
        answered = true
        chosen = answer
        Log.i(TAG, "answered $answer by $source")
        main.removeCallbacks(noAnswerTask)
        overlay.showResult(answer)
        if (choice.speakAnswer) {
            val custom = if (answer == Answer.YES) choice.yes else choice.no
            val sosConfirm = activity.getString(R.string.Bolna_SosConfirm)
            val caregiverConfirm = activity.getString(R.string.Bolna_CallCaregiverConfirm)
            val spokenText = when {
                custom != null -> custom
                currentQuestion.isNotBlank() && currentQuestion != sosConfirm && currentQuestion != caregiverConfirm ->
                    YesNoQuestion.buildContextualReply(currentQuestion, answer == Answer.YES)
                else -> activity.getString(if (answer == Answer.YES) R.string.YesNo_Yes else R.string.YesNo_No)
            }
            presenter.speakPatientText(spokenText)
        }
        val listener = onAnswer
        onAnswer = null
        try {
            if (listener != null) {
                listener.onAnswer(answer)
            } else if (com.demo.opencv.AI.BolnaManager.getInstance().hasPendingLiveTurn()) {
                com.demo.opencv.AI.BolnaManager.getInstance().completeLiveTurnYesNo(currentQuestion, answer == Answer.YES)
            }
        } catch (e: Exception) {
            Log.w(TAG, "answer listener failed", e)
        }
        main.postDelayed(closeTask, RESULT_MS)
    }

    companion object {
        private const val TAG = "YesNo"
        private const val RESULT_MS = 3_000L
        const val NO_ANSWER_MS = 45_000L
        private const val SETTLE_MS = 800L
        // Indices of GazeData's gaze types
        private const val GAZE_UP = 3
        private val LEFT = setOf(1, 6) // left, left-up
        private val RIGHT = setOf(2, 7) // right, right-up
    }
}
