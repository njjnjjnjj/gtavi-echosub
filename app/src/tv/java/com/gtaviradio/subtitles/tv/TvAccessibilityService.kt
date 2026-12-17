package com.gtaviradio.subtitles.tv

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class TvAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoStandbyTask = Runnable {
        if (connected === this) {
            TvSubtitleService.tryAutoStandby(applicationContext)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i("EchoSubTv", "Accessibility connected")
        connected = this
        state.value = Status.READY
        mainHandler.removeCallbacks(autoStandbyTask)
        mainHandler.postDelayed(autoStandbyTask, 2_000L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun disconnect() {
        mainHandler.removeCallbacks(autoStandbyTask)
        if (connected === this) {
            Log.i("EchoSubTv", "Accessibility disconnected")
            stopService(Intent(this, TvSubtitleService::class.java))
            connected = null
            state.value = Status.DISCONNECTED
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    enum class Status(val label: String) {
        DISCONNECTED("未连接"), READY("已连接")
    }

    companion object {
        // Activity and service run on the same main thread. Only Android can bind this service.
        private var connected: TvAccessibilityService? = null
        private val state = MutableStateFlow(Status.DISCONNECTED)
        val status = state.asStateFlow()
        internal fun createRenderer() = connected?.let { CaptionRenderer(it) }
    }
}
