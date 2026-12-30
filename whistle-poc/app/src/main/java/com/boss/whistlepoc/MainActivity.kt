package com.boss.whistlepoc

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.util.Log
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private external fun nativeLoadModel(path: String): String
    private external fun nativeTranscribe(
        audio: FloatArray,
        language: String?,
        keywords: String?
    ): String

    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var testButton: Button
    private lateinit var profileSpinner: Spinner
    @Volatile private var busy = false
    private var nativeReady = false

    private data class RecognitionProfile(
        val label: String,
        val language: String?,
        val keywords: String?
    )

    private val profiles = listOf(
        RecognitionProfile("A — Auto-detect (baseline)", null, null),
        RecognitionProfile("B — Force English", "en", null),
        RecognitionProfile("C — English + Uganda vocabulary", "en", LOCAL_KEYWORDS)
    )

    companion object {
        private const val TAG = "WhistlePoc"
        private const val SAMPLE_RATE = 16000
        private const val RECORD_SECONDS = 6
        private const val REQUEST_MIC = 401

        // Focus hints on words that appeared in the user's actual test errors.
        // Cactus accepts newline-separated keyword phrases.
        private const val LOCAL_KEYWORDS =
            "Kampala\nUganda\nshillings\nsavings\nreminder\nWhatsApp\nMary"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()

        // Load JNI only after the UI exists, so linkage errors are visible
        // instead of terminating class initialization before the first frame.
        try {
            System.loadLibrary("whistle_jni")
            nativeReady = true
            status.text = "Native library loaded. ARMv7 Whistle test is ready."
        } catch (error: Throwable) {
            Log.e(TAG, "Native library startup failed", error)
            status.text = "NATIVE LIBRARY LOAD FAILED"
            output.text = error.javaClass.name + "\n" + (error.message ?: "No error message")
            testButton.isEnabled = false
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        }
        status.text = "ARMv7 Whistle test. Model and audio stay on this device."
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 32, 24, 24)
        }
        val heading = TextView(this).apply {
            text = "WHISTLE LAB"
            textSize = 25f
        }
        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, 18, 0, 12)
        }
        val profileLabel = TextView(this).apply {
            text = "RECOGNITION PROFILE"
            textSize = 13f
            setPadding(0, 4, 0, 6)
        }
        profileSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                profiles.map { it.label }
            ).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
        }
        testButton = Button(this).apply {
            text = "RECORD 6 SECONDS & TRANSCRIBE"
            setOnClickListener { runTest() }
        }
        output = TextView(this).apply {
            textSize = 16f
            setPadding(0, 20, 0, 0)
            text = "Choose a profile, then speak a short sentence after recording begins."
        }
        val scroll = ScrollView(this).apply { addView(output) }
        root.addView(heading)
        root.addView(status)
        root.addView(profileLabel)
        root.addView(profileSpinner)
        root.addView(testButton)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun runTest() {
        if (busy || !nativeReady) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            return
        }

        val profile = profiles[profileSpinner.selectedItemPosition.coerceIn(profiles.indices)]
        busy = true
        testButton.isEnabled = false
        profileSpinner.isEnabled = false
        status.text = "Preparing offline model..."
        thread(name = "whistle-poc") {
            try {
                val model = copyModelIfNeeded()
                val loadStart = System.nanoTime()
                val loadError = nativeLoadModel(model.absolutePath)
                val loadMs = (System.nanoTime() - loadStart) / 1_000_000
                if (loadError.isNotBlank()) throw IllegalStateException("Model load failed: $loadError")

                runOnUiThread { status.text = "Model loaded in ${loadMs} ms. Recording..." }
                val samples = recordAudio()
                runOnUiThread {
                    status.text = "Transcribing offline with ${profile.label}..."
                }

                val start = System.nanoTime()
                val result = nativeTranscribe(samples, profile.language, profile.keywords)
                val elapsed = (System.nanoTime() - start) / 1_000_000
                val parsed = try { JSONObject(result) } catch (_: Exception) { null }
                val transcript = parsed?.optString("text", result) ?: result
                val language = parsed?.optString("language", "unknown") ?: "unknown"
                val ttft = parsed?.optLong("ttft_ms", -1L) ?: -1L
                runOnUiThread {
                    status.text = "PASS: model loaded. Recognition call: ${elapsed} ms."
                    output.text =
                        "PROFILE\n${profile.label}\n\n" +
                        "TRANSCRIPT\n${transcript}\n\n" +
                        "LANGUAGE\n${language}\n\n" +
                        "FIRST TOKEN\n${if (ttft >= 0) "${ttft} ms" else "not reported"}\n\n" +
                        "RAW RESULT\n${result}"
                }
            } catch (error: Exception) {
                Log.e(TAG, "Whistle test failed", error)
                runOnUiThread {
                    status.text = "TEST FAILED"
                    output.text = error.message ?: error.javaClass.simpleName
                }
            } finally {
                busy = false
                runOnUiThread {
                    testButton.isEnabled = true
                    profileSpinner.isEnabled = true
                }
            }
        }
    }

    private fun copyModelIfNeeded(): File {
        val target = File(filesDir, "whistle.cact")
        if (target.isFile && target.length() > 1_000_000) return target
        assets.open("whistle.cact").use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        if (target.length() < 1_000_000) {
            throw IllegalStateException("Bundled Whistle model is missing or incomplete")
        }
        return target
    }

    private fun recordAudio(): FloatArray {
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) {
            throw IllegalStateException("Android could not configure the microphone")
        }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes * 2, SAMPLE_RATE * 2)
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Microphone initialization failed")
        }
        val pcm = ShortArray(SAMPLE_RATE * RECORD_SECONDS)
        try {
            recorder.startRecording()
            var offset = 0
            while (offset < pcm.size) {
                val read = recorder.read(pcm, offset, pcm.size - offset)
                if (read < 0) {
                    throw IllegalStateException("Microphone read failed: $read")
                }
                offset += read
            }
        } finally {
            try { recorder.stop() } catch (_: Exception) {}
            recorder.release()
        }
        return FloatArray(pcm.size) { index -> pcm[index].toFloat() / 32768.0f }
    }
}
