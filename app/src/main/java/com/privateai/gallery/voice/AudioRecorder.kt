package com.privateai.gallery.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Captures microphone audio as mono 16kHz float samples — the format Whisper
 * expects. Press-to-talk model: [start] begins buffering on a background
 * thread, [stop] returns the accumulated waveform.
 *
 * Caller must hold RECORD_AUDIO permission before calling [start]; we annotate
 * @SuppressLint and let the UI layer gate on the permission grant.
 */
@Singleton
class AudioRecorder @Inject constructor() {

    private val recording = AtomicBoolean(false)
    @Volatile private var record: AudioRecord? = null

    fun isRecording(): Boolean = recording.get()

    /**
     * Records until [stop] is called (or [maxSeconds] elapses as a safety cap),
     * returning the captured mono 16kHz waveform as floats in [-1, 1].
     * Runs the blocking read loop on Dispatchers.IO.
     */
    @SuppressLint("MissingPermission")
    suspend fun record(maxSeconds: Int = 30): FloatArray = withContext(Dispatchers.IO) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(sampleRate) // at least ~0.5s buffer

        val ar = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2,
        )
        record = ar

        val out = ArrayList<Short>(sampleRate * 5)
        val buf = ShortArray(minBuf)
        val cap = sampleRate * maxSeconds
        try {
            ar.startRecording()
            recording.set(true)
            while (recording.get() && out.size < cap) {
                val n = ar.read(buf, 0, buf.size)
                if (n > 0) {
                    for (i in 0 until n) out.add(buf[i])
                }
            }
        } finally {
            recording.set(false)
            try { ar.stop() } catch (_: Throwable) {}
            ar.release()
            record = null
        }

        // PCM16 → float [-1, 1]
        FloatArray(out.size) { i -> out[i] / 32768.0f }
    }

    /** Signals the [record] loop to finish and return what it has. */
    fun stop() {
        recording.set(false)
    }
}
