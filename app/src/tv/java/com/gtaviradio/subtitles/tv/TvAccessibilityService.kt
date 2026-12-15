package com.gtaviradio.subtitles.tv

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class TvAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val renderer by lazy { CaptionRenderer(this, accessibility = true) }
    private var worker: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i("EchoSubTv", "Accessibility connected")
        connected = this
        state.value = Status.READY
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = stop()

    private fun start(delayed: Boolean) {
        stop()
        state.value = if (delayed) Status.WAITING else Status.STARTING
        worker = scope.launch {
            try {
                if (delayed) {
                    Log.i("EchoSubTv", "Waiting 5s without overlay")
                    delay(5_000)
                    state.value = Status.STARTING
                }
                Log.i("EchoSubTv", "Adding accessibility overlay")
                playDemo(this@TvAccessibilityService, renderer) {
                    Log.i("EchoSubTv", "Accessibility overlay attached")
                    state.value = Status.PLAYING
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e("EchoSubTv", "Accessibility overlay failed", failure)
                state.value = Status.ERROR
                renderer.clear()
            }
        }
    }

    private fun stop() {
        if (worker != null) Log.i("EchoSubTv", "Stop demo at ${state.value}")
        worker?.cancel()
        worker = null
        renderer.clear()
        if (connected === this) state.value = Status.READY
    }

    private fun disconnect() {
        stop()
        if (connected === this) {
            Log.i("EchoSubTv", "Accessibility disconnected")
            if (TvMode.read(TvMode.preferences(this)) == TvMode.HDMI && HdmiInput.current?.accessibility == true) {
                stopService(Intent(this, TvSubtitleService::class.java))
            }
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
        scope.cancel()
        super.onDestroy()
    }

    enum class Status(val label: String) {
        DISCONNECTED("未连接"), READY("已连接"), WAITING("等待显示"), STARTING("正在创建窗口"),
        PLAYING("测试中"), ERROR("窗口创建失败")
    }

    companion object {
        // Activity and service run on the same main thread. Only Android can bind this service.
        private var connected: TvAccessibilityService? = null
        private val state = MutableStateFlow(Status.DISCONNECTED)
        val status = state.asStateFlow()
        internal fun hdmiRenderer() = connected?.let { CaptionRenderer(it, accessibility = true) }
        fun startDemo(delayed: Boolean = false) = connected?.start(delayed)
        fun stopDemo() = connected?.stop()
    }
}
