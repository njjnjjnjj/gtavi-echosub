package com.gtaviradio.subtitles.tv

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.ContentObserver
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal data class HdmiInput(
    val port: Int,
    val sourceId: Int? = null,
    val id: String? = null,
    val state: Int? = null,
    val label: String = "HDMI $port"
) {
    val key get() = id ?: "port:$port"
    val connected get() = state == TvInputManager.INPUT_STATE_CONNECTED
    val unavailable get() = state == TvInputManager.INPUT_STATE_DISCONNECTED ||
        state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY

    companion object {
        private const val INPUT_SETTING = "current_source_for_tvplayer"
        const val KEY_LAST_INPUT = "last_hdmi_input"
        private val portPattern = Regex("""(?i)HDMI[ _-]*([1-9]\d*)\b""")
        fun number(name: String) = portPattern.find(name)?.groupValues?.get(1)?.toIntOrNull()

        fun lastInputKey(prefs: SharedPreferences): String? = prefs.getString(KEY_LAST_INPUT, null)

        fun saveLastInputKey(prefs: SharedPreferences, key: String) {
            prefs.edit().putString(KEY_LAST_INPUT, key).apply()
        }

        fun detect(manufacturer: String, device: String, model: String, sdk: Int): HdmiInput? = when {
            !manufacturer.equals("Xiaomi", ignoreCase = true) -> null
            device == "alita" && model == "MiTV-MFTP0" && sdk == 28 -> HdmiInput(3, 25)
            device == "beekeeper" && model == "MiTV-MFFU1" && sdk == 34 -> HdmiInput(2, 24)
            else -> null
        }

        val profile by lazy { detect(Build.MANUFACTURER, Build.DEVICE, Build.MODEL, Build.VERSION.SDK_INT) }

        fun preferred(inputs: List<HdmiInput>, selected: String?, active: Int?, fallback: Int?): HdmiInput? =
            inputs.find { it.key == selected }
                ?: inputs.find { it.connected && active != null && it.sourceId == active }
                ?: inputs.find { it.connected }
                ?: inputs.find { !it.unavailable && active != null && it.sourceId == active }
                ?: inputs.find { it.port == fallback && !it.unavailable }
                ?: inputs.find { !it.unavailable } ?: inputs.firstOrNull()

        fun active(context: Context): Int? = if (profile == null) null else
            runCatching { Settings.System.getInt(context.contentResolver, INPUT_SETTING, -1) }.getOrNull()

        fun list(context: Context): List<HdmiInput> {
            val manager = context.getSystemService(TvInputManager::class.java)
            val all = runCatching { manager?.tvInputList.orEmpty() }.getOrDefault(emptyList())
            val physical = all.filter { it.type == TvInputInfo.TYPE_HDMI && it.parentId == null }
            val model = profile
            val inputs = physical.mapIndexed { index, info ->
                val name = runCatching { info.loadLabel(context)?.toString() }.getOrNull().orEmpty()
                val port = number(name) ?: number(info.id.substringAfterLast('/')) ?: 0
                val state = runCatching { manager?.getInputState(info.id) }.getOrNull()
                val source = if (model != null && port in 1..model.port) model.sourceId!! + port - model.port else null
                HdmiInput(port, source, info.id, state, if (port > 0) "HDMI $port"
                    else "${name.ifBlank { "HDMI" }} · ${index + 1}")
            }
            if (inputs.isNotEmpty() || model == null) return inputs.sortedBy { it.port }
            // Infer lower ports from the known MiTV selector only on matching firmware.
            return (1..model.port).map { HdmiInput(it, model.sourceId!! + it - model.port) }
        }

        fun observe(context: Context) = callbackFlow<List<HdmiInput>> {
            val manager = context.getSystemService(TvInputManager::class.java)
            val handler = Handler(Looper.getMainLooper())
            fun refresh() { trySend(list(context)) }
            val callback = object : TvInputManager.TvInputCallback() {
                override fun onInputAdded(inputId: String) = refresh()
                override fun onInputRemoved(inputId: String) = refresh()
                override fun onInputUpdated(inputId: String) = refresh()
                override fun onInputStateChanged(inputId: String, state: Int) = refresh()
            }
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) = refresh()
            }
            runCatching { manager?.registerCallback(callback, handler) }
            if (profile != null) runCatching {
                context.contentResolver.registerContentObserver(Settings.System.getUriFor(INPUT_SETTING), false, observer)
            }
            refresh()
            awaitClose {
                runCatching { manager?.unregisterCallback(callback) }
                runCatching { context.contentResolver.unregisterContentObserver(observer) }
            }
        }
    }

    fun canUseSharedRoute(inputs: List<HdmiInput>): Boolean =
        sourceId != null || inputs.filterNot { it.unavailable }.singleOrNull()?.key == key

    fun isSelected(context: Context) = sourceId == null || active(context) == sourceId

    fun switchTo(context: Context): Boolean {
        val srcId = sourceId
        if (srcId != null) {
            runCatching {
                Settings.System.putInt(context.contentResolver, INPUT_SETTING, srcId)
            }
        }
        val inputId = id
        val candidates = buildList {
            if (inputId != null) {
                add(
                    Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(inputId))
                        .putExtra(TvInputInfo.EXTRA_INPUT_ID, inputId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                add(
                    Intent(Intent.ACTION_VIEW, TvContract.buildChannelsUriForInput(inputId))
                        .putExtra(TvInputInfo.EXTRA_INPUT_ID, inputId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                add(
                    Intent("com.android.tv.action.VIEW_INPUT")
                        .putExtra(TvInputInfo.EXTRA_INPUT_ID, inputId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            if (srcId != null) {
                add(
                    Intent().setClassName("com.xiaomi.mitv.tvplayer", "com.xiaomi.mitv.tvplayer.MainActivity")
                        .putExtra("input_source", srcId)
                        .putExtra("source_id", srcId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                add(
                    Intent("com.xiaomi.mitv.tvplayer.action.SWITCH_SOURCE")
                        .putExtra("input_source", srcId)
                        .putExtra("source_id", srcId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
        for (intent in candidates) {
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }

    fun observeSelection(context: Context) = observe(context).map { inputs ->
        inputs.any { it.key == key && !it.unavailable } && isSelected(context)
    }.distinctUntilChanged()
}
