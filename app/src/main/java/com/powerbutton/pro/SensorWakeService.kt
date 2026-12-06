package com.powerbutton.pro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.Toast
import kotlin.math.sqrt

/**
 * Универсальное пробуждение экрана по движению.
 * Работа датчиков выполняется в foreground-службе, а не в скрытом фоне.
 */
class SensorWakeService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var proximity: Sensor? = null
    private var pocketNear = false
    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f
    private var lastWakeAt = 0L
    private var lastMotionAt = 0L

    private val prefs by lazy { getSharedPreferences("button_settings", Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        createNotification()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        proximity = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        proximity?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    private fun createNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, "Пробуждение экрана", NotificationManager.IMPORTANCE_LOW
            ))
            startForeground(42, Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_wakeup)
                .setContentTitle("Power Button PRO")
                .setContentText("Ожидание поднятия телефона")
                .setOngoing(true)
                .build())
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> {
                val max = event.sensor.maximumRange
                pocketNear = event.values.firstOrNull()?.let { it < max * 0.8f } ?: false
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val alpha = 0.82f
                gravityX = alpha * gravityX + (1f - alpha) * event.values[0]
                gravityY = alpha * gravityY + (1f - alpha) * event.values[1]
                gravityZ = alpha * gravityZ + (1f - alpha) * event.values[2]
                val x = event.values[0] - gravityX
                val y = event.values[1] - gravityY
                val z = event.values[2] - gravityZ
                val motion = sqrt(x*x + y*y + z*z)
                val now = System.currentTimeMillis()
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!power.isInteractive && prefs.getBoolean("lift_wake", true) &&
                    !pocketNear && motion >= prefs.getInt("motion_sensitivity", 24) / 10f &&
                    now - lastWakeAt > 3000L && now - lastMotionAt > 350L) {
                    lastMotionAt = now
                    lastWakeAt = now
                    wakeScreen(this)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "power_button_wake"

        @Suppress("DEPRECATION")
        fun wakeScreen(context: Context): Boolean {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (power.isInteractive) return false
            return try {
                val lock = power.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "PowerButtonPRO:Wake"
                )
                lock.acquire(2200L)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
