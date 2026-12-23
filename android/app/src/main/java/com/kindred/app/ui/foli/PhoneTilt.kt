package com.kindred.app.ui.foli

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect

/**
 * How the phone is tilted compared to how it's usually held, −1…1 on each axis, so Foli can turn towards you.
 * Listens only while [active] and on screen. Phones without the sensor simply give zero.
 */
@Composable
fun rememberPhoneTilt(active: Boolean): () -> Offset {
    val context = LocalContext.current
    val tilt = remember { Tilt() }
    LifecycleStartEffect(active) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (active && sensor != null) manager?.registerListener(tilt, sensor, SensorManager.SENSOR_DELAY_UI)
        onStopOrDispose { manager?.unregisterListener(tilt); tilt.reset() }
    }
    return tilt::value
}

private class Tilt : SensorEventListener {
    private var x = 0f
    private var y = 0f
    private var restX = 0f
    private var restY = 0f
    private var started = false

    fun value() = Offset(((x - restX) / 4.2f).coerceIn(-1f, 1f), ((restY - y) / 4.2f).coerceIn(-1f, 1f)).let { Offset(-it.x, it.y) }
    fun reset() { started = false; x = 0f; y = 0f; restX = 0f; restY = 0f }

    override fun onSensorChanged(e: SensorEvent) {
        val nx = e.values[0]; val ny = e.values[1]
        if (!started) { x = nx; y = ny; restX = nx; restY = ny; started = true }
        x += (nx - x) * 0.25f; y += (ny - y) * 0.25f
        // The resting angle follows slowly, so lying down or sitting up becomes the new "straight".
        restX += (nx - restX) * 0.012f; restY += (ny - restY) * 0.012f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
