package ai.chase.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.pm.ServiceInfo
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.text.Normalizer
import java.util.Locale

/**
 * Explicitly user-started, foreground, on-device wake phrase listener.
 * Android keeps the microphone indicator and persistent notification visible.
 */
class HelloChaseWakeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var stopped = false
    private var retryDelayMs = 1200L
    private var lastWakeNotificationAt = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val initialNotification = buildNotification("A „Hello Chase” ébresztő aktív.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, initialNotification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            updateNotification("Ezen az eszközön nem érhető el helyi beszédfelismerés magyar ébresztéshez.")
            stopSelf()
            return
        }
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).also { speech ->
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    retryDelayMs = 1200L
                    updateNotification("Figyelem a „Hello Chase” megszólítást · helyi felismerés")
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) { scheduleListening(retry = true) }
                override fun onResults(results: Bundle?) {
                    val phrases = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    if (phrases.any(::isWakePhrase)) notifyWakePhrase()
                    scheduleListening(retry = false)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val phrases = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    if (phrases.any(::isWakePhrase)) notifyWakePhrase()
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        scheduleListening(retry = false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopped = true
            handler.removeCallbacksAndMessages(null)
            recognizer?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun scheduleListening(retry: Boolean) {
        if (stopped) return
        handler.removeCallbacks(startListening)
        val delay = if (retry) retryDelayMs.also { retryDelayMs = (retryDelayMs * 2).coerceAtMost(15000L) } else 350L
        handler.postDelayed(startListening, delay)
    }

    private val startListening = Runnable {
        if (stopped) return@Runnable
        val speech = recognizer ?: return@Runnable
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hu-HU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hu-HU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching { speech.startListening(intent) }
            .onFailure { scheduleListening(retry = true) }
    }

    private fun isWakePhrase(raw: String): Boolean {
        val normalized = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized.contains("hello chase") ||
            normalized.contains("helo chase") ||
            normalized.contains("hello chejs") ||
            normalized.contains("helo chejs")
    }

    private fun notifyWakePhrase() {
        val now = System.currentTimeMillis()
        if (now - lastWakeNotificationAt < 8000L) return
        lastWakeNotificationAt = now
        getSharedPreferences("chase-wake", MODE_PRIVATE).edit().putBoolean("triggered", true).apply()
        val notification = buildNotification("Meghallottam: „Hello Chase” · koppints a CHASE megnyitásához.")
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Hello Chase ébresztő", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Folyamatos, látható értesítés a helyi ébresztőszó-figyeléshez." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 1, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, HelloChaseWakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("CHASE · Hello Chase")
            .setContentText(message)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Leállítás", stopIntent)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        getSharedPreferences("chase-wake", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "ai.chase.assistant.action.STOP_HELLO_CHASE"
        private const val CHANNEL_ID = "hello_chase_wake"
        private const val NOTIFICATION_ID = 7421
    }
}
