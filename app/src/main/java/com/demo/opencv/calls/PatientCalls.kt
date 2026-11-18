package com.demo.opencv.calls

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import com.demo.opencv.AI.BolnaCatalog
import com.demo.opencv.AI.BolnaManager
import com.demo.opencv.AI.BolnaPayloads
import com.demo.opencv.AI.BolnaPayloads.CallKind
import com.demo.opencv.AI.GemmaManager
import com.demo.opencv.AI.HelpStatus
import com.demo.opencv.ContractInterface
import com.demo.opencv.R
import com.demo.opencv.UserDataManager
import com.demo.opencv.other.SpeechService
import com.demo.opencv.yesno.Answer
import com.demo.opencv.yesno.YesNoController
import com.demo.opencv.yesno.YesNoQuestion

/**
 * Calls the patient places by eye, through Bolna.
 *
 * - Talk (Home, look up): choose who on the Yes/No screen, then a call screen. Bolna stays on the line;
 *   what the other person says comes up in large text, then as a Yes/No screen or the Talk keyboard,
 *   and the reply is spoken back to them. Look up on the call screen to end the call.
 * - Help (Quick chat pain, cold, bathroom...): "Call Priya about this?" Bolna tells Priya, asks when she
 *   can come, and the answer goes on Home. Emergencies use the SOS call.
 *
 * Failures say what happened in plain words, aloud, and offer the other contact where that could help.
 * Create after setContentView and before the rest screen, which must cover the call screen.
 */
