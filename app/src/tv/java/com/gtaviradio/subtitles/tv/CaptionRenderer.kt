package com.gtaviradio.subtitles.tv

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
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
import android.view.animation.DecelerateInterpolator
import kotlin.math.roundToInt

internal class CaptionRenderer(private val context: AccessibilityService) {
    enum class IndicatorState { LISTENING, LOCKED, ALERT }

    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val expire = Runnable { clear() }
    private val expirePolice = Runnable { clearPolice() }
    private val expireRadio = Runnable { clearRadioStream(immediate = false) }
    private val delayedRadioClear = Runnable { clearRadioStream(immediate = false) }
    private var testRadioNext: Runnable? = null
    private var testActive = false
    private val expireTest = Runnable {
        testActive = false
        testRadioNext?.let { main.removeCallbacks(it) }
        testRadioNext = null
        clear()
        clearPolice()
        clearRadioStream()
        if (!TvSubtitleService.running) {
            hideIndicator()
        } else {
            setIndicatorState(IndicatorState.LISTENING)
        }
    }
    private var view: CaptionView? = null
    private var policeView: PoliceRadioView? = null
    private var radioView: RadioStreamView? = null
    private var radioFadeOutPending = false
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
        val appearance = CaptionAppearance.read(context)
        if (!appearance.npcEnabled || caption.text.isBlank()) {
            clear()
            return
        }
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
        val appearance = CaptionAppearance.read(context)
        if (!appearance.policeEnabled || caption.text.isBlank()) {
            clearPolice()
            return
        }
        val display = context.resources.displayMetrics
        val window = policeWindowParameters(display, appearance.policeSize)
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

    fun showRadioStream(caption: TvCaption, durationMs: Long? = null, clearDelayMs: Long = 0L) {
        main.removeCallbacks(expireRadio)
        val appearance = CaptionAppearance.read(context)
        if (!appearance.radioEnabled) {
            clearRadioStream(immediate = true)
            return
        }
        val hasHeader = caption.pack == "radio" || caption.pack == "music"
        if (caption.text.isBlank() && !hasHeader) {
            if (clearDelayMs > 0L && radioView != null) {
                main.removeCallbacks(delayedRadioClear)
                main.postDelayed(delayedRadioClear, clearDelayMs)
            } else {
                clearRadioStream(immediate = clearDelayMs == 0L)
            }
            return
        }
        main.removeCallbacks(delayedRadioClear)
        val display = context.resources.displayMetrics
        val window = radioWindowParameters(display)
        val existing = radioView
        if (existing == null) {
            if (caption.text.isBlank()) {
                // Avoid popping up an empty header before the first lyric/line arrives
                return
            }
            val panel = RadioStreamView(context).apply {
                alpha = 0f
                translationX = window.width * 0.04f
            }
            windows.addView(panel, window)
            radioView = panel
            radioFadeOutPending = false
            panel.setCaption(caption, appearance, animate = true)
            panel.animate().cancel()
            panel.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(260L)
                .setInterpolator(DecelerateInterpolator(2f))
                .start()
        } else {
            if (radioFadeOutPending) {
                radioFadeOutPending = false
                existing.animate().cancel()
                existing.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(200L)
                    .setInterpolator(DecelerateInterpolator(2f))
                    .start()
            }
            windows.updateViewLayout(existing, window)
            existing.setCaption(caption, appearance, animate = true)
        }
        durationMs?.let { main.postDelayed(expireRadio, it) }
    }

