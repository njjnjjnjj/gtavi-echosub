package com.gtaviradio.subtitles.tv

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal suspend fun playDemo(
    context: Context,
    renderer: CaptionRenderer,
    canContinue: () -> Boolean = { true },
    onReady: () -> Unit
) {
    val startedAt = SystemClock.elapsedRealtime()
    var previous: DemoSubtitleTimeline.Cue? = null
    var previousAppearance: String? = null
    var ready = false
    while (currentCoroutineContext().isActive) {
        if (!canContinue()) return
        val appearance = CaptionAppearance.read(context)
        val cue = DemoSubtitleTimeline.displayAt(SystemClock.elapsedRealtime() - startedAt, appearance.offsetMs)
        val signature = "${appearance.mode}:${appearance.size}:${appearance.bottomMarginDp}"
        if (cue != previous || signature != previousAppearance) {
            renderer.show(TvCaption(cue.text, cue.source).tagged(cue.pack))
            previous = cue
            previousAppearance = signature
        }
        if (!ready && renderer.isAttached) {
            ready = true
            onReady()
        }
        delay(50)
    }
}
