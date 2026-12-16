package com.gtaviradio.subtitles.tv

import android.graphics.Color
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.media.tv.TvTrackInfo
import android.media.tv.TvView
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** The HUD remains in the layout to keep both previews at the same aspect ratio. */
internal class HdmiPreview(private val hud: CaptionHudView) {
    val frame = FrameLayout(hud.context).apply {
        clipChildren = true
        clipToPadding = true
        setBackgroundColor(BG_IDLE)
    }
    private val hint = TextView(hud.context).apply {
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setBackgroundColor(BG_IDLE)
    }
    private var video: TvView? = null
    private var current: HdmiInput? = null
    private var videoAspectRatio: Float? = null
    private val timeout = Runnable { unavailable() }

    init {
        frame.addView(hud, FrameLayout.LayoutParams(-1, -2))
        frame.addView(hint, FrameLayout.LayoutParams(-1, -1))
        frame.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                fitVideoToFrame()
            }
        }
        hint.visibility = View.GONE
    }

    fun reset() {
        current = null
        release()
        frame.setBackgroundColor(BG_IDLE)
        hud.visibility = View.VISIBLE
        hint.visibility = View.GONE
    }

    private fun release() {
        frame.removeCallbacks(timeout)
        videoAspectRatio = null
        val old = video ?: return
        video = null
        runCatching { old.reset() }
        frame.removeView(old)
    }

    private fun unavailable() {
        release()
        frame.setBackgroundColor(BG_IDLE)
        hint.text = "${current?.label} · 无法预览\n请检查信号或电视的预览权限"
        hint.visibility = View.VISIBLE
    }

    private fun updateVideoAspectRatio(view: TvView, tracks: List<TvTrackInfo>? = null) {
        val videoTracks = tracks?.filter { it.type == TvTrackInfo.TYPE_VIDEO }
            ?: runCatching { view.getTracks(TvTrackInfo.TYPE_VIDEO) }.getOrNull().orEmpty()
        val selectedId = runCatching { view.getSelectedTrack(TvTrackInfo.TYPE_VIDEO) }.getOrNull()
        val track = videoTracks.firstOrNull { it.id == selectedId && it.videoWidth > 0 && it.videoHeight > 0 }
            ?: videoTracks.firstOrNull { it.videoWidth > 0 && it.videoHeight > 0 }
        if (track != null) {
            val par = track.videoPixelAspectRatio.takeIf { it > 0f } ?: 1f
            videoAspectRatio = (track.videoWidth * par) / track.videoHeight.toFloat()
        }
        fitVideoToFrame()
    }

    private fun fitVideoToFrame() {
        val view = video ?: return
        val fw = frame.width
        val fh = frame.height
        if (fw <= 0 || fh <= 0) return
        val ratio = videoAspectRatio ?: DEFAULT_ASPECT_RATIO
        val frameRatio = fw.toFloat() / fh.toFloat()
        val (targetW, targetH) = if (frameRatio > ratio) {
            (fh * ratio).roundToInt().coerceIn(1, fw) to fh
        } else {
            fw to (fw / ratio).roundToInt().coerceIn(1, fh)
        }
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width != targetW || lp.height != targetH || lp.gravity != Gravity.CENTER) {
            lp.width = targetW
            lp.height = targetH
            lp.gravity = Gravity.CENTER
            view.layoutParams = lp
        }
    }

    fun show(input: HdmiInput?) {
        if (input == current && hud.visibility == View.INVISIBLE) return
        release()
        current = input
        frame.setBackgroundColor(BG_IDLE)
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
            frame.addView(view, 1, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            fitVideoToFrame()
            view.setCallback(object : TvView.TvInputCallback() {
                override fun onVideoAvailable(inputId: String) {
                    if (video !== view) return
                    frame.removeCallbacks(timeout)
                    frame.setBackgroundColor(BG_VIDEO)
                    hint.visibility = View.GONE
                    updateVideoAspectRatio(view)
                }
                override fun onVideoUnavailable(inputId: String, reason: Int) {
                    if (video !== view) return
                    frame.setBackgroundColor(BG_IDLE)
                    hint.visibility = View.VISIBLE
                    frame.removeCallbacks(timeout)
                    frame.postDelayed(timeout, 5000)
                }
                override fun onTracksChanged(inputId: String, tracks: MutableList<TvTrackInfo>) {
                    if (video === view) updateVideoAspectRatio(view, tracks)
                }
                override fun onTrackSelected(inputId: String, type: Int, trackId: String?) {
                    if (video === view && type == TvTrackInfo.TYPE_VIDEO) updateVideoAspectRatio(view)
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

    private companion object {
        const val BG_IDLE = 0xff432b4e.toInt()
        const val BG_VIDEO = 0xff000000.toInt()
        const val DEFAULT_ASPECT_RATIO = 16f / 9f
    }
}
