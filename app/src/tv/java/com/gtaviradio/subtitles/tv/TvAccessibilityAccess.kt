package com.gtaviradio.subtitles.tv

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.ConnectException

internal object TvAccessibilityAccess {
    private const val PERMISSION = Manifest.permission.WRITE_SECURE_SETTINGS

    fun canWrite(context: Context) =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    class DiscoveryFailure(val discovery: LocalAdbDiscovery.Result) : Exception()

    // Called only after explicit confirmation. No reusable ADB key or general shell interface.
    suspend fun grant(context: Context, manualPort: Int?, onConnecting: (Int) -> Unit) = withContext(Dispatchers.IO) {
        if (canWrite(context)) return@withContext
        val discovered = LocalAdbDiscovery.find(context)
        if (canWrite(context)) return@withContext
        val device = TvDevice.current
        val ports = if (manualPort == null) discovered.candidates(device.port(context))
            else listOf(manualPort).filter(discovered::accepts)
        if (ports.isEmpty()) throw DiscoveryFailure(discovered)
        val privateKey = File.createTempFile("echosub-", ".key", context.cacheDir)
        val publicKey = File(privateKey.path + ".pub")
        val key = try {
            AdbKeyPair.generate(privateKey, publicKey)
            AdbKeyPair.read(privateKey, publicKey)
        } finally {
            privateKey.delete()
            publicKey.delete()
        }
        for (port in ports) {
            withContext(Dispatchers.Main) { onConnecting(port) }
            Dadb.create("127.0.0.1", port, key, connectTimeout = 3000, socketTimeout = 60000).use { adb ->
                // Only try another port on connection refusal, never after authorization.
                val shellSupported = try {
                    adb.supportsFeature("shell_v2")
                } catch (_: ConnectException) {
                    return@use
                }
                check(shellSupported) { "设备不支持 ADB shell v2。" }
                // Older pm implementations pass the user ID straight to the permission service.
                val userId = adb.shell("am get-current-user").output.trim().toInt()
                check(userId >= 0)
                currentCoroutineContext().ensureActive()
                val result = adb.shell("pm grant --user $userId ${context.packageName} $PERMISSION")
                check(result.exitCode == 0 && canWrite(context)) {
                    "设备未授予安全设置写入权限，请通过无障碍服务设置手动启用。"
                }
                device.remember(context, port)
                return@withContext
            }
        }
        throw DiscoveryFailure(discovered)
    }

    suspend fun enable(context: Context) = withContext(Dispatchers.IO) {
        check(canWrite(context)) { "安全设置写入权限已失效，请重新授权。" }
        val resolver = context.contentResolver
        val service = ComponentName(context, TvAccessibilityService::class.java)
        val key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val before = Settings.Secure.getString(resolver, key)
        val updated = includeService(before, service.flattenToString(), service.flattenToShortString())
        if (updated != before) {
            check(Settings.Secure.putString(resolver, key, updated)) { "电视拒绝启用字幕服务。" }
        }
        if (Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
            check(Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)) {
                "请在系统设置中手动打开无障碍功能。"
            }
        }
    }

    internal fun includeService(existing: String?, full: String, short: String): String {
        if (existing.isNullOrBlank()) return full
        if (existing.split(':').any { it == full || it == short }) return existing
        return existing.trimEnd(':') + ":" + full
    }
}
