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
    const val ADB_PORT = 5555
    private const val PERMISSION = Manifest.permission.WRITE_SECURE_SETTINGS

    fun canWrite(context: Context) =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun hasAudio(context: Context) =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    class ConnectionFailure(cause: Throwable? = null) : Exception(cause)

    // Called only after explicit confirmation. No reusable ADB key or general shell interface.
    // Returns true if WRITE_SECURE_SETTINGS was granted; false if it fell back to direct ADB enablement.
    suspend fun grant(context: Context, onConnecting: () -> Unit): Boolean = withContext(Dispatchers.IO) {
        if (canWrite(context) && hasAudio(context)) return@withContext true
        val privateKey = File.createTempFile("echosub-", ".key", context.cacheDir)
        val publicKey = File(privateKey.path + ".pub")
        val key = try {
            AdbKeyPair.generate(privateKey, publicKey)
            AdbKeyPair.read(privateKey, publicKey)
        } finally {
            privateKey.delete()
            publicKey.delete()
        }
        withContext(Dispatchers.Main) { onConnecting() }
        Dadb.create("127.0.0.1", ADB_PORT, key, connectTimeout = 3000, socketTimeout = 60000).use { adb ->
            val shellSupported = try {
                adb.supportsFeature("shell_v2")
            } catch (failure: ConnectException) {
                throw ConnectionFailure(failure)
            }
            check(shellSupported) { "设备不支持 ADB shell v2。" }
            // Older pm implementations pass the user ID straight to the permission service.
            val userId = adb.shell("am get-current-user").output.trim().toInt()
            check(userId >= 0)
            currentCoroutineContext().ensureActive()
            // Grant RECORD_AUDIO + AppOps allow via ADB so HDMI capture works without system permission dialogs.
            val audioResult = adb.shell("pm grant --user $userId ${context.packageName} ${Manifest.permission.RECORD_AUDIO}")
            check(audioResult.exitCode == 0 && hasAudio(context)) {
                "设备未授予录音权限，无法进行 HDMI 声音采集。"
            }
            val appOps = adb.shell("appops set --user $userId ${context.packageName} RECORD_AUDIO allow")
            if (appOps.exitCode != 0) {
                adb.shell("appops set ${context.packageName} RECORD_AUDIO allow")
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                adb.shell("pm grant --user $userId ${context.packageName} android.permission.POST_NOTIFICATIONS")
            }
            adb.shell("pm grant --user $userId ${context.packageName} ${Manifest.permission.READ_EXTERNAL_STORAGE}")
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                adb.shell("appops set --user $userId ${context.packageName} MANAGE_EXTERNAL_STORAGE allow")
            }
            val result = adb.shell("pm grant --user $userId ${context.packageName} $PERMISSION")
            if (result.exitCode == 0 && canWrite(context)) {
                return@withContext true
            }
            // Fallback for firmwares that block `pm grant WRITE_SECURE_SETTINGS` via ADB:
            // enable the accessibility service directly over the active ADB session.
            val service = ComponentName(context, TvAccessibilityService::class.java)
            val before = adb.shell("settings --user $userId get secure ${Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES}")
                .output.trim().takeUnless { it == "null" }
            if (before != null && before.contains('\'')) {
                error("无障碍服务列表包含异常字符，请在系统设置中手动启用。")
            }
            val updated = includeService(before, service.flattenToString(), service.flattenToShortString())
            if (updated != before) {
                val putResult = adb.shell("settings --user $userId put secure ${Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES} '$updated'")
                check(putResult.exitCode == 0) { "设备拒绝写入无障碍服务配置，请通过无障碍服务设置手动启用。" }
            }
            val enabled = adb.shell("settings --user $userId get secure ${Settings.Secure.ACCESSIBILITY_ENABLED}").output.trim()
            if (enabled != "1") {
                val enableResult = adb.shell("settings --user $userId put secure ${Settings.Secure.ACCESSIBILITY_ENABLED} 1")
                check(enableResult.exitCode == 0) { "请在系统设置中手动打开无障碍功能。" }
            }
            return@withContext false
        }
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
