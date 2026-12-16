package com.gtaviradio.subtitles.tv

import android.graphics.Color
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/** The HUD remains in the layout to keep both previews at the same aspect ratio. */
internal class HdmiPreview(private val hud: CaptionHudView) {
    val frame = FrameLayout(hud.context)
    private val hint = TextView(hud.context).apply {
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setBackgroundColor(0xff432b4e.toInt())
    }
    private var video: TvView? = null
    private var current: HdmiInput? = null
    private val timeout = Runnable { unavailable() }

    init {
        frame.addView(hud, FrameLayout.LayoutParams(-1, -2))
        frame.addView(hint, FrameLayout.LayoutParams(-1, -1))
        hint.visibility = View.GONE
    }

    fun reset() {
        current = null
        release()
        hud.visibility = View.VISIBLE
        hint.visibility = View.GONE
    }

    private fun release() {
        frame.removeCallbacks(timeout)
        val old = video ?: return
        video = null
        runCatching { old.reset() }
        frame.removeView(old)
    }

    private fun unavailable() {
        release()
        hint.text = "${current?.label} · 无法预览\n请检查信号或电视的预览权限"
        hint.visibility = View.VISIBLE
    }

    fun show(input: HdmiInput?) {
        if (input == current && hud.visibility == View.INVISIBLE) return
        release()
        current = input
        hud.visibility = View.INVISIBLE
        hint.visibility = View.VISIBLE
        hint.text = when {
            input == null -> "电视未提供 HDMI 输入"
            input.state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "${input.label} · 待机"
            input.unavailable -> "${input.label} · 未连接"
            input.id == null -> "${input.label} · 系统未开放画面预览"
            else -> "${input.label} · 正在等待画面…"
        }
        val id = input?.id ?: return
        if (input.unavailable) return
        try {
            val view = TvView(frame.context)
            video = view
            view.isFocusable = false
            view.isFocusableInTouchMode = false
            frame.addView(view, 1, FrameLayout.LayoutParams(-1, -1))
            view.setCallback(object : TvView.TvInputCallback() {
                override fun onVideoAvailable(inputId: String) {
                    if (video !== view) return
                    frame.removeCallbacks(timeout)
                    hint.visibility = View.GONE
                }
                override fun onVideoUnavailable(inputId: String, reason: Int) {
                    if (video !== view) return
                    hint.visibility = View.VISIBLE
                    frame.removeCallbacks(timeout)
                    frame.postDelayed(timeout, 5000)
                }
                override fun onConnectionFailed(inputId: String) {
                    if (video === view) unavailable()
                }
                override fun onDisconnected(inputId: String) = onConnectionFailed(inputId)
            })
            view.setStreamVolume(0f)
            frame.postDelayed(timeout, 5000)
            view.tune(id, TvContract.buildChannelUriForPassthroughInput(id))
        } catch (_: RuntimeException) {
            unavailable()
        }
    }
}
