package com.scrollsay.app.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.content.res.ResourcesCompat
import com.scrollsay.app.R
import com.scrollsay.app.core.Palette
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

data class HudModel(
    val title: String,
    val detail: String,
    /** True while the microphone is hot; draws moving bars. */
    val live: Boolean,
)

data class ShareBadge(val index: Int, val x: Float, val y: Float)

private data class ShareModel(
    val title: String = "",
    val hint: String = "",
    val heard: String = "",
    val badges: List<ShareBadge> = emptyList(),
    val progress: Float? = null,
    val countdown: String = "",
    val error: Boolean = false,
)

/**
 * Draws the listening pill and the numbered share overlay. All views are
 * non-touchable, so every tap still goes to the app underneath.
 */
object OverlayController {
    private var appContext: Context? = null
    private var windowManager: WindowManager? = null
    private var hudView: HudView? = null
    private var shareView: ShareOverlayView? = null
    private var shareModel = ShareModel()

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        windowManager = appContext?.getSystemService(WindowManager::class.java)
    }

    fun isAllowed(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun showHud(model: HudModel) {
        val context = appContext ?: return
        if (!isAllowed(context)) {
            hideHud()
            return
        }
        val wm = windowManager ?: return
        if (hudView == null) {
            val view = HudView(context)
            addOverlay(wm, view)?.let { hudView = view } ?: return
        }
        hudView?.setModel(model)
    }

    fun hideHud() {
        val view = hudView ?: return
        hudView = null
        removeOverlay(view)
    }

    fun showSharePrompt(
        title: String,
        hint: String,
        progress: Float? = null,
        countdown: String = "",
        error: Boolean = false,
        clearHeard: Boolean = true,
    ) {
        shareModel = shareModel.copy(
            title = title,
            hint = hint,
            heard = if (clearHeard) "" else shareModel.heard,
            progress = progress,
            countdown = countdown,
            error = error,
        )
        renderShare()
    }

    fun showShareBadges(badges: List<ShareBadge>) {
        shareModel = shareModel.copy(badges = badges)
        renderShare()
    }

    fun updateShareHeard(text: String) {
        shareModel = shareModel.copy(heard = text.trim())
        shareView?.setModel(shareModel)
    }

    fun updateShareProgress(progress: Float, countdown: String) {
        shareModel = shareModel.copy(progress = progress, countdown = countdown)
        shareView?.setModel(shareModel)
    }

    fun hideShare() {
        val view = shareView ?: return
        shareView = null
        shareModel = ShareModel()
        removeOverlay(view)
    }

    fun hideAll() {
        hideHud()
        hideShare()
    }

    private fun renderShare() {
        val context = appContext ?: return
        if (!isAllowed(context)) {
            hideShare()
            return
        }
        val wm = windowManager ?: return
        if (shareView == null) {
            val view = ShareOverlayView(context)
            addOverlay(wm, view)?.let { shareView = view } ?: return
        }
        shareView?.setModel(shareModel)
    }

    /** Returns the view on success, or null when the system refuses the window. */
    private fun addOverlay(wm: WindowManager, view: View): View? {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return try {
            wm.addView(view, params)
            view
        } catch (_: Exception) {
            null
        }
    }

    private fun removeOverlay(view: View) {
        runCatching { windowManager?.removeView(view) }
    }
}

private fun dp(context: Context, value: Float): Float =
    value * context.resources.displayMetrics.density

private fun sp(context: Context, value: Float): Float =
    value * context.resources.displayMetrics.scaledDensity

private fun statusBarHeight(context: Context): Int {
    val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
    return if (id > 0) context.resources.getDimensionPixelSize(id) else (24 * context.resources.displayMetrics.density).toInt()
}

private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var end = text.length
    while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) end--
    return text.substring(0, end).trimEnd() + "…"
}

