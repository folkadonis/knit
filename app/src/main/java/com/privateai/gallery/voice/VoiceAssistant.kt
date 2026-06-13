package com.privateai.gallery.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hands-free, GPT/Perplexity-style voice loop. The mic stays open the whole
 * time — with acoustic echo cancellation so it doesn't hear the assistant's
 * own voice — which enables **barge-in**: start talking while it's speaking and
 * it cuts the reply and listens to you.
 *
 * Pipeline: continuous capture → Silero VAD → Whisper STT → agent → VITS TTS,
 * looped. TTS plays on its own job so the capture loop keeps running during
 * playback; a fresh VAD utterance during SPEAKING (or a tap via [interrupt])
 * stops playback immediately.
 */
@Singleton
class VoiceAssistant @Inject constructor(
    private val vadModels: VadModelStore,
    private val sttModels: SttModelStore,
    private val ttsModels: TtsModelStore,
    private val transcriber: VoiceTranscriber,
    private val synthesizer: VoiceSynthesizer,
) {
    enum class Phase { IDLE, LISTENING, TRANSCRIBING, THINKING, SPEAKING }

    private val _phase = MutableStateFlow(Phase.IDLE)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _lastHeard = MutableStateFlow("")
    val lastHeard: StateFlow<String> = _lastHeard.asStateFlow()

    @Volatile private var speakJob: Job? = null
    @Volatile private var speaking = false

    fun modelsReady(): Boolean = vadModels.isReady() && sttModels.isReady() && ttsModels.isReady()

    suspend fun ensureModels() {
        vadModels.ensureDownloaded()
        sttModels.ensureDownloaded()
        ttsModels.ensureDownloaded()
    }

    /** Manual interrupt (tap the orb) — stops the current spoken reply and
     *  returns to listening. */
    fun interrupt() {
        if (speaking) {
            speakJob?.cancel()
            synthesizer.stop()
            speaking = false
            _phase.value = Phase.LISTENING
        }
    }

    private suspend fun loadEngines() {
        if (!transcriber.isLoaded()) {
            transcriber.load(
                sttModels.encoderFile.absolutePath,
                sttModels.decoderFile.absolutePath,
                sttModels.tokensFile.absolutePath,
            )
        }
        if (!synthesizer.isLoaded()) {
            synthesizer.load(
                ttsModels.modelFile.absolutePath,
                ttsModels.lexiconFile.absolutePath,
                ttsModels.tokensFile.absolutePath,
            )
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun run(respond: suspend (String) -> String) = withContext(Dispatchers.IO) {
        loadEngines()
        val scope = CoroutineScope(coroutineContext)
        val sampleRate = 16000
        val vad = Vad(
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadModels.modelFile.absolutePath,
                    threshold = 0.5f,
                    minSilenceDuration = 0.6f,
                    minSpeechDuration = 0.3f,
                    windowSize = 512,
                ),
                sampleRate = sampleRate,
                numThreads = 1,
            ),
        )

        val window = 512
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(window * 4)
        // VOICE_COMMUNICATION routes through the platform's echo-cancelled path,
        // the key to not transcribing our own TTS during barge-in.
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            minBuf,
        )
        val aec = runCatching {
            if (AcousticEchoCanceler.isAvailable())
                AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
            else null
        }.getOrNull()
        val ns = runCatching {
            if (NoiseSuppressor.isAvailable())
                NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
            else null
        }.getOrNull()

        val buf = ShortArray(window)
        try {
            recorder.startRecording()
            _phase.value = Phase.LISTENING
            while (coroutineContext.isActive) {
                val n = recorder.read(buf, 0, buf.size)
                if (n <= 0) continue
                val samples = FloatArray(n) { buf[it] / 32768.0f }
                vad.acceptWaveform(samples)

                while (!vad.empty()) {
                    val segment = vad.front()
                    vad.pop()
                    val utterance = segment.samples
                    if (utterance.isEmpty()) continue

                    // Barge-in: a fresh utterance while speaking cuts the reply.
                    if (speaking) {
                        speakJob?.cancel()
                        synthesizer.stop()
                        speaking = false
                    }

                    _phase.value = Phase.TRANSCRIBING
                    val text = transcriber.transcribe(utterance, sampleRate).trim()
                    if (text.isEmpty()) { _phase.value = Phase.LISTENING; continue }
                    _lastHeard.value = text

                    _phase.value = Phase.THINKING
                    val reply = respond(text).trim()

                    if (reply.isNotEmpty() && coroutineContext.isActive) {
                        // Speak on its own job so the capture loop keeps running
                        // (that's what makes barge-in possible).
                        speaking = true
                        _phase.value = Phase.SPEAKING
                        speakJob = scope.launch {
                            try {
                                synthesizer.speak(reply.take(1200))
                            } finally {
                                speaking = false
                                if (_phase.value == Phase.SPEAKING) _phase.value = Phase.LISTENING
                            }
                        }
                        // Drain any VAD audio captured during our own speech
                        // start so the first chunk of TTS echo isn't mistaken
                        // for the user.
                        vad.clear()
                    } else {
                        _phase.value = Phase.LISTENING
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "voice loop ended: ${t.message}")
        } finally {
            speakJob?.cancel()
            speaking = false
            _phase.value = Phase.IDLE
            try { recorder.stop() } catch (_: Throwable) {}
            recorder.release()
            synthesizer.stop()
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            vad.release()
        }
    }

    private companion object {
        const val TAG = "VoiceAssistant"
    }
}
