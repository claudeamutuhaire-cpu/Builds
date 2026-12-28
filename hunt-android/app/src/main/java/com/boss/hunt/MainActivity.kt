package com.boss.hunt

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    companion object {
        private const val BASE_URL = "http://127.0.0.1:8765"
        private const val REQUEST_RECORD_AUDIO = 410
        private val BG = Color.rgb(11, 15, 12)
        private val PANEL = Color.rgb(17, 24, 19)
        private val GREEN = Color.rgb(57, 255, 106)
        private val RED = Color.rgb(255, 76, 76)
        private val WHITE = Color.rgb(225, 235, 226)
        private val MUTED = Color.rgb(135, 155, 139)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val healthExecutor = Executors.newSingleThreadExecutor()
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var messages: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendButton: Button
    private lateinit var micButton: Button
    private lateinit var speakerButton: Button
    private var speakerEnabled = true
    private var requestInProgress = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var loadingMessage: TextView? = null

    private val healthRunnable = object : Runnable {
        override fun run() {
            checkHealth()
            mainHandler.postDelayed(this, 10_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0

        buildScreen()
        tts = TextToSpeech(this, this)
        addMessage("Hunt interface ready. Waiting for the local server.", false)
        checkHealth()
        mainHandler.postDelayed(healthRunnable, 10_000L)
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(14))
        }
        val title = textView("HUNT", 22f, GREEN, true)
        title.letterSpacing = 0.18f
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))

        statusDot = View(this).apply { background = circleDrawable(RED) }
        top.addView(statusDot, LinearLayout.LayoutParams(dp(9), dp(9)).apply {
            marginEnd = dp(8)
        })
        statusText = textView("OFFLINE", 11f, MUTED, true)
        top.addView(statusText)
        root.addView(top)

        val divider = View(this).apply { setBackgroundColor(Color.rgb(34, 52, 39)) }
        root.addView(divider, LinearLayout.LayoutParams(-1, dp(1)))

        chatScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, dp(12), 0, dp(12))
        }
        messages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chatScroll.addView(messages, android.widget.FrameLayout.LayoutParams(-1, -2))
        root.addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val quickScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("status", "list files", "who are you", "research: ").forEach { command ->
            val button = smallButton(command)
            button.setOnClickListener {
                input.setText(command)
                input.setSelection(input.text.length)
                input.requestFocus()
            }
            quickRow.addView(button, LinearLayout.LayoutParams(-2, dp(36)).apply {
                marginEnd = dp(7)
            })
        }
        quickScroll.addView(quickRow)
        root.addView(quickScroll, LinearLayout.LayoutParams(-1, dp(42)))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, 0)
        }

        input = EditText(this).apply {
            setTextColor(WHITE)
            setHintTextColor(MUTED)
            hint = "Message Hunt..."
            textSize = 14f
            typeface = Typeface.MONOSPACE
            maxLines = 4
            minLines = 1
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedDrawable(PANEL, 10, Color.rgb(43, 62, 47))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendMessage()
                    true
                } else false
            }
        }
        bottom.addView(input, LinearLayout.LayoutParams(0, -2, 1f))

        sendButton = actionButton("SEND")
        sendButton.setOnClickListener { sendMessage() }
        bottom.addView(sendButton, LinearLayout.LayoutParams(-2, dp(46)).apply {
            marginStart = dp(6)
        })

        micButton = actionButton("MIC")
        micButton.setOnClickListener { startVoiceInput() }
        bottom.addView(micButton, LinearLayout.LayoutParams(-2, dp(46)).apply {
            marginStart = dp(5)
        })

        speakerButton = actionButton("SPK ON")
        speakerButton.setOnClickListener {
            speakerEnabled = !speakerEnabled
            speakerButton.text = if (speakerEnabled) "SPK ON" else "SPK OFF"
            speakerButton.setTextColor(if (speakerEnabled) GREEN else MUTED)
            if (!speakerEnabled) tts?.stop()
        }
        bottom.addView(speakerButton, LinearLayout.LayoutParams(-2, dp(46)).apply {
            marginStart = dp(5)
        })

        root.addView(bottom)
        setContentView(root)
    }

    private fun sendMessage() {
        val message = input.text.toString().trim()
        if (message.isEmpty() || requestInProgress) return

        input.text.clear()
        addMessage(message, true)
        requestInProgress = true
        sendButton.isEnabled = false
        sendButton.alpha = 0.45f
        loadingMessage = addMessage("Hunt is hunting...", false, temporary = true)

        networkExecutor.execute {
            try {
                val connection = (URL("$BASE_URL/ask").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5_000
                    readTimeout = 120_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                val payload = JSONObject().put("text", message).toString()
                val responseText: String
                try {
                    connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    if (code !in 200..299) throw IllegalStateException("HTTP $code")
                } finally {
                    connection.disconnect()
                }

                val json = JSONObject(responseText)
                val reply = json.optString("reply", "").trim()
                val intent = json.optString("intent", "chat")
                if (reply.isEmpty()) throw IllegalStateException("Empty reply")

                runOnUiThread {
                    removeLoadingMessage()
                    addMessage(reply, false, intent)
                    if (speakerEnabled) speakReply(reply)
                    finishRequest()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    removeLoadingMessage()
                    addMessage("Server asleep. Start Termux: llama-server, then python server.py", false)
                    finishRequest()
                }
            }
        }
    }

    private fun finishRequest() {
        requestInProgress = false
        sendButton.isEnabled = true
        sendButton.alpha = 1f
    }

    private fun checkHealth() {
        healthExecutor.execute {
            val online = try {
                val connection = (URL("$BASE_URL/health").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 5_000
                }
                try {
                    val code = connection.responseCode
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    code in 200..299 && JSONObject(body).optBoolean("ok", false)
                } finally {
                    connection.disconnect()
                }
            } catch (_: Exception) {
                false
            }

            runOnUiThread {
                statusDot.background = circleDrawable(if (online) GREEN else RED)
                statusText.text = if (online) "ONLINE" else "OFFLINE"
                statusText.setTextColor(if (online) GREEN else RED)
            }
        }
    }

    private fun addMessage(
        content: String,
        fromBoss: Boolean,
        intent: String? = null,
        temporary: Boolean = false
    ): TextView {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (fromBoss) Gravity.END else Gravity.START
            setPadding(0, dp(3), 0, dp(7))
        }

        val bubble = TextView(this).apply {
            text = content
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(if (fromBoss) Color.rgb(10, 20, 12) else WHITE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedDrawable(
                if (fromBoss) GREEN else PANEL,
                12,
                if (fromBoss) GREEN else Color.rgb(43, 62, 47)
            )
            maxWidth = (resources.displayMetrics.widthPixels * 0.82f).toInt()
            tag = if (temporary) "temporary" else null
        }
        wrapper.addView(bubble)

        if (!fromBoss && !intent.isNullOrBlank()) {
            val meta = textView("intent: $intent", 10f, MUTED, false)
            meta.setPadding(dp(5), dp(3), 0, 0)
            wrapper.addView(meta)
        }

        messages.addView(wrapper, LinearLayout.LayoutParams(-1, -2))
        scrollToBottom()
        return bubble
    }

    private fun removeLoadingMessage() {
        val loading = loadingMessage ?: return
        val parent = loading.parent as? LinearLayout ?: return
        messages.removeView(parent)
        loadingMessage = null
    }

    private fun scrollToBottom() {
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun startVoiceInput() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech recognition is unavailable.", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_RECORD_AUDIO)
            return
        }
        beginRecognition()
    }

    private fun beginRecognition() {
        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        runOnUiThread { micButton.text = "LISTEN" }
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        runOnUiThread { micButton.text = "MIC" }
                    }
                    override fun onError(error: Int) {
                        runOnUiThread {
                            micButton.text = "MIC"
                            Toast.makeText(this@MainActivity, "Voice input failed. Try again.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        val spoken = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        runOnUiThread {
                            micButton.text = "MIC"
                            if (spoken.isNotBlank()) {
                                input.setText(spoken)
                                input.setSelection(input.text.length)
                                sendMessage()
                            } else {
                                Toast.makeText(this@MainActivity, "No speech detected.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val recognitionIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            speechRecognizer?.startListening(recognitionIntent)
        } catch (_: Exception) {
            micButton.text = "MIC"
            Toast.makeText(this, "Could not start voice input.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_RECORD_AUDIO) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                beginRecognition()
            } else {
                Toast.makeText(this, "Microphone permission is required for voice input.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.ENGLISH)
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
            tts?.setPitch(0.85f)
            tts?.setSpeechRate(1.0f)
        }
    }

    private fun speakReply(reply: String) {
        if (!ttsReady) return
        val beforeResearch = reply.substringBefore("\n\nRESEARCH:")
        val withoutUrls = beforeResearch.replace(
            Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE), ""
        )
        val withoutSourceLines = withoutUrls.lines().filterNot {
            it.trim().matches(Regex("(?i)^(sources?|references?)\\s*:.*"))
        }.joinToString(" ")
        val spoken = withoutSourceLines
            .replace(Regex("\\[[^]]*]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (spoken.isNotEmpty()) tts?.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "hunt-reply")
    }

    private fun textView(value: String, size: Float, color: Int, bold: Boolean): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun actionButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 10f
            isAllCaps = false
            setTextColor(GREEN)
            typeface = Typeface.MONOSPACE
            background = roundedDrawable(PANEL, 9, Color.rgb(43, 62, 47))
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(9), 0, dp(9), 0)
        }
    }

    private fun smallButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(GREEN)
            typeface = Typeface.MONOSPACE
            background = roundedDrawable(PANEL, 8, Color.rgb(43, 62, 47))
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), 0, dp(10), 0)
        }
    }

    private fun roundedDrawable(color: Int, radius: Int, stroke: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), stroke)
        }
    }

    private fun circleDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        mainHandler.removeCallbacks(healthRunnable)
        speechRecognizer?.destroy()
        speechRecognizer = null
        tts?.stop()
        tts?.shutdown()
        networkExecutor.shutdownNow()
        healthExecutor.shutdownNow()
        super.onDestroy()
    }
}
