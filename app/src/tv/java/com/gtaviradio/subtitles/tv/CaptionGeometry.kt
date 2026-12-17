package com.gtaviradio.subtitles.tv

import android.util.DisplayMetrics
import kotlin.math.roundToInt

internal class CaptionGeometry(display: DisplayMetrics, appearance: CaptionAppearance) {
    val topAligned = appearance.layout == CaptionAppearance.LayoutPosition.BELOW_COMPASS
    private val safeInsetFrac = appearance.safeMarginPct() / 100f
    val width = (display.widthPixels * (.90f - 2f * safeInsetFrac).coerceAtLeast(0.65f)).roundToInt()
    val height = (display.heightPixels * .32f).roundToInt()
    private val safeVerticalPx = (display.heightPixels * safeInsetFrac).roundToInt()
    val margin = ((appearance.activeMarginDp() * display.density).roundToInt() + safeVerticalPx)
        .coerceIn(0, display.heightPixels - height)
    val scale = scaleFor(display)

    companion object {
        fun scaleFor(display: DisplayMetrics) =
            minOf(display.widthPixels / 1920f, display.heightPixels / 1080f)
    }
}
