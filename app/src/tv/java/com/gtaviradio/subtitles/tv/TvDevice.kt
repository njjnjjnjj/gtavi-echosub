package com.gtaviradio.subtitles.tv

import android.os.Build

internal data class TvDevice(
    val brand: String, val manufacturer: String, val model: String, val device: String,
    val release: String, val sdk: Int
) {
    val summary get() = "$brand $model · Android $release (API $sdk)"

    val info get() = "$summary\n制造商  $manufacturer\n设备代号  $device\n" +
        "系统构建  ${Build.DISPLAY}"

    val adbInfo get() = "$summary\n\n本机 ADB 地址  127.0.0.1:${TvAccessibilityAccess.ADB_PORT}"

    companion object {
        val current by lazy {
            TvDevice(Build.BRAND, Build.MANUFACTURER, Build.MODEL, Build.DEVICE,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT)
        }
    }
}