    fun showTestOverlay(appearance: CaptionAppearance, durationMs: Long = 15000L) {
        main.removeCallbacks(expireTest)
        testRadioNext?.let { main.removeCallbacks(it) }
        testRadioNext = null
        testActive = true
        val radioSample = TvCaption("今夜绝不回头。", "Never looking back tonight.")
            .tagged("radio", "Flash FM")
            .withMeta("", "Flash FM", "banter", "Flash FM")
        val radioSampleNext = TvCaption("欢迎回到罪恶城 Flash FM，霓虹正在海滨大道上为你闪耀。", "Welcome back to Flash FM, neon is shining down Ocean Drive.")
            .tagged("radio", "Flash FM")
            .withMeta("", "Flash FM", "banter", "Flash FM")
        val npcSample = TvCaption("小心前面那辆车，右转进小巷！", "Watch out for that car, turn right into the alley!").tagged("npc", "")
        val policeSample = TvCaption("所有单位注意，嫌疑车辆正沿海岸公路向北逃逸。", "All units, suspect heading north on coastal highway.")
            .tagged("police", "")

        if (appearance.npcEnabled) show(npcSample, durationMs) else clear()
        if (appearance.radioEnabled) {
            showRadioStream(radioSample, durationMs)
            val next = Runnable {
                if (testActive) showRadioStream(radioSampleNext, (durationMs - 2500L).coerceAtLeast(1000L))
            }
            testRadioNext = next
            main.postDelayed(next, 2500L)
        } else {
            clearRadioStreamImmediate()
        }
        if (appearance.policeEnabled) showPolice(policeSample, durationMs) else clearPolice()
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

    fun clearRadioStream(immediate: Boolean = false) {
        main.removeCallbacks(expireRadio)
        main.removeCallbacks(delayedRadioClear)
        if (immediate) {
            clearRadioStreamImmediate()
            return
        }
        val panel = radioView ?: return
        if (radioFadeOutPending) return
        radioFadeOutPending = true
        panel.animate().cancel()
        panel.animate()
            .alpha(0f)
            .translationX(panel.width * 0.03f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .withEndAction {
                if (radioFadeOutPending && radioView === panel) {
                    clearRadioStreamImmediate()
                }
            }
            .start()
    }

    private fun clearRadioStreamImmediate() {
        main.removeCallbacks(expireRadio)
        main.removeCallbacks(delayedRadioClear)
        radioFadeOutPending = false
        val panel = radioView ?: return
        radioView = null
        panel.cancelAnimations()
        if (panel.isAttachedToWindow) windows.removeViewImmediate(panel)
    }

    fun clearAll() {
        main.removeCallbacks(expireTest)
        testRadioNext?.let { main.removeCallbacks(it) }
        testRadioNext = null
        testActive = false
        clear()
        clearPolice()
        clearRadioStreamImmediate()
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

        fun policeWindowParameters(
            display: DisplayMetrics,
            cardSize: CaptionAppearance.PoliceCardSize = CaptionAppearance.PoliceCardSize.STANDARD
        ): WindowManager.LayoutParams {
            val screenW = display.widthPixels.toFloat()
            val screenH = display.heightPixels.toFloat()
            val hudW = minOf(screenW, screenH * (16f / 9f))
            val hudH = minOf(screenH, screenW * (9f / 16f))
            val panelW = (hudW * cardSize.widthRatio).roundToInt().coerceAtLeast(1)
            val panelMaxH = (hudH * cardSize.maxHeightRatio).roundToInt().coerceAtLeast(1)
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
                y = (screenH * 0.119f).roundToInt()
                alpha = 1f
                title = "GTA VI EchoSub dispatch"
            }
        }

        fun radioWindowParameters(display: DisplayMetrics): WindowManager.LayoutParams {
            val screenW = display.widthPixels.toFloat()
            val screenH = display.heightPixels.toFloat()
            val hudW = minOf(screenW, screenH * (16f / 9f))
            val hudH = minOf(screenH, screenW * (9f / 16f))
            val panelW = (hudW * 0.242f).roundToInt().coerceAtLeast(1)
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
                gravity = Gravity.TOP or Gravity.END
                x = (screenW * 0.0155f).roundToInt()
                y = (screenH * 0.546f).roundToInt()
                alpha = 1f
                title = "GTA VI EchoSub radio stream"
            }
        }
    }
}

