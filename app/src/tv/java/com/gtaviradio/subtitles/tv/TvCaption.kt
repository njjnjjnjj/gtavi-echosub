package com.gtaviradio.subtitles.tv

internal enum class CaptionMode(val label: String) {
    INLINE("双语同一行"), CHINESE("仅中文"), ORIGINAL("仅原文"), STACKED("双语上下行")
}

internal enum class CaptionKind(val fallback: String, val color: Int) {
    RADIO("电台", 0xffffcf65.toInt()),
    MUSIC("音乐", 0xffffcf65.toInt()),
    NPC("路人", 0xff70ebbb.toInt()),
    POLICE("警方无线电", 0xff79c9ff.toInt())
}

internal data class TvCaption(
    @JvmField val text: String,
    @JvmField val source: String = "",
    @JvmField val title: String = "",
    @JvmField val titleColor: Int = -1,
    @JvmField val secondary: TvCaption? = null,
    @JvmField val pack: String = "",
    @JvmField val stationZh: String = "",
    @JvmField val stationEn: String = "",
    @JvmField val category: String = "",
    @JvmField val trackTitle: String = ""
) {
    fun tagged(pack: String, station: String = ""): TvCaption {
        if (text.isBlank()) return this
        val kind = when (pack) {
            "radio" -> CaptionKind.RADIO
            "music" -> CaptionKind.MUSIC
            "npc" -> CaptionKind.NPC
            "police" -> CaptionKind.POLICE
            else -> return this
        }
        val name = when (kind) {
            CaptionKind.RADIO, CaptionKind.MUSIC -> station.substringBefore(" · ").trim().trimEnd('：', ':')
            else -> ""
        }
        return copy(title = name.ifBlank { kind.fallback } + "：", titleColor = kind.color, pack = pack)
    }

    fun withMeta(stationZh: String, stationEn: String, category: String, trackTitle: String): TvCaption =
        copy(stationZh = stationZh, stationEn = stationEn, category = category, trackTitle = trackTitle)

    fun forMode(mode: CaptionMode): TvCaption {
        val main = text.replace('\n', ' ').replace('\r', ' ').trim()
        val original = source.replace('\n', ' ').replace('\r', ' ').trim()
        val sec = secondary?.forMode(mode)
        return when (mode) {
            CaptionMode.CHINESE -> copy(text = main.ifBlank { original }, source = "", secondary = sec)
            CaptionMode.ORIGINAL -> copy(text = original.ifBlank { main }, source = "", secondary = sec)
            CaptionMode.INLINE -> copy(text = listOf(main, original).filter { it.isNotEmpty() }
                .distinct().joinToString("  ·  "), source = "", secondary = sec)
            CaptionMode.STACKED -> copy(text = main, source = original, secondary = sec)
        }
    }

    companion object {
        fun of(text: String, source: String): TvCaption {
            val main = text.trim()
            val original = source.trim()
            return when {
                main.isEmpty() -> TvCaption(original)
                main == original -> TvCaption(main)
                else -> TvCaption(main, original)
            }
        }
    }
}
