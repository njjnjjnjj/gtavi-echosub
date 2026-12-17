package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject

internal enum class StreamFallbackIcon { MUSIC, PODCAST, RADIO }

internal data class StationHeaderInfo(
    val title: String,
    val subtitle: String,
    val iconAsset: String?,
    val fallbackIcon: StreamFallbackIcon,
    val accentColor: Int,
    val channelKey: String
)

internal object StationBranding {
    private data class VerifiedStation(val asset: String, val accentColor: Int)

    // Strictly 1-to-1 verified against radio/subtitles.sqlite station_en values and visually audited assets
    private val VERIFIED_STATIONS: Map<String, VerifiedStation> = mapOf(
        "afrobank fm" to VerifiedStation("afrobank_fm.webp", 0xFF68C97A.toInt()),
        "back country radio" to VerifiedStation("back_country.webp", 0xFFD9534F.toInt()),
        "circoloco records radio" to VerifiedStation("circoloco.webp", 0xFFFF4A4A.toInt()),
        "cocoteo fm" to VerifiedStation("cocoteo_fm.webp", 0xFFF062B8.toInt()),
        "dirty south classics" to VerifiedStation("dirty_south_classics.webp", 0xFFE6C26E.toInt()),
        "emotion 98.3" to VerifiedStation("emotion.webp", 0xFFFF7A59.toInt()),
        "flash fm" to VerifiedStation("flash_fm.webp", 0xFFFF66B2.toInt()),
        "gloriana blues radio" to VerifiedStation("gloriana_blues.webp", 0xFFFFD054.toInt()),
        "honey fm" to VerifiedStation("honey_fm.webp", 0xFFF6B93B.toInt()),
        "kaleidoscope fm" to VerifiedStation("kaleidoscope.webp", 0xFFB86BFF.toInt()),
        "leonida jazz radio" to VerifiedStation("leonida_jazz.webp", 0xFF5CB4FF.toInt()),
        "radio la ola" to VerifiedStation("la_ola.webp", 0xFFE078FF.toInt()),
        "radio on-u" to VerifiedStation("on_u.webp", 0xFFFFD24D.toInt()),
        "stockyard fm" to VerifiedStation("stockyard_fm.webp", 0xFF4DC8FF.toInt()),
        "symphony fm" to VerifiedStation("symphony_fm.webp", 0xFFE05586.toInt()),
        "the chamber 106.6" to VerifiedStation("the_chamber.webp", 0xFFE04848.toInt()),
        "the wipe talk radio" to VerifiedStation("the_wipe.webp", 0xFF46C8E8.toInt()),
        "v-rock" to VerifiedStation("v_rock.webp", 0xFFE84C4C.toInt()),
        "vice city fm" to VerifiedStation("vice_city_fm.webp", 0xFFFF76C6.toInt()),
        "vice city rap radio" to VerifiedStation("vcrr.webp", 0xFFFFD83B.toInt()),
        "wktt talk radio" to VerifiedStation("wktt.webp", 0xFF5FA4FF.toInt()),
        "worldwide fm" to VerifiedStation("worldwide_fm.webp", 0xFFFF7828.toInt())
    )

    private val bitmapCache = HashMap<String, Bitmap?>()
    @Volatile private var songStationMap: Map<String, String>? = null

