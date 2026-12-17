package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
internal class EsIndicatorView(context: Context, private val scale: Float) : View(context) {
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

