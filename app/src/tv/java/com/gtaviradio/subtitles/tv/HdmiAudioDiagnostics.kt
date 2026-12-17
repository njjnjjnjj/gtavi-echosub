package com.gtaviradio.subtitles.tv

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

internal data class AudioDiagnosticSnapshot(
    val inputLabel: String,
    val hdmiDevicesSummary: String,
    val routedSummary: String,
    val levelDb: Float,
    val framesPerSec: Int,
    val silenced: Boolean?,
    val advice: String,
    val healthy: Boolean
)

internal object HdmiAudioDiagnostics {
    @SuppressLint("MissingPermission")
    fun probe(context: Context, port: HdmiInput?): Flow<AudioDiagnosticSnapshot> = flow {
        val label = port?.label ?: "未选定 HDMI"
        val audio = context.getSystemService(AudioManager::class.java)
        val devices = audio?.getDevices(AudioManager.GET_DEVICES_INPUTS)
            ?.filter { it.type == AudioDeviceInfo.TYPE_HDMI }
            .orEmpty()
        val devicesSummary = if (devices.isEmpty()) {
            "未检测到 TYPE_HDMI 音频输入设备"
        } else {
            devices.joinToString("；") { dev ->
                val name = dev.productName?.toString()?.ifBlank { "HDMI" } ?: "HDMI"
                "$name (id=${dev.id})"
            }
        }

        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            emit(AudioDiagnosticSnapshot(
                inputLabel = label,
                hdmiDevicesSummary = devicesSummary,
                routedSummary = "未授权录音权限",
                levelDb = -90f,
                framesPerSec = 0,
                silenced = null,
                advice = "请先在「立即开始 → 授权管理」中授予录音权限。",
                healthy = false
            ))
            return@flow
        }

        if (TvSubtitleService.running) {
            val statusText = TvMode.preferences(context).getString(TvSubtitleService.KEY_HDMI, "运行中").orEmpty()
            emit(AudioDiagnosticSnapshot(
                inputLabel = label,
                hdmiDevicesSummary = devicesSummary,
                routedSummary = "字幕服务正在占用 HDMI 采集通道",
                levelDb = -60f,
                framesPerSec = 48000,
                silenced = false,
                advice = "当前状态：$statusText。如需独立通路实测，请先停止 EchoSub 后再运行诊断。",
                healthy = true
            ))
            return@flow
        }

        if (port == null || port.unavailable) {
            emit(AudioDiagnosticSnapshot(
                inputLabel = label,
                hdmiDevicesSummary = devicesSummary,
                routedSummary = "目标信号源未连接或处于待机",
                levelDb = -90f,
                framesPerSec = 0,
                silenced = null,
                advice = "请确认游戏主机已开机并接入对应 HDMI 接口。",
                healthy = false
            ))
            return@flow
        }

        val direct = devices.singleOrNull { HdmiInput.number(it.productName.toString()) == port.port }
        val hdmi = direct ?: devices.singleOrNull()
        if (hdmi == null) {
            emit(AudioDiagnosticSnapshot(
                inputLabel = label,
                hdmiDevicesSummary = devicesSummary,
                routedSummary = "未找到可用的 HDMI 音频设备",
                levelDb = -90f,
                framesPerSec = 0,
                silenced = null,
                advice = "电视固件未向应用暴露 HDMI 数字音频输入设备，或当前信号源未激活。",
                healthy = false
            ))
            return@flow
        }

        val sampleRate = 48000
        val channelMask = AudioFormat.CHANNEL_IN_STEREO
        val format = AudioFormat.Builder()
            .setChannelMask(channelMask)
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        val builder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.UNPROCESSED)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(32768, minBuf))
        if (Build.VERSION.SDK_INT >= 31) builder.setContext(context)

        var recorder: AudioRecord? = null
        try {
            val input = builder.build()
            recorder = input
            val prefOk = input.setPreferredDevice(hdmi)
            input.startRecording()
            SystemClock.sleep(150)

            val stereo = ShortArray(1920)
            var silentTicks = 0
            while (currentCoroutineContext().isActive) {
                val windowStart = SystemClock.elapsedRealtime()
                var totalFrames = 0
                var sumSq = 0.0
                var peak = 0
                while (currentCoroutineContext().isActive && SystemClock.elapsedRealtime() - windowStart < 500L) {
                    val count = input.read(stereo, 0, stereo.size, AudioRecord.READ_BLOCKING)
                    if (count <= 0) break
                    val frames = count / 2
                    for (i in 0 until frames) {
                        val s = (stereo[2 * i].toInt() + stereo[2 * i + 1].toInt()) / 2
                        sumSq += s.toDouble() * s.toDouble()
                        peak = maxOf(peak, abs(s))
                    }
                    totalFrames += frames
                }
                val elapsedSec = ((SystemClock.elapsedRealtime() - windowStart).coerceAtLeast(1L)) / 1000.0
                val fps = (totalFrames / elapsedSec).toInt()
                val rms = if (totalFrames > 0) sqrt(sumSq / totalFrames) / 32768.0 else 0.0
                val db = if (rms > 1e-6) (20.0 * log10(rms)).toFloat().coerceIn(-90f, 0f) else -90f
                val routed = input.routedDevice
                val routedMatch = routed?.id == hdmi.id
                val silenced = if (Build.VERSION.SDK_INT >= 29) {
                    input.activeRecordingConfiguration?.isClientSilenced
                } else null

                if (peak < 8) silentTicks++ else silentTicks = 0

                val routedDesc = buildString {
                    append(if (routedMatch) "已路由至 ${hdmi.productName} (id=${hdmi.id})" else "路由偏移：当前=${routed?.productName ?: "无"}(id=${routed?.id})")
                    if (!prefOk) append(" · 首选路由受限")
                }
                val advice = when {
                    silenced == true -> "系统当前处于静音/锁麦状态（isClientSilenced=true），请先切回游戏画面或检查电视录音权限。"
                    !routedMatch -> "录音未路由到目标 HDMI，请确认电视当前处于 ${port.label} 通道。"
                    fps == 0 -> "未采集到音频帧：电视固件可能仅在切换到 ${port.label} 画面时才输出数字音频流。"
                    silentTicks >= 4 -> "检测到连续静音：请确认游戏主机已播放声音，且主机音频输出格式设为 Linear PCM（勿用 Dolby/DTS 透传）。"
                    else -> "HDMI 数字音频通路正常，电平活跃，可直接启动识别！"
                }
                emit(AudioDiagnosticSnapshot(
                    inputLabel = label,
                    hdmiDevicesSummary = devicesSummary,
                    routedSummary = routedDesc,
                    levelDb = db,
                    framesPerSec = fps,
                    silenced = silenced,
                    advice = advice,
                    healthy = routedMatch && fps > 0 && silenced != true && silentTicks < 4
                ))
            }
        } catch (err: Exception) {
            emit(AudioDiagnosticSnapshot(
                inputLabel = label,
                hdmiDevicesSummary = devicesSummary,
                routedSummary = "创建测试录音失败：${err.message ?: err.javaClass.simpleName}",
                levelDb = -90f,
                framesPerSec = 0,
                silenced = null,
                advice = "若系统显示已授权录音仍报错，可通过 ADB 执行 appops set RECORD_AUDIO allow。",
                healthy = false
            ))
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
        }
    }.flowOn(Dispatchers.IO)
}
