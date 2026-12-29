package com.boss.hunt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import org.json.JSONArray
import android.content.pm.PackageManager
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class AlwaysOnMicService : Service(), TextToSpeech.OnInitListener, RecognitionListener {
    companion object {
        const val ACTION_START = "com.boss.hunt.action.MIC_START"
        const val ACTION_STOP = "com.boss.hunt.action.MIC_STOP"
        private const val CHANNEL_ID = "hunt_mic_channel"
        private const val NOTIFICATION_ID = 2042
        private const val BASE_URL = "http://127.0.0.1:8765"
        @Volatile var isRunning = false
            private set
        @Volatile private var activeInstance: AlwaysOnMicService? = null
        fun pauseForManualMessage() { activeInstance?.pauseForManualRequest() }
        fun resumeAfterManualMessage() { activeInstance?.resumeAfterManualRequest() }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var conversationMode = false
    private var speechService: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var micEnabled = false
    private var modelLoading = false
    private var requestBusy = false
    private var manualPause = false
    private var lastServerNotice = 0L
    private var lastFailureNotice = 0L
    private var lastTranscript = ""
    private var lastTranscriptAt = 0L
    private data class PendingReply(val reply: String, val intent: String, val action: JSONObject?)
    private var pendingReply: PendingReply? = null
    private var pendingServerError = false
    private val restartListening = Runnable { startListening() }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        isRunning = true
        createNotificationChannel()
        try { tts = TextToSpeech(this, this) } catch (_: Exception) { ttsReady = false }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMic()
            return START_NOT_STICKY
        }
        val shouldRun = intent?.action == ACTION_START ||
            getSharedPreferences("hunt", MODE_PRIVATE).getBoolean("mic_enabled", false)
        if (!shouldRun) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (micEnabled) return START_STICKY
        try {
            startForegroundSafely()
            micEnabled = true
            getSharedPreferences("hunt", MODE_PRIVATE).edit().putBoolean("mic_enabled", true).apply()
            HuntEvents.micState(true, "Loading offline ears...")
            updateNotification()
            loadModel()
        } catch (error: Exception) {
            failStart("Could not start offline microphone: ${error.message ?: error.javaClass.simpleName}")
        }
        return START_STICKY
    }

    private fun loadModel() {
        if (model != null) { startListening(); return }
        if (modelLoading || !micEnabled) return
        modelLoading = true
        StorageService.unpack(this, "model-en-us", "model",
            { unpacked ->
                handler.post {
                    modelLoading = false
                    if (!micEnabled) {
                        try { unpacked.close() } catch (_: Exception) {}
                        return@post
                    }
                    try {
                        model = unpacked
                        conversationMode = false
                        recognizer = createCommandRecognizer(unpacked)
                        HuntEvents.message("Offline ears.", false)
                        HuntEvents.micState(true, "Listening...")
                        startListening()
                    } catch (error: Exception) {
                        failStart("Vosk model could not start: ${error.message ?: error.javaClass.simpleName}")
                    }
                }
            },
            { error ->
                handler.post {
                    modelLoading = false
                    failStart("Offline model setup failed: ${error.message ?: error.javaClass.simpleName}")
                }
            })
    }

    private fun startListening() {
        if (!micEnabled || requestBusy || manualPause) return
        val activeRecognizer = recognizer ?: return
        try {
            if (speechService == null) speechService = SpeechService(activeRecognizer, 16000.0f)
            speechService?.setPause(false)
            speechService?.startListening(this)
            HuntEvents.micState(true, "Listening...")
        } catch (error: Exception) {
            noticeFailure("Offline microphone retry: ${error.message ?: error.javaClass.simpleName}")
            handler.removeCallbacks(restartListening)
            handler.postDelayed(restartListening, 2500L)
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        // Partial results are ignored. Only completed utterances are sent as commands.
    }
    override fun onResult(hypothesis: String?) { consumeFinalHypothesis(hypothesis) }
    override fun onFinalResult(hypothesis: String?) {
        consumeFinalHypothesis(hypothesis)
        if (micEnabled && !requestBusy && !manualPause) {
            handler.removeCallbacks(restartListening)
            handler.postDelayed(restartListening, 350L)
        }
    }

    private fun consumeFinalHypothesis(hypothesis: String?) {
        if (!micEnabled || requestBusy || manualPause || hypothesis.isNullOrBlank()) return
        val spoken = try { JSONObject(hypothesis).optString("text", "").trim() } catch (_: Exception) { "" }
        if (spoken.isBlank()) return
        if (spoken.equals("[unk]", true) || spoken.equals("unk", true)) {
            if (!conversationMode) {
                switchRecognitionMode(true)
                HuntEvents.message("I did not catch that clearly. Conversation mode is ready; please say it again.", false)
            }
            return
        }
        val now = System.currentTimeMillis()
        if (spoken.equals(lastTranscript, true) && now - lastTranscriptAt < 2500L) return
        lastTranscript = spoken
        lastTranscriptAt = now
        handleTranscript(spoken)
    }

    override fun onError(error: Exception?) {
        if (!micEnabled || manualPause) return
        noticeFailure("Offline recognition error: ${error?.message ?: "unknown error"}")
        handler.removeCallbacks(restartListening)
        handler.postDelayed(restartListening, 1800L)
    }
    override fun onTimeout() {
        if (!micEnabled || manualPause || requestBusy) return
        handler.removeCallbacks(restartListening)
        handler.postDelayed(restartListening, 350L)
    }

    private fun pauseForManualRequest() {
        if (!micEnabled) return
        manualPause = true
        requestBusy = true
        handler.removeCallbacks(restartListening)
        try { speechService?.setPause(true) } catch (_: Exception) {}
        HuntEvents.micState(true, "Paused for chat")
    }

    private fun resumeAfterManualRequest() {
        if (!micEnabled) return
        manualPause = false
        val pending = pendingReply
        if (pending != null) {
            pendingReply = null
            deliverReply(pending)
            return
        }
        if (pendingServerError) {
            pendingServerError = false
            handleServerError()
            return
        }
        resumeRecognition()
    }

    private fun deliverReply(response: PendingReply) {
        try {
            HuntEvents.message(response.reply, false, response.intent)
            var actionSpeech: String? = null
            if (response.action != null) {
                HuntActionExecutor.execute(this, response.action) { message, shouldSpeak ->
                    HuntEvents.message(message, false, null, shouldSpeak)
                    if (shouldSpeak) actionSpeech = message
                }
            }
            val finish = {
                val extra = actionSpeech
                if (!extra.isNullOrBlank() && speakerEnabled()) speakText(extra) { resumeRecognition() }
                else resumeRecognition()
            }
            if (speakerEnabled()) speakReply(response.reply, finish) else finish()
        } catch (error: Exception) {
            requestBusy = false
            HuntEvents.message("Reply handling failed: ${error.message ?: error.javaClass.simpleName}", false)
            resumeRecognition()
        }
    }

    private fun resumeRecognition() {
        requestBusy = false
        if (!micEnabled || manualPause) return
        try { speechService?.setPause(false) } catch (_: Exception) {}
        HuntEvents.micState(true, "Listening...")
        handler.removeCallbacks(restartListening)
        handler.postDelayed(restartListening, 300L)
    }

    private fun handleServerError() {
        requestBusy = false
        val now = System.currentTimeMillis()
        if (now - lastServerNotice >= 60000L) {
            lastServerNotice = now
            HuntEvents.message("Local Hunt server is offline.", false)
            if (speakerEnabled()) speakText("Local Hunt server is offline.") { resumeRecognition() }
            else resumeRecognition()
        } else resumeRecognition()
    }

    private fun handleTranscript(spoken: String) {
        val command = spoken.trim()
        if (command.isBlank()) return
        if (command.equals("conversation mode", true) || command.equals("talk freely", true)) {
            switchRecognitionMode(true)
            HuntEvents.message("Conversation mode. Speak naturally.", false)
            return
        }
        if (command.equals("command mode", true) || command.equals("commands mode", true)) {
            switchRecognitionMode(false)
            HuntEvents.message("Command mode. Ready for phone actions.", false)
            return
        }
        if (command.equals("mic off", true) || command.equals("stop listening", true)) {
            HuntEvents.message(command, true)
            if (speakerEnabled()) speakText("Mic off.") { stopMic() } else stopMic()
            return
        }
        HuntEvents.message(command, true)
        requestBusy = true
        try { speechService?.setPause(true) } catch (_: Exception) {}
        HuntEvents.micState(true, "Thinking...")
        network.execute {
            try {
                val connection = (URL("$BASE_URL/ask").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 120000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                val responseText: String
                try {
                    val payload = JSONObject().put("text", command).toString()
                    connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    if (code !in 200..299) throw IllegalStateException("HTTP $code")
                } finally { connection.disconnect() }
                val json = JSONObject(responseText)
                val reply = json.optString("reply", "").trim()
                if (reply.isBlank()) throw IllegalStateException("Empty reply")
                val pending = PendingReply(reply, json.optString("intent", "chat"), json.optJSONObject("action"))
                handler.post {
                    if (!micEnabled) return@post
                    if (manualPause) pendingReply = pending else deliverReply(pending)
                }
            } catch (_: Exception) {
                handler.post {
                    if (!micEnabled) return@post
                    if (manualPause) pendingServerError = true else handleServerError()
                }
            }
        }
    }

    /** Build an offline command grammar from launcher apps and locally saved voice aliases. */
    private fun createCommandRecognizer(activeModel: Model): Recognizer {
        val phrases = linkedSetOf(
            "conversation mode", "talk freely", "command mode", "commands mode",
            "mic off", "stop listening", "go back", "go home", "open settings",
            "scroll up", "scroll down", "scroll left", "scroll right",
            "show notifications", "show recent apps", "take me home",
            "open", "call", "message", "send message to", "send voice note to",
            "search", "tap", "remember", "type", "read screen"
        )
        val apps = try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val matches = if (Build.VERSION.SDK_INT >= 33) {
                packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }
            matches.mapNotNull { it.loadLabel(packageManager)?.toString()?.trim()?.lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() && it.length <= 48 }.distinct()
        } catch (_: Exception) { emptyList() }
        for (app in apps) { phrases.add("open " + app); phrases.add("launch " + app); phrases.add(app) }
        val savedPeople = getSharedPreferences("hunt", MODE_PRIVATE).getStringSet("voice_people", emptySet())?.toList().orEmpty()
        val people = (savedPeople + listOf("mum", "mom", "mary")).map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() && it.length <= 40 }.distinct()
        for (person in people) {
            phrases.add("call " + person); phrases.add("message " + person)
            phrases.add("send message to " + person); phrases.add("send voice note to " + person)
        }
        phrases.add("[unk]")
        return Recognizer(activeModel, 16000.0f, JSONArray(phrases.toList()).toString())
    }

    /** Swap recognizers only after stopping the old audio service. */
    private fun switchRecognitionMode(toConversation: Boolean) {
        if (!micEnabled || model == null || conversationMode == toConversation) return
        handler.removeCallbacks(restartListening)
        try { speechService?.stop(); speechService?.shutdown() } catch (_: Exception) {}
        speechService = null
        try { recognizer?.close() } catch (_: Exception) {}
        recognizer = try { if (toConversation) Recognizer(model, 16000.0f) else createCommandRecognizer(model!!) }
        catch (error: Exception) { noticeFailure("Could not switch voice mode: " + (error.message ?: error.javaClass.simpleName)); return }
        conversationMode = toConversation
        requestBusy = false
        handler.postDelayed(restartListening, 250L)
        HuntEvents.micState(true, if (toConversation) "Conversation mode" else "Command mode")
    }
    private fun speakerEnabled() = getSharedPreferences("hunt", MODE_PRIVATE).getBoolean("speaker_enabled", true)

    private fun speakReply(reply: String, onDone: (() -> Unit)?) {
        val spoken = reply.substringBefore("\n\nRESEARCH:")
            .replace(Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE), "")
            .lines().filterNot { it.trim().matches(Regex("(?i)^(sources?|references?)\\s*:.*")) }
            .joinToString(" ").replace(Regex("\\[[^]]*]"), "")
            .replace(Regex("\\s+"), " ").trim()
        speakText(spoken, onDone)
    }

    private fun speakText(text: String, onDone: (() -> Unit)?) {
        if (!speakerEnabled() || !ttsReady || tts == null || text.isBlank()) {
            onDone?.invoke()
            return
        }
        try {
            val id = "hunt-${System.nanoTime()}"
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id) handler.post { onDone?.invoke() }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == id) handler.post { onDone?.invoke() }
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == id) handler.post { onDone?.invoke() }
                }
            })
            if (tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) onDone?.invoke()
        } catch (_: Exception) { onDone?.invoke() }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            try {
                val result = tts?.setLanguage(Locale.ENGLISH)
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setPitch(0.85f)
                tts?.setSpeechRate(1.0f)
            } catch (_: Exception) { ttsReady = false }
        }
    }

    private fun failStart(message: String) {
        noticeFailure(message)
        stopMic()
    }
    private fun noticeFailure(message: String) {
        val now = System.currentTimeMillis()
        if (now - lastFailureNotice >= 60000L) {
            lastFailureNotice = now
            HuntEvents.message(message, false)
        }
    }

    private fun startForegroundSafely() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else startForeground(NOTIFICATION_ID, notification)
    }
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Hunt microphone", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Visible status and stop control while Hunt listens."
            channel.setShowBadge(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }
    private fun buildNotification(): Notification {
        val stopPending = PendingIntent.getService(this, 12,
            Intent(this, AlwaysOnMicService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val openPending = PendingIntent.getActivity(this, 13, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Hunt is on duty")
            .setContentText("Offline voice control is active on this phone.")
            .setOngoing(true).setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending).build()
    }
    private fun updateNotification() {
        try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, buildNotification()) }
        catch (_: Exception) {}
    }

    private fun stopMic() {
        micEnabled = false
        requestBusy = false
        manualPause = false
        pendingReply = null
        pendingServerError = false
        modelLoading = false
        getSharedPreferences("hunt", MODE_PRIVATE).edit().putBoolean("mic_enabled", false).apply()
        handler.removeCallbacksAndMessages(null)
        try { speechService?.stop(); speechService?.shutdown() } catch (_: Exception) {}
        speechService = null
        try { recognizer?.close() } catch (_: Exception) {}
        recognizer = null
        try { model?.close() } catch (_: Exception) {}
        model = null
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ttsReady = false
        HuntEvents.micState(false, "MIC")
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Closing the chat activity does not stop the visible foreground listening service.
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { speechService?.stop(); speechService?.shutdown() } catch (_: Exception) {}
        try { recognizer?.close() } catch (_: Exception) {}
        try { model?.close() } catch (_: Exception) {}
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        network.shutdownNow()
        isRunning = false
        if (activeInstance === this) activeInstance = null
        HuntEvents.micState(false, "MIC")
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
