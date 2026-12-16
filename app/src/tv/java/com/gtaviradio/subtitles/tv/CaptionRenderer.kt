package com.gtaviradio.subtitles.tv

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

internal class CaptionRenderer(private val context: AccessibilityService) {
    enum class IndicatorState { LISTENING, LOCKED, ALERT }

    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val expire = Runnable { clear() }
    private val expirePolice = Runnable { clearPolice() }
    private var testActive = false
    private val expireTest = Runnable {
        testActive = false
        clear()
        clearPolice()
        if (!TvSubtitleService.running) {
            hideIndicator()
        } else {
            setIndicatorState(IndicatorState.LISTENING)
        }
    }
    private var view: CaptionView? = null
    private var policeView: PoliceRadioView? = null
    private var indicator: EsIndicatorView? = null
    private var indicatorState = IndicatorState.LISTENING

    fun showIndicator() {
        if (indicator != null) return
        val display = context.resources.displayMetrics
        val scale = CaptionGeometry.scaleFor(display)
        val badge = EsIndicatorView(context, scale).apply { setState(indicatorState) }
        windows.addView(badge, indicatorWindowParameters(scale))
        indicator = badge
    }

    fun setIndicatorState(state: IndicatorState) {
        if (indicatorState == state) return
        indicatorState = state
        indicator?.setState(state)
    }

    fun hideIndicator() {
        val badge = indicator ?: return
        indicator = null
        if (badge.isAttachedToWindow) windows.removeViewImmediate(badge)
    }

    fun show(caption: TvCaption, durationMs: Long? = null) {
        main.removeCallbacks(expire)
        if (caption.text.isBlank()) {
            clear()
            return
        }
        val appearance = CaptionAppearance.read(context)
        val geometry = CaptionGeometry(context.resources.displayMetrics, appearance)
        val window = windowParameters(geometry.width, geometry.height, geometry.margin, geometry.topAligned)
        val existing = view
        if (existing == null) {
            val subtitle = CaptionView(context)
            windows.addView(subtitle, window)
            view = subtitle
        } else {
            windows.updateViewLayout(existing, window)
        }
        view?.setCaption(caption, appearance, geometry.scale)
        durationMs?.let { main.postDelayed(expire, it) }
    }

    fun showPolice(caption: TvCaption, durationMs: Long? = null) {
        main.removeCallbacks(expirePolice)
        if (caption.text.isBlank()) {
            clearPolice()
            return
        }
        val appearance = CaptionAppearance.read(context)
        val display = context.resources.displayMetrics
        val window = policeWindowParameters(display)
        val existing = policeView
        if (existing == null) {
            val panel = PoliceRadioView(context)
            windows.addView(panel, window)
            policeView = panel
        } else {
            windows.updateViewLayout(existing, window)
        }
        policeView?.setCaption(caption, appearance)
        durationMs?.let { main.postDelayed(expirePolice, it) }
    }

    fun showTestOverlay(appearance: CaptionAppearance, durationMs: Long = 3000L) {
        main.removeCallbacks(expireTest)
        testActive = true
        val radioSample = TvCaption("沿着海岸走。", "Follow the coast.").tagged("radio", "电台")
        val npcSample = TvCaption("小心前面那辆车！", "Watch out for that car!").tagged("npc", "")
        val radioFirst = appearance.multiGroupPriority == CaptionAppearance.MultiGroupPriority.RADIO_FIRST
        val mainSample = if (appearance.multiGroupMode == CaptionAppearance.MultiGroupMode.STACKED) {
            val first = if (radioFirst) radioSample else npcSample
            val second = if (radioFirst) npcSample else radioSample
            first.copy(secondary = second)
        } else {
            radioSample
        }
        val policeSample = TvCaption("所有单位注意，嫌疑车辆正沿海岸公路向北逃逸。", "All units, suspect heading north on coastal highway.")
            .tagged("police", "")
        show(mainSample, durationMs)
        showPolice(policeSample, durationMs)
        showIndicator()
        setIndicatorState(IndicatorState.LOCKED)
        main.postDelayed(expireTest, durationMs)
    }