class PatientCalls(
    private val activity: AppCompatActivity,
    private val presenter: ContractInterface.Presenter,
    private val yesNo: YesNoController,
    private val host: Host,
) {

    interface Host {
        /** Talk, with what the caller said as its context, for a reply that is not yes or no. */
        fun openTalkForReply(said: String)
        fun goHome()
        /** A short message where the patient will see it when no call screen is up. */
        fun showNotice(text: String, urgent: Boolean)
        fun currentMode(): String?
        fun isResting(): Boolean
    }

    private enum class Role { CAREGIVER, FAMILY }

    private data class Contact(val role: Role, val name: String, val number: String?, val named: Boolean)

    private class Session(val kind: CallKind, val contact: Contact, val other: Contact?, val sentence: String) {
        var connectedAtMs = 0L
        var endedByPatient = false
        var finished = false
        var noticeShown = false
        var etaReported = false
        var wantOther = false
    }

    private val main = Handler(Looper.getMainLooper())
    private val screen = CallScreen(activity) { confirmEnd() }
    val caption = CaptionController(activity, presenter)
    private val bolna get() = BolnaManager.getInstance()
    private val app get() = activity.application as UserDataManager

    private var session: Session? = null
    private var lastAlert: Session? = null
    private var overdueAsked: HelpStatus.State? = null
    private var screenShownAtMs = 0L
    @Volatile private var screenShowing = false

    private val listener = BolnaManager.Listener { onUpdate(it) }

    private val clock = object : Runnable {
        override fun run() {
            val s = session
            if (s != null && s.kind == CallKind.CONVERSATION && s.connectedAtMs > 0L && !s.finished) {
                screen.setStatus(str(R.string.Call_Connected, s.contact.name) + " · " + elapsed(s.connectedAtMs))
                main.postDelayed(this, 1_000L)
            }
        }
    }

    private val helpCheck = object : Runnable {
        override fun run() {
            checkOverdue()
            main.postDelayed(this, HELP_CHECK_MS)
        }
    }

    init {
        bolna.addListener(listener)
    }

    fun onResume() {
        main.removeCallbacks(helpCheck)
        main.postDelayed(helpCheck, HELP_CHECK_MS)
    }

    fun onPause() {
        main.removeCallbacks(helpCheck)
        caption.cancel()
    }

    fun release() {
        bolna.removeListener(listener)
        main.removeCallbacksAndMessages(null)
    }

    /** Whether the call bar should stay out of the way: the call screen shows this call. */
    fun ownsCall(update: BolnaManager.CallUpdate): Boolean =
        !update.inbound && (update.kind == CallKind.CONVERSATION || update.downgraded)

    // ---------------------------------------------------------------- eyes

    /** Camera thread. [gesture] is DetectionOutput.gestureOutput. */
    fun onGesture(gesture: Int) {
        if (!screenShowing || gesture != GAZE_UP) return
        val now = SystemClock.elapsedRealtime()
        main.post {
            if (!screen.isShowing || yesNo.isOpen || caption.isShowing) return@post
            if (now - screenShownAtMs < SETTLE_MS) return@post // a look already under way belongs to the screen before
            confirmEnd()
        }
    }

    /** Main thread: where the patient is looking, for the end target's highlight. */
    fun setAim(aim: Int) {
        if (screenShowing) screen.setAimedAtEnd(aim == GAZE_UP && !yesNo.isOpen)
    }

    // ---------------------------------------------------------------- talk calls

    /** Home, look up. */
    fun openChooser() {
        val current = session
        if (current != null && current.kind == CallKind.CONVERSATION && !current.finished) {
            showScreen()
            return
        }
        if (bolna.isCallActive()) {
            say(str(R.string.Call_AlreadyOn), notice = true)
            return
        }
        val config = BolnaManager.AppStore(app).load()
        val people = contacts(config)
        if (config.missingForCall() != null || people.isEmpty()) {
            say(str(R.string.Call_NotSetUp), notice = true)
            return
        }
        if (people.size == 1) {
            val only = people[0]
            yesNo.ask(str(R.string.Call_AskOne, only.name),
                YesNoController.Choice(timeoutMs = CHOOSE_MS, speakAnswer = false),
                { if (it == Answer.YES) startConversation(only, null) }, null)
            return
        }
        val (left, right) = people
        yesNo.ask(str(R.string.Call_ChooseTitle),
            YesNoController.Choice(
                yes = left.name, no = right.name,
                yesDetail = roleLine(left), noDetail = roleLine(right),
                back = str(R.string.Call_Back), timeoutMs = CHOOSE_MS, speakAnswer = false,
            ),
            { if (it == Answer.YES) startConversation(left, right) else startConversation(right, left) }, null)
    }

    private fun startConversation(contact: Contact, other: Contact?) {
        val config = BolnaManager.AppStore(app).load()
        val s = Session(CallKind.CONVERSATION, contact, other, BolnaCatalog.talkRequest(config.callLanguage, config.patientName))
        session = s
        screen.reset(contact.name, str(R.string.Call_Waiting, contact.name))
        screen.setStatus(str(R.string.Call_Placing, contact.name))
        showScreen()
        say(str(R.string.Call_Placing, contact.name))
        bolna.placePatientCall(activity, CallKind.CONVERSATION, s.sentence, contact.number) { result -> onRefused(s, result) }
    }

    /** Main thread: the call never started (another call is on). Failures that reach Bolna arrive as updates. */
    private fun onRefused(s: Session, result: BolnaManager.BolnaCallResult) {
        if (result.status != BolnaManager.STATUS_ALREADY_ON || session !== s) return
        session = null
        closeScreen()
        say(str(R.string.Call_AlreadyOn), notice = true)
    }

    private fun confirmEnd() {
        val s = session
        if (s == null || s.finished) {
            closeScreen()
            host.goHome()
            return
        }
        yesNo.ask(str(R.string.Call_EndConfirm),
            YesNoController.Choice(yes = str(R.string.Call_EndYes), no = str(R.string.Call_EndNo), timeoutMs = END_ASK_MS, speakAnswer = false),
            { if (it == Answer.YES) endByPatient(s) }, null)
    }

    private fun endByPatient(s: Session) {
        if (s.finished) return
        s.endedByPatient = true
        caption.cancel()
        screen.setEnded(str(R.string.Call_Ending))
        say(str(R.string.Call_Ending))
        bolna.endCallByPatient(activity) { outcome -> Log.i(TAG, "end call: ${outcome.message}") }
        // A connected call closes when the agent next hears from the app; the patient does not wait for it.
        main.postDelayed({
            if (screen.isShowing && (session == null || session === s)) {
                closeScreen()
                host.goHome()
            }
        }, ENDED_LINGER_MS)
    }

    // ---------------------------------------------------------------- help calls

    /** Quick chat, a phrase from [DistressPhrases]: offer to call someone about it. */
    fun onDistress(category: Int, index: Int) {
        val phrase = DistressPhrases.find(category, index) ?: return
        if (host.isResting() || session != null || bolna.isCallActive()) return
        val config = BolnaManager.AppStore(app).load()
        val missing = config.missingForCall()
        val people = contacts(config)
        if (missing != null || people.isEmpty()) {
            if (phrase.sos) host.showNotice(activity.getString(R.string.Bolna_SosNotSetUp, missing ?: "phone number"), true)
            return
        }
        val first = people[0]
        val other = people.getOrNull(1)
        val sentence = DistressPhrases.sentence(phrase, config.callLanguage, config.patientName)
        if (phrase.sos) {
            yesNo.ask(str(R.string.Bolna_SosConfirm), YesNoController.Choice(timeoutMs = SOS_ASK_MS),
                { if (it == Answer.YES) startAlert(first, other, sentence, sos = true) }, null)
        } else {
            yesNo.ask(str(R.string.Distress_AskCall, first.name),
                YesNoController.Choice(timeoutMs = DISTRESS_ASK_MS, speakAnswer = false),
                { if (it == Answer.YES) startAlert(first, other, sentence, sos = false) }, null)
        }
    }

    private fun startAlert(contact: Contact, other: Contact?, sentence: String, sos: Boolean) {
        val kind = if (sos) CallKind.SOS else CallKind.ALERT
        val s = Session(kind, contact, other, sentence)
        session = s
        lastAlert = s
        overdueAsked = null
        HelpStatus.calling(contact.name, sentence, System.currentTimeMillis())
        say(str(R.string.Help_Calling, contact.name))
        bolna.placePatientCall(activity, kind, sentence, contact.number) { result ->
            if (result.status == BolnaManager.STATUS_ALREADY_ON && session === s) {
                session = null
                HelpStatus.clear()
                say(str(R.string.Call_AlreadyOn), notice = true)
            }
        }
    }

    private fun reportEta(s: Session, coming: Boolean?, minutes: Int?) {
        if (s.etaReported) return
        s.etaReported = true
        val name = s.contact.name
        val now = System.currentTimeMillis()
        if (coming == false) {
            HelpStatus.notComing(name, now)
            say(str(R.string.Help_NotComing, name), alert = true)
            s.wantOther = true
        } else {
            HelpStatus.coming(name, minutes, now)
            say(if (minutes == null || minutes == 0) str(R.string.Help_ComingSpoken, name)
                else str(R.string.Help_ComingInSpoken, name, minutes))
        }
        if (host.currentMode() == "QuickChat" && !yesNo.isOpen) host.goHome() // the answer stays on Home
    }

    private fun checkOverdue() {
        val state = HelpStatus.current ?: return
        if (state === overdueAsked || !state.isOverdue(System.currentTimeMillis())) return
        if (session != null || yesNo.isOpen || caption.isShowing || host.isResting()) return
        val last = lastAlert ?: return
        overdueAsked = state
        val question = str(R.string.Help_Overdue, state.name)
        say(question)
        yesNo.ask(question, YesNoController.Choice(timeoutMs = OFFER_MS, speakAnswer = false),
            { if (it == Answer.YES) startAlert(last.contact, last.other, state.sentence.ifBlank { last.sentence }, last.kind == CallKind.SOS) },
            null)
    }

    // ---------------------------------------------------------------- call updates

    private fun onUpdate(u: BolnaManager.CallUpdate) {
        if (activity.isFinishing || activity.isDestroyed) return
        val question = u.liveQuestionForPatient?.trim()
        if (!question.isNullOrEmpty()) {
            onLiveTurn(u, question)
            return
        }
        val s = session ?: return
        if (u.inbound) return
        if (u.etaMinutes != null || u.coming != null) reportEta(s, u.coming, u.etaMinutes)
        val reply = u.reply
        if (reply != null && u.phase.live) { // the patient's reply went out on the live call
            if (s.kind == CallKind.CONVERSATION) {
                screen.setReply(reply)
                showScreen()
            }
            return
        }
        if (u.downgraded && !s.noticeShown && s.kind == CallKind.CONVERSATION) {
            s.noticeShown = true
            val text = str(R.string.Call_NoLiveBridge, s.contact.name)
            screen.setNotice(text)
            say(text)
        }
        when (u.phase) {
            BolnaManager.Phase.DIALING, BolnaManager.Phase.QUEUED -> status(s, str(R.string.Call_Placing, s.contact.name))
            BolnaManager.Phase.RINGING -> status(s, str(R.string.Call_Ringing, s.contact.name))
            BolnaManager.Phase.IN_PROGRESS -> if (s.connectedAtMs == 0L) {
                s.connectedAtMs = SystemClock.elapsedRealtime()
                main.removeCallbacks(clock)
                main.post(clock)
            }
            BolnaManager.Phase.WRAPPING_UP -> status(s, str(R.string.Call_Ended))
            BolnaManager.Phase.COMPLETED -> onFinished(s, u, ok = true)
            BolnaManager.Phase.FAILED -> onFinished(s, u, ok = false)
        }
    }

    private fun status(s: Session, text: String) {
        if (s.kind == CallKind.CONVERSATION && !s.endedByPatient) screen.setStatus(text)
    }

    private fun onFinished(s: Session, u: BolnaManager.CallUpdate, ok: Boolean) {
        if (s.finished) return
        s.finished = true
        if (session === s) session = null
        main.removeCallbacks(clock)
        val name = s.contact.name
        if (s.kind == CallKind.CONVERSATION) {
            caption.cancel()
            val text = if (ok || s.endedByPatient) str(R.string.Call_Ended) else failureText(u.status, name)
            if (!s.endedByPatient) {
                say(text, alert = !ok)
                screen.setEnded(text)
                showScreen()
            }
            main.postDelayed({
                if (session == null && screen.isShowing) {
                    closeScreen()
                    if (ok) host.goHome()
                }
            }, ENDED_LINGER_MS)
            if (!ok && !s.endedByPatient) offerOther(s, u.status)
            return
        }
        if (ok) {
            if (!s.etaReported) {
                if (u.coming != null || u.etaMinutes != null) reportEta(s, u.coming, u.etaMinutes)
                else {
                    HelpStatus.clear()
                    u.reply?.let { say(it) }
                }
            }
            if (s.wantOther) offerOther(s, null)
        } else {
            if (HelpStatus.current?.phase == HelpStatus.Phase.CALLING) HelpStatus.clear()
            val text = failureText(u.status, name)
            say(text, alert = true, notice = true)
            if (s.kind != CallKind.SOS) offerOther(s, u.status) // an SOS already rang the family itself
        }
    }

    private fun failureText(status: String?, name: String): String = when (status) {
        "no-answer" -> str(R.string.Call_NoAnswer, name)
        "busy" -> str(R.string.Call_Busy, name)
        BolnaManager.STATUS_NETWORK -> str(R.string.Call_NoInternet)
        BolnaManager.STATUS_UNCONFIGURED -> str(R.string.Call_NotSetUp)
        else -> str(R.string.Call_Failed)
    }

    /** After a missed call or a "can't come", ask about the other contact. Nothing happens without a yes. */
    private fun offerOther(s: Session, status: String?) {
        val other = s.other ?: return
        if (status != null && status !in RETRY_WITH_OTHER) return
        main.postDelayed({
            if (session != null || yesNo.isOpen || host.isResting() || activity.isFinishing) return@postDelayed
            yesNo.ask(str(R.string.Call_TryOther, other.name),
                YesNoController.Choice(timeoutMs = OFFER_MS, speakAnswer = false),
                {
                    if (it != Answer.YES) return@ask
                    if (s.kind == CallKind.CONVERSATION) startConversation(other, s.contact)
                    else startAlert(other, s.contact, s.sentence, s.kind == CallKind.SOS)
                }, null)
        }, OFFER_DELAY_MS)
    }

    // ---------------------------------------------------------------- what the other person said

    private fun onLiveTurn(u: BolnaManager.CallUpdate, said: String) {
        val s = session
        val who = u.listenerName ?: s?.contact?.name
        val heading = if (who.isNullOrBlank()) str(R.string.Caption_Heard) else str(R.string.Call_TheySaid, who)
        if (s != null && s.kind == CallKind.CONVERSATION) screen.setHeard(heading, said)
        hideScreen() // the reply screens need the whole display; the call screen comes back after the reply
        if (yesNo.isOpen) yesNo.close()
        presenter.speakCaregiverMessage(said)
        val yesNoQuestion = YesNoQuestion.isLiveYesNo(said, u.liveQuestionType)
        if (!yesNoQuestion) host.openTalkForReply(said) // ready behind the caption, words suggested for the answer
        caption.show(heading, said) {
            if (!bolna.hasPendingLiveTurn()) {
                restoreScreen()
                return@show
            }
            if (yesNoQuestion) {
                askLiveYesNo(said)
            } else if (!YesNoQuestion.hasOpenQuestionWordOrChoice(said)) {
                GemmaManager.getInstance().checkYesNoQuestion(said) { isYesNo ->
                    if (isYesNo) main.post { if (bolna.hasPendingLiveTurn() && !yesNo.isOpen) askLiveYesNo(said) }
                }
            }
        }
    }

    private fun askLiveYesNo(question: String) {
        yesNo.ask(question, YesNoController.Choice(), { bolna.completeLiveTurnYesNo(question, it == Answer.YES) }) {
            restoreScreen()
        }
    }

    // ---------------------------------------------------------------- rest

    fun onRestStarted() {
        bolna.setPatientResting(true)
        caption.cancel()
    }

    fun onAwake() {
        bolna.setPatientResting(false)
        val s = session
        if (screen.isShowing && (s == null || s.finished)) closeScreen()
    }

    // ---------------------------------------------------------------- screen and voice

    private fun showScreen() {
        if (!screen.isShowing) screenShownAtMs = SystemClock.elapsedRealtime()
        screen.show()
        screenShowing = true
        presenter.setInputBlocked(BLOCKER, true)
    }

    private fun restoreScreen() {
        val s = session ?: return
        if (s.kind == CallKind.CONVERSATION && !s.finished && !caption.isShowing) showScreen()
    }

    private fun hideScreen() {
        screen.hide()
        screenShowing = false
        presenter.setInputBlocked(BLOCKER, false)
    }

    private fun closeScreen() {
        hideScreen()
        main.removeCallbacks(clock)
    }

    private fun say(text: String, alert: Boolean = false, notice: Boolean = false) {
        SpeechService.get(activity).speak(text, null, if (alert) SpeechService.Priority.ALERT else SpeechService.Priority.NORMAL)
        if (notice) host.showNotice(text, alert)
    }

    private fun contacts(config: BolnaManager.Config): List<Contact> {
        val list = ArrayList<Contact>(2)
        val caregiver = BolnaPayloads.normalizePhoneE164(config.caregiverPhone)
        val family = BolnaPayloads.normalizePhoneE164(config.emergencyPhone)
        if (caregiver.isNotEmpty() || config.demoMode) {
            val name = config.caregiverName.trim()
            list += Contact(Role.CAREGIVER, name.ifEmpty { str(R.string.Call_DefaultCaregiver) }, caregiver.ifEmpty { null }, name.isNotEmpty())
        }
        if (family.isNotEmpty() && family != caregiver) {
            val name = config.emergencyName.trim()
            list += Contact(Role.FAMILY, name.ifEmpty { str(R.string.Call_DefaultFamily) }, family, name.isNotEmpty())
        }
        return list
    }

    /** "Caregiver" under a name; nothing when the name already is the role. */
    private fun roleLine(c: Contact): String? = if (!c.named) null
        else str(if (c.role == Role.CAREGIVER) R.string.Call_DefaultCaregiver else R.string.Call_DefaultFamily)

    private fun elapsed(sinceMs: Long): String {
        val seconds = ((SystemClock.elapsedRealtime() - sinceMs) / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    private fun str(id: Int, vararg args: Any): String = activity.getString(id, *args)

    private companion object {
        const val TAG = "PatientCalls"
        const val BLOCKER = "call"
        const val GAZE_UP = 3
        const val SETTLE_MS = 800L
        const val CHOOSE_MS = 30_000L
        const val END_ASK_MS = 15_000L
        const val DISTRESS_ASK_MS = 10_000L
        const val SOS_ASK_MS = 20_000L
        const val OFFER_MS = 20_000L
        const val OFFER_DELAY_MS = 3_500L
        const val ENDED_LINGER_MS = 3_000L
        const val HELP_CHECK_MS = 30_000L
        val RETRY_WITH_OTHER = setOf("no-answer", "busy", "failed", "error", "canceled", "cancelled")
    }
}
