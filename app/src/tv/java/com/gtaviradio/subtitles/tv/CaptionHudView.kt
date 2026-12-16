package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A 16:9 HUD with the same caption layout, scale and anchors as the accessibility window. */
internal class CaptionHudView(context: Context) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff705976.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 0.9f
    }
    private val sample = TvCaption("沿着海岸走。", "Follow the coast.").tagged("radio", "电台")
    private val caption = CaptionView(context).apply { enableHudHighlight() }
    private var captionBottom = 0f
    private var screenWidth = 1f
    private var screenHeight = 1f

    fun update(settings: CaptionAppearance) {
        val display = resources.displayMetrics
        screenWidth = display.widthPixels.toFloat()
        screenHeight = display.heightPixels.toFloat()
        val geometry = CaptionGeometry(display, settings)
        captionBottom = screenHeight - geometry.margin
        // Lay out at output resolution so font rounding and line wrapping match the overlay.
        caption.layout(0, 0, geometry.width, geometry.height)
        caption.setCaption(sample, settings, geometry.scale)
        contentDescription = "字幕预览，${settings.alignment.label}，距底部 ${settings.bottomMarginDp} dp"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(w * 9 / 16, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xff432b4e.toInt())
        canvas.save()
        canvas.scale(width / 558f, height / 314f)
        fun box(x: Int, y: Int, w: Int, h: Int, r: Float = 0f) {
            canvas.drawRoundRect(x.toFloat(), y.toFloat(), (x+w).toFloat(), (y+h).toFloat(), r, r, stroke)
        }
        fun ring(x: Int, y: Int, r: Float) = canvas.drawCircle(x.toFloat(), y.toFloat(), r, stroke)
        repeat(3) {
            ring(13, 13 + it * 10, 3f)
            box(19, 10 + it * 10, 38, 6, 1f)
        }
        canvas.drawLine(195f, 12f, 275f, 12f, stroke)
        canvas.drawLine(283f, 12f, 363f, 12f, stroke)
        ring(279, 12, 3.5f)
        box(211, 33, 135, 38)
        box(9, 83, 129, 35)
        repeat(6) { n ->
            val x = 484 + n * 12
            val star = Path()
            repeat(10) { i ->
                val angle = PI * i / 5 - PI / 2
                val radius = if (i % 2 == 0) 5f else 2.3f
                val px = x + radius * cos(angle).toFloat()
                val py = 13f + radius * sin(angle).toFloat()
                if (i == 0) star.moveTo(px, py) else star.lineTo(px, py)
            }
            star.close()
            canvas.drawPath(star, stroke)
            ring(x, 26, 4f)
            box(510 + n * 6, 36, 4, 6, .7f)
        }
        box(489, 48, 59, 3, 1f)
        box(522, 52, 8, 6)
        box(537, 52, 10, 5)
        repeat(6) { box(503 + it * 5, 65, 3, 6, .5f) }
        ring(543, 68, 5f)
        box(437, 91, 112, 29)
        canvas.drawLine(521f, 91f, 521f, 120f, stroke)
        ring(472, 135, 4f)
        box(479, 131, 57, 8, 2f)
        ring(545, 135, 6f)
        box(479, 151, 56, 7, 1f)
        box(540, 151, 8, 8, 1f)
        box(9, 178, 88, 34)
        canvas.drawLine(9f, 200f, 97f, 200f, stroke)
        box(9, 216, 88, 12, 2f)
        box(9, 232, 88, 20, 2f)
        canvas.drawLine(77f, 232f, 77f, 252f, stroke)
        canvas.drawLine(87f, 237f, 87f, 247f, stroke)
        canvas.drawLine(84f, 240f, 87f, 237f, stroke)
        canvas.drawLine(90f, 240f, 87f, 237f, stroke)
        box(9, 256, 88, 50, 5f)
        box(237, 270, 20, 12, 1f)
        box(261, 270, 26, 12, 1f)
        box(291, 270, 7, 12, 1f)
        box(302, 270, 18, 12, 1f)
        box(437, 224, 112, 62, 3f)
        canvas.drawLine(437f, 282f, 433f, 286f, stroke)
        box(485, 296, 22, 7, 1f)
        box(511, 296, 24, 7, 1f)
        ring(543, 299, 5f)
        canvas.restore()
        canvas.save()
        canvas.scale(width / screenWidth, height / screenHeight)
        canvas.translate((screenWidth - caption.width) / 2, captionBottom - caption.height)
        caption.draw(canvas)
        canvas.restore()
    }
}
