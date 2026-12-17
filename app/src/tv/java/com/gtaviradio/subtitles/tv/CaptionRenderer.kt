package com.gtaviradio.subtitles.tv

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import kotlin.math.roundToInt
internal class CaptionRenderer(private val context: AccessibilityService) {
    enum class IndicatorState { LISTENING, LOCKED, ALERT }

    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val expire = Runnable { clear() }
    private val expirePolice = Runnable { clearPolice() }
    private val expireRadio = Runnable { clearRadioStream(immediate = false) }
    private val delayedRadioClear = Runnable { clearRadioStream(immediate = false) }
    private var testRadioNext: Runnable? = null
    private var testActive = false
    private val expireTest = Runnable {
        testActive = false
        testRadioNext?.let { main.removeCallbacks(it) }
        testRadioNext = null
        clear()
        clearPolice()
        clearRadioStream()
        if (!TvSubtitleService.running) {
            hideIndicator()
        } else {
            setIndicatorState(IndicatorState.LISTENING)
        }
    }
    private var view: CaptionView? = null
    private var policeView: PoliceRadioView? = null
    private var radioView: RadioStreamView? = null
    private var radioFadeOutPending = false
    private var indicator: EsIndicatorView? = null
    private var indicatorState = IndicatorState.LISTENING

    fun showIndicator() {
        if (indicator != null) return
        val display = context.resources.displayMetrics
        val scale = CaptionGeometry.scaleFor(display)
        val badge = EsIndicatorView(context, scale).apply { setState(indicatorState) }
        windows.addView(badge, indicatorWindowParameters(scale))
        indicator = badge
    }

    fun setIndicatorState(state: IndicatorState) {
        if (indicatorState == state) return
        indicatorState = state
        indicator?.setState(state)
    }

    fun hideIndicator() {
        val badge = indicator ?: return
        indicator = null
        if (badge.isAttachedToWindow) windows.removeViewImmediate(badge)
    }

