package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.roundToInt
internal class PoliceRadioView(context: Context) : View(context) {
    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 700)
        color = 0xffffffff.toInt()
        letterSpacing = 0.03f
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 500)
    }
    private val sourcePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 500)
    }
    private val versionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = CaptionFonts.weight(context, 700)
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
}

