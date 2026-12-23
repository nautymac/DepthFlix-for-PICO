package com.nautymac.picostereo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Tells when the headset is taken off, so that a video does not play on to an empty room.
 *
 * A window that is stopped does not say so: that also happens when another app comes in front, and
 * the app's own window is out of sight for as long as the picture is in the screen's. The sensor
 * between the eyes says it, and so does the display going off, which follows.
 *
 * It says nothing when the headset is put on again; whether to go on is for the viewer to choose.
 * Main thread only.
 */
class PicoWear(context: Context, private val onTakenOff: Runnable) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val wear = WearState()
    private var started = false

    private val held = Runnable { if (wear.heldFar()) takenOff("the sensor") }

    private val sensor =
        object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val near = isNear(event.values[0], event.sensor.maximumRange)
                if (!wear.reading(near)) main.removeCallbacks(held)
                else if (!main.hasCallbacks(held)) main.postDelayed(held, WearState.HOLD_MS)
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }

    private val screenOff =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = takenOff("the display")
        }

    fun start() {
        if (started) return
        started = true
        val proximity = sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val listening =
            proximity != null &&
                sensors.registerListener(sensor, proximity, SensorManager.SENSOR_DELAY_NORMAL, main)
        app.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        Log.i(PicoStereo.TAG, "watching for the headset coming off" + if (listening) "" else ", without its sensor")
    }

    fun stop() {
        if (!started) return
        started = false
        main.removeCallbacks(held)
        sensors?.unregisterListener(sensor)
        app.unregisterReceiver(screenOff)
        wear.forget()
    }

    private fun takenOff(by: String) {
        if (!started) return
        Log.i(PicoStereo.TAG, "the headset is off, says $by")
        onTakenOff.run()
    }
}

/** What the sensor's readings amount to. */
internal class WearState {
    /** Someone has worn it since this was started: a headset lying on a desk was not taken off. */
    private var worn = false

    /** @return whether this is a "far" that counts once it has lasted [HOLD_MS] */
    fun reading(near: Boolean): Boolean {
        if (near) worn = true
        return !near && worn
    }

    /** The "far" has lasted. True once each time the headset is taken off. */
    fun heldFar(): Boolean = worn.also { worn = false }

    fun forget() {
        worn = false
    }

    companion object {
        /** Shorter than this it is hair or a hand, or the headset being moved into place. */
        const val HOLD_MS = 450L
    }
}

/** Such sensors give a distance, or just their greatest one for "nothing there". */
internal fun isNear(distance: Float, greatest: Float) = distance < minOf(greatest, 5f)
