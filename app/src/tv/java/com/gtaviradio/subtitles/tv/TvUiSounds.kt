package com.gtaviradio.subtitles.tv

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

internal class TvUiSounds(context: Context, private val prefs: SharedPreferences) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val tickId: Int
    private val confirmId: Int
    private val backId: Int

    init {
        val dir = File(context.cacheDir, "ui_sounds").apply { mkdirs() }
        tickId = loadTone(File(dir, "tick.wav"), durationMs = 18, startHz = 960.0, endHz = 760.0, gain = 0.25)
        confirmId = loadTone(File(dir, "confirm.wav"), durationMs = 45, startHz = 680.0, endHz = 1020.0, gain = 0.32)
        backId = loadTone(File(dir, "back.wav"), durationMs = 34, startHz = 540.0, endHz = 360.0, gain = 0.26)
    }

    fun playTick() {
        if (isEnabled(prefs)) pool.play(tickId, 0.7f, 0.7f, 1, 0, 1f)
    }

    fun playConfirm() {
        if (isEnabled(prefs)) pool.play(confirmId, 0.85f, 0.85f, 1, 0, 1f)
    }

    fun playBack() {
        if (isEnabled(prefs)) pool.play(backId, 0.75f, 0.75f, 1, 0, 1f)
    }

    fun release() {
        pool.release()
    }

    private fun loadTone(
        file: File,
        durationMs: Int,
        startHz: Double,
        endHz: Double,
        gain: Double
    ): Int {
        if (!file.exists()) {
            writeWav(file, durationMs, startHz, endHz, gain)
        }
        return pool.load(file.absolutePath, 1)
    }

    private fun writeWav(
        file: File,
        durationMs: Int,
        startHz: Double,
        endHz: Double,
        gain: Double
    ) {
        val sampleRate = 22050
        val count = sampleRate * durationMs / 1000
        val pcmBytes = count * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcmBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(pcmBytes)
        }
        val samples = ByteBuffer.allocate(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = startHz + (endHz - startHz) * t
            phase += 2.0 * PI * freq / sampleRate
            val env = (1.0 - t) * (if (i < count / 10) i.toDouble() / (count / 10) else 1.0)
            val value = (sin(phase) * env * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            samples.putShort(value.toShort())
        }
        FileOutputStream(file).use { out ->
            out.write(header.array())
            out.write(samples.array())
        }
    }

    companion object {
        const val KEY_ENABLED = "tv_ui_sounds"
        fun isEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_ENABLED, true)
        fun toggle(prefs: SharedPreferences) {
            prefs.edit().putBoolean(KEY_ENABLED, !isEnabled(prefs)).apply()
        }
    }
}
