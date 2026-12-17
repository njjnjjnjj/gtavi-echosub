package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View

internal class SlantedTabView(
    context: Context,
    private val label: String,
    textPx: Float,
    private val skew: Float
) : View(context) {
    private var tabSelected = false
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.MITER
        color = 0xffff88b4.toInt()
        strokeWidth = maxOf(2.5f, skew * 0.45f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = textPx
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()

    fun setSelectedTab(selected: Boolean) {
        if (tabSelected == selected) return
        tabSelected = selected
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = focusPaint.strokeWidth / 2f + 0.5f
        val s = skew.coerceAtMost((w - 2f * pad) * 0.18f)
        path.reset()
        path.moveTo(s + pad, pad)
        path.lineTo(w - pad, pad)
        path.lineTo(w - s - pad, h - pad)
        path.lineTo(pad, h - pad)
        path.close()

        bgPaint.color = if (tabSelected) Color.WHITE else 0x24140d1b
        canvas.drawPath(path, bgPaint)
        if (hasFocus()) {
            canvas.drawPath(path, focusPaint)
        }
        textPaint.color = if (tabSelected) 0xff221a29.toInt() else 0xffe6dce9.toInt()
        val fm = textPaint.fontMetrics
        val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, w / 2f, baseline, textPaint)
    }
}
