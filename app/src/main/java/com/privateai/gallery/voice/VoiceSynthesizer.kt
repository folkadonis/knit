package com.privateai.gallery.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device text-to-speech via sherpa-onnx + VITS (Apache-2.0). Fully offline.
 *
 * [load] once with the three model file paths, [speak] to synthesize + play,
 * [stop] to interrupt playback, [release] to free the engine.
 */
@Singleton
class VoiceSynthesizer @Inject constructor() {

    @Volatile private var tts: OfflineTts? = null
    @Volatile private var track: AudioTrack? = null
    private val speaking = AtomicBoolean(false)

    fun isLoaded(): Boolean = tts != null
    fun isSpeaking(): Boolean = speaking.get()

    suspend fun load(modelPath: String, lexiconPath: String, tokensPath: String) {
        withContext(Dispatchers.IO) {
            release()
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = modelPath,
                        lexicon = lexiconPath,
                        tokens = tokensPath,
                    ),
                    numThreads = 2,
                    provider = "cpu",
                ),
            )
            tts = OfflineTts(config = config)
        }
    }

    /**
     * Synthesizes [text] and plays it through the media stream. Blocks until
     * playback finishes or [stop] is called. No-op if no voice is loaded.
     */
    suspend fun speak(text: String, speed: Float = 1.0f) {
        val engine = tts ?: return
        if (text.isBlank()) return
        withContext(Dispatchers.IO) {
            val audio = engine.generate(text = text, sid = 0, speed = speed)
            val samples = audio.samples
            if (samples.isEmpty()) return@withContext
            playFloat(samples, audio.sampleRate)
        }
    }

    private fun playFloat(samples: FloatArray, sampleRate: Int) {
        stop() // tear down any prior playback
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        ).coerceAtLeast(samples.size * 4)
        val at = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = at
        speaking.set(true)
        try {
            at.play()
            var offset = 0
            while (offset < samples.size && speaking.get()) {
                val n = at.write(
                    samples, offset, samples.size - offset,
                    AudioTrack.WRITE_BLOCKING,
                )
                if (n <= 0) break
                offset += n
            }
            // Let the buffered tail drain before returning.
            if (speaking.get()) {
                at.stop()
            }
        } finally {
            speaking.set(false)
            try { at.flush() } catch (_: Throwable) {}
            try { at.release() } catch (_: Throwable) {}
            track = null
        }
    }

    fun stop() {
        speaking.set(false)
        track?.let {
            try { it.pause(); it.flush(); it.stop() } catch (_: Throwable) {}
            try { it.release() } catch (_: Throwable) {}
        }
        track = null
    }

    fun release() {
        stop()
        tts?.release()
        tts = null
    }
}
