package com.gtaviradio.subtitles.tv

internal object CaptionHistory {
    data class Entry(
        val timestampMs: Long,
        val pack: String,
        val title: String,
        val text: String,
        val source: String
    )

    private const val MAX_ENTRIES = 25
    private val entries = ArrayDeque<Entry>(MAX_ENTRIES + 1)

    @Synchronized
    fun record(caption: TvCaption) {
        val text = caption.text.trim()
        val source = caption.source.trim()
        if (text.isEmpty() && source.isEmpty()) return
        val pack = caption.pack.ifBlank { "npc" }
        val title = caption.stationZh.ifBlank { caption.stationEn.ifBlank { caption.title.trimEnd('：', ':') } }
        val last = entries.firstOrNull()
        if (last != null && last.pack == pack && last.text == text && last.source == source) {
            return
        }
        entries.addFirst(Entry(System.currentTimeMillis(), pack, title, text, source))
        while (entries.size > MAX_ENTRIES) {
            entries.removeLast()
        }
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