internal class RadioStreamView(context: Context) : View(context) {
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 700)
        textAlign = Paint.Align.RIGHT
        letterSpacing = 0.02f
    }
    private val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 500)
        textAlign = Paint.Align.RIGHT
        color = 0xB8EBF0F8.toInt()
    }
    private val dotPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 500)
        textAlign = Paint.Align.CENTER
        color = 0x5CFFFFFF
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 500)
    }
    private val sourcePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font(context, 500)
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x4DFFFFFF
        style = Paint.Style.STROKE
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val vectorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val vectorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val bgPath = Path()
    private val badgeClipPath = Path()
    private val badgeRect = RectF()
    private val bgRect = RectF()

    private var header: StationHeaderInfo? = null
    private var logoBitmap: Bitmap? = null
    private var mainText = ""
    private var srcText = ""
    private var textColor = 0xF5FFFFFF.toInt()
    private var fontScale = 1f
    private var sourceRatio = 0.80f
    private var gapValue = 2
    private var bgAlphaFactor = 1f
    private var currentKey = ""
    private var notifyingInvalidate = false
    var onInvalidate: (() -> Unit)? = null

    private var bodyLayout: StaticLayout? = null
    private var sourceLayout: StaticLayout? = null
    private var prevBodyLayout: StaticLayout? = null
    private var prevSourceLayout: StaticLayout? = null
    private var prevContentH = 0f
    private var targetContentH = 0f

    private var lineProgress = 1f
    private var headerProgress = 1f
    private var lineAnimator: ValueAnimator? = null
    private var headerAnimator: ValueAnimator? = null
    private val lingerHandler = Handler(Looper.getMainLooper())
    private val clearLyricOnPause = Runnable {
        if (mainText.isNotEmpty() || bodyLayout != null) {
            prevBodyLayout = bodyLayout
            prevSourceLayout = sourceLayout
            prevContentH = currentViewportHeight()
            mainText = ""
            srcText = ""
            bodyLayout = null
            sourceLayout = null
            targetContentH = 0f
            currentKey = "${header?.channelKey.orEmpty()}|||$textColor"
            if (width > 0) {
                startLineAnimation()
            } else {
                prevBodyLayout = null
                prevSourceLayout = null
                prevContentH = 0f
                lineProgress = 1f
            }
            invalidate()
        }
    }

    fun setCaption(cue: TvCaption, appearance: CaptionAppearance, animate: Boolean = true) {
        val converted = cue.forMode(appearance.mode)
        val nextMain = converted.text.trim()
        val nextSrc = converted.source.trim()
        val nextHeader = StationBranding.resolve(cue, context, appearance.musicMatchStation)
        val configured = appearance.textColorForPack(cue.pack)
        val nextColor = if (configured == 0xFFFFFFFF.toInt()) 0xF5FFFFFF.toInt() else configured
        val nextScale = appearance.radioSize.scale
        val nextSourceRatio = appearance.value(CaptionAppearance.Option.SOURCE_SIZE) / 100f
        val nextGap = appearance.value(CaptionAppearance.Option.GAP)
        val nextBgAlpha = appearance.radioBgAlphaFactor()

        // Instrumental / vocal-pause state: keep HUD + header persistent, linger previous lyric briefly
        if (nextMain.isBlank()) {
            val prevChannelKey = header?.channelKey
            val channelChanged = prevChannelKey != null && prevChannelKey != nextHeader.channelKey
            val styleChanged = fontScale != nextScale || sourceRatio != nextSourceRatio ||
                gapValue != nextGap || bgAlphaFactor != nextBgAlpha
            header = nextHeader
            logoBitmap = StationBranding.loadLogo(context, nextHeader.iconAsset)
            textColor = nextColor
            fontScale = nextScale
            sourceRatio = nextSourceRatio
            gapValue = nextGap
            bgAlphaFactor = nextBgAlpha
            if (styleChanged && width > 0) {
                buildLayout(width)
            }
            if (channelChanged && animate && width > 0) {
                startHeaderAnimation()
            }
            if (bodyLayout != null) {
                lingerHandler.removeCallbacks(clearLyricOnPause)
                lingerHandler.postDelayed(clearLyricOnPause, 2600L)
            }
            invalidate()
            return
        }

        lingerHandler.removeCallbacks(clearLyricOnPause)
        val nextKey = "${nextHeader.channelKey}|$nextMain|$nextSrc|$nextColor|$nextScale|$nextSourceRatio|$nextGap|$nextBgAlpha"
        if (nextKey == currentKey && bodyLayout != null) return

        val prevChannelKey = header?.channelKey
        val channelChanged = prevChannelKey != null && prevChannelKey != nextHeader.channelKey
        val hadContent = bodyLayout != null

        if (hadContent && animate) {
            prevBodyLayout = bodyLayout
            prevSourceLayout = sourceLayout
            prevContentH = currentViewportHeight()
        } else {
            prevBodyLayout = null
            prevSourceLayout = null
            prevContentH = 0f
        }

        header = nextHeader
        logoBitmap = StationBranding.loadLogo(context, nextHeader.iconAsset)
        mainText = nextMain
        srcText = nextSrc
        textColor = nextColor
        fontScale = nextScale
        sourceRatio = nextSourceRatio
        gapValue = nextGap
        bgAlphaFactor = nextBgAlpha
        currentKey = nextKey

        buildLayout(width)
        targetContentH = measureContentHeight(bodyLayout, sourceLayout, width.toFloat())
        if (!hadContent || !animate || prevContentH <= 0f) {
            prevContentH = targetContentH
        }

        if (hadContent && animate && width > 0) {
            startLineAnimation()
        } else {
            lineAnimator?.cancel()
            lineProgress = 1f
            prevBodyLayout = null
            prevSourceLayout = null
        }

        if (channelChanged && animate && width > 0) {
            startHeaderAnimation()
        } else {
            headerAnimator?.cancel()
            headerProgress = 1f
        }
        invalidate()
    }

    fun cancelAnimations() {
        lingerHandler.removeCallbacks(clearLyricOnPause)
        lineAnimator?.cancel()
        lineAnimator = null
        headerAnimator?.cancel()
        headerAnimator = null
        animate().cancel()
    }

    override fun invalidate() {
        super.invalidate()
        val cb = onInvalidate ?: return
        if (notifyingInvalidate) return
        notifyingInvalidate = true
        try {
            cb()
        } finally {
            notifyingInvalidate = false
        }
    }

    override fun onDetachedFromWindow() {
        cancelAnimations()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        buildLayout(w)
        val measured = measureContentHeight(bodyLayout, sourceLayout, w.toFloat())
        targetContentH = measured
        if (lineProgress >= 1f || prevContentH <= 0f) {
            prevContentH = measured
        }
    }

    private fun startLineAnimation() {
        lineAnimator?.cancel()
        lineProgress = 0f
        lineAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { anim ->
                lineProgress = anim.animatedValue as Float
                if (lineProgress >= 1f) {
                    prevBodyLayout = null
                    prevSourceLayout = null
                    prevContentH = targetContentH
                }
                invalidate()
            }
            start()
        }
    }

    private fun startHeaderAnimation() {
        headerAnimator?.cancel()
        headerProgress = 0f
        headerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 250L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { anim ->
                headerProgress = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun cardHeight(): Float {
        if (header == null || width <= 0) return 0f
        val boxW = width.toFloat()
        val padTop = boxW * 0.026f
        val padBot = boxW * 0.030f
        val badgeSize = boxW * 0.074f
        val headerGap = boxW * 0.018f
        val viewportH = currentViewportHeight()
        val hasViewport = viewportH > 0.5f || bodyLayout != null || prevBodyLayout != null
        val bodyTop = padTop + badgeSize + if (hasViewport) headerGap else 0f
        return (bodyTop + viewportH + padBot).coerceAtMost(height.toFloat())
    }

    private fun currentViewportHeight(): Float {
        return (prevContentH + (targetContentH - prevContentH) * lineProgress).coerceAtLeast(0f)
    }

    private fun effectiveSrcGap(boxW: Float): Float =
        boxW * (0.008f + gapValue * 0.0012f)

    private fun measureContentHeight(body: StaticLayout?, src: StaticLayout?, boxW: Float): Float {
        if (body == null || boxW <= 0f) return 0f
        val srcGap = effectiveSrcGap(boxW)
        return body.height + (src?.let { srcGap + it.height } ?: 0f)
    }

    private fun buildLayout(w: Int) {
        if (mainText.isBlank() || w <= 0) {
            bodyLayout = null
            sourceLayout = null
            return
        }
        val boxW = w.toFloat()
        val padL = boxW * 0.065f
        val padR = boxW * 0.036f
        val textW = (boxW - padL - padR).roundToInt().coerceAtLeast(1)

        titlePaint.textSize = boxW * 0.048f * fontScale
        subPaint.textSize = boxW * 0.036f * fontScale
        dotPaint.textSize = boxW * 0.036f * fontScale

        val padTop = boxW * 0.026f
        val padBot = boxW * 0.030f
        val badgeSize = boxW * 0.074f
        val headerGap = boxW * 0.018f
        val maxViewportH = if (height > 0) (height - padTop - badgeSize - headerGap - padBot).coerceAtLeast(1f) else Float.MAX_VALUE
        val srcGap = effectiveSrcGap(boxW)

        var fitScale = fontScale
        while (true) {
            val bodySize = boxW * 0.061f * fitScale
            val srcSize = bodySize * sourceRatio
            bodyPaint.textSize = bodySize
            sourcePaint.textSize = srcSize
            val bodyLines = if (srcText.isNotEmpty()) 2 else 4
            val srcLines = if (fitScale > fontScale * 0.85f) 2 else 1

            val bLayout = StaticLayout.Builder.obtain(mainText, 0, mainText.length, bodyPaint, textW)
                .setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setIncludePad(false)
                .setLineSpacing(boxW * 0.008f, 1f)
                .setMaxLines(bodyLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            val sLayout = if (srcText.isEmpty()) null else {
                StaticLayout.Builder.obtain(srcText, 0, srcText.length, sourcePaint, textW)
                    .setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                    .setIncludePad(false)
                    .setLineSpacing(boxW * 0.005f, 1f)
                    .setMaxLines(srcLines)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
            val totalH = bLayout.height + (sLayout?.let { srcGap + it.height } ?: 0f)
            bodyLayout = bLayout
            sourceLayout = sLayout
            if (totalH <= maxViewportH || fitScale <= fontScale * 0.72f) break
            fitScale *= 0.92f
        }
    }

    private fun drawFallbackIcon(canvas: Canvas, rect: RectF, kind: StreamFallbackIcon) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val s = rect.width() * 0.58f / 24f
        canvas.save()
        canvas.translate(cx - 12f * s, cy - 12f * s)
        canvas.scale(s, s)
        vectorStrokePaint.strokeWidth = 2.1f
        when (kind) {
            StreamFallbackIcon.MUSIC -> {
                val p = Path().apply {
                    moveTo(9f, 18f)
                    lineTo(9f, 6f)
                    lineTo(20f, 4f)
                    lineTo(20f, 16f)
                }
                canvas.drawPath(p, vectorStrokePaint)
                canvas.drawCircle(6.5f, 18f, 2.6f, vectorFillPaint)
                canvas.drawCircle(17.5f, 16f, 2.6f, vectorFillPaint)
            }
            StreamFallbackIcon.PODCAST -> {
                canvas.drawRoundRect(9f, 3f, 15f, 14f, 3f, 3f, vectorStrokePaint)
                canvas.drawArc(5.5f, 4.5f, 18.5f, 17.5f, 0f, 180f, false, vectorStrokePaint)
                canvas.drawLine(12f, 17.5f, 12f, 21f, vectorStrokePaint)
                canvas.drawLine(9f, 21f, 15f, 21f, vectorStrokePaint)
            }
            StreamFallbackIcon.RADIO -> {
                canvas.drawArc(3f, 3f, 21f, 21f, -45f, 90f, false, vectorStrokePaint)
                canvas.drawArc(3f, 3f, 21f, 21f, 135f, 90f, false, vectorStrokePaint)
                canvas.drawArc(7f, 7f, 17f, 17f, -45f, 90f, false, vectorStrokePaint)
                canvas.drawArc(7f, 7f, 17f, 17f, 135f, 90f, false, vectorStrokePaint)
                canvas.drawCircle(12f, 12f, 2.1f, vectorFillPaint)
            }
        }
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val hdr = header ?: return
        val currentBody = bodyLayout
        val boxW = width.toFloat()
        if (boxW <= 0f) return

        val padTop = boxW * 0.026f
        val padBot = boxW * 0.030f
        val padR = boxW * 0.036f
        val padL = boxW * 0.065f
        val badgeSize = boxW * 0.074f
        val badgeRadius = maxOf(2f, badgeSize * 0.14f)
        val itemGap = boxW * 0.018f
        val subGap = boxW * 0.014f
        val headerGap = boxW * 0.018f
        val srcGap = effectiveSrcGap(boxW)
        val accentBarW = maxOf(1.5f, boxW * 0.006f)
        val bgCornerR = boxW * 0.012f

        val viewportH = currentViewportHeight()
        val hasViewport = viewportH > 0.5f || currentBody != null || prevBodyLayout != null
        val bodyTop = padTop + badgeSize + if (hasViewport) headerGap else 0f
        val totalH = (bodyTop + viewportH + padBot).coerceAtMost(height.toFloat())
        val availViewportH = (totalH - bodyTop - padBot).coerceAtLeast(0f)

        // 1. Soft right-to-left dark fade backdrop (zero hard border box)
        if (bgAlphaFactor > 0.01f) {
            val a1 = ((0x8A * bgAlphaFactor).roundToInt().coerceIn(0, 255) shl 24) or 0x12131A
            val a2 = ((0x4D * bgAlphaFactor).roundToInt().coerceIn(0, 255) shl 24) or 0x1C1E28
            bgRect.set(0f, 0f, boxW, totalH)
            bgPath.reset()
            bgPath.addRoundRect(
                bgRect,
                floatArrayOf(0f, 0f, bgCornerR, bgCornerR, bgCornerR, bgCornerR, 0f, 0f),
                Path.Direction.CW
            )
            bgPaint.shader = LinearGradient(
                boxW, 0f, 0f, 0f,
                intArrayOf(a1, a2, 0x001C1E28),
                floatArrayOf(0f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(bgPath, bgPaint)
            bgPaint.shader = null
        }

        // 2. Calm static right-edge theme accent bar (no flash / no pulse)
        accentBarPaint.color = (hdr.accentColor and 0x00FFFFFF) or 0xCC000000.toInt()
        canvas.save()
        canvas.clipPath(bgPath)
        canvas.drawRect(boxW - accentBarW, 0f, boxW, totalH, accentBarPaint)
        canvas.restore()

        // 3. Top-anchored FIXED header row: Chinese/English names + dot + square station icon on exact centerline
        val badgeLeft = boxW - padR - badgeSize
        val badgeTop = padTop
        val badgeCy = badgeTop + badgeSize / 2f
        val hSlideX = boxW * 0.022f * (1f - headerProgress)
        val hAlpha = (headerProgress * 255f).roundToInt().coerceIn(0, 255)

        canvas.save()
        canvas.translate(hSlideX, 0f)

        // Square GTA VI micro-rounded station icon (official logo or crisp fallback)
        badgeRect.set(badgeLeft, badgeTop, badgeLeft + badgeSize, badgeTop + badgeSize)
        val bmp = logoBitmap
        if (bmp != null && !bmp.isRecycled) {
            canvas.save()
            badgeClipPath.reset()
            badgeClipPath.addRoundRect(badgeRect, badgeRadius, badgeRadius, Path.Direction.CW)
            canvas.clipPath(badgeClipPath)
            bitmapPaint.alpha = hAlpha
            canvas.drawBitmap(bmp, null, badgeRect, bitmapPaint)
            canvas.restore()
        } else {
            val colors = when (hdr.fallbackIcon) {
                StreamFallbackIcon.MUSIC -> intArrayOf(0xFFFF7EB6.toInt(), 0xFFC93B7C.toInt())
                StreamFallbackIcon.PODCAST -> intArrayOf(0xFF9F7AEA.toInt(), 0xFF6B46C1.toInt())
                StreamFallbackIcon.RADIO -> intArrayOf(0xFFF6C453.toInt(), 0xFFD67E22.toInt())
            }
            badgeBgPaint.shader = LinearGradient(
                badgeRect.left, badgeRect.top, badgeRect.right, badgeRect.bottom,
                colors, null, Shader.TileMode.CLAMP
            )
            badgeBgPaint.alpha = hAlpha
            canvas.drawRoundRect(badgeRect, badgeRadius, badgeRadius, badgeBgPaint)
            badgeBgPaint.shader = null
            vectorStrokePaint.alpha = hAlpha
            vectorFillPaint.alpha = hAlpha
            drawFallbackIcon(canvas, badgeRect, hdr.fallbackIcon)
        }
        badgeBorderPaint.strokeWidth = maxOf(1f, boxW * 0.0024f)
        badgeBorderPaint.alpha = (0x4D * headerProgress).roundToInt().coerceIn(0, 255)
        canvas.drawRoundRect(badgeRect, badgeRadius, badgeRadius, badgeBorderPaint)

        // Text on exact same horizontal centerline as badgeCy
        val textRight = badgeLeft - itemGap
        val availTextW = (textRight - padL).coerceAtLeast(1f)
        val shadowR = boxW * 0.0045f
        val shadowDy = boxW * 0.0022f

        val hasSub = hdr.subtitle.isNotEmpty()
        val maxTitleW = if (hasSub) availTextW * 0.68f else availTextW
        val titleEllipsized = TextUtils.ellipsize(hdr.title, titlePaint, maxTitleW, TextUtils.TruncateAt.END).toString()
        val titleW = titlePaint.measureText(titleEllipsized)
        val tFm = titlePaint.fontMetrics
        val titleBaseline = badgeCy - (tFm.ascent + tFm.descent) / 2f

        titlePaint.color = hdr.accentColor
        titlePaint.alpha = hAlpha
        titlePaint.setShadowLayer(shadowR, 0f, shadowDy, 0xD9000000.toInt())
        canvas.drawText(titleEllipsized, textRight, titleBaseline, titlePaint)
        titlePaint.clearShadowLayer()

        if (hasSub) {
            val dotW = dotPaint.measureText("·")
            val dotCx = textRight - titleW - subGap - dotW / 2f
            val subRight = dotCx - dotW / 2f - subGap
            val remainW = subRight - padL
            if (remainW > subPaint.textSize * 1.4f) {
                val dFm = dotPaint.fontMetrics
                val dotBaseline = badgeCy - (dFm.ascent + dFm.descent) / 2f
                dotPaint.alpha = (0x5C * headerProgress).roundToInt().coerceIn(0, 255)
                canvas.drawText("·", dotCx, dotBaseline, dotPaint)

                val subEllipsized = TextUtils.ellipsize(hdr.subtitle, subPaint, remainW, TextUtils.TruncateAt.END).toString()
                val sFm = subPaint.fontMetrics
                val subBaseline = badgeCy - (sFm.ascent + sFm.descent) / 2f
                subPaint.alpha = (0xB8 * headerProgress).roundToInt().coerceIn(0, 255)
                subPaint.setShadowLayer(shadowR, 0f, shadowDy, 0xD9000000.toInt())
                canvas.drawText(subEllipsized, subRight, subBaseline, subPaint)
                subPaint.clearShadowLayer()
            }
        }
        canvas.restore()

        // 4. Clipped lyric viewport below fixed header: smooth upward transition for outgoing & incoming lines
        if (hasViewport && availViewportH > 0f) {
            canvas.save()
            canvas.clipRect(0f, bodyTop - boxW * 0.008f, boxW, bodyTop + availViewportH + boxW * 0.008f)

            val bodyShadowR = boxW * 0.0075f
            val bodyShadowDy = boxW * 0.0032f

            // Outgoing lyric gently floats upward & fades out
            val oldBody = prevBodyLayout
            if (oldBody != null && lineProgress < 0.72f) {
                val outT = (lineProgress / 0.72f).coerceIn(0f, 1f)
                val outAlpha = ((1f - outT) * 255f).roundToInt().coerceIn(0, 255)
                val outDy = -boxW * 0.016f * outT
                drawLyricBlock(canvas, oldBody, prevSourceLayout, padL, bodyTop + outDy, srcGap, outAlpha, bodyShadowR, bodyShadowDy)
            }

            // Incoming lyric smoothly glides into place from below
            if (currentBody != null) {
                val inAlpha = (lineProgress * 255f).roundToInt().coerceIn(0, 255)
                val inDy = boxW * 0.020f * (1f - lineProgress)
                drawLyricBlock(canvas, currentBody, sourceLayout, padL, bodyTop + inDy, srcGap, inAlpha, bodyShadowR, bodyShadowDy)
            }

            canvas.restore()
        }
    }

    private fun drawLyricBlock(
        canvas: Canvas,
        body: StaticLayout,
        source: StaticLayout?,
        x: Float,
        y: Float,
        srcGap: Float,
        alpha: Int,
        shadowR: Float,
        shadowDy: Float
    ) {
        if (alpha <= 0) return
        val shadowAlpha = (alpha * 0.92f).roundToInt().coerceIn(0, 255)
        val shadowColor = (shadowAlpha shl 24)
        canvas.save()
        canvas.translate(x, y)
        bodyPaint.color = textColor
        bodyPaint.alpha = (alpha * ((textColor ushr 24) and 0xFF) / 255).coerceIn(0, 255)
        bodyPaint.setShadowLayer(shadowR, 0f, shadowDy, shadowColor)
        body.draw(canvas)
        bodyPaint.clearShadowLayer()
        source?.let { sLayout ->
            canvas.translate(0f, body.height + srcGap)
            val baseSrcColor = if ((textColor and 0x00FFFFFF) == 0x00FFFFFF) 0xD1EBF0F8.toInt()
                else (0xD6 shl 24) or (textColor and 0x00FFFFFF)
            sourcePaint.color = baseSrcColor
            sourcePaint.alpha = (alpha * ((baseSrcColor ushr 24) and 0xFF) / 255).coerceIn(0, 255)
            sourcePaint.setShadowLayer(shadowR * 0.85f, 0f, shadowDy, shadowColor)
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

internal class PoliceRadioView(context: Context) : View(context) {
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
    private var fontScale = 1f
    private var sourceRatio = 0.80f
    private var gapValue = 2
    private var bgAlphaFactor = 1f
    private var mainText = ""
    private var srcText = ""

    fun setCaption(cue: TvCaption, appearance: CaptionAppearance) {
        val converted = cue.forMode(appearance.mode)
        mainText = converted.text.trim()
        srcText = converted.source.trim()
        val configured = appearance.textColorForPack("police")
        textColor = if (configured == 0xffffffff.toInt()) 0xf5ffffff.toInt() else configured
        fontScale = appearance.policeSize.textScale
        sourceRatio = appearance.value(CaptionAppearance.Option.SOURCE_SIZE) / 100f
        gapValue = appearance.value(CaptionAppearance.Option.GAP)
        bgAlphaFactor = appearance.policeBgAlphaFactor()
        buildLayout(width)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        buildLayout(w)
    }

    private fun effectiveSrcGap(boxW: Float): Float =
        boxW * (0.007f + gapValue * 0.0009f)

    private fun buildLayout(w: Int) {
        if (mainText.isBlank() || w <= 0) {
            bodyLayout = null
            sourceLayout = null
            return
        }
        val boxW = w.toFloat()
        val padH = boxW * 0.044f
        val padTop = boxW * 0.023f
        val headerGap = boxW * 0.014f
        val padBot = boxW * 0.021f
        val textW = (boxW - 2f * padH).roundToInt().coerceAtLeast(1)

        headerPaint.textSize = boxW * 0.043f * fontScale
        versionPaint.textSize = boxW * 0.028f * fontScale
        val badgeSize = boxW * 0.056f * fontScale
        val headerTextH = headerPaint.fontMetrics.let { it.descent - it.ascent }
        val headerRowH = maxOf(badgeSize, headerTextH)
        val maxContentH = if (height > 0) (height - padTop - headerRowH - headerGap - padBot).coerceAtLeast(1f) else Float.MAX_VALUE
        val srcGap = effectiveSrcGap(boxW)

        var fitScale = fontScale
        while (true) {
            val bodySize = boxW * 0.050f * fitScale
            val srcSize = bodySize * sourceRatio
            bodyPaint.textSize = bodySize
            sourcePaint.textSize = srcSize
            val bodyLines = if (srcText.isNotEmpty()) 2 else 3
            val srcLines = if (fitScale > fontScale * 0.88f) 2 else 1

            val bLayout = StaticLayout.Builder.obtain(mainText, 0, mainText.length, bodyPaint, textW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setIncludePad(false)
                .setLineSpacing(boxW * 0.006f, 1f)
                .setMaxLines(bodyLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            val sLayout = if (srcText.isEmpty()) null else {
                StaticLayout.Builder.obtain(srcText, 0, srcText.length, sourcePaint, textW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                    .setIncludePad(false)
                    .setLineSpacing(boxW * 0.004f, 1f)
                    .setMaxLines(srcLines)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
            val totalContentH = bLayout.height + (sLayout?.let { srcGap + it.height } ?: 0f)
            bodyLayout = bLayout
            sourceLayout = sLayout
            if (totalContentH <= maxContentH || fitScale <= fontScale * 0.72f) break
            fitScale *= 0.92f
        }
    }

    fun cardHeight(): Float {
        val layout = bodyLayout ?: return 0f
        val boxW = width.toFloat()
        if (boxW <= 0f) return 0f
        val padTop = boxW * 0.023f
        val headerGap = boxW * 0.014f
        val srcGap = effectiveSrcGap(boxW)
        val padBot = boxW * 0.021f
        val badgeSize = boxW * 0.056f * fontScale
        val headerTextH = headerPaint.fontMetrics.let { it.descent - it.ascent }
        val headerRowH = maxOf(badgeSize, headerTextH)
        val srcH = sourceLayout?.let { srcGap + it.height } ?: 0f
        return (padTop + headerRowH + headerGap + layout.height + srcH + padBot)
            .coerceAtMost(height.toFloat())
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

        val padH = boxW * 0.044f
        val padTop = boxW * 0.023f
        val headerGap = boxW * 0.014f
        val srcGap = effectiveSrcGap(boxW)
        val padBot = boxW * 0.021f
        val radius = boxW * 0.038f
        val badgeSize = boxW * 0.056f * fontScale
        val iconGap = boxW * 0.020f
        val strokeW = maxOf(1f, boxW * 0.0030f)

        val headerTextH = headerPaint.fontMetrics.let { it.descent - it.ascent }
        val headerRowH = maxOf(badgeSize, headerTextH)
        val srcH = sourceLayout?.let { srcGap + it.height } ?: 0f
        val totalH = (padTop + headerRowH + headerGap + layout.height + srcH + padBot)
            .coerceAtMost(height.toFloat())

        val inset = strokeW / 2f
        bgRect.set(inset, inset, boxW - inset, totalH - inset)

        // Only adjust card background opacity; keep outer border, icon & text crisp and opaque
        if (bgAlphaFactor > 0.01f) {
            val a1 = ((0xC7 * bgAlphaFactor).roundToInt().coerceIn(0, 255) shl 24) or 0x20212A
            val a2 = ((0xB3 * bgAlphaFactor).roundToInt().coerceIn(0, 255) shl 24) or 0x3E404F
            bgPaint.shader = LinearGradient(
                0f, 0f, boxW, 0f,
                intArrayOf(a1, a2),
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
            topEdgePaint.alpha = (0x24 * bgAlphaFactor).roundToInt().coerceIn(0, 255)
            canvas.drawLine(radius * 0.5f, strokeW, boxW - radius * 0.5f, strokeW, topEdgePaint)

            val wmSize = boxW * 0.18f
            val wmFgAlpha = (0x15 * bgAlphaFactor).roundToInt().coerceIn(0, 255)
            val wmCutAlpha = (0x18 * bgAlphaFactor).roundToInt().coerceIn(0, 255)
            drawWalkieTalkie(
                canvas,
                boxW - wmSize * 0.36f,
                totalH - wmSize * 0.34f,
                wmSize,
                (wmFgAlpha shl 24) or 0xEEF2FA,
                (wmCutAlpha shl 24) or 0x1B1D26
            )
            val vFm = versionPaint.fontMetrics
            versionPaint.alpha = (0x26 * bgAlphaFactor).roundToInt().coerceIn(0, 255)
            canvas.drawText(
                "v3.1.9",
                boxW - boxW * 0.024f,
                totalH - boxW * 0.014f - vFm.descent,
                versionPaint
            )
            canvas.restore()
        }

        // Crisp outer border (always opaque regardless of card background opacity)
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

        // Clean body text directly below (clipped safely inside card height)
        val bodyTop = padTop + headerRowH + headerGap
        canvas.save()
        canvas.clipRect(padH, bodyTop, boxW - padH, totalH - padBot)
        canvas.translate(padH, bodyTop)
        bodyPaint.setShadowLayer(boxW * 0.006f, 0f, boxW * 0.003f, 0x99000000.toInt())
        bodyPaint.color = textColor
        layout.draw(canvas)
        bodyPaint.clearShadowLayer()
        sourceLayout?.let { sLayout ->
            canvas.translate(0f, layout.height + srcGap)
            sourcePaint.setShadowLayer(boxW * 0.0045f, 0f, boxW * 0.0025f, 0x88000000.toInt())
            sourcePaint.color = if ((textColor and 0x00FFFFFF) == 0x00FFFFFF) 0xCCEEF2FA.toInt()
                else (0xD6 shl 24) or (textColor and 0x00FFFFFF)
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
