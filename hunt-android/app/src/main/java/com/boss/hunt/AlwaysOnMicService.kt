package com.boss.hunt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class AlwaysOnMicService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_START = "com.boss.hunt.action.MIC_START"
        const val ACTION_STOP = "com.boss.hunt.action.MIC_STOP"
        private const val CHANNEL_ID = "hunt_mic_channel"
        private const val NOTIFICATION_ID = 2042
        private const val BASE_URL = "http://127.0.0.1:8765"
        @Volatile var isRunning: Boolean = false
            private set
        @Volatile private var activeInstance: AlwaysOnMicService? = null

        fun pauseForManualMessage() {
            try {
                activeInstance?.pauseForManualRequest()
            } catch (_: Exception) {
            }
        }

        fun resumeAfterManualMessage() {
            try {
                activeInstance?.resumeAfterManualRequest()
            } catch (_: Exception) {
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var micEnabled = false
    private var requestBusy = false
    private var manualPause = false
    private var lastServerNotice = 0L
    private var lastStartFailureNotice = 0L
    private data class PendingReply(val reply: String, val intent: String, val action: JSONObject?)
    private var pendingReply: PendingReply? = null
    private var pendingServerError = false

    private val listenRunnable = Runnable { startListening() }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        activeInstance = this
        try {
            tts = TextToSpeech(this, this)
        } catch (_: Exception) {
            ttsReady = false
        }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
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
            startForegroundSafely()
            if (Build.VERSION.SDK_INT < 31) {
                HuntEvents.message(
                    "On-device speech recognition requires Android 12 or later. Mic stays off to keep audio private.",
                    false
                )
                stopMic()
                return START_NOT_STICKY
            }
            micEnabled = true
            getSharedPreferences("hunt", MODE_PRIVATE).edit().putBoolean("mic_enabled", true).apply()
            HuntEvents.micState(true, "Starting...")
            updateNotification()
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                noticeStartFailure("On-device speech recognition is unavailable. Hunt will retry every 3 seconds.")
                scheduleListening(3_000L)
            } else {
                scheduleListening(350L)
            }
        } catch (error: Exception) {
            HuntEvents.message("Could not start the microphone service: ${error.message ?: error.javaClass.simpleName}", false)
            stopMic()
        }
        return if (micEnabled) START_STICKY else START_NOT_STICKY
    }

    private fun startForegroundSafely() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Hunt microphone",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible status and stop control while Hunt listens."
                setShowBadge(false)
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, AlwaysOnMicService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 12, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPending = PendingIntent.getActivity(
            this, 13, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Hunt is listening")
            .setContentText("On-device voice control is active.")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .build()
    }

    private fun updateNotification() {
        try {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Exception) {
        }
    }

    private fun scheduleListening(delay: Long) {
        if (!micEnabled || requestBusy || manualPause) return
        handler.removeCallbacks(listenRunnable)
        handler.postDelayed(listenRunnable, delay)
    }

    private fun startListening() {
        if (!micEnabled || requestBusy || manualPause) return
        try {
            if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                failRecognitionStart("On-device recognition became unavailable.")
                return
            }
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            HuntEvents.micState(true, "Listening...")
                        }
                        override fun onBeginningOfSpeech() {
                            HuntEvents.micState(true, "Listening...")
                        }
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            HuntEvents.micState(true, "Processing...")
                        }
                        override fun onError(error: Int) {
                            if (!micEnabled || manualPause) return
                            val delay = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 500L
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                                SpeechRecognizer.ERROR_CLIENT,
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                                SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> 3_000L
                                else -> 1_500L
                            }
                            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                noticeStartFailure("Microphone access is blocked. Check Hunt's microphone permission.")
                            }
                            scheduleListening(delay)
                        }
                        override fun onResults(results: Bundle?) {
                            if (!micEnabled || manualPause) return
                            val spoken = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (spoken.isBlank()) {
                                scheduleListening(500L)
                            } else {
                                handleTranscript(spoken.trim())
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
            }
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            HuntEvents.micState(true, "Listening...")
            recognizer?.startListening(request)
        } catch (error: Exception) {
            failRecognitionStart("Microphone retry: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun failRecognitionStart(message: String) {
        HuntEvents.micState(true, "Retrying...")
        noticeStartFailure(message)
        scheduleListening(3_000L)
    }

    private fun noticeStartFailure(message: String) {
        val now = System.currentTimeMillis()
        if (now - lastStartFailureNotice >= 60_000L) {
            lastStartFailureNotice = now
            HuntEvents.message(message, false)
        }
    }

    private fun pauseForManualRequest() {
        try {
            if (!micEnabled) return
            manualPause = true
            requestBusy = true
            handler.removeCallbacks(listenRunnable)
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
            HuntEvents.micState(true, "Paused for SEND")
        } catch (_: Exception) {
        }
    }

    private fun resumeAfterManualRequest() {
        try {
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
            requestBusy = false
            HuntEvents.micState(true, "Listening...")
            scheduleListening(250L)
        } catch (_: Exception) {
        }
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
            if (speakerEnabled()) {
                speakReply(response.reply) {
                    val extraSpeech = actionSpeech
                    if (!extraSpeech.isNullOrBlank()) {
                        speakReply(extraSpeech) {
                            requestBusy = false
                            scheduleListening(250L)
                        }
                    } else {
                        requestBusy = false
                        scheduleListening(250L)
                    }
                }
            } else {
                requestBusy = false
                scheduleListening(250L)
            }
        } catch (error: Exception) {
            requestBusy = false
            HuntEvents.message("Reply handling failed: ${error.message ?: error.javaClass.simpleName}", false)
            scheduleListening(1_500L)
        }
    }

    private fun handleServerError() {
        requestBusy = false
        val now = System.currentTimeMillis()
        if (now - lastServerNotice >= 60_000L) {
            lastServerNotice = now
            HuntEvents.message("Server asleep.", false)
            if (speakerEnabled()) {
                speakText("Server asleep.") { scheduleListening(250L) }
            } else {
                scheduleListening(250L)
            }
        } else {
            scheduleListening(250L)
        }
    }

    private fun handleTranscript(spoken: String) {
        try {
            val command = spoken.trim()
            val lower = command.lowercase(Locale.ROOT)
            if (lower == "mic off" || lower == "stop listening") {
                HuntEvents.message(command, true)
                micEnabled = false
                HuntEvents.micState(false, "MIC")
                speakText("Mic off.") { stopMic() }
                return
            }
            HuntEvents.message(command, true)
            requestBusy = true
            HuntEvents.micState(true, "Thinking...")
            network.execute {
                try {
                    val connection = (URL("$BASE_URL/ask").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 5_000
                        readTimeout = 120_000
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
                    } finally {
                        connection.disconnect()
                    }
                    val json = JSONObject(responseText)
                    val reply = json.optString("reply", "").trim()
                    if (reply.isBlank()) throw IllegalStateException("Empty reply")
                    val action = json.optJSONObject("action")
                    val intent = json.optString("intent", "chat")
                    handler.post {
                        if (!micEnabled) return@post
                        val pending = PendingReply(reply, intent, action)
                        if (manualPause) {
                            pendingReply = pending
                        } else {
                            deliverReply(pending)
                        }
                    }
                } catch (_: Exception) {
                    handler.post {
                        if (!micEnabled) return@post
                        if (manualPause) {
                            pendingServerError = true
                        } else {
                            handleServerError()
                        }
                    }
                }
            }
        } catch (error: Exception) {
            requestBusy = false
            HuntEvents.message("Voice command failed: ${error.message ?: error.javaClass.simpleName}", false)
            scheduleListening(1_500L)
        }
    }

    private fun speakerEnabled(): Boolean =
        getSharedPreferences("hunt", MODE_PRIVATE).getBoolean("speaker_enabled", true)

    private fun speakReply(reply: String, onDone: (() -> Unit)?) {
        val beforeResearch = reply.substringBefore("\n\nRESEARCH:")
        val withoutUrls = beforeResearch.replace(
            Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE), ""
        )
        val withoutSources = withoutUrls.lines().filterNot {
            it.trim().matches(Regex("(?i)^(sources?|references?)\\s*:.*"))
        }.joinToString(" ")
        val spoken = withoutSources.replace(Regex("\\[[^]]*]"), "")
            .replace(Regex("\\s+"), " ").trim()
        speakText(spoken, onDone)
    }

    private fun speakText(text: String, onDone: (() -> Unit)?) {
        if (!micEnabled && onDone == null) return
        if (!speakerEnabled()) {
            onDone?.invoke()
            return
        }
        if (!ttsReady || tts == null || text.isBlank()) {
            onDone?.invoke()
            return
        }
        try {
            val utteranceId = "hunt-${System.nanoTime()}"
            if (onDone != null) {
                val listener = object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        if (id == utteranceId) handler.post { onDone.invoke() }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        if (id == utteranceId) handler.post { onDone.invoke() }
                    }
                    override fun onError(id: String?, errorCode: Int) {
                        if (id == utteranceId) handler.post { onDone.invoke() }
                    }
                }
                tts?.setOnUtteranceProgressListener(listener)
            }
            val result = tts?.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId)
            if (result == TextToSpeech.ERROR) onDone?.invoke()
        } catch (_: Exception) {
            onDone?.invoke()
        }
    }

    override fun onInit(status: Int) {
        try {
            if (status == TextToSpeech.SUCCESS) {
                val language = tts?.setLanguage(Locale.ENGLISH)
                ttsReady = language != TextToSpeech.LANG_MISSING_DATA &&
                    language != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setPitch(0.85f)
                tts?.setSpeechRate(1.0f)
            }
        } catch (_: Exception) {
            ttsReady = false
        }
    }

    private fun stopMic() {
        try {
            micEnabled = false
            requestBusy = false
            manualPause = false
            pendingReply = null
            pendingServerError = false
            getSharedPreferences("hunt", MODE_PRIVATE).edit().putBoolean("mic_enabled", false).apply()
            handler.removeCallbacksAndMessages(null)
            try {
                recognizer?.cancel()
                recognizer?.destroy()
            } catch (_: Exception) {
            }
            recognizer = null
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
            ttsReady = false
            HuntEvents.micState(false, "MIC")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } catch (_: Exception) {
            stopSelf()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopMic()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        try {
            micEnabled = false
            handler.removeCallbacksAndMessages(null)
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
            tts?.stop()
            tts?.shutdown()
            tts = null
            network.shutdownNow()
        } catch (_: Exception) {
        }
        isRunning = false
        if (activeInstance === this) activeInstance = null
        HuntEvents.micState(false, "MIC")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
