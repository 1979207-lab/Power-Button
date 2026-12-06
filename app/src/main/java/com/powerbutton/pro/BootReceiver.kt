package com.powerbutton.pro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("button_settings", Context.MODE_PRIVATE)
        if (prefs.getBoolean("lift_wake", true) || prefs.getBoolean("pocket_guard", true)) {
            val wake = Intent(context, SensorWakeService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(wake) else context.startService(wake)
        }
        if (Settings.canDrawOverlays(context)) {
            val button = Intent(context, FloatingButtonService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(button) else context.startService(button)
        }
    }
}