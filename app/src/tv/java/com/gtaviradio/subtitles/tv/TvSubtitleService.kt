package com.gtaviradio.subtitles.tv

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.gtaviradio.subtitles.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

class TvSubtitleService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { TvMode.preferences(this) }
    private val renderer by lazy { CaptionRenderer(this) }
    private var worker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }
        val mode = TvMode.values().firstOrNull { it.name == intent.getStringExtra(EXTRA_MODE) }
        val input = HdmiInput.current.takeIf { mode == TvMode.HDMI }
        val accessible = input?.accessibility == true
        if (accessible && TvAccessibilityService.status.value == TvAccessibilityService.Status.DISCONNECTED) {
            fail("请重新启用 EchoSub 无障碍服务")
            return START_NOT_STICKY
        }
        if (mode == null || mode == TvMode.OFF || (!accessible && !Settings.canDrawOverlays(this))) {
            fail("请先在设置主页授予悬浮窗权限。")
            return START_NOT_STICKY
        }
        if (mode == TvMode.HDMI && (input == null ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)) {
            fail("本机不支持 HDMI 采集，或尚未授予录音权限。")
            return START_NOT_STICKY
        }
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "游戏悬浮字幕", NotificationManager.IMPORTANCE_LOW)
            )
            val notification = notification(mode)
            if (Build.VERSION.SDK_INT >= 34) {
                val type = if (mode == TvMode.HDMI) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                startForeground(NOTIFICATION_ID, notification, type)
            } else startForeground(NOTIFICATION_ID, notification)
        } catch (failure: RuntimeException) {
            fail("无法启动前台字幕服务：${failure.message}")
            return START_NOT_STICKY
        }
        TvAccessibilityService.stopDemo()
        running = true
        val previous = worker
        previous?.cancel()
        renderer.clear()
        prefs.edit().remove(KEY_HDMI).putString(TvMode.KEY, mode.name).putBoolean(KEY_OVERLAY_READY, false)
            .remove(KEY_ERROR).apply()
        worker = scope.launch {
            previous?.join()
            try {
                when (mode) {
                    TvMode.DEMO -> runDemo()
                    TvMode.LAN -> TvLanReceiver.captions().collect { cue ->
                        renderer.show(cue.caption, cue.durationMs)
                    }
                    TvMode.HDMI -> {
                        val output = if (accessible) checkNotNull(TvAccessibilityService.hdmiRenderer()) {
                            "无障碍服务已断开"
                        } else renderer
                        HdmiRecognitionSession(applicationContext, checkNotNull(input)).run(homeVisible, { detail ->
                            Log.i(TAG, "${input.label} $detail")
                            prefs.edit().putString(KEY_HDMI, detail).apply()
                        }) { output.show(it) }
                    }
                    TvMode.OFF -> Unit
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e(TAG, "Subtitle source failed: ${mode.name}", failure)
                fail("字幕服务已停止：${failure.message ?: failure.javaClass.simpleName}")
            } finally {
                renderer.clear()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runDemo() = playDemo(this, renderer, canContinue = {
        val allowed = Settings.canDrawOverlays(this)
        if (!allowed) fail("悬浮窗权限已撤销，请重新授权。")
        allowed
    }) {
        if (!prefs.getBoolean(KEY_OVERLAY_READY, false)) {
            prefs.edit().putBoolean(KEY_OVERLAY_READY, true).apply()
        }
    }

    private fun notification(mode: TvMode): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, TvSubtitleActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, TvSubtitleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_subtitle_notification)
            .setContentTitle("GTA VI EchoSub")
            .setContentText("${mode.label}运行中 · 点击返回设置")
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(R.drawable.ic_subtitle_notification, "停止字幕", stop)
            .build()
    }

    private fun fail(message: String) {
        prefs.edit().putString(KEY_ERROR, message).putString(TvMode.KEY, TvMode.OFF.name)
            .putBoolean(KEY_OVERLAY_READY, false).apply()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        renderer.clear()
        prefs.edit().putString(TvMode.KEY, TvMode.OFF.name).putBoolean(KEY_OVERLAY_READY, false).apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        internal val homeVisible = MutableStateFlow(false)
        const val KEY_HDMI = "hdmi_status"
        var running = false
            private set
        const val ACTION_START = "com.gtaviradio.subtitles.tv.START"
        const val ACTION_STOP = "com.gtaviradio.subtitles.tv.STOP"
        const val EXTRA_MODE = "mode"
        const val KEY_ERROR = "service_error"
        const val KEY_OVERLAY_READY = "overlay_ready"
        private const val CHANNEL_ID = "echosub_overlay"
        private const val NOTIFICATION_ID = 60
        private const val TAG = "EchoSubTv"
    }
}
