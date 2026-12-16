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
        color = 0xff9b83aa.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.0f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val frameBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x77e6dce9.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
    }
    private val riflePath = Path().apply {
        // AK-style rifle wireframe matching GTA VI HUD (558x314 coordinate space)
        moveTo(488.5f, 46.5f)
        lineTo(493.0f, 46.5f)
        lineTo(493.5f, 45.6f)
        lineTo(494.6f, 45.6f)
        lineTo(495.0f, 46.5f)
        lineTo(516.2f, 46.5f)
        lineTo(516.8f, 45.8f)
        lineTo(526.8f, 45.8f)
        lineTo(530.5f, 47.4f)
        lineTo(536.2f, 48.6f)
        lineTo(549.6f, 50.6f)
        lineTo(548.2f, 58.2f)
        lineTo(536.0f, 54.4f)
        lineTo(533.2f, 54.8f)
        lineTo(531.6f, 51.6f)
        lineTo(528.8f, 53.6f)
        lineTo(525.2f, 51.6f)
        lineTo(521.4f, 51.6f)
        lineTo(519.2f, 57.8f)
        lineTo(516.5f, 57.4f)
        lineTo(518.4f, 51.4f)
        lineTo(503.0f, 51.1f)
        lineTo(501.2f, 49.2f)
        lineTo(488.5f, 49.2f)
        close()
    }
    private val chatBubblePath = Path().apply {
        // Bottom-right speech bubble with continuous outward bottom-left tail
        val l = 437.1f
        val t = 219.5f
        val r = 549.4f
        val b = 281.2f
        val cr = 3.2f
        moveTo(l + cr, t)
        lineTo(r - cr, t)
        quadTo(r, t, r, t + cr)
        lineTo(r, b - cr)
        quadTo(r, b, r - cr, b)
        lineTo(433.6f, b)
        lineTo(l, b - 4.6f)
        lineTo(l, t + cr)
        quadTo(l, t, l + cr, t)
        close()
    }
    private val sampleRadio = TvCaption("沿着海岸走。", "Follow the coast.")
        .tagged("radio", "Flash FM")
        .withMeta("", "Flash FM", "banter", "Flash FM")
    private val sampleNpc = TvCaption("小心前面那辆车！", "Watch out for that car!").tagged("npc", "")
    private val caption = CaptionView(context).apply { enableHudHighlight() }
    private val radioStream = RadioStreamView(context)
    private var showSideStream = true
    private var radioX = 0f
    private var radioY = 0f
    private var captionTop = 0f
    private var captionBottom = 0f
    private var topAligned = false
    private var screenWidth = 1f
    private var screenHeight = 1f

    fun update(settings: CaptionAppearance) {
        val display = resources.displayMetrics
        screenWidth = display.widthPixels.toFloat()
        screenHeight = display.heightPixels.toFloat()
        val geometry = CaptionGeometry(display, settings)
        topAligned = geometry.topAligned
        captionTop = geometry.margin.toFloat()
        captionBottom = screenHeight - geometry.margin
        // Lay out at output resolution so font rounding and line wrapping match the overlay.
        caption.layout(0, 0, geometry.width, geometry.height)
        showSideStream = settings.radioLayout == CaptionAppearance.RadioLayout.SIDE_STREAM
        if (showSideStream) {
            val radioParams = CaptionRenderer.radioWindowParameters(display)
            radioStream.layout(0, 0, radioParams.width, radioParams.height)
            radioStream.setCaption(sampleRadio, settings, animate = false)
            radioX = screenWidth - radioParams.x - radioParams.width
            radioY = radioParams.y.toFloat()
        }
        val radioFirst = settings.multiGroupPriority == CaptionAppearance.MultiGroupPriority.RADIO_FIRST
        val first = if (radioFirst) sampleRadio else sampleNpc
        val second = if (radioFirst) sampleNpc else sampleRadio
        val cue = if (showSideStream) {
            sampleNpc
        } else if (settings.multiGroupMode == CaptionAppearance.MultiGroupMode.STACKED) {
            first.copy(secondary = second)
        } else {
            sampleRadio
        }
        caption.setCaption(cue, settings, geometry.scale)
        val edgeLabel = if (topAligned) "距顶部" else "距底部"
        contentDescription = "字幕预览，${settings.layout.label}，${settings.radioLayout.label}，${settings.alignment.label}，$edgeLabel ${settings.activeMarginDp()} dp"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(w * 9 / 16, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xff472d54.toInt())
        canvas.save()
        canvas.scale(width / 558f, height / 314f)
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float = 0f) {
            canvas.drawRoundRect(x, y, x + w, y + h, r, r, stroke)
        }
        fun ring(x: Float, y: Float, r: Float) = canvas.drawCircle(x, y, r, stroke)

        // Top-left: 3 status icons + bars
        repeat(3) { i ->
            val cy = 12.7f + i * 9.7f
            ring(13.5f, cy, 3.1f)
            box(19.3f, cy - 2.8f, 38.5f, 5.6f, 1.2f)
        }

        // Top-center: compass bar + center marker + mission/objective box
        canvas.drawLine(195.3f, 11.7f, 275.4f, 11.7f, stroke)
        canvas.drawLine(282.6f, 11.7f, 362.7f, 11.7f, stroke)
        ring(279.0f, 11.7f, 3.6f)
        box(210.6f, 31.9f, 136.8f, 37.8f)

        // Left-upper: native tip / notification box
        box(8.6f, 81.4f, 129.5f, 34.5f)

        // Top-right: 6 wanted stars + 6 circles
        repeat(6) { n ->
            val sx = 484.2f + n * 12.0f
            val star = Path()
            repeat(10) { i ->
                val angle = PI * i / 5 - PI / 2
                val radius = if (i % 2 == 0) 4.6f else 2.0f
                val px = sx + radius * cos(angle).toFloat()
                val py = 12.4f + radius * sin(angle).toFloat()
                if (i == 0) star.moveTo(px, py) else star.lineTo(px, py)
            }
            star.close()
            canvas.drawPath(star, stroke)
            ring(487.5f + n * 11.5f, 25.0f, 3.8f)
        }

        // Top-right: "00 000" ammo counter
        box(516.8f, 34.5f, 4.2f, 6.4f, 1.2f)
        box(522.6f, 34.5f, 4.2f, 6.4f, 1.2f)
        box(532.4f, 34.5f, 4.2f, 6.4f, 1.2f)
        box(538.2f, 34.5f, 4.2f, 6.4f, 1.2f)
        box(544.0f, 34.5f, 4.2f, 6.4f, 1.2f)

        // Top-right: weapon rifle silhouette
        canvas.drawPath(riflePath, stroke)

        // Top-right: "00,000" money counter + coin circle
        box(502.8f, 63.0f, 4.2f, 6.6f, 1.2f)
        box(508.4f, 63.0f, 4.2f, 6.6f, 1.2f)
        canvas.drawLine(514.6f, 68.6f, 514.0f, 70.4f, stroke)
        box(517.2f, 63.0f, 4.2f, 6.6f, 1.2f)
        box(522.8f, 63.0f, 4.2f, 6.6f, 1.2f)
        box(528.4f, 63.0f, 4.2f, 6.6f, 1.2f)
        ring(543.8f, 66.2f, 5.2f)

        // Right-middle: split box + 2 progress/status rows
        box(437.1f, 88.6f, 112.3f, 29.3f)
        canvas.drawLine(521.8f, 88.6f, 521.8f, 117.9f, stroke)
        ring(472.2f, 132.6f, 3.8f)
        box(479.0f, 129.0f, 56.5f, 7.2f, 1.8f)
        ring(544.5f, 132.6f, 5.6f)
        box(478.3f, 147.8f, 56.8f, 7.2f, 1.8f)
        box(540.5f, 147.2f, 8.6f, 8.6f, 1.8f)

        // Bottom-left: stacked info panels + GPS turn box + minimap wireframe outline
        box(8.6f, 174.9f, 88.4f, 33.2f)
        canvas.drawLine(8.6f, 195.8f, 97.0f, 195.8f, stroke)
        box(8.6f, 212.0f, 88.4f, 11.4f, 2.4f)
        box(8.6f, 227.7f, 88.4f, 19.9f, 2.4f)
        canvas.drawLine(77.5f, 227.7f, 77.5f, 247.6f, stroke)
        canvas.drawLine(87.2f, 232.6f, 87.2f, 242.6f, stroke)
        canvas.drawLine(84.2f, 235.6f, 87.2f, 232.6f, stroke)
        canvas.drawLine(90.2f, 235.6f, 87.2f, 232.6f, stroke)
        box(8.6f, 250.8f, 88.4f, 48.9f, 5.5f)

        // Bottom-center: 4 HUD indicator slots
        box(236.5f, 263.8f, 20.6f, 12.4f, 1.5f)
        box(260.4f, 263.8f, 27.2f, 12.4f, 1.5f)
        box(291.0f, 263.8f, 8.0f, 12.4f, 1.5f)
        box(302.2f, 263.8f, 18.6f, 12.4f, 1.5f)

        // Bottom-right: speech/chat bubble + 2 bars + circle
        canvas.drawPath(chatBubblePath, stroke)
        box(484.9f, 290.8f, 23.2f, 6.5f, 1.6f)
        box(510.8f, 290.8f, 24.6f, 6.5f, 1.6f)
        ring(543.8f, 293.8f, 5.4f)
        canvas.restore()

        canvas.save()
        canvas.scale(width / screenWidth, height / screenHeight)
        if (showSideStream) {
            canvas.save()
            canvas.translate(radioX, radioY)
            radioStream.draw(canvas)
            canvas.restore()
        }
        val y = if (topAligned) captionTop else captionBottom - caption.height
        canvas.translate((screenWidth - caption.width) / 2, y)
        caption.draw(canvas)
        canvas.restore()
        canvas.drawRect(0.8f, 0.8f, width - 0.8f, height - 0.8f, frameBorder)
    }
}
