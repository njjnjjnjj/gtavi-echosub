package com.gtaviradio.subtitles.tv

import android.content.Context
import android.os.Build

internal data class TvDevice(
    val brand: String, val manufacturer: String, val model: String, val device: String,
    val release: String, val sdk: Int
) {
    val summary get() = "$brand $model · Android $release (API $sdk)"
    internal val profileKey get() = "adb_port:$brand:$manufacturer:$model:$device:$release:$sdk"

    private fun prefs(context: Context) = context.getSharedPreferences("adb_profiles", Context.MODE_PRIVATE)

    private fun verifiedPort(context: Context): Int? =
        prefs(context).getInt(profileKey, 0).takeIf { it in 1..65535 }

    // Only add firmware-specific defaults backed by a known device configuration.
    internal val presetPort: Int? get() = when {
        !manufacturer.equals("Xiaomi", ignoreCase = true) -> null
        device == "alita" && model == "MiTV-MFTP0" && sdk == 28 -> 5555
        device == "beekeeper" && model == "MiTV-MFFU1" && sdk == 34 -> 5555
        else -> null
    }

    fun port(context: Context) = verifiedPort(context) ?: presetPort

    fun remember(context: Context, port: Int) {
        require(port in 1..65535)
        prefs(context).edit().putInt(profileKey, port).apply()
    }

    val info get() = "$summary\n制造商  $manufacturer\n设备代号  $device\n" +
        "系统构建  ${Build.DISPLAY}"

    fun adbInfo(context: Context) = "$summary\n\n机型预设端口  ${presetPort ?: "暂无"}\n本机已验证 ADB 端口  ${verifiedPort(context) ?: "暂无"}"

    companion object {
        val current by lazy {
            TvDevice(Build.BRAND, Build.MANUFACTURER, Build.MODEL, Build.DEVICE,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT)
        }
    }
}