private class HudView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val screenWidth = resources.displayMetrics.widthPixels
    private val topInset = statusBarHeight(context) + dp(context, 8f)
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.bowlby_one_regular) ?: Typeface.DEFAULT_BOLD
        textSize = sp(context, 12f)
        color = Palette.BUTTER
    }
    private val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.manrope_semibold) ?: Typeface.DEFAULT_BOLD
        textSize = sp(context, 12f)
        color = Palette.PAPER
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.INK }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 1.6f)
        color = Palette.BUTTER
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Palette.TOMATO
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.TOMATO }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(context, 3f)
    }
    private val tomatoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.TOMATO }

    private var phase = 0f
    private var model: HudModel? = null
    private val ticker = object : Runnable {
        override fun run() {
            phase += 0.32f
            if (phase > 2f * PI.toFloat()) phase -= 2f * PI.toFloat()
            invalidate()
            postDelayed(this, 70L)
        }
    }

    fun setModel(next: HudModel) {
        model = next
        invalidate()
        removeCallbacks(ticker)
        if (next.live && isAttachedToWindow) postDelayed(ticker, 70L)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (model?.live == true) postDelayed(ticker, 70L)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val current = model ?: return
        val title = current.title.uppercase()
        val detail = current.detail

        val padH = dp(context, 14f)
        val waveW = if (current.live) dp(context, 34f) else 0f
        val gap = if (current.live) dp(context, 10f) else 0f
        val dotReserve = if (current.live) dp(context, 16f) else 0f
        val maxContent = screenWidth - dp(context, 32f) - padH * 2 - waveW - gap - dotReserve
        val titleText = ellipsize(title, titlePaint, maxContent)
        val detailText = ellipsize(detail, detailPaint, maxContent)
        val textW = maxOf(titlePaint.measureText(titleText), detailPaint.measureText(detailText))
        val pillW = min(screenWidth - dp(context, 32f), padH * 2 + waveW + gap + textW)
        val pillH = if (detail.isBlank()) dp(context, 42f) else dp(context, 54f)
        val left = dp(context, 16f)
        val top = topInset
        val rect = RectF(left, top, left + pillW, top + pillH)

        // A soft, throbbing halo pulls the eye to the command hint without blocking taps.
        val pulse = 0.5f + 0.5f * sin(phase * 1.7f)
        val grow = dp(context, 1.5f + 4.5f * pulse)
        haloPaint.strokeWidth = dp(context, 1.2f + 1.8f * pulse)
        haloPaint.alpha = (45 + 125 * pulse).toInt()
        val halo = RectF(rect.left - grow, rect.top - grow, rect.right + grow, rect.bottom + grow)
        canvas.drawRoundRect(halo, dp(context, 27f) + grow, dp(context, 27f) + grow, haloPaint)

        canvas.drawRoundRect(rect, dp(context, 27f), dp(context, 27f), fillPaint)
        canvas.drawRoundRect(rect, dp(context, 27f), dp(context, 27f), borderPaint)

        if (current.live) {
            dotPaint.alpha = (105 + 150 * pulse).toInt()
            canvas.drawCircle(rect.right - dp(context, 13f), rect.top + dp(context, 12f), dp(context, 3.4f + 1.1f * pulse), dotPaint)
        }

        var textLeft = left + padH
        if (current.live) {
            val cy = top + pillH / 2f
            val startX = textLeft + dp(context, 2f)
            for (i in 0 until 5) {
                val h = dp(context, 3f) + dp(context, 8f) * (0.5f + 0.5f * sin(phase + i * 1.15f))
                barPaint.color = if (i == 2) Palette.TOMATO else Palette.BUTTER
                val x = startX + dp(context, 3f) + i * dp(context, 6f)
                canvas.drawLine(x, cy - h / 2f, x, cy + h / 2f, barPaint)
            }
            textLeft += waveW + gap
        }

        val baseCenter = top + pillH / 2f
        if (detailText.isBlank()) {
            canvas.drawText(titleText, textLeft, baseCenter - (titlePaint.ascent() + titlePaint.descent()) / 2f, titlePaint)
        } else {
            canvas.drawText(titleText, textLeft, top + dp(context, 22f), titlePaint)
            canvas.drawText(detailText, textLeft, top + dp(context, 40f), detailPaint)
        }
    }
}

