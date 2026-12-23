package com.detta.app.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Registra PCM 16 kHz / 16 bit / mono e produce:
 *  - i campioni normalizzati in FloatArray per sherpa-onnx;
 *  - 16 livelli (0..1) per il waveform dell'overlay.
 */
class AudioRecorder(private val context: Context) {

    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private val pcm = ByteArrayOutputStream()
    private val lock = Any()

    @Volatile
    private var active = false

    private val _levels = MutableStateFlow(FloatArray(BAR_COUNT))
    val levels: StateFlow<FloatArray> = _levels.asStateFlow()

    val isRecording: Boolean get() = active

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (active) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        val minBuf = try {
            AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        } catch (_: Exception) {
            -1
        }
        if (minBuf <= 0) return false

        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, SAMPLE_RATE / 5 * 2),
            )
        } catch (_: Exception) {
            null
        } ?: return false

        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        synchronized(lock) { pcm.reset() }
        try {
            rec.startRecording()
        } catch (_: Exception) {
            rec.release()
            return false
        }

        record = rec
        active = true
        _levels.value = FloatArray(BAR_COUNT)

        thread = Thread {
            val chunkSamples = 800 // 50 ms a 16 kHz
            val buf = ShortArray(chunkSamples)
            val bytes = ByteArray(chunkSamples * 2)
            while (active) {
                val n = try {
                    rec.read(buf, 0, buf.size)
                } catch (_: Exception) {
                    -1
                }
                if (n > 0) {
                    var sum = 0.0
                    for (i in 0 until n) {
                        val s = buf[i].toInt()
                        sum += s.toDouble() * s.toDouble()
                        bytes[i * 2] = (s and 0xFF).toByte()
                        bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }
                    synchronized(lock) { pcm.write(bytes, 0, n * 2) }

                    val rms = sqrt(sum / n) / 32768.0
                    val level = (rms * 14.0).toFloat().coerceIn(0f, 1f)
                    val cur = _levels.value
                    val next = FloatArray(BAR_COUNT)
                    System.arraycopy(cur, 1, next, 0, BAR_COUNT - 1)
                    next[BAR_COUNT - 1] = level
                    _levels.value = next
                } else if (n < 0) {
                    break
                }
            }
        }.also {
            it.name = "DettaAudioRecorder"
            it.start()
        }
        return true
    }

    /** Ferma la registrazione e restituisce i campioni; null se non c'era nulla. */
    fun stop(): FloatArray? {
        if (!active) return null
        finish()
        val data = synchronized(lock) {
            val d = pcm.toByteArray()
            pcm.reset()
            d
        }
        if (data.size < 2) return null
        val count = data.size / 2
        val out = FloatArray(count)
        for (i in 0 until count) {
            val lo = data[i * 2].toInt() and 0xFF
            val hi = data[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort() / 32768f
        }
        return out
    }

    fun cancel() {
        if (!active) return
        finish()
        synchronized(lock) { pcm.reset() }
    }

    private fun finish() {
        active = false
        try {
            thread?.join(600)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        thread = null
        record?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            try {
                it.release()
            } catch (_: Exception) {
            }
        }
        record = null
        _levels.value = FloatArray(BAR_COUNT)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val BAR_COUNT = 16
    }
}
