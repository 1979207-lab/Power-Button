package com.powerbutton.pro

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("button_settings", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 30, 28, 24) }
        val scroll = ScrollView(this).also { it.addView(root) }
        root.addView(TextView(this).apply { text = "Power Button PRO"; textSize = 26f })
        root.addView(TextView(this).apply {
            text = "Короткое нажатие — блокировка экрана. Долгое нажатие — системное меню питания."
            textSize = 16f; setPadding(0, 16, 0, 18)
        })

        fun heading(s: String) { root.addView(TextView(this).apply { text = s; textSize = 18f; setPadding(0, 14, 0, 4) }) }
        fun action(label: String, run: () -> Unit) { root.addView(Button(this).apply { text = label; setOnClickListener { run() } }) }
        fun seek(title: String, key: String, min: Int, max: Int, default: Int, suffix: String) {
            heading(title)
            val label = TextView(this)
            val bar = SeekBar(this).apply { this.max = max - min; progress = (prefs.getInt(key, default) - min).coerceIn(0, max-min) }
            fun show() { label.text = "${bar.progress + min}$suffix" }
            show()
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { show() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { prefs.edit().putInt(key, bar.progress + min).apply() }
            })
            root.addView(label); root.addView(bar)
        }
        seek("Размер кнопки", "size", 40, 100, 58, " dp")
        seek("Прозрачность", "opacity", 20, 100, 88, "%")
        seek("Длительность долгого нажатия", "long_press_ms", 500, 1500, 650, " мс")

        heading("Цвет кнопки")
        val colors = listOf("Графитовый" to 0xFF202124.toInt(), "Синий" to 0xFF1565C0.toInt(),
            "Красный" to 0xFFC62828.toInt(), "Зелёный" to 0xFF2E7D32.toInt(),
            "Фиолетовый" to 0xFF6A1B9A.toInt(), "Оранжевый" to 0xFFEF6C00.toInt())
        colors.forEach { (name, color) ->
            action((if (prefs.getInt("color", colors[0].second) == color) "✓ " else "") + name) {
                prefs.edit().putInt("color", color).apply()
                refreshService()
                recreate()
            }
        }

        heading("Значок")
        val icons = listOf("⏻", "⏼", "⏽", "●")
        icons.forEachIndexed { index, symbol ->
            action((if (prefs.getInt("icon_index", 0) == index) "✓ " else "") + symbol) {
                prefs.edit().putInt("icon_index", index).apply(); refreshService(); recreate()
            }
        }


        heading("Автоматическое пробуждение")
        val liftWake = android.widget.CheckBox(this).apply {
            text = "Включать экран при поднятии телефона"
            isChecked = prefs.getBoolean("lift_wake", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("lift_wake", checked).apply()
                refreshWakeService()
            }
        }
        root.addView(liftWake)
        val pocketGuard = android.widget.CheckBox(this).apply {
            text = "Защита от случайного включения в кармане"
            isChecked = prefs.getBoolean("pocket_guard", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("pocket_guard", checked).apply()
                refreshWakeService()
            }
        }
        root.addView(pocketGuard)
        val volumeWake = android.widget.CheckBox(this).apply {
            text = "Кнопка уменьшения громкости — пробуждение экрана"
            isChecked = prefs.getBoolean("volume_down_wake", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("volume_down_wake", checked).apply()
            }
        }
        root.addView(volumeWake)
        seek("Чувствительность движения", "motion_sensitivity", 10, 50, 24, " (чем выше, тем менее чувствительно)")
        action("Запустить датчики пробуждения") { refreshWakeService() }
        action("Остановить датчики пробуждения") { stopService(Intent(this, SensorWakeService::class.java)) }

        heading("Голосовое пробуждение")
        val voiceWake = android.widget.CheckBox(this).apply {
            text = "Голосовая команда «Джек»"
            isChecked = prefs.getBoolean("voice_wake", false)
            setOnCheckedChangeListener { _, checked ->
                if (checked) {
                    if (Build.VERSION.SDK_INT >= 23 &&
                        checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        prefs.edit().putBoolean("voice_wake", false).apply()
                        isChecked = false
                        requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
                    } else {
                        prefs.edit().putBoolean("voice_wake", true).apply()
                        startVoiceWakeService()
                    }
                } else {
                    prefs.edit().putBoolean("voice_wake", false).apply()
                    stopService(Intent(this@MainActivity, VoiceWakeService::class.java))
                }
            }
        }
        root.addView(voiceWake)
        root.addView(TextView(this).apply {
            text = "Голосовой режим использует микрофон и постоянное распознавание речи. На EMUI 12 работа при выключенном экране зависит от ограничений системы и энергосбережения."
            textSize = 13f
        })
        action("Запустить голосовое пробуждение «Джек»") {
            if (Build.VERSION.SDK_INT >= 23 &&
                checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            } else {
                prefs.edit().putBoolean("voice_wake", true).apply()
                voiceWake.isChecked = true
                startVoiceWakeService()
            }
        }
        action("Остановить голосовое пробуждение") {
            prefs.edit().putBoolean("voice_wake", false).apply()
            voiceWake.isChecked = false
            stopService(Intent(this, VoiceWakeService::class.java))
        }

        heading("Дополнительные функции")
        val vibration = android.widget.CheckBox(this).apply {
            text = "Вибрация при нажатии"; isChecked = prefs.getBoolean("vibration", true)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("vibration", checked).apply() }
        }
        root.addView(vibration)
        val snap = android.widget.CheckBox(this).apply {
            text = "Прилипание к ближайшему краю"; isChecked = prefs.getBoolean("snap_edge", true)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("snap_edge", checked).apply() }
        }
        root.addView(snap)
        val showAfterWake = android.widget.CheckBox(this).apply {
            text = "Показывать кнопку после включения экрана"
            isChecked = prefs.getBoolean("show_after_wake", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_after_wake", checked).apply()
            }
        }
        root.addView(showAfterWake)

        action("Применить настройки") { refreshService() }
        action("Скрыть кнопку на 30 секунд") {
            startService(Intent(this, FloatingButtonService::class.java).setAction(FloatingButtonService.ACTION_HIDE_TEMP))
        }
        action("1. Разрешить отображение поверх окон") {
            if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        action("2. Разрешить блокировку экрана") {
            val c = ComponentName(this, LockAdminReceiver::class.java)
            val d = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (!d.isAdminActive(c)) startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, c)
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Нужно для блокировки экрана коротким нажатием."))
        }
        action("3. Включить службу доступности") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        action("Запустить плавающую кнопку") {
            if (Settings.canDrawOverlays(this)) {
                val i = Intent(this, FloatingButtonService::class.java)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            } else startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        action("Остановить плавающую кнопку") { stopService(Intent(this, FloatingButtonService::class.java)) }
        setContentView(scroll)
        refreshWakeService()
    }

    private fun startVoiceWakeService() {
        val i = Intent(this, VoiceWakeService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO && grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("voice_wake", true).apply()
            startVoiceWakeService()
            recreate()
        }
    }

    private fun refreshWakeService() {
        if (!prefs.getBoolean("lift_wake", true) && !prefs.getBoolean("pocket_guard", true)) {
            stopService(Intent(this, SensorWakeService::class.java))
            return
        }
        val i = Intent(this, SensorWakeService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    }

    companion object { private const val REQUEST_AUDIO = 701 }

    private fun refreshService() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        stopService(Intent(this, FloatingButtonService::class.java))
        val i = Intent(this, FloatingButtonService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    }
}