    @Synchronized
    private fun ensureSongStationMap(context: Context?): Map<String, String> {
        songStationMap?.let { return it }
        if (context == null) return emptyMap()
        val parsed = runCatching {
            context.assets.open("station_icons/song_station_map.json").bufferedReader().use { reader ->
                val json = JSONObject(reader.readText())
                val map = HashMap<String, String>(json.length())
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key, "").trim()
                    if (value.isNotEmpty()) map[key] = value
                }
                map
            }
        }.getOrDefault(emptyMap())
        songStationMap = parsed
        return parsed
    }

    internal fun setSongStationMapForTest(map: Map<String, String>?) {
        songStationMap = map
    }

    fun resolve(cue: TvCaption, context: Context? = null, matchMusicToStation: Boolean = true): StationHeaderInfo {
        val zh = cue.stationZh.trim()
        val en = cue.stationEn.trim()
        val cat = cue.category.trim().lowercase()

        if (cue.pack == "music") {
            val cleanTitle = zh.removePrefix("♪").trim()
                .ifBlank { cue.trackTitle.substringBefore(" — ").trim() }
                .ifBlank { cue.title.trimEnd('：', ':').ifBlank { "音乐" } }
            val artist = en.takeUnless { it.equals(cleanTitle, ignoreCase = true) }.orEmpty()
            val mappedStation = if (matchMusicToStation) {
                cue.trackTitle.takeIf { it.isNotEmpty() }
                    ?.let { ensureSongStationMap(context)[it] }
            } else {
                null
            }
            val verifiedStation = mappedStation?.lowercase()?.let { VERIFIED_STATIONS[it] }
            if (mappedStation != null && verifiedStation != null) {
                return StationHeaderInfo(
                    title = cleanTitle,
                    subtitle = mappedStation,
                    iconAsset = verifiedStation.asset,
                    fallbackIcon = StreamFallbackIcon.MUSIC,
                    accentColor = verifiedStation.accentColor,
                    channelKey = "music|${verifiedStation.asset}|$cleanTitle|$mappedStation"
                )
            }
            return StationHeaderInfo(
                title = cleanTitle,
                subtitle = artist,
                iconAsset = null,
                fallbackIcon = StreamFallbackIcon.MUSIC,
                accentColor = 0xFFFF94C2.toInt(),
                channelKey = "music|$cleanTitle|$artist"
            )
        }

        val verified = en.lowercase().let { VERIFIED_STATIONS[it] }
        val isPodcast = cat == "podcast"
        val fallback = if (isPodcast) StreamFallbackIcon.PODCAST else StreamFallbackIcon.RADIO
        val accent = verified?.accentColor
            ?: if (isPodcast) 0xFFC5A3FF.toInt() else 0xFFFFCF65.toInt()

        val title: String
        val subtitle: String
        when {
            zh.isNotEmpty() && en.isNotEmpty() && !zh.equals(en, ignoreCase = true) -> {
                title = zh
                subtitle = en
            }
            zh.isNotEmpty() -> {
                title = zh
                subtitle = categorySubtitle(cat)
            }
            en.isNotEmpty() -> {
                title = en
                subtitle = if (en.equals("Snapmatic", ignoreCase = true)) "" else categorySubtitle(cat)
            }
            cat == "news" -> {
                title = "广播新闻"
                subtitle = ""
            }
            else -> {
                title = cue.title.trimEnd('：', ':').ifBlank { "电台" }
                subtitle = ""
            }
        }

        return StationHeaderInfo(
            title = title,
            subtitle = subtitle,
            iconAsset = verified?.asset,
            fallbackIcon = fallback,
            accentColor = accent,
            channelKey = "radio|${verified?.asset ?: ""}|$title|$subtitle"
        )
    }

    private fun categorySubtitle(category: String): String = when (category) {
        "advert" -> "电台广告"
        "talk", "show" -> "脱口秀"
        "podcast" -> "播客"
        "news" -> "新闻"
        "snapmatic" -> ""
        else -> "电台"
    }

    internal fun allVerifiedAssets(): Map<String, String> =
        VERIFIED_STATIONS.mapValues { it.value.asset }

    @Synchronized
    fun loadLogo(context: Context, assetName: String?): Bitmap? {
        if (assetName.isNullOrEmpty()) return null
        if (bitmapCache.containsKey(assetName)) return bitmapCache[assetName]
        val bmp = runCatching {
            context.assets.open("station_icons/$assetName").use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
        bitmapCache[assetName] = bmp
        return bmp
    }
}
