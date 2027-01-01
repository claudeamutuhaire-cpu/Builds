package com.boss.hunt

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Local 16 kHz utterance capture for Whistle. Audio never leaves the device.
 * Short silence-based segmentation feeds completed utterances to the native C API.
 */
internal class WhistleCapture(
    context: Context,
    initialKeywords: String,
    private val onTranscript: (String) -> Unit,
    private val onFailure: (String) -> Unit
) {
    companion object {
        private const val TAG = "HuntWhistle"
        private const val RATE = 16000
        private const val FRAME = 320 // 20 ms
        private const val SPEECH_RMS = 0.009
        private const val END_SILENCE_FRAMES = 45 // 900 ms
        private const val MAX_SAMPLES = RATE * 10
        private const val MIN_SAMPLES = RATE / 4
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val decoder = Executors.newSingleThreadExecutor()
    private val active = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    @Volatile private var paused = false
    @Volatile private var keywords = initialKeywords
    @Volatile private var recorder: AudioRecord? = null

    fun setPaused(value: Boolean) { paused = value }
    fun setKeywords(value: String) { keywords = value }

    fun start() {
        if (closed.get() || !active.compareAndSet(false, true)) return
        worker.execute { captureLoop() }
    }

    private fun captureLoop() {
        var audio: AudioRecord? = null
        try {
            val minimum = AudioRecord.getMinBufferSize(
                RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minimum <= 0) throw IllegalStateException("Android microphone configuration failed")
            audio = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum * 2, RATE)
            )
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("Whistle microphone could not initialize")
            }
            recorder = audio
            audio.startRecording()

            val pcm = ShortArray(FRAME)
            val preRoll = ArrayDeque<FloatArray>()
            val utterance = ArrayList<Float>(RATE * 3)
            var speaking = false
            var silenceFrames = 0

            while (active.get() && !closed.get()) {
                val read = audio.read(pcm, 0, pcm.size, AudioRecord.READ_BLOCKING)
                if (read < 0) throw IllegalStateException("Microphone read failed: $read")
                if (read == 0) continue
                if (paused) {
                    preRoll.clear()
                    utterance.clear()
                    speaking = false
                    silenceFrames = 0
                    continue
                }

                val frame = FloatArray(read)
                var energy = 0.0
                for (i in 0 until read) {
                    val sample = pcm[i].toFloat() / 32768.0f
                    frame[i] = sample
                    energy += sample * sample
                }
                val rms = sqrt(energy / read)
                if (!speaking) {
                    preRoll.addLast(frame)
                    while (preRoll.size > 8) preRoll.removeFirst()
                    if (rms >= SPEECH_RMS) {
                        speaking = true
                        for (saved in preRoll) for (sample in saved) utterance.add(sample)
                        preRoll.clear()
                        silenceFrames = 0
                    }
                } else {
                    for (sample in frame) utterance.add(sample)
                    if (rms < SPEECH_RMS) silenceFrames++ else silenceFrames = 0
                }

                if (speaking && (silenceFrames >= END_SILENCE_FRAMES || utterance.size >= MAX_SAMPLES)) {
                    val completed = utterance.toFloatArray()
                    utterance.clear()
                    preRoll.clear()
                    speaking = false
                    silenceFrames = 0
                    if (completed.size >= MIN_SAMPLES && !paused) decoder.execute { transcribe(completed) }
                }
            }
        } catch (error: Exception) {
            if (active.get() && !closed.get()) {
                Log.e(TAG, "Audio capture failed", error)
                onFailure(error.message ?: error.javaClass.simpleName)
            }
        } finally {
            try { audio?.stop() } catch (_: Exception) {}
            try { audio?.release() } catch (_: Exception) {}
            recorder = null
            active.set(false)
        }
    }

    private fun transcribe(samples: FloatArray) {
        if (paused || closed.get()) return
        try {
            val result = WhistleNative.nativeTranscribe(samples, "en", keywords)
            val transcript = try {
                org.json.JSONObject(result).optString("text", "").trim()
            } catch (_: Exception) {
                result.trim()
            }
            if (transcript.isNotBlank() && !transcript.equals("[unk]", true)) onTranscript(transcript)
        } catch (error: Exception) {
            Log.e(TAG, "Whistle transcription failed", error)
            onFailure(error.message ?: error.javaClass.simpleName)
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        active.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
        worker.shutdownNow()
        decoder.shutdownNow()
    }
}
