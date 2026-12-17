package com.gtaviradio.subtitles.tv

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.gtaviradio.subtitles.audio.CaptureStreamInput
import com.gtaviradio.subtitles.audio.CaptureStreamListener
import com.gtaviradio.subtitles.audio.CaptureTier
import java.util.concurrent.atomic.AtomicBoolean

internal class HdmiAudioCapture(private val context: Context, private val port: HdmiInput) : CaptureStreamInput {
    private class TransientCaptureException(message: String) : RuntimeException(message)

    @Volatile private var recording: AudioRecord? = null
    private val stopped = AtomicBoolean(false)

    @SuppressLint("MissingPermission")
    override fun runCaptureLoop(listener: CaptureStreamListener) {
        stopped.set(false)
        var backoffMs = RETRY_MIN_MS
        var alerting = false

        while (!stopped.get() && !Thread.currentThread().isInterrupted) {
            try {
                captureOnce(listener) {
                    if (alerting) {
                        alerting = false
                        backoffMs = RETRY_MIN_MS
                        listener.onCaptureAlert(false, "")
                    }
                }
                // Normal exit (stopped or input deselected)
                if (alerting) {
                    listener.onCaptureAlert(false, "")
                }
                return
            } catch (sec: SecurityException) {
                Log.e(TAG, "${port.label} missing audio permission", sec)
                listener.onCaptureFatal("缺少录音权限，请先在授权管理中完成授权")
                return
            } catch (transient: TransientCaptureException) {
                if (stopped.get() || Thread.currentThread().isInterrupted || !port.isSelected(context)) {
                    if (alerting) listener.onCaptureAlert(false, "")
                    return
                }
                Log.w(TAG, "${port.label} transient capture drop: ${transient.message}, retrying in ${backoffMs}ms")
                alerting = true
                listener.onCaptureAlert(true, "${transient.message}，正在自动重连…")
                if (!sleepInterruptibly(backoffMs)) {
                    listener.onCaptureAlert(false, "")
                    return
                }
                backoffMs = (backoffMs * 2).coerceAtMost(RETRY_MAX_MS)
            } catch (failure: RuntimeException) {
                if (stopped.get() || Thread.currentThread().isInterrupted || !port.isSelected(context)) {
                    if (alerting) listener.onCaptureAlert(false, "")
                    return
                }
                Log.w(TAG, "${port.label} capture error: ${failure.message}, retrying in ${backoffMs}ms", failure)
                alerting = true
                listener.onCaptureAlert(true, "音频通路异常，正在自动重连…")
                if (!sleepInterruptibly(backoffMs)) {
                    listener.onCaptureAlert(false, "")
                    return
                }
                backoffMs = (backoffMs * 2).coerceAtMost(RETRY_MAX_MS)
            }
        }
        if (alerting) listener.onCaptureAlert(false, "")
    }

    private fun sleepInterruptibly(durationMs: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + durationMs
        while (SystemClock.elapsedRealtime() < end) {
            if (stopped.get() || Thread.currentThread().isInterrupted || !port.isSelected(context)) {
                return false
            }
            SystemClock.sleep(minOf(200L, (end - SystemClock.elapsedRealtime()).coerceAtLeast(1L)))
        }
        return !stopped.get() && !Thread.currentThread().isInterrupted && port.isSelected(context)
    }

