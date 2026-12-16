package com.gtaviradio.subtitles.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONObject

internal object TvDiagnosticsQr {
    fun buildPayload(
        context: Context,
        errorTag: String,
        inputs: List<HdmiInput>
    ): String {
        val pkgInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val resolver = context.contentResolver
        val adbEnabled = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, -1)
        }.getOrDefault(-1)
        val adbWifi = runCatching {
            Settings.Global.getInt(resolver, "adb_wifi_enabled", -1)
        }.getOrDefault(-1)
        return JSONObject().apply {
            put("app", pkgInfo?.versionName ?: "unknown")
            put("brand", Build.BRAND)
            put("mfg", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("device", Build.DEVICE)
            put("sdk", Build.VERSION.SDK_INT)
            put("rel", Build.VERSION.RELEASE)
            put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
            put("build", Build.DISPLAY)
            put("adb", adbEnabled)
            put("adb_wifi", adbWifi)
            put("write_sec", TvAccessibilityAccess.canWrite(context))
            put("a11y", TvAccessibilityService.status.value.name)
            put(
                "audio",
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            )
            put("hdmi_n", inputs.size)
            put("hdmi_ok", inputs.count { it.connected })
            put("err", errorTag)
        }.toString()
    }

    fun render(payload: String, sizePx: Int): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
            EncodeHintType.MARGIN to 2
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }.getOrNull()
}
