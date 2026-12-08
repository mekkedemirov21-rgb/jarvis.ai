package com.jarvis.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.PowerManager
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/** Visible, explicitly enabled, on-device-only wake-word foreground service. */
class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var listening = false
    private var wakeTriggered = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(mainLooper)
    private var retryTask: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "JARVIS Wakeword", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Mikrofon aktiv: JARVIS wartet auf sein Aktivierungswort."
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("jarvis_ollama_cloud", MODE_PRIVATE).edit()
                .putBoolean("wakeword_enabled", false).apply()
            stopMonitoring()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RESUME && active) {
            wakeTriggered = false
            listen()
            return START_NOT_STICKY
        }
        if (active) return START_NOT_STICKY
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val stop = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 77, stop,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS wartet auf „JARVIS“")
            .setContentText("Mikrofon aktiv · lokale Erkennung")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", pending)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else startForeground(NOTIFICATION_ID, notification)
            active = true
            wakeTriggered = false
            val power = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JARVIS:WakeWord").apply {
                setReferenceCounted(false)
            }
            listen()
        } catch (_: Exception) {
            stopMonitoring()
            stopSelf()
        }
        return START_STICKY
    }

    private fun listen() {
        if (!active || listening) return
        listening = true
        // Renew only while a recognition cycle is active; never hold an unbounded CPU wake lock.
        try {
            wakeLock?.let { lock ->
                if (lock.isHeld) lock.release()
                lock.acquire(90_000L)
            }
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) { listening = false; retry(900) }
                    override fun onResults(results: Bundle?) {
                        listening = false
                        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (isWakeWord(heard)) wake() else retry(250)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val heard = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (isWakeWord(heard)) wake()
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.GERMANY.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) { listening = false; retry(1200) }
    }

    private fun isWakeWord(text: String): Boolean {
        if (wakeTriggered) return false
        val normalized = text.lowercase(Locale.GERMANY)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
            .replace("ß", "ss")
        val match = Regex("\\b(jarvis|jervis|ja(r)?wis|dsch[aä]rwis)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(normalized)
        if (match) wakeTriggered = true
        return match
    }

    private fun retry(delay: Long) {
        listening = false
        retryTask?.let { handler.removeCallbacks(it) }
        retryTask = Runnable { if (active) listen() }
        handler.postDelayed(retryTask!!, delay)
    }

    private fun wake() {
        listening = false
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        releaseWakeLock()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_WAKE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        // Keep the foreground service alive while the user speaks to JARVIS.
        // The Activity asks this service to resume listening after its spoken reply.
        startActivity(intent)
    }

    private fun stopMonitoring() {
        active = false
        listening = false
        retryTask?.let { handler.removeCallbacks(it) }
        retryTask = null
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun releaseWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
    }

    override fun onDestroy() { stopMonitoring(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.jarvis.ai.WAKEWORD_STOP"
        const val ACTION_RESUME = "com.jarvis.ai.WAKEWORD_RESUME"
        const val ACTION_WAKE = "com.jarvis.ai.WAKEWORD_TRIGGERED"
        private const val CHANNEL = "jarvis_wakeword"
        private const val NOTIFICATION_ID = 7321
    }
}