    fun show(caption: TvCaption, durationMs: Long? = null) {
        main.removeCallbacks(expire)
        val appearance = CaptionAppearance.read(context)
        if (!appearance.npcEnabled || caption.text.isBlank()) {
            clear()
            return
        }
        val geometry = CaptionGeometry(context.resources.displayMetrics, appearance)
        val window = windowParameters(geometry.width, geometry.height, geometry.margin, geometry.topAligned)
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

    fun showPolice(caption: TvCaption, durationMs: Long? = null) {
        main.removeCallbacks(expirePolice)
        val appearance = CaptionAppearance.read(context)
        if (!appearance.policeEnabled || caption.text.isBlank()) {
            clearPolice()
            return
        }
        val display = context.resources.displayMetrics
        val window = policeWindowParameters(display, appearance.policeSize, appearance.safeMarginPct())
        val existing = policeView
        if (existing == null) {
            val panel = PoliceRadioView(context)
            windows.addView(panel, window)
            policeView = panel
        } else {
            windows.updateViewLayout(existing, window)
        }
        policeView?.setCaption(caption, appearance)
        durationMs?.let { main.postDelayed(expirePolice, it) }
    }

    fun showRadioStream(caption: TvCaption, durationMs: Long? = null, clearDelayMs: Long = 0L) {
        main.removeCallbacks(expireRadio)
        val appearance = CaptionAppearance.read(context)
        if (!appearance.radioEnabled) {
            clearRadioStream(immediate = true)
            return
        }
        val hasHeader = caption.pack == "radio" || caption.pack == "music"
        if (caption.text.isBlank() && !hasHeader) {
            if (clearDelayMs > 0L && radioView != null) {
                main.removeCallbacks(delayedRadioClear)
                main.postDelayed(delayedRadioClear, clearDelayMs)
            } else {
                clearRadioStream(immediate = clearDelayMs == 0L)
            }
            return
        }
        main.removeCallbacks(delayedRadioClear)
        val display = context.resources.displayMetrics
        val window = radioWindowParameters(display, appearance.safeMarginPct())
        val existing = radioView
        if (existing == null) {
            if (caption.text.isBlank()) {
                // Avoid popping up an empty header before the first lyric/line arrives
                return
            }
            val panel = RadioStreamView(context).apply {
                alpha = 0f
                translationX = window.width * 0.04f
            }
            windows.addView(panel, window)
            radioView = panel
            radioFadeOutPending = false
            panel.setCaption(caption, appearance, animate = true)
            panel.animate().cancel()
            panel.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(260L)
                .setInterpolator(DecelerateInterpolator(2f))
                .start()
        } else {
            if (radioFadeOutPending) {
                radioFadeOutPending = false
                existing.animate().cancel()
                existing.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(200L)
                    .setInterpolator(DecelerateInterpolator(2f))
                    .start()
            }
            windows.updateViewLayout(existing, window)
            existing.setCaption(caption, appearance, animate = true)
        }
        durationMs?.let { main.postDelayed(expireRadio, it) }
    }

    fun showTestOverlay(appearance: CaptionAppearance, durationMs: Long = 15000L) {
        main.removeCallbacks(expireTest)
        testRadioNext?.let { main.removeCallbacks(it) }
        testRadioNext = null
        testActive = true
        val radioSample = TvCaption("今夜绝不回头。", "Never looking back tonight.")
            .tagged("radio", "Flash FM")
            .withMeta("", "Flash FM", "banter", "Flash FM")
        val radioSampleNext = TvCaption("欢迎回到罪恶城 Flash FM，霓虹正在海滨大道上为你闪耀。", "Welcome back to Flash FM, neon is shining down Ocean Drive.")
            .tagged("radio", "Flash FM")
            .withMeta("", "Flash FM", "banter", "Flash FM")
        val npcSample = TvCaption("小心前面那辆车，右转进小巷！", "Watch out for that car, turn right into the alley!").tagged("npc", "")
        val policeSample = TvCaption("所有单位注意，嫌疑车辆正沿海岸公路向北逃逸。", "All units, suspect heading north on coastal highway.")
            .tagged("police", "")

        if (appearance.npcEnabled) show(npcSample, durationMs) else clear()
        if (appearance.radioEnabled) {
            showRadioStream(radioSample, durationMs)
            val next = Runnable {
                if (testActive) showRadioStream(radioSampleNext, (durationMs - 2500L).coerceAtLeast(1000L))
            }
            testRadioNext = next
            main.postDelayed(next, 2500L)
        } else {
            clearRadioStreamImmediate()
        }
        if (appearance.policeEnabled) showPolice(policeSample, durationMs) else clearPolice()
        showIndicator()
        setIndicatorState(IndicatorState.LOCKED)
        main.postDelayed(expireTest, durationMs)
    }

    fun clear() {
        main.removeCallbacks(expire)
        val subtitle = view ?: return
        view = null
        if (subtitle.isAttachedToWindow) windows.removeViewImmediate(subtitle)
    }

    fun clearPolice() {
        main.removeCallbacks(expirePolice)
        val panel = policeView ?: return
        policeView = null
        if (panel.isAttachedToWindow) windows.removeViewImmediate(panel)
    }

    fun clearRadioStream(immediate: Boolean = false) {
        main.removeCallbacks(expireRadio)
        main.removeCallbacks(delayedRadioClear)
        if (immediate) {
            clearRadioStreamImmediate()
            return
        }
        val panel = radioView ?: return
        if (radioFadeOutPending) return
        radioFadeOutPending = true
        panel.animate().cancel()
        panel.animate()
            .alpha(0f)
            .translationX(panel.width * 0.03f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .withEndAction {
                if (radioFadeOutPending && radioView === panel) {
                    clearRadioStreamImmediate()
                }
            }
            .start()
    }

    private fun clearRadioStreamImmediate() {
        main.removeCallbacks(expireRadio)
        main.removeCallbacks(delayedRadioClear)
        radioFadeOutPending = false
        val panel = radioView ?: return
        radioView = null
        panel.cancelAnimations()
        if (panel.isAttachedToWindow) windows.removeViewImmediate(panel)
    }

    fun clearAll() {
        main.removeCallbacks(expireTest)
        testRadioNext?.let { main.removeCallbacks(it) }
        testRadioNext = null
        testActive = false
        clear()
        clearPolice()
        clearRadioStreamImmediate()
        hideIndicator()
    }

    companion object {
        fun windowParameters(width: Int, height: Int, margin: Int, topAligned: Boolean = false) = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (topAligned) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            y = margin
            alpha = 1f
            title = "GTA VI EchoSub subtitles"
        }

        fun indicatorWindowParameters(scale: Float) = WindowManager.LayoutParams(
            (44 * scale).roundToInt().coerceAtLeast(24),
            (22 * scale).roundToInt().coerceAtLeast(14),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = (18 * scale).roundToInt()
            y = (16 * scale).roundToInt()
            alpha = 0.78f
            title = "GTA VI EchoSub indicator"
        }

        fun policeWindowParameters(
            display: DisplayMetrics,
            cardSize: CaptionAppearance.PoliceCardSize = CaptionAppearance.PoliceCardSize.STANDARD,
            safeMarginPct: Int = 0
        ): WindowManager.LayoutParams {
            val screenW = display.widthPixels.toFloat()
            val screenH = display.heightPixels.toFloat()
            val safeInsetX = screenW * (safeMarginPct / 100f)
            val safeInsetY = screenH * (safeMarginPct / 100f)
            val hudW = minOf(screenW, screenH * (16f / 9f))
            val hudH = minOf(screenH, screenW * (9f / 16f))
            val panelW = (hudW * cardSize.widthRatio).roundToInt().coerceAtLeast(1)
            val panelMaxH = (hudH * cardSize.maxHeightRatio).roundToInt().coerceAtLeast(1)
            return WindowManager.LayoutParams(
                panelW,
                panelMaxH,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (screenW * 0.0155f + safeInsetX).roundToInt()
                y = (screenH * 0.119f + safeInsetY).roundToInt()
                alpha = 1f
                title = "GTA VI EchoSub dispatch"
            }
        }

        fun radioWindowParameters(display: DisplayMetrics, safeMarginPct: Int = 0): WindowManager.LayoutParams {
            val screenW = display.widthPixels.toFloat()
            val screenH = display.heightPixels.toFloat()
            val safeInsetX = screenW * (safeMarginPct / 100f)
            val safeInsetY = screenH * (safeMarginPct / 100f)
            val hudW = minOf(screenW, screenH * (16f / 9f))
            val hudH = minOf(screenH, screenW * (9f / 16f))
            val panelW = (hudW * 0.242f).roundToInt().coerceAtLeast(1)
            val panelMaxH = (hudH * 0.26f).roundToInt().coerceAtLeast(1)
            return WindowManager.LayoutParams(
                panelW,
                panelMaxH,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = (screenW * 0.0155f + safeInsetX).roundToInt()
                y = (screenH * 0.546f + safeInsetY).roundToInt()
                alpha = 1f
                title = "GTA VI EchoSub radio stream"
            }
        }
    }
}

