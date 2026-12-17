package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Typeface

internal object CaptionFonts {
    private const val FONT_ASSET = "fonts/NotoSansSC.ttf"

    @Volatile
    private var mediumTypeface: Typeface? = null

    @Volatile
    private var boldTypeface: Typeface? = null

    @JvmStatic
    fun medium(context: Context): Typeface =
        mediumTypeface ?: synchronized(this) {
            mediumTypeface ?: build(context, 500).also { mediumTypeface = it }
        }

    @JvmStatic
    fun bold(context: Context): Typeface =
        boldTypeface ?: synchronized(this) {
            boldTypeface ?: build(context, 700).also { boldTypeface = it }
        }

    @JvmStatic
    fun weight(context: Context, weight: Int): Typeface =
        if (weight >= 600) bold(context) else medium(context)

    private fun build(context: Context, weight: Int): Typeface =
        Typeface.Builder(context.applicationContext.assets, FONT_ASSET)
            .setFontVariationSettings("'wght' $weight")
            .setWeight(weight)
            .build()
}