    fun clear() {
        main.removeCallbacks(expire)
        val subtitle = view ?: return
        view = null
        if (subtitle.isAttachedToWindow) windows.removeViewImmediate(subtitle)
    }

    fun clearPolice() {
        main.removeCallbacks(expirePolice)
        val panel = policeView ?: return
        policeView = null
        if (panel.isAttachedToWindow) windows.removeViewImmediate(panel)
    }

    fun clearAll() {
        main.removeCallbacks(expireTest)
        testActive = false
        clear()
        clearPolice()
        hideIndicator()
    }

    companion object {
        fun windowParameters(width: Int, height: Int, margin: Int, topAligned: Boolean = false) = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (topAligned) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            y = margin
            alpha = 1f
            title = "GTA VI EchoSub subtitles"
        }

        fun indicatorWindowParameters(scale: Float) = WindowManager.LayoutParams(
            (44 * scale).roundToInt().coerceAtLeast(24),
            (22 * scale).roundToInt().coerceAtLeast(14),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = (18 * scale).roundToInt()
            y = (16 * scale).roundToInt()
            alpha = 0.78f
            title = "GTA VI EchoSub indicator"
        }

        fun policeWindowParameters(display: DisplayMetrics): WindowManager.LayoutParams {
            val screenW = display.widthPixels.toFloat()
            val screenH = display.heightPixels.toFloat()
            val hudW = minOf(screenW, screenH * (16f / 9f))
            val hudH = minOf(screenH, screenW * (9f / 16f))
            val panelW = (hudW * 0.232f).roundToInt().coerceAtLeast(1)
            val panelMaxH = (hudH * 0.26f).roundToInt().coerceAtLeast(1)
            return WindowManager.LayoutParams(
                panelW,
                panelMaxH,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (screenW * 0.0155f).roundToInt()
                y = (screenH * 0.115f).roundToInt()
                alpha = 1f
                title = "GTA VI EchoSub dispatch"
            }
        }
    }
}

