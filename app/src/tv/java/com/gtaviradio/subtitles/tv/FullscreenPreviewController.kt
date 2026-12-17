package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

internal class FullscreenPreviewController(
    private val context: Context,
    private val px: (Int) -> Int,
    private val onDismissRequested: () -> Unit,
    private val onHidden: (restoreFocus: Boolean) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: FrameLayout? = null
    private var hud: CaptionHudView? = null
    private var countdown: TextView? = null
    private var ticker: Runnable? = null

    var isActive: Boolean = false
        private set

    fun attachTo(host: FrameLayout) {
        val fsHud = CaptionHudView(context).apply {
            isClickable = false
            isFocusable = false
        }
        val fsCountdown = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(15).toFloat())
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            setLineSpacing(px(2).toFloat(), 1f)
            gravity = Gravity.CENTER
            setPadding(px(18), px(10), px(18), px(10))
            background = GradientDrawable().apply {
                setColor(0xD81B1124.toInt())
                cornerRadius = px(12).toFloat()
                setStroke(px(1).coerceAtLeast(2), 0xAAFF88B4.toInt())
            }
            isClickable = false
            isFocusable = false
        }
        val fsOverlay = FrameLayout(context).apply {
            setBackgroundColor(0xff120b18.toInt())
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener {
                onDismissRequested()
            }
        }
        val dm = context.resources.displayMetrics
        val (hudW, hudH) = if (dm.widthPixels * 9 >= dm.heightPixels * 16) {
            (dm.heightPixels * 16 / 9) to dm.heightPixels
        } else {
            dm.widthPixels to (dm.widthPixels * 9 / 16)
        }
        fsOverlay.addView(fsHud, FrameLayout.LayoutParams(hudW, hudH, Gravity.CENTER))
        fsOverlay.addView(fsCountdown, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        host.addView(fsOverlay, FrameLayout.LayoutParams(-1, -1))
        overlay = fsOverlay
        hud = fsHud
        countdown = fsCountdown
    }

    fun show(settings: CaptionAppearance, durationMs: Long = 15_000L) {
        val root = overlay ?: return
        val hudView = hud ?: return
        val badge = countdown ?: return
        hide(restoreFocus = false)
        val endTimeMs = SystemClock.uptimeMillis() + durationMs
        isActive = true
        root.visibility = View.VISIBLE
        root.requestFocus()

        fun updateCountdown() {
            val remainSec = (((endTimeMs - SystemClock.uptimeMillis()) + 999L) / 1000L).coerceAtLeast(1L)
            badge.text = "$remainSec 秒\n按任意键退出"
        }
        updateCountdown()
        val task = object : Runnable {
            override fun run() {
                if (!isActive) return
                val remain = endTimeMs - SystemClock.uptimeMillis()
                if (remain <= 0L) {
                    hide(restoreFocus = true)
                    return
                }
                updateCountdown()
                handler.postDelayed(this, 250L)
            }
        }
        ticker = task
        handler.postDelayed(task, 250L)
        hudView.startDemo(settings, durationMs) {
            if (isActive) hide(restoreFocus = true)
        }
    }

    fun hide(restoreFocus: Boolean = true) {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
        hud?.stopDemo()
        isActive = false
        overlay?.visibility = View.GONE
        onHidden(restoreFocus)
    }
}
