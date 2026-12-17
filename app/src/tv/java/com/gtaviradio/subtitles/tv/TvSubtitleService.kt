package com.gtaviradio.subtitles.tv

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.gtaviradio.subtitles.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class TvSubtitleService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { TvMode.preferences(this) }
    private var worker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }
        val key = intent.getStringExtra(EXTRA_INPUT)
        val input = HdmiInput.list(this).find { it.key == key }
        val mode = TvMode.HDMI
        if (input == null || input.unavailable) {
            fail("所选 HDMI 输入已断开或处于待机状态。")
            return START_NOT_STICKY
        }
        val renderer = TvAccessibilityService.createRenderer()
        if (renderer == null) {
            fail("请重新启用 EchoSub 无障碍服务")
            return START_NOT_STICKY
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            fail("本机不支持 HDMI 采集，或尚未授予录音权限。")
            return START_NOT_STICKY
        }
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "游戏悬浮字幕", NotificationManager.IMPORTANCE_LOW)
            )
            val notification = notification(mode)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else startForeground(NOTIFICATION_ID, notification)
        } catch (failure: RuntimeException) {
            fail("无法启动前台字幕服务：${failure.message}")
            return START_NOT_STICKY
        }
        running = true
        if (TvCompanionServer.isEnabled(this)) {
            TvCompanionServer.start(applicationContext)
        }
        val previous = worker
        previous?.cancel()
        prefs.edit().remove(KEY_HDMI).putString(TvMode.KEY, mode.name)
            .remove(KEY_ERROR).apply()
        worker = scope.launch {
            previous?.join()
            indicatorEnabled.value = isIndicatorEnabled(prefs)
            val indicatorJob = launch {
                homeVisible.combine(indicatorEnabled) { visible, enabled ->
                    !visible && enabled
                }.collect { show ->
                    if (show) renderer.showIndicator() else renderer.hideIndicator()
                }
            }
            try {
                HdmiRecognitionSession(applicationContext, input).run(
                    homeVisible = homeVisible,
                    status = { detail ->
                        Log.i(TAG, "${input.label} $detail")
                        prefs.edit().putString(KEY_HDMI, "${input.label} · $detail").apply()
                    },
                    onAlert = { alert ->
                        if (alert) {
                            renderer.setIndicatorState(CaptionRenderer.IndicatorState.ALERT)
                        } else {
                            renderer.setIndicatorState(CaptionRenderer.IndicatorState.LISTENING)
                        }
                    }
                ) { main, radioStream, police, immediateClear ->
                    if (!immediateClear) {
                        CaptionHistory.record(main)
                        CaptionHistory.record(radioStream)
                        CaptionHistory.record(police)
                    }
                    val radioActive = radioStream.text.isNotBlank() || radioStream.pack == "radio" || radioStream.pack == "music"
                    val locked = main.text.isNotBlank() || radioActive || police.text.isNotBlank()
                    renderer.setIndicatorState(
                        if (locked) CaptionRenderer.IndicatorState.LOCKED
                        else CaptionRenderer.IndicatorState.LISTENING
                    )
                    renderer.show(main)
                    val radioHold = if (immediateClear) 0L else CaptionAppearance.read(this@TvSubtitleService).radioHoldMs()
                    renderer.showRadioStream(radioStream, clearDelayMs = radioHold)
                    renderer.showPolice(police)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e(TAG, "Subtitle source failed: ${mode.name}", failure)
                fail("字幕服务已停止：${failure.message ?: failure.javaClass.simpleName}")
            } finally {
                indicatorJob.cancel()
                renderer.clearAll()
            }
        }
        return START_NOT_STICKY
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
            .apply()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        liveLevelDb = -90f
        scope.cancel()
        prefs.edit().putString(TvMode.KEY, TvMode.OFF.name).apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        internal val homeVisible = MutableStateFlow(false)
        private val indicatorEnabled = MutableStateFlow(true)
        const val KEY_HDMI = "hdmi_status"
        const val KEY_ES_INDICATOR = "es_indicator_enabled"
        const val KEY_AUTO_STANDBY = "auto_standby_enabled"
        fun isIndicatorEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_ES_INDICATOR, true)
        fun toggleIndicator(prefs: SharedPreferences) {
            val next = !isIndicatorEnabled(prefs)
            prefs.edit().putBoolean(KEY_ES_INDICATOR, next).apply()
            indicatorEnabled.value = next
        }
        fun isAutoStandbyEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_AUTO_STANDBY, false)
        fun toggleAutoStandby(prefs: SharedPreferences) {
            val next = !isAutoStandbyEnabled(prefs)
            prefs.edit().putBoolean(KEY_AUTO_STANDBY, next).apply()
        }
        fun tryAutoStandby(context: Context) {
            val prefs = TvMode.preferences(context)
            if (running || !isAutoStandbyEnabled(prefs)) return
            if (TvAccessibilityService.status.value != TvAccessibilityService.Status.READY) return
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
            val inputs = HdmiInput.list(context)
            val savedKey = HdmiInput.lastInputKey(prefs)
            val target = HdmiInput.preferred(inputs, savedKey, HdmiInput.active(context), HdmiInput.profile?.port)
            if (target == null || target.unavailable) return
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, TvSubtitleService::class.java)
                        .setAction(ACTION_START)
                        .putExtra(EXTRA_INPUT, target.key)
                )
            }
        }
        var running = false
            private set
        @Volatile
        var liveLevelDb: Float = -90f
        fun startForInput(context: Context, inputKey: String?, switchSource: Boolean = false): Boolean {
            if (TvAccessibilityService.status.value != TvAccessibilityService.Status.READY) return false
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
            val prefs = TvMode.preferences(context)
            val inputs = HdmiInput.list(context)
            val target = HdmiInput.preferred(inputs, inputKey ?: HdmiInput.lastInputKey(prefs), HdmiInput.active(context), HdmiInput.profile?.port)
                ?: return false
            if (target.unavailable) return false
            HdmiInput.saveLastInputKey(prefs, target.key)
            prefs.edit().remove(KEY_ERROR).apply()
            return runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, TvSubtitleService::class.java)
                        .setAction(ACTION_START)
                        .putExtra(EXTRA_INPUT, target.key)
                )
                if (switchSource) target.switchTo(context)
                true
            }.getOrDefault(false)
        }
        fun stop(context: Context) {
            context.stopService(Intent(context, TvSubtitleService::class.java))
        }
        const val ACTION_START = "io.github.njjnjjnjj.echosub.tv.START"
        const val ACTION_STOP = "io.github.njjnjjnjj.echosub.tv.STOP"
        const val EXTRA_INPUT = "hdmi_input"
        const val KEY_ERROR = "service_error"
        private const val CHANNEL_ID = "echosub_overlay"
        private const val NOTIFICATION_ID = 60
        private const val TAG = "EchoSubTv"
    }
}
