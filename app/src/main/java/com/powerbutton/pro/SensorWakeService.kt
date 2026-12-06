package com.powerbutton.pro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlin.math.abs
import kotlin.math.sqrt

/** Foreground monitor for lift-to-wake and proximity pocket protection. */
class SensorWakeService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var pocketNear = false
    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f
    private var gravityReady = false
    private var wasFlat = false
    private var lastWakeAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val pocketLockTask = Runnable {
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        val admin = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val component = ComponentName(this, LockAdminReceiver::class.java)
        if (prefs.getBoolean("pocket_guard", true) && pocketNear && power.isInteractive && admin.isAdminActive(component)) {
            try { admin.lockNow() } catch (_: SecurityException) {}
        }
    }
    private val prefs by lazy { getSharedPreferences("button_settings", Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        startWakeNotification()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    private fun startWakeNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Пробуждение экрана", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = Notification.Builder(this)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle("Power Button PRO")
            .setContentText("Контроль движения и датчика приближения активен")
            .setOngoing(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) builder.setChannelId(CHANNEL)
        startForeground(42, builder.build())
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_PROXIMITY) {
            pocketNear = (event.values.firstOrNull() ?: event.sensor.maximumRange) < event.sensor.maximumRange
            handler.removeCallbacks(pocketLockTask)
            if (pocketNear && prefs.getBoolean("pocket_guard", true)) {
                handler.postDelayed(pocketLockTask, 800L)
            }
            return
        }
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val alpha = 0.86f
        if (!gravityReady) {
            gravityX = event.values[0]; gravityY = event.values[1]; gravityZ = event.values[2]
            gravityReady = true
            return
        }
        gravityX = alpha * gravityX + (1f - alpha) * event.values[0]
        gravityY = alpha * gravityY + (1f - alpha) * event.values[1]
        gravityZ = alpha * gravityZ + (1f - alpha) * event.values[2]
        val dx = event.values[0] - gravityX
        val dy = event.values[1] - gravityY
        val dz = event.values[2] - gravityZ
        val impulse = sqrt(dx * dx + dy * dy + dz * dz)
        val flat = abs(gravityZ) > 7f
        val upright = abs(gravityY) > 7f || abs(gravityX) > 7f
        val now = System.currentTimeMillis()
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        val pocketBlocks = prefs.getBoolean("pocket_guard", true) && pocketNear
        val threshold = prefs.getInt("motion_sensitivity", 24) / 10f
        if (!power.isInteractive && prefs.getBoolean("lift_wake", true) &&
            prefs.getBoolean("pocket_guard", true).not().or(!pocketNear) &&
            wasFlat && upright && impulse >= threshold && now - lastWakeAt > 2500L) {
            if (!pocketBlocks) {
                lastWakeAt = now
                wakeScreen(this)
            }
        }
        wasFlat = flat
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onDestroy() {
        handler.removeCallbacks(pocketLockTask)
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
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
                power.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "PowerButtonPRO:Wake"
                ).acquire(2200L)
                true
            } catch (_: Exception) { false }
        }
    }
}