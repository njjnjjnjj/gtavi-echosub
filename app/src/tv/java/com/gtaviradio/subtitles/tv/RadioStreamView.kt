package com.gtaviradio.subtitles.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.roundToInt
internal class RadioStreamView(context: Context) : View(context) {
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 700)
        textAlign = Paint.Align.RIGHT
        letterSpacing = 0.02f
    }
    private val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 500)
        textAlign = Paint.Align.RIGHT
        color = 0xB8EBF0F8.toInt()
    }
    private val dotPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 500)
        textAlign = Paint.Align.CENTER
        color = 0x5CFFFFFF
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 500)
    }
    private val sourcePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 500)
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
}

