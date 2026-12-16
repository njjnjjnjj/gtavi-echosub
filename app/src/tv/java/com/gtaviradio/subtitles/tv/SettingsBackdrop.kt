package com.gtaviradio.subtitles.tv

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable

internal class SettingsBackdrop : Drawable() {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.scale(bounds.width() / 960f, bounds.height() / 540f)
        brush.shader = LinearGradient(0f, 520f, 640f, -240f,
            intArrayOf(0xff372441.toInt(), 0xff603d65.toInt(), 0xff925184.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 960f, 540f, brush)
        brush.shader = null
        brush.color = 0xff281932.toInt()
        fun palm(x: Float, y: Float, scale: Float, lean: Float, opacity: Int) {
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(scale, scale)
            canvas.rotate(lean)
            val silhouette = Path().apply {
                moveTo(-3f, 0f)
                quadTo(-14f, 105f, -2f, 300f)
                lineTo(16f, 300f)
                quadTo(-5f, 105f, 3f, 0f)
                close()
            }
            for (side in listOf(-1f, 1f)) {
                for (i in 0..5) {
                    val leaf = Path().apply {
                        moveTo(0f, 0f)
                        quadTo(41f, -52f, 86f, 0f)
                        for (j in 10 downTo 1) {
                            val t = j / 11f
                            val h = t * (1 - t)
                            lineTo(t * 86, -75 * h)
                            lineTo(t * 86 + 5, -12 * h + (j % 3) * 2)
                            lineTo(t * 86 - 4, -62 * h)
                        }
                        close()
                    }
                    val matrix = android.graphics.Matrix()
                    matrix.setRotate(i * 24f - 47f + side * 4f)
                    matrix.postScale(side * (1f - .055f * i), 1f - .04f * i)
                    silhouette.addPath(leaf, matrix)
                }
            }
            silhouette.fillType = Path.FillType.WINDING
            brush.alpha = opacity
            canvas.drawPath(silhouette, brush)
            canvas.restore()
        }
        palm(545f, 460f, .8f, -8f, 85)
        palm(647f, 397f, 1.15f, 9f, 95)
        palm(752f, 376f, 1.35f, 4f, 130)
        palm(863f, 449f, .94f, -9f, 115)
        palm(930f, 397f, 1.22f, 11f, 145)
        brush.alpha = 255
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { brush.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { brush.colorFilter = filter }
    override fun getOpacity() = PixelFormat.OPAQUE
}
