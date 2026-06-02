package com.privateai.gallery.voice

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device speech-to-text via sherpa-onnx + Whisper (Apache-2.0). Fully
 * offline — audio never leaves the device, unlike Android's system recognizer
 * which streams to Google.
 *
 * Lifecycle: [load] once with the three model file paths (encoder, decoder,
 * tokens), call [transcribe] per utterance, [release] when done. The
 * OfflineRecognizer is heavy (~tens of MB resident), so we hold a single
 * instance and reuse it.
 */
@Singleton
class VoiceTranscriber @Inject constructor() {

    @Volatile private var recognizer: OfflineRecognizer? = null

    fun isLoaded(): Boolean = recognizer != null

    suspend fun load(encoderPath: String, decoderPath: String, tokensPath: String) {
        withContext(Dispatchers.IO) {
            release()
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = encoderPath,
                        decoder = decoderPath,
                        language = "en",
                        task = "transcribe",
                    ),
                    tokens = tokensPath,
                    numThreads = 2,
                    modelType = "whisper",
                ),
            )
            recognizer = OfflineRecognizer(config = config)
        }
    }

    /**
     * Transcribes a mono 16kHz waveform (float samples in [-1, 1]).
     * Returns the recognized text, or "" if no model is loaded.
     */
    suspend fun transcribe(samples: FloatArray, sampleRate: Int = 16000): String =
        withContext(Dispatchers.IO) {
            val rec = recognizer ?: return@withContext ""
            val stream = rec.createStream()
            stream.acceptWaveform(samples, sampleRate)
            rec.decode(stream)
            val text = rec.getResult(stream).text
            stream.release()
            text.trim()
        }

    fun release() {
        recognizer?.release()
        recognizer = null
    }
}
