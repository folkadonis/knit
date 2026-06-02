package com.privateai.gallery.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hands-free voice pipeline: continuously listens, detects an utterance with
 * Silero VAD, transcribes it (Whisper), hands the text to the agent, speaks
 * the reply (VITS), then resumes listening. Fully on-device.
 *
 * The mic is paused while the agent thinks and while TTS speaks, so the
 * assistant never transcribes its own voice (simple barge-in avoidance).
 *
 * [run] drives the loop until the coroutine is cancelled. The caller supplies
 * [respond] — a suspend lambda that takes the recognized user text and returns
 * the agent's full reply.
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

    fun modelsReady(): Boolean = vadModels.isReady() && sttModels.isReady() && ttsModels.isReady()

    /** Downloads any missing voice models (STT 101MB, TTS 40MB, VAD 2MB). */
    suspend fun ensureModels() {
        vadModels.ensureDownloaded()
        sttModels.ensureDownloaded()
        ttsModels.ensureDownloaded()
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

    /**
     * Runs the listen→transcribe→respond→speak loop until cancelled. Blocks the
     * calling coroutine; launch it on a dedicated scope and cancel to stop.
     */
    @SuppressLint("MissingPermission")
    suspend fun run(respond: suspend (String) -> String) = withContext(Dispatchers.IO) {
        loadEngines()
        val sampleRate = 16000
        val vad = Vad(
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadModels.modelFile.absolutePath,
                    threshold = 0.5f,
                    minSilenceDuration = 0.5f,
                    minSpeechDuration = 0.25f,
                    windowSize = 512,
                ),
                sampleRate = sampleRate,
                numThreads = 1,
            ),
        )

        val window = 512 // Silero window size (samples)
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(window * 4)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            minBuf,
        )

        val buf = ShortArray(window)
        try {
            recorder.startRecording()
            _phase.value = Phase.LISTENING
            while (coroutineContext.isActive) {
                // Feed mic windows into VAD until it emits a complete utterance.
                val n = recorder.read(buf, 0, buf.size)
                if (n <= 0) continue
                val samples = FloatArray(n) { buf[it] / 32768.0f }
                vad.acceptWaveform(samples)

                while (!vad.empty()) {
                    val segment = vad.front()
                    vad.pop()
                    val utterance = segment.samples
                    if (utterance.isEmpty()) continue

                    // Pause mic while we transcribe → think → speak so the
                    // assistant doesn't hear itself.
                    recorder.stop()
                    try {
                        _phase.value = Phase.TRANSCRIBING
                        val text = transcriber.transcribe(utterance, sampleRate).trim()
                        if (text.isEmpty()) { resumeListening(recorder, vad); continue }
                        _lastHeard.value = text

                        _phase.value = Phase.THINKING
                        val reply = respond(text).trim()

                        if (reply.isNotEmpty() && coroutineContext.isActive) {
                            _phase.value = Phase.SPEAKING
                            synthesizer.speak(reply.take(1200))
                        }
                    } finally {
                        resumeListening(recorder, vad)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "voice loop ended: ${t.message}")
        } finally {
            _phase.value = Phase.IDLE
            try { recorder.stop() } catch (_: Throwable) {}
            recorder.release()
            synthesizer.stop()
            vad.release()
        }
    }

    private fun resumeListening(recorder: AudioRecord, vad: Vad) {
        vad.clear()
        try {
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) recorder.startRecording()
        } catch (_: Throwable) {}
        _phase.value = Phase.LISTENING
    }

    private companion object {
        const val TAG = "VoiceAssistant"
    }
}