private class PoliceRadioView(context: Context) : View(context) {
    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 700)
        color = 0xffffffff.toInt()
        letterSpacing = 0.03f
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 500)
    }
    private val sourcePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 500)
    }
    private val versionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 700)
        color = 0x26FFFFFF
        textAlign = Paint.Align.RIGHT
        letterSpacing = 0.04f
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x42FFFFFF
        style = Paint.Style.STROKE
    }
    private val topEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x24FFFFFF
        style = Paint.Style.STROKE
    }
    private val iconCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val iconFgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val iconCutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bgRect = android.graphics.RectF()
    private val clipPath = android.graphics.Path()
    private var bodyLayout: StaticLayout? = null
    private var sourceLayout: StaticLayout? = null
    private var textColor = 0xf5ffffff.toInt()
    private var mainText = ""
    private var srcText = ""

    fun setCaption(cue: TvCaption, appearance: CaptionAppearance) {
        val converted = cue.forMode(appearance.mode)
        mainText = converted.text.trim()
        srcText = converted.source.trim()
        val configured = appearance.textColorForPack("police")
        textColor = if (configured == 0xffffffff.toInt()) 0xf5ffffff.toInt() else configured
        buildLayout(width)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        buildLayout(w)
    }

    private fun buildLayout(w: Int) {
        if (mainText.isBlank() || w <= 0) {
            bodyLayout = null
            sourceLayout = null
            return
        }
        val boxW = w.toFloat()
        val padH = boxW * 0.052f
        val textW = (boxW - 2f * padH).roundToInt().coerceAtLeast(1)
        headerPaint.textSize = boxW * 0.055f
        bodyPaint.textSize = boxW * 0.066f
        sourcePaint.textSize = boxW * 0.048f
        versionPaint.textSize = boxW * 0.032f
        bodyLayout = StaticLayout.Builder.obtain(mainText, 0, mainText.length, bodyPaint, textW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setIncludePad(false)
            .setLineSpacing(boxW * 0.010f, 1f)
            .setMaxLines(if (srcText.isNotEmpty()) 2 else 3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        sourceLayout = if (srcText.isEmpty()) null else {
            StaticLayout.Builder.obtain(srcText, 0, srcText.length, sourcePaint, textW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setIncludePad(false)
                .setLineSpacing(boxW * 0.006f, 1f)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        }
    }

    private fun drawWalkieTalkie(canvas: Canvas, cx: Float, cy: Float, size: Float, fgColor: Int, cutColor: Int) {
        val s = size / 36f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(42f)
        canvas.scale(s, s)
        canvas.translate(-18f, -18f)

        iconFgPaint.color = fgColor
        // Antenna
        canvas.drawRoundRect(20.5f, 5.5f, 22.7f, 14f, 1.1f, 1.1f, iconFgPaint)
        // Radio body
        canvas.drawRoundRect(12.5f, 12.5f, 23.5f, 29.5f, 2.2f, 2.2f, iconFgPaint)

        iconCutPaint.color = cutColor
        // Screen cutout
        canvas.drawRoundRect(14.5f, 14.8f, 21.5f, 18.4f, 0.8f, 0.8f, iconCutPaint)
        // 3x3 keypad
        val xs = floatArrayOf(14.6f, 17.1f, 19.6f)
        val ys = floatArrayOf(20.2f, 22.8f, 25.4f)
        for (ry in ys) {
            for (rx in xs) {
                canvas.drawRoundRect(rx, ry, rx + 1.8f, ry + 1.6f, 0.4f, 0.4f, iconCutPaint)
            }
        }
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = bodyLayout ?: return
        val boxW = width.toFloat()
        if (boxW <= 0f) return

        val padH = boxW * 0.052f
        val padTop = boxW * 0.036f
        val headerGap = boxW * 0.022f
        val srcGap = boxW * 0.014f
        val padBot = boxW * 0.040f
        val radius = boxW * 0.042f
        val badgeSize = boxW * 0.080f
        val iconGap = boxW * 0.024f
        val strokeW = maxOf(1f, boxW * 0.0032f)

        val headerTextH = headerPaint.fontMetrics.let { it.descent - it.ascent }
        val headerRowH = maxOf(badgeSize, headerTextH)
        val srcH = sourceLayout?.let { srcGap + it.height } ?: 0f
        val totalH = (padTop + headerRowH + headerGap + layout.height + srcH + padBot)
            .coerceAtMost(height.toFloat())

        val inset = strokeW / 2f
        bgRect.set(inset, inset, boxW - inset, totalH - inset)

        // Scheme A: Image 1 horizontal dark-slate-to-soft-plum-gray gradient + Image 4 translucent frosted feel
        bgPaint.shader = LinearGradient(
            0f, 0f, boxW, 0f,
            intArrayOf(0xC720212A.toInt(), 0xB33E404F.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(bgRect, radius, radius, bgPaint)
        bgPaint.shader = null

        // Clipped inner top frost highlight + bottom-right scanner watermark + v3.1.9 version
        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(bgRect, radius, radius, android.graphics.Path.Direction.CW)
        canvas.clipPath(clipPath)

        topEdgePaint.strokeWidth = strokeW
        canvas.drawLine(radius * 0.5f, strokeW, boxW - radius * 0.5f, strokeW, topEdgePaint)

        // Subtle watermark walkie-talkie + plugin version "v3.1.9" in bottom-right corner
        val wmSize = boxW * 0.20f
        drawWalkieTalkie(
            canvas,
            boxW - wmSize * 0.36f,
            totalH - wmSize * 0.34f,
            wmSize,
            0x15EEF2FA,
            0x181B1D26
        )
        val vFm = versionPaint.fontMetrics
        canvas.drawText(
            "v3.1.9",
            boxW - boxW * 0.024f,
            totalH - boxW * 0.016f - vFm.descent,
            versionPaint
        )
        canvas.restore()

        // Crisp subtle outer border
        borderPaint.strokeWidth = strokeW
        canvas.drawRoundRect(bgRect, radius, radius, borderPaint)

        // Official GTA VI orange-to-red gradient circular Police Scanner icon + "警方无线电" title
        val badgeCx = padH + badgeSize / 2f
        val badgeCy = padTop + headerRowH / 2f
        val badgeR = badgeSize / 2f
        iconCirclePaint.shader = LinearGradient(
            badgeCx - badgeR, badgeCy - badgeR, badgeCx + badgeR, badgeCy + badgeR,
            intArrayOf(0xFFF6AE2D.toInt(), 0xFFE86A24.toInt(), 0xFFC93B21.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(badgeCx, badgeCy, badgeR, iconCirclePaint)
        iconCirclePaint.shader = null
        drawWalkieTalkie(canvas, badgeCx, badgeCy, badgeSize, 0xFFFFFFFF.toInt(), 0xFFD95221.toInt())

        val hFm = headerPaint.fontMetrics
        val headerBaseline = badgeCy - (hFm.ascent + hFm.descent) / 2f
        canvas.drawText("警方无线电", padH + badgeSize + iconGap, headerBaseline, headerPaint)

        // Clean body text directly below (no divider line, Scheme A)
        val bodyTop = padTop + headerRowH + headerGap
        canvas.save()
        canvas.translate(padH, bodyTop)
        bodyPaint.setShadowLayer(boxW * 0.006f, 0f, boxW * 0.003f, 0x99000000.toInt())
        bodyPaint.color = textColor
        layout.draw(canvas)
        bodyPaint.clearShadowLayer()
        sourceLayout?.let { sLayout ->
            canvas.translate(0f, layout.height + srcGap)
            sourcePaint.setShadowLayer(boxW * 0.0045f, 0f, boxW * 0.0025f, 0x88000000.toInt())
            sourcePaint.color = 0xCCEEF2FA.toInt()
            sLayout.draw(canvas)
            sourcePaint.clearShadowLayer()
        }
        canvas.restore()
    }

    private companion object {
        fun font(context: Context, weight: Int): Typeface =
            Typeface.Builder(context.assets, "fonts/NotoSansSC.ttf")
                .setFontVariationSettings("'wght' $weight")
                .setWeight(weight)
                .build()
    }
}

private class EsIndicatorView(context: Context, private val scale: Float) : View(context) {
    private var state = CaptionRenderer.IndicatorState.LISTENING
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x661C0E24.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFAF1.toInt()
        style = Paint.Style.STROKE
        strokeWidth = (1.2f * scale).coerceAtLeast(1f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textSize = 13f * scale
        letterSpacing = 0.04f
    }

    fun setState(value: CaptionRenderer.IndicatorState) {
        if (state == value) return
        state = value
        borderPaint.color = when (value) {
            CaptionRenderer.IndicatorState.LISTENING -> 0x55FFFAF1.toInt()
            CaptionRenderer.IndicatorState.LOCKED -> 0xCCFF88B4.toInt()
            CaptionRenderer.IndicatorState.ALERT -> 0xDDFFB74D.toInt()
        }
        borderPaint.strokeWidth = ((when (value) {
            CaptionRenderer.IndicatorState.LISTENING -> 1.1f
            CaptionRenderer.IndicatorState.LOCKED -> 1.6f
            CaptionRenderer.IndicatorState.ALERT -> 1.6f
        }) * scale).coerceAtLeast(1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val inset = borderPaint.strokeWidth / 2f
        val radius = h / 2f
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, bgPaint)
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, borderPaint)

        val eWidth = textPaint.measureText("E")
        val sWidth = textPaint.measureText("S")
        val textX = (w - (eWidth + sWidth)) / 2f
        val fm = textPaint.fontMetrics
        val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
        textPaint.color = 0xffFFFAF1.toInt()
        canvas.drawText("E", textX, baseline, textPaint)
        textPaint.color = 0xffFF88B4.toInt()
        canvas.drawText("S", textX + eWidth, baseline, textPaint)
    }
}

internal class CaptionGeometry(display: DisplayMetrics, appearance: CaptionAppearance) {
    val topAligned = appearance.layout == CaptionAppearance.LayoutPosition.BELOW_COMPASS
    val width = (display.widthPixels * .90f).roundToInt()
    val height = (display.heightPixels * .32f).roundToInt()
    val margin = (appearance.activeMarginDp() * display.density).roundToInt()
        .coerceIn(0, display.heightPixels - height)
    val scale = scaleFor(display)

    companion object {
        fun scaleFor(display: DisplayMetrics) =
            minOf(display.widthPixels / 1920f, display.heightPixels / 1080f)
    }
}
