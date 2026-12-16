package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.roundToInt

internal class RemoteGuideView(context: Context) : View(context) {
    enum class HintIcon {
        DPAD_UD, DPAD_LR, DPAD_OK, BACK
    }

    data class HintItem(val icon: HintIcon, val label: String)

    private var items: List<HintItem> = emptyList()
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xDDF3EAF5.toInt()
        textSize = dp(12f)
    }
    private val arrowPath = Path()
    private val arcRect = RectF()

    fun setHints(hints: List<HintItem>) {
        if (items == hints) return
        items = hints
        contentDescription = hints.joinToString("，") { it.label }
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = dp(24f).roundToInt()
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        if (items.isEmpty()) return
        val iconSize = dp(17f)
        val iconTextGap = dp(6f)
        val itemGap = dp(18f)
        val centerY = height / 2f
        val fm = textPaint.fontMetrics
        val baseline = centerY - (fm.ascent + fm.descent) / 2f

        val totalWidth = items.sumOf { (iconSize + iconTextGap + textPaint.measureText(it.label)).toDouble() }.toFloat() +
            itemGap * (items.size - 1)
        var x = (width - totalWidth).coerceAtLeast(0f)

        for (item in items) {
            val cx = x + iconSize / 2f
            when (item.icon) {
                HintIcon.DPAD_UD -> drawDpad(canvas, cx, centerY, iconSize, vertical = true, horizontal = false, ok = false)
                HintIcon.DPAD_LR -> drawDpad(canvas, cx, centerY, iconSize, vertical = false, horizontal = true, ok = false)
                HintIcon.DPAD_OK -> drawDpad(canvas, cx, centerY, iconSize, vertical = false, horizontal = false, ok = true)
                HintIcon.BACK -> drawBackIcon(canvas, cx, centerY, iconSize)
            }
            x += iconSize + iconTextGap
            canvas.drawText(item.label, x, baseline, textPaint)
            x += textPaint.measureText(item.label) + itemGap
        }
    }

    private fun drawDpad(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        size: Float,
        vertical: Boolean,
        horizontal: Boolean,
        ok: Boolean
    ) {
        val outerR = size * 0.45f
        val innerR = size * 0.17f

        // Outer ring
        ringPaint.color = 0x55F3EAF5.toInt()
        ringPaint.strokeWidth = dp(1.3f)
        canvas.drawCircle(cx, cy, outerR, ringPaint)

        // Highlighted directional arcs on outer ring
        arcRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        ringPaint.color = 0xFFFF88B4.toInt()
        ringPaint.strokeWidth = dp(1.9f)
        if (vertical) {
            canvas.drawArc(arcRect, -125f, 70f, false, ringPaint)
            canvas.drawArc(arcRect, 55f, 70f, false, ringPaint)
        }
        if (horizontal) {
            canvas.drawArc(arcRect, 145f, 70f, false, ringPaint)
            canvas.drawArc(arcRect, -35f, 70f, false, ringPaint)
        }

        // Inner center button (bright when OK)
        fillPaint.color = if (ok) 0xFFFFFAF1.toInt() else 0x44F3EAF5.toInt()
        canvas.drawCircle(cx, cy, innerR, fillPaint)
        if (ok) {
            ringPaint.color = 0xFFFF88B4.toInt()
            ringPaint.strokeWidth = dp(1.1f)
            canvas.drawCircle(cx, cy, innerR + dp(0.6f), ringPaint)
        }
    }

    private fun drawBackIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val r = size * 0.34f
        ringPaint.color = 0xEEF3EAF5.toInt()
        ringPaint.strokeWidth = dp(1.5f)
        ringPaint.strokeJoin = Paint.Join.ROUND

        // Curved U-turn return arrow
        val topY = cy - r * 0.55f
        val botY = cy + r * 0.75f
        val leftX = cx - r * 0.85f
        val rightX = cx + r * 0.25f
        val arcR = (botY - topY) / 2f

        arrowPath.reset()
        arrowPath.moveTo(leftX, topY)
        arrowPath.lineTo(rightX, topY)
        arcRect.set(rightX - arcR, topY, rightX + arcR, botY)
        arrowPath.arcTo(arcRect, -90f, 180f, false)
        arrowPath.lineTo(leftX + dp(1.5f), botY)
        canvas.drawPath(arrowPath, ringPaint)

        // Arrowhead at top-left
        val head = dp(3.0f)
        arrowPath.reset()
        arrowPath.moveTo(leftX + head, topY - head * 0.85f)
        arrowPath.lineTo(leftX - dp(0.5f), topY)
        arrowPath.lineTo(leftX + head, topY + head * 0.85f)
        canvas.drawPath(arrowPath, ringPaint)
    }
}
