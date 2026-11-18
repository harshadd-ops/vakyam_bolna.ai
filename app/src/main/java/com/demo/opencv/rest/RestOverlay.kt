package com.demo.opencv.rest

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.res.ResourcesCompat
import com.demo.opencv.R
import kotlin.math.min

/**
 * Covers the app while the patient rests: a near-black screen with a dim warm frame, so the camera can still see
 * the face to notice waking without lighting up the room. When the eyes have been open a while it asks for a
 * deliberate look up before anything can be selected again. A tap (by a caregiver) wakes it at once.
 */
@SuppressLint("ViewConstructor")
class RestOverlay(context: Context, private val onTapped: () -> Unit) : View(context) {

    enum class Look { RESTING, WAKING }

    private var look = Look.RESTING
    private var since = ""

    private val font: Typeface = ResourcesCompat.getFont(context, R.font.inter_medium)
        ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = font }
    private val note = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = font }
    private val edge = Paint()
    private val lookUp = AppCompatResources.getDrawable(context, R.drawable.ic_gaze_up)

    init {
        isClickable = true // nothing underneath is pressed by a hand resting on the screen
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun showResting(sinceLabel: String) {
        look = Look.RESTING
        since = sinceLabel
        contentDescription = context.getString(R.string.Rest_Title)
        visibility = VISIBLE
        invalidate()
    }

    fun showWaking() {
        look = Look.WAKING
        contentDescription = context.getString(R.string.Rest_WelcomeBack)
        visibility = VISIBLE
        invalidate()
    }

    fun hide() {
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawColor(BACKGROUND)
        drawWarmFrame(canvas, w, h)

        val cx = w / 2f
        if (look == Look.RESTING) {
            title.color = REST_INK
            title.textSize = sp(24f)
            canvas.drawText(context.getString(R.string.Rest_Title), cx, h / 2f - dp(6f), title)
            note.color = REST_NOTE
            note.textSize = sp(15f)
            val line = if (since.isEmpty()) context.getString(R.string.Rest_TapToWake)
            else context.getString(R.string.Rest_SinceTapToWake, since)
            canvas.drawText(line, cx, h / 2f + dp(26f), note)
            return
        }

        val icon = dp(72f)
        val top = h / 2f - dp(96f)
        lookUp?.let {
            it.setBounds((cx - icon / 2f).toInt(), top.toInt(), (cx + icon / 2f).toInt(), (top + icon).toInt())
            it.draw(canvas)
        }
        title.color = WAKE_INK
        title.textSize = sp(36f)
        canvas.drawText(context.getString(R.string.Rest_WelcomeBack), cx, top + icon + dp(56f), title)
        note.color = WAKE_NOTE
        note.textSize = sp(22f)
        canvas.drawText(context.getString(R.string.Rest_LookUpToContinue), cx, top + icon + dp(96f), note)
    }

    private fun drawWarmFrame(canvas: Canvas, w: Float, h: Float) {
        val band = min(w, h) * 0.10f
        edge.shader = LinearGradient(0f, 0f, 0f, band, WARM, WARM and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, band, edge)
        edge.shader = LinearGradient(0f, h, 0f, h - band, WARM, WARM and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, h - band, w, h, edge)
        edge.shader = LinearGradient(0f, 0f, band, 0f, WARM, WARM and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, band, h, edge)
        edge.shader = LinearGradient(w, 0f, w - band, 0f, WARM, WARM and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(w - band, 0f, w, h, edge)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) onTapped()
        return true
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private companion object {
        const val BACKGROUND = 0xFF060607.toInt()
        const val WARM = 0x8CFFA552.toInt() // amber, no blue light at night
        const val REST_INK = 0xFF7C7C84.toInt()
        const val REST_NOTE = 0xFF55555C.toInt()
        const val WAKE_INK = 0xFFF2F2F4.toInt()
        const val WAKE_NOTE = 0xFFB9B9C0.toInt()
    }
}
