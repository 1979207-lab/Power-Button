package com.powerbutton.pro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Experimental voice wake listener. It listens only after the user explicitly
 * enables it and grants microphone permission. Android/OEM firmware may stop
 * speech recognition while the display is off.
 */
class VoiceWakeService : Service(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var restarting = false
    private var lastWakeAt = 0L
    private val prefs by lazy { getSharedPreferences("button_settings", Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        startVoiceNotification()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf()
            return
        }
        recognizer = if (Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        } else {
            SpeechRecognizer.createSpeechRecognizer(this)
        }
        recognizer?.setRecognitionListener(this)
        startListening()
    }

    private fun startVoiceNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, "Голосовое пробуждение", NotificationManager.IMPORTANCE_LOW
            ))
        }
        val builder = Notification.Builder(this)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle("Power Button PRO")
            .setContentText("Ожидание голосовой команды «Джек»")
            .setOngoing(true)
        if (Build.VERSION.SDK_INT >= 26) builder.setChannelId(CHANNEL)
        startForeground(43, builder.build())
    }

    private fun startListening() {
        if (listening || !prefs.getBoolean("voice_wake", false)) return
        val r = recognizer ?: return
        val intent = android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        try {
            listening = true
            r.startListening(intent)
        } catch (_: Exception) {
            listening = false
            stopSelf()
        }
    }

    private fun checkPhrase(results: List<String>?) {
        val phrase = results.orEmpty().joinToString(" ").lowercase(Locale("ru", "RU"))
            .replace("ё", "е").trim()
        val saysJack = phrase.split(Regex("[^а-яa-z]+")).any { it == "джек" || it == "джэк" }
        if (!saysJack) return
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive || System.currentTimeMillis() - lastWakeAt < 3000L) return
        // Pocket protection: sustained proximity-near state is handled by the
        // sensor service; do not wake if it reports a covered proximity sensor.
        val sensorManager = getSystemService(Context.SENSOR_SERVICE) as android.hardware.SensorManager
        val proximity = sensorManager.getDefaultSensor(android.hardware.Sensor.TYPE_PROXIMITY)
        // Speech wake is intentionally conservative if proximity is unavailable.
        if (proximity == null) return
        if (VoicePocketState.isNear) return
        if (SensorWakeService.wakeScreen(this)) lastWakeAt = System.currentTimeMillis()
    }

    override fun onReadyForSpeech(params: android.os.Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() { listening = false; scheduleRestart() }
    override fun onError(error: Int) { listening = false; scheduleRestart() }
    override fun onResults(results: android.os.Bundle?) {
        listening = false
        checkPhrase(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))
        scheduleRestart()
    }
    override fun onPartialResults(partialResults: android.os.Bundle?) {
        checkPhrase(partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))
    }
    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}

    private fun scheduleRestart() {
        if (restarting || !prefs.getBoolean("voice_wake", false)) return
        restarting = true
        android.os.Handler(mainLooper).postDelayed({
            restarting = false
            startListening()
        }, 700L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onDestroy() {
        listening = false
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    private companion object { const val CHANNEL = "power_button_voice" }
}
