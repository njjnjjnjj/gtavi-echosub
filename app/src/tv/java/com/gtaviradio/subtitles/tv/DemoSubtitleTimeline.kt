package com.gtaviradio.subtitles.tv

internal object DemoSubtitleTimeline {
    data class Cue(val text: String, val source: String, val pack: String = "")

    const val PERIOD_MS = 20_000L
    private const val SLOT_MS = 5_000L
    private const val VISIBLE_MS = 4_000L
    private val cues = listOf(
        Cue("欢迎来到洛圣都。", "Demo radio: welcome to Los Santos.", "radio"),
        Cue("沿着海岸，一路向前。", "Demo lyrics: follow the coast, keep moving.", "music"),
        Cue("嘿，路上小心。", "Demo NPC: hey, take care out there.", "npc"),
        Cue("收到，正在前往。", "Demo dispatch: copy, on our way.", "police")
    )

    fun displayAt(elapsedMs: Long, offsetMs: Int): Cue {
        val seconds = elapsedMs.coerceAtLeast(0) / 1_000
        val timer = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
        val cue = at(elapsedMs, offsetMs)
            ?: Cue("请切换 HDMI，观察测试计时是否继续变化。", "Switch to HDMI and watch the timer.")
        return Cue("[悬浮测试 $timer] ${cue.text}", cue.source, cue.pack)
    }

    fun at(elapsedMs: Long, offsetMs: Int): Cue? {
        val position = elapsedMs - offsetMs.coerceIn(-500, 500)
        if (position < 0) return null
        val phase = position % PERIOD_MS
        if (phase % SLOT_MS >= VISIBLE_MS) return null
        return cues[(phase / SLOT_MS).toInt()]
    }
}
