package com.powerbutton.pro

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Shared proximity status is not reliable across process death; the active
 * SensorWakeService owns the actual pocket filter. Kept conservative here.
 */
object VoicePocketState {
    @Volatile var isNear: Boolean = false
}