private class ShareOverlayView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val screenWidth = resources.displayMetrics.widthPixels
    private val topInset = statusBarHeight(context) + dp(context, 6f)
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.INK }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 1.8f)
        color = Palette.BUTTER
    }
    private val errorBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 1.8f)
        color = Palette.TOMATO
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFF8E3 }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.TOMATO }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.bowlby_one_regular) ?: Typeface.DEFAULT_BOLD
        textSize = sp(context, 16f)
        color = Palette.BUTTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.manrope_semibold) ?: Typeface.DEFAULT_BOLD
        textSize = sp(context, 12.5f)
        color = Palette.PAPER
    }
    private val heardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.manrope_extrabold) ?: Typeface.DEFAULT_BOLD
        textSize = sp(context, 13f)
        color = Palette.MINT
    }
    private val countdownPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.manrope_extrabold) ?: Typeface.DEFAULT_BOLD
        textSize = sp(context, 12f)
        textAlign = Paint.Align.RIGHT
        color = Palette.BUTTER
    }
    private val badgeOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.INK }
    private val badgeInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.BUTTER }
    private val badgePulse = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 2.5f)
        color = Palette.TOMATO
    }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.bowlby_one_regular) ?: Typeface.DEFAULT_BOLD
        textSize = sp(context, 16f)
        textAlign = Paint.Align.CENTER
        color = Palette.INK
    }

    private var model = ShareModel()
    private var phase = 0f
    private val ticker = object : Runnable {
        override fun run() {
            phase += 0.18f
            if (phase > 2f * PI.toFloat()) phase -= 2f * PI.toFloat()
            invalidate()
            postDelayed(this, 70L)
        }
    }

    fun setModel(next: ShareModel) {
        model = next
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(ticker, 70L)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val m = model
        if (m.title.isNotBlank() || m.hint.isNotBlank() || m.heard.isNotBlank()) {
            drawPrompt(canvas, m)
        }
        drawBadges(canvas, m.badges)
    }

    private fun drawPrompt(canvas: Canvas, m: ShareModel) {
        val margin = dp(context, 14f)
        val pad = dp(context, 16f)
        val maxTextW = screenWidth - margin * 2 - pad * 2
        val title = ellipsize(m.title.uppercase(), titlePaint, maxTextW)
        val hint = ellipsize(m.hint, hintPaint, maxTextW)
        val heard = if (m.heard.isBlank()) "" else ellipsize("“${m.heard}”", heardPaint, maxTextW)
        val hasProgress = m.progress != null

        var h = pad + dp(context, 22f)
        if (m.hint.isNotBlank()) h += dp(context, 19f)
        if (heard.isNotBlank()) h += dp(context, 21f)
        if (hasProgress) h += dp(context, 17f)
        h += pad - dp(context, 4f)

        val left = margin
        val top = topInset
        val right = screenWidth - margin
        val bottom = top + h
        val card = RectF(left, top, right, bottom)
        canvas.drawRoundRect(card, dp(context, 20f), dp(context, 20f), cardPaint)
        canvas.drawRoundRect(card, dp(context, 20f), dp(context, 20f), if (m.error) errorBorderPaint else borderPaint)

        var baseline = top + pad + dp(context, 14f)
        canvas.drawText(title, left + pad, baseline, titlePaint)
        if (m.hint.isNotBlank()) {
            baseline += dp(context, 19f)
            canvas.drawText(hint, left + pad, baseline, hintPaint)
        }
        if (m.heard.isNotBlank()) {
            baseline += dp(context, 20f)
            canvas.drawText(heard, left + pad, baseline, heardPaint)
        }
        if (hasProgress) {
            val progress = (m.progress ?: 0f).coerceIn(0f, 1f)
            val barTop = bottom - dp(context, 16f)
            val barLeft = left + pad
            val barRight = right - pad
            if (m.countdown.isNotBlank()) {
                canvas.drawText(m.countdown, barRight, barTop - dp(context, 4f), countdownPaint)
            }
            val track = RectF(barLeft, barTop, barRight, barTop + dp(context, 5f))
            canvas.drawRoundRect(track, dp(context, 3f), dp(context, 3f), trackPaint)
            val fill = RectF(barLeft, barTop, barLeft + (barRight - barLeft) * progress, barTop + dp(context, 5f))
            canvas.drawRoundRect(fill, dp(context, 3f), dp(context, 3f), progressPaint)
        }
    }

    private fun drawBadges(canvas: Canvas, badges: List<ShareBadge>) {
        val outer = dp(context, 22f)
        val inner = dp(context, 18f)
        val pulse = dp(context, 25f) + dp(context, 2.5f) * (0.5f + 0.5f * sin(phase * 2f))
        for (badge in badges) {
            badgePulse.alpha = (110 + 90 * (0.5f + 0.5f * sin(phase * 2f))).toInt()
            canvas.drawCircle(badge.x, badge.y, pulse, badgePulse)
            canvas.drawCircle(badge.x, badge.y, outer, badgeOuter)
            canvas.drawCircle(badge.x, badge.y, inner, badgeInner)
            val text = badge.index.toString()
            val baseline = badge.y - (badgeText.ascent() + badgeText.descent()) / 2f
            canvas.drawText(text, badge.x, baseline, badgeText)
        }
    }
}
