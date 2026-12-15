package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import kotlin.math.roundToInt

internal class CaptionRenderer(private val context: Context, private val accessibility: Boolean = false) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val expire = Runnable { clear() }
    private var view: CaptionView? = null

    val isAttached: Boolean get() = view?.isAttachedToWindow == true

    fun show(caption: TvCaption, durationMs: Long? = null) {
        main.removeCallbacks(expire)
        if (caption.text.isBlank()) {
            clear()
            return
        }
        val appearance = CaptionAppearance.read(context)
        val display = context.resources.displayMetrics
        val scale = minOf(display.widthPixels / 1920f, display.heightPixels / 1080f)
        val window = windowParameters(
            (display.widthPixels * 0.90f).roundToInt(),
            (display.heightPixels * 0.32f).roundToInt(),
            (appearance.bottomMarginDp * display.density).roundToInt(), accessibility
        )
        val existing = view
        if (existing == null) {
            val subtitle = CaptionView(context)
            windows.addView(subtitle, window)
            view = subtitle
        } else {
            windows.updateViewLayout(existing, window)
        }
        view?.setCaption(caption, appearance, scale)
        durationMs?.let { main.postDelayed(expire, it) }
    }

    fun clear() {
        main.removeCallbacks(expire)
        val subtitle = view ?: return
        view = null
        if (subtitle.isAttachedToWindow) windows.removeViewImmediate(subtitle)
    }

    companion object {
        fun windowParameters(width: Int, height: Int, bottomMargin: Int, accessibility: Boolean = false) = WindowManager.LayoutParams(
            width, height, if (accessibility) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = bottomMargin
            // Android 12+ blocks touch pass-through above the untrusted overlay opacity limit.
            alpha = if (accessibility) 1f else 0.8f
            title = "GTA VI EchoSub subtitles"
        }
    }
}
