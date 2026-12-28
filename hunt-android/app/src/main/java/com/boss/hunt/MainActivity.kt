package com.boss.hunt

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    companion object {
        private const val BASE_URL = "http://127.0.0.1:8765"
        private const val REQUEST_MIC_PERMISSIONS = 410
        private val BG = Color.rgb(9, 13, 22)
        private val PANEL = Color.rgb(18, 26, 40)
        private val GREEN = Color.rgb(105, 211, 154)
        private val GOLD = Color.rgb(218, 166, 76)
        private val RED = Color.rgb(255, 76, 76)
        private val WHITE = Color.rgb(239, 242, 247)
        private val MUTED = Color.rgb(142, 155, 176)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val healthExecutor = Executors.newSingleThreadExecutor()
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var autoIndicator: TextView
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

        speakerEnabled = getSharedPreferences("hunt", MODE_PRIVATE).getBoolean("speaker_enabled", true)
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
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }

        // Premium Hunt command-deck header.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(14))
        }
        val mark = TextView(this).apply {
            text = "H"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(16, 20, 29))
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            background = circleDrawable(GOLD)
        }
        header.addView(mark, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(11) })

        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = textView("HUNT", 21f, WHITE, true).apply {
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            letterSpacing = 0.12f
        }
        brand.addView(title)
        brand.addView(textView("PERSONAL AI  /  COMMAND DECK", 9f, MUTED, true).apply {
            letterSpacing = 0.08f
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))

        val status = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(PANEL, 20, Color.rgb(45, 54, 69))
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        statusDot = View(this).apply { background = circleDrawable(RED) }
        status.addView(statusDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(6) })
        statusText = textView("OFFLINE", 9f, MUTED, true)
        status.addView(statusText)
        header.addView(status)
        autoIndicator = textView("  AUTO", 9f, MUTED, true)
        header.addView(autoIndicator)
        root.addView(header)

        // Main identity / system card.
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(PANEL, 18, Color.rgb(58, 52, 43))
            setPadding(dp(17), dp(16), dp(17), dp(15))
        }
        val heroTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroTop.addView(textView("YOUR COMMAND CENTER", 9f, GOLD, true).apply {
            letterSpacing = 0.14f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        heroTop.addView(textView("V1  /  LOCAL", 9f, MUTED, true))
        hero.addView(heroTop)
        hero.addView(textView("Ready when you are.", 22f, WHITE, true).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(8), 0, dp(4))
        })
        hero.addView(textView("Talk to Hunt, issue a command, or take control.", 12f, MUTED, false))
        val heroRule = View(this).apply { setBackgroundColor(Color.rgb(58, 52, 43)) }
        hero.addView(heroRule, LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(14)
            bottomMargin = dp(11)
        })
        val indicators = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        indicators.addView(textView("●  CHAT", 9f, GOLD, true), LinearLayout.LayoutParams(0, -2, 1f))
        indicators.addView(textView("●  VOICE", 9f, MUTED, true), LinearLayout.LayoutParams(0, -2, 1f))
        indicators.addView(textView("●  AUTOPILOT", 9f, MUTED, true))
        hero.addView(indicators)
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(13) })

        val chatLabel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(1), dp(2), dp(5))
        }
        chatLabel.addView(textView("CONVERSATION", 9f, MUTED, true).apply {
            letterSpacing = 0.13f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        chatLabel.addView(textView("LIVE SESSION", 9f, GOLD, true))
        root.addView(chatLabel)

        chatScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setPadding(0, dp(4), 0, dp(8))
        }
        messages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chatScroll.addView(messages, android.widget.FrameLayout.LayoutParams(-1, -2))
        root.addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val quickLabel = textView("QUICK ACCESS", 9f, MUTED, true).apply {
            letterSpacing = 0.13f
            setPadding(dp(2), dp(4), 0, dp(7))
        }
        root.addView(quickLabel)
        val quickScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("Status", "Files", "Who are you", "Research").forEachIndexed { index, label ->
            val command = when (index) {
                0 -> "status"
                1 -> "list files"
                2 -> "who are you"
                else -> "research: "
            }
            val chip = smallButton(label)
            chip.setOnClickListener {
                input.setText(command)
                input.setSelection(input.text.length)
                input.requestFocus()
            }
            quickRow.addView(chip, LinearLayout.LayoutParams(-2, dp(36)).apply {
                marginEnd = dp(8)
            })
        }
        quickScroll.addView(quickRow)
        root.addView(quickScroll, LinearLayout.LayoutParams(-1, dp(40)))

        // Single compact composer: message, send, microphone and speech toggle.
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(PANEL, 16, Color.rgb(55, 60, 70))
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }
        input = EditText(this).apply {
            setTextColor(WHITE)
            setHintTextColor(MUTED)
            hint = "Message Hunt..."
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            maxLines = 4
            minLines = 1
            background = null
            setPadding(dp(8), dp(7), dp(5), dp(7))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendMessage()
                    true
                } else false
            }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))

        sendButton = actionButton("↑").apply {
            textSize = 19f
            setTextColor(Color.rgb(16, 20, 29))
            background = roundedDrawable(GOLD, 12, GOLD)
            contentDescription = "Send message"
            setOnClickListener { sendMessage() }
        }
        composer.addView(sendButton, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            marginStart = dp(4)
        })

        micButton = actionButton("MIC").apply {
            textSize = 9f
            setOnClickListener { toggleAlwaysOnMic() }
        }
        composer.addView(micButton, LinearLayout.LayoutParams(dp(48), dp(42)).apply {
            marginStart = dp(5)
        })

        speakerButton = actionButton("VOICE").apply {
            textSize = 9f
            setOnClickListener {
                speakerEnabled = !speakerEnabled
                getSharedPreferences("hunt", MODE_PRIVATE).edit().putBoolean("speaker_enabled", speakerEnabled).apply()
                speakerButton.text = if (speakerEnabled) "VOICE" else "MUTE"
                speakerButton.setTextColor(if (speakerEnabled) GOLD else MUTED)
                if (!speakerEnabled) tts?.stop()
            }
        }
        composer.addView(speakerButton, LinearLayout.LayoutParams(dp(54), dp(42)).apply {
            marginStart = dp(5)
        })
        root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })

        setContentView(root)
        speakerButton.text = if (speakerEnabled) "VOICE" else "MUTE"
        speakerButton.setTextColor(if (speakerEnabled) GOLD else MUTED)
        updateMicUi(AlwaysOnMicService.isRunning)
        updateAutoIndicator()
    }

    private fun sendMessage() {
        val message = input.text.toString().trim()
        if (message.isEmpty() || requestInProgress) return

        input.text.clear()
        addMessage(message, true)
        requestInProgress = true
        AlwaysOnMicService.pauseForManualMessage()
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
                val action = json.optJSONObject("action")
                if (reply.isEmpty()) throw IllegalStateException("Empty reply")

                runOnUiThread {
                    removeLoadingMessage()
                    addMessage(reply, false, intent)
                    val finishAndResume = {
                        finishRequest()
                        AlwaysOnMicService.resumeAfterManualMessage()
                    }
                    if (speakerEnabled) {
                        speakReply(reply, TextToSpeech.QUEUE_FLUSH) {
                            if (action != null) executeAction(action) { finishAndResume() }
                            else finishAndResume()
                        }
                    } else {
                        if (action != null) executeAction(action) { finishAndResume() }
                        else finishAndResume()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    removeLoadingMessage()
                    addMessage("Server asleep. Start Termux: llama-server, then python server.py", false)
                    finishRequest()
                    AlwaysOnMicService.resumeAfterManualMessage()
                }
            }
        }
    }


    private fun executeAction(action: JSONObject, onComplete: (() -> Unit)? = null) {
        var speechMessage: String? = null
        try {
            HuntActionExecutor.execute(this, action) { message, shouldSpeak ->
                addMessage(message, false)
                if (shouldSpeak && speakerEnabled) speechMessage = message
            }
        } catch (error: Exception) {
            val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            addMessage("Action failed: $detail", false)
        }
        val speech = speechMessage
        if (!speech.isNullOrBlank()) {
            speakReply(speech, TextToSpeech.QUEUE_ADD) { onComplete?.invoke() }
        } else {
            onComplete?.invoke()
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
                statusText.text = if (AlwaysOnMicService.isRunning) "LISTENING..." else if (online) "ONLINE" else "OFFLINE"
                statusText.setTextColor(if (AlwaysOnMicService.isRunning || online) GREEN else RED)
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
            setPadding(0, dp(4), 0, dp(8))
        }

        val bubble = TextView(this).apply {
            text = content
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(WHITE)
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = roundedDrawable(
                if (fromBoss) Color.rgb(34, 39, 49) else PANEL,
                15,
                if (fromBoss) Color.rgb(116, 87, 47) else Color.rgb(47, 58, 73)
            )
            maxWidth = (resources.displayMetrics.widthPixels * 0.86f).toInt()
            tag = if (temporary) "temporary" else null
        }
        wrapper.addView(bubble)

        val metaText = if (fromBoss) "YOU" else if (!intent.isNullOrBlank()) "HUNT  /  $intent" else "HUNT"
        val meta = textView(metaText.uppercase(Locale.ROOT), 9f, if (fromBoss) GOLD else MUTED, true)
        meta.setPadding(dp(5), dp(4), dp(5), 0)
        wrapper.addView(meta)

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

    private fun toggleAlwaysOnMic() {
        try {
            if (AlwaysOnMicService.isRunning) {
                stopMicService()
                return
            }
            val missing = ArrayList<String>()
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                missing.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (missing.isNotEmpty()) {
                requestPermissions(missing.toTypedArray(), REQUEST_MIC_PERMISSIONS)
                return
            }
            startMicService()
        } catch (error: Exception) {
            addMessage("Could not toggle microphone: ${error.message ?: error.javaClass.simpleName}", false)
        }
    }

    private fun startMicService() {
        try {
            val serviceIntent = Intent(this, AlwaysOnMicService::class.java)
                .setAction(AlwaysOnMicService.ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent)
            else startService(serviceIntent)
            updateMicUi(true)
        } catch (error: Exception) {
            updateMicUi(false)
            addMessage("Could not start Hunt's microphone: ${error.message ?: error.javaClass.simpleName}", false)
        }
    }

    private fun stopMicService() {
        try {
            startService(
                Intent(this, AlwaysOnMicService::class.java)
                    .setAction(AlwaysOnMicService.ACTION_STOP)
            )
        } catch (error: Exception) {
            addMessage("Could not stop the microphone: ${error.message ?: error.javaClass.simpleName}", false)
        }
        updateMicUi(false)
    }

    private fun updateMicUi(enabled: Boolean) {
        if (!::micButton.isInitialized) return
        micButton.text = if (enabled) "MIC ON" else "MIC"
        micButton.setTextColor(if (enabled) RED else GREEN)
        micButton.background = roundedDrawable(
            if (enabled) Color.rgb(55, 20, 20) else PANEL,
            9,
            if (enabled) RED else Color.rgb(43, 62, 47)
        )
    }

    private fun updateAutoIndicator() {
        if (!::autoIndicator.isInitialized) return
        val enabled = HuntAccessibilityService.instance != null
        autoIndicator.text = if (enabled) "AUTO ON" else "AUTO"
        autoIndicator.setTextColor(if (enabled) GREEN else MUTED)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MIC_PERMISSIONS) {
            val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val notificationGranted = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (micGranted && notificationGranted) {
                startMicService()
            } else {
                updateMicUi(false)
                addMessage("Microphone and notification permissions are required for visible always-on listening.", false)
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

    private fun speakReply(
        reply: String,
        queueMode: Int = TextToSpeech.QUEUE_FLUSH,
        onDone: (() -> Unit)? = null
    ) {
        if (!ttsReady) {
            onDone?.invoke()
            return
        }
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
        if (spoken.isEmpty()) {
            onDone?.invoke()
            return
        }
        try {
            val utteranceId = "hunt-ui-" + System.nanoTime()
            if (onDone != null) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        if (id == utteranceId) mainHandler.post { onDone.invoke() }
                    }
                    override fun onStop(id: String?, interrupted: Boolean) {
                        if (id == utteranceId) mainHandler.post { onDone.invoke() }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        if (id == utteranceId) mainHandler.post { onDone.invoke() }
                    }
                    override fun onError(id: String?, errorCode: Int) {
                        if (id == utteranceId) mainHandler.post { onDone.invoke() }
                    }
                })
            }
            val result = tts?.speak(spoken, queueMode, null, utteranceId)
            if (result == TextToSpeech.ERROR) onDone?.invoke()
        } catch (_: Exception) {
            onDone?.invoke()
        }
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
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundedDrawable(PANEL, 12, Color.rgb(58, 67, 82))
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
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundedDrawable(PANEL, 18, Color.rgb(58, 67, 82))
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

    override fun onStart() {
        super.onStart()
        HuntEvents.register(huntEventListener)
        updateMicUi(AlwaysOnMicService.isRunning)
        updateAutoIndicator()
    }

    override fun onStop() {
        HuntEvents.unregister(huntEventListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        updateMicUi(AlwaysOnMicService.isRunning)
        updateAutoIndicator()
    }

    private val huntEventListener = object : HuntEvents.Listener {
        override fun onHuntMessage(text: String, fromBoss: Boolean, intent: String?, shouldSpeak: Boolean) {
            addMessage(text, fromBoss, intent)
        }

        override fun onMicStateChanged(enabled: Boolean, status: String) {
            updateMicUi(enabled)
            statusText.text = if (enabled) status else "ONLINE/OFFLINE"
            if (!enabled) checkHealth()
        }

        override fun onAccessibilityStateChanged(enabled: Boolean) {
            updateAutoIndicator()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(healthRunnable)
        if (requestInProgress) AlwaysOnMicService.resumeAfterManualMessage()
        tts?.stop()
        tts?.shutdown()
        networkExecutor.shutdownNow()
        healthExecutor.shutdownNow()
        super.onDestroy()
    }
}
