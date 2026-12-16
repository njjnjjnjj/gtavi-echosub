package com.gtaviradio.subtitles.tv

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import kotlin.math.roundToInt

internal class CaptionRenderer(private val context: AccessibilityService) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val expire = Runnable { clear() }
    private var view: CaptionView? = null

    fun show(caption: TvCaption, durationMs: Long? = null) {
        main.removeCallbacks(expire)
        if (caption.text.isBlank()) {
            clear()
            return
        }
        val appearance = CaptionAppearance.read(context)
        val geometry = CaptionGeometry(context.resources.displayMetrics, appearance)
        val window = windowParameters(geometry.width, geometry.height, geometry.margin)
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

    fun clear() {
        main.removeCallbacks(expire)
        val subtitle = view ?: return
        view = null
        if (subtitle.isAttachedToWindow) windows.removeViewImmediate(subtitle)
    }

    companion object {
        fun windowParameters(width: Int, height: Int, bottomMargin: Int) = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = bottomMargin
            alpha = 1f
            title = "GTA VI EchoSub subtitles"
        }
    }
}

internal class CaptionGeometry(display: DisplayMetrics, appearance: CaptionAppearance) {
    val width = (display.widthPixels * .90f).roundToInt()
    val height = (display.heightPixels * .32f).roundToInt()
    val margin = (appearance.bottomMarginDp * display.density).roundToInt()
        .coerceIn(0, display.heightPixels - height)
    val scale = minOf(display.widthPixels / 1920f, display.heightPixels / 1080f)
}