    @SuppressLint("MissingPermission")
    private fun captureOnce(listener: CaptureStreamListener, onHealthy: () -> Unit) {
        val audio = context.getSystemService(AudioManager::class.java)
        val devices = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter { it.type == AudioDeviceInfo.TYPE_HDMI }
        val direct = devices.singleOrNull { HdmiInput.number(it.productName.toString()) == port.port }
        val hdmi = direct ?: devices.singleOrNull()?.takeIf {
            HdmiInput.number(it.productName.toString()) == null && port.canUseSharedRoute(HdmiInput.list(context))
        }
        if (hdmi == null || !port.isSelected(context)) {
            throw TransientCaptureException("${port.label} 音频路由等待恢复")
        }

        val channelMask = AudioFormat.CHANNEL_IN_STEREO
        val format = AudioFormat.Builder()
            .setChannelMask(channelMask)
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val builder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.UNPROCESSED)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(32768, AudioRecord.getMinBufferSize(
                SAMPLE_RATE, channelMask, AudioFormat.ENCODING_PCM_16BIT
            )))
        if (Build.VERSION.SDK_INT >= 31) builder.setContext(context)
        var recorder: AudioRecord? = null
        var routingListener: AudioRouting.OnRoutingChangedListener? = null
        try {
            val input = builder.build()
            recorder = input
            recording = input
            val routeLost = AtomicBoolean(false)
            val onRouting = AudioRouting.OnRoutingChangedListener { router ->
                val current = router.routedDevice
                if (current != null && current.id != hdmi.id) {
                    routeLost.set(true)
                }
            }
            routingListener = onRouting
            input.addOnRoutingChangedListener(onRouting, null)
            if (!input.setPreferredDevice(hdmi)) {
                throw TransientCaptureException("HDMI 输入路由暂不可用")
            }
            input.startRecording()
            SystemClock.sleep(200)
            if (input.routedDevice?.id != hdmi.id) {
                throw TransientCaptureException("等待切换到 ${port.label} 音频路由")
            }
            if (!port.isSelected(context) || stopped.get() || Thread.currentThread().isInterrupted) return

            listener.onStreamStarted(CaptureTier(
                id = "HDMI${port.port}", tierNum = 1, description = "${port.label} 数字音频",
                source = MediaRecorder.AudioSource.UNPROCESSED, sampleRate = SAMPLE_RATE,
                encoding = AudioFormat.ENCODING_PCM_16BIT, channels = 1,
                channelMask = AudioFormat.CHANNEL_IN_MONO, isIndexMask = false,
                preferredDeviceId = hdmi.id, experimental = false
            ))
            Log.i(TAG, "${port.label}, input=${hdmi.id}, session=${input.audioSessionId}, PCM 48000 Hz stereo")

            // 960 stereo frames = 20 ms at 48 kHz; READ_BLOCKING avoids busy-polling and cuts wakeups.
            val stereo = ShortArray(1920)
            val mono = ShortArray(stereo.size / 2)
            var measuredFrames = 0
            var measuredPeak = 0
            var emptyIntervals = 0
            var nextSelectionCheck = SystemClock.elapsedRealtime() + SELECTION_CHECK_MS
            var nextMeasurement = SystemClock.elapsedRealtime() + 2000
            while (!stopped.get() && !Thread.currentThread().isInterrupted && recording === input) {
                if (routeLost.get()) {
                    throw TransientCaptureException("HDMI 音频路由已中断")
                }
                val count = input.read(stereo, 0, stereo.size, AudioRecord.READ_BLOCKING)
                if (count < 0) {
                    if (recording === input && !stopped.get()) {
                        throw TransientCaptureException("HDMI 读取中断 ($count)")
                    }
                    return
                }
                if (recording !== input || stopped.get() || Thread.currentThread().isInterrupted) return
                if (routeLost.get()) {
                    throw TransientCaptureException("HDMI 音频路由已中断")
                }
                val frames = count / 2
                for (i in 0 until frames) {
                    val sample = (stereo[2 * i].toInt() + stereo[2 * i + 1].toInt()) / 2
                    mono[i] = sample.toShort()
                    measuredPeak = maxOf(measuredPeak, kotlin.math.abs(sample))
                }
                if (frames > 0 && recording === input) {
                    onHealthy()
                    listener.onPcm16Frames(mono, frames)
                }
                measuredFrames += frames
                val now = SystemClock.elapsedRealtime()
                if (now >= nextSelectionCheck) {
                    if (!port.isSelected(context)) return
                    nextSelectionCheck = now + SELECTION_CHECK_MS
                }
                if (now >= nextMeasurement) {
                    if (input.routedDevice?.id != hdmi.id) {
                        throw TransientCaptureException("HDMI 音频路由已断开")
                    }
                    if (direct == null && port.sourceId == null && !port.canUseSharedRoute(HdmiInput.list(context))) {
                        throw TransientCaptureException("${port.label} 共享音频路由变动")
                    }
                    val silenced = if (Build.VERSION.SDK_INT >= 29) {
                        input.activeRecordingConfiguration?.isClientSilenced
                    } else null
                    Log.d(TAG, "HDMI frames=$measuredFrames, peak=$measuredPeak, systemSilenced=$silenced")
                    if (measuredFrames == 0) {
                        emptyIntervals++
                        if (emptyIntervals >= 2) {
                            throw TransientCaptureException("HDMI 信号暂未输出音频帧")
                        }
                    } else {
                        emptyIntervals = 0
                    }
                    measuredFrames = 0
                    measuredPeak = 0
                    nextMeasurement = now + 2000
                }
            }
        } finally {
            routingListener?.let { listenerRef ->
                runCatching { recorder?.removeOnRoutingChangedListener(listenerRef) }
            }
            recorder?.release()
            recording = null
        }
    }

    override fun stop() {
        stopped.set(true)
        val active = recording
        recording = null
        runCatching { active?.stop() }
    }

    companion object {
        private const val TAG = "GameSubHdmi"
        private const val SAMPLE_RATE = 48000
        private const val SELECTION_CHECK_MS = 250L
        private const val RETRY_MIN_MS = 1000L
        private const val RETRY_MAX_MS = 4000L
    }
}
