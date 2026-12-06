package com.powerbutton.pro

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.content.Context
import android.os.PowerManager

class PowerAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onServiceConnected() { instance = this }
    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 ||
            event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val prefs = getSharedPreferences("button_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("volume_down_wake", true)) return false
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!power.isInteractive) {
            SensorWakeService.wakeScreen(this)
            return true
        }
        return false
    }

    companion object {
        @Volatile var instance: PowerAccessibilityService? = null
        fun showPowerMenu(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) ?: false
    }
}