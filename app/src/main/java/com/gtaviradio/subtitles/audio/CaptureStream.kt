package com.gtaviradio.subtitles.audio

import android.media.AudioFormat
import android.media.MediaRecorder

data class CaptureTier(
    val id: String,
    val tierNum: Int,
    val description: String,
    val source: Int,
    val sampleRate: Int,
    val encoding: Int,
    val channels: Int,
    val channelMask: Int,
    val isIndexMask: Boolean,
    val preferredDeviceId: Int? = null,
    val preferredDirection: Int? = null,
    val experimental: Boolean = true
) {
    val isFloat: Boolean get() = encoding == AudioFormat.ENCODING_PCM_FLOAT
    val encodingLabel: String get() = if (isFloat) "PCM_FLOAT" else "PCM_16BIT"
    val sourceLabel: String
        get() = when (source) {
            MediaRecorder.AudioSource.UNPROCESSED -> "UNPROCESSED"
            MediaRecorder.AudioSource.CAMCORDER -> "CAMCORDER"
            MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
            MediaRecorder.AudioSource.MIC -> "MIC"
            else -> "SRC_$source"
        }
}

interface CaptureStreamListener {
    fun onStreamStarted(tier: CaptureTier)
    fun onPcm16Frames(samples: ShortArray, frames: Int)
    fun onFloatFrames(samples: FloatArray, frames: Int)
    fun onCaptureAlert(reconnecting: Boolean, message: String) {}
    fun onCaptureFatal(message: String)
}

interface CaptureStreamInput {
    fun runCaptureLoop(listener: CaptureStreamListener)
    fun stop()
}
