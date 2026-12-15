package com.gtaviradio.subtitles.tv

import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal enum class HdmiInput(val port: Int, val sourceId: Int, val accessibility: Boolean) {
    MITV(3, 25, true),
    REDMI(2, 24, false);

    val label get() = "HDMI $port"

    companion object {
        private const val INPUT_SETTING = "current_source_for_tvplayer"

        fun detect(manufacturer: String, device: String, model: String, sdk: Int): HdmiInput? = when {
            !manufacturer.equals("Xiaomi", ignoreCase = true) -> null
            device == "alita" && model == "MiTV-MFTP0" && sdk == 28 -> MITV
            device == "beekeeper" && model == "MiTV-MFFU1" && sdk == 34 -> REDMI
            else -> null
        }

        val current by lazy { detect(Build.MANUFACTURER, Build.DEVICE, Build.MODEL, Build.VERSION.SDK_INT) }
    }

    fun isSelected(context: Context) = source(context) == sourceId

    fun observeSelection(context: Context) = callbackFlow {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(isSelected(context))
            }
        }
        resolver.registerContentObserver(Settings.System.getUriFor(INPUT_SETTING), false, observer)
        trySend(isSelected(context))
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.distinctUntilChanged()

    private fun source(context: Context): Int =
        Settings.System.getInt(context.contentResolver, INPUT_SETTING, -1)
}
