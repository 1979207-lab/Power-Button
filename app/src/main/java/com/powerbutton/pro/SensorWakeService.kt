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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Motion wake + pocket guard.
 *
 * Proximity is used ONLY to suppress accidental wake-ups. It must never lock
 * the screen: doing so can interrupt the user's attempt to unlock the phone.
 */
class SensorWakeService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var pocketNear = false
    private var pocketNearSince = 0L
    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f
    private var gravityReady = false
    private var lastWakeAt = 0L

    private val prefs by lazy {
        getSharedPreferences("button_settings", Context.MODE_PRIVATE)
    }

    override fun onCreate() {
        super.onCreate()
        startWakeNotification()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager

        // UI rate is responsive enough for taps/shakes without polling at game rate.
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun startWakeNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Пробуждение экрана", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val builder = Notification.Builder(this)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle("Power Button PRO")
            .setContentText("Ожидание движения; защита кармана активна")
            .setOngoing(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) builder.setChannelId(CHANNEL)
        startForeground(42, builder.build())
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()

        if (event.sensor.type == Sensor.TYPE_PROXIMITY) {
            val nearNow = (event.values.firstOrNull() ?: event.sensor.maximumRange) <
                event.sensor.maximumRange
            if (nearNow && !pocketNear) pocketNearSince = now
            if (!nearNow) pocketNearSince = 0L
            pocketNear = nearNow
            VoicePocketState.isNear = nearNow
            return
        }

        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER ||
            !prefs.getBoolean("lift_wake", true)) return

        // Separate gravity from linear acceleration, so orientation does not matter.
        val alpha = 0.88f
        if (!gravityReady) {
            gravityX = event.values[0]
            gravityY = event.values[1]
            gravityZ = event.values[2]
            gravityReady = true
            return
        }

        gravityX = alpha * gravityX + (1f - alpha) * event.values[0]
        gravityY = alpha * gravityY + (1f - alpha) * event.values[1]
        gravityZ = alpha * gravityZ + (1f - alpha) * event.values[2]

        val ax = event.values[0] - gravityX
        val ay = event.values[1] - gravityY
        val az = event.values[2] - gravityZ
        val movement = sqrt(ax * ax + ay * ay + az * az)

        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive || now - lastWakeAt < WAKE_COOLDOWN_MS) return

        val threshold = prefs.getInt("motion_sensitivity", 14).coerceIn(8, 50) / 10f
        val pocketConfirmed = pocketNear && pocketNearSince > 0L &&
            now - pocketNearSince >= POCKET_CONFIRM_MS

        // A sustained covered proximity sensor is treated as a pocket.
        // A stronger deliberate shake can still wake the phone when leaving a pocket.
        val blockedByPocket = pocketConfirmed && movement < threshold * POCKET_OVERRIDE_MULTIPLIER
        if (movement >= threshold && !blockedByPocket) {
            lastWakeAt = now
            wakeScreen(this)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "power_button_wake"
        private const val WAKE_COOLDOWN_MS = 2200L
        private const val POCKET_CONFIRM_MS = 1400L
        private const val POCKET_OVERRIDE_MULTIPLIER = 2.2f

        @Suppress("DEPRECATION")
        fun wakeScreen(context: Context): Boolean {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (power.isInteractive) return false
            return try {
                power.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "PowerButtonPRO:Wake"
                ).acquire(2200L)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
