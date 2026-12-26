package io.github.yada912.decam.engine.capture

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import io.github.yada912.decam.core.pano.Orientation
import io.github.yada912.decam.core.pano.Quat
import io.github.yada912.decam.core.pano.View
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/** Which way the phone points, from the gyroscope and gravity. The compass is left out, because metal nearby bends it. */
class MotionTracker(context: Context) {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        .takeIf { manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null }
    val available: Boolean get() = sensor != null

    private val thread by lazy { HandlerThread("decam-motion").apply { start() } }
    private val times = LongArray(SAMPLES)
    private val values = arrayOfNulls<Quat>(SAMPLES)
    private var count = 0
    private var running = false

    private val _view = MutableStateFlow<Pair<Quat, View>?>(null)

    /** For the level and the panorama dots. */
    val view: StateFlow<Pair<Quat, View>?> = _view.asStateFlow()

    private val listener = object : SensorEventListener {
        private val q = FloatArray(4)

        override fun onSensorChanged(event: SensorEvent) {
            SensorManager.getQuaternionFromVector(q, event.values)
            val quat = Quat(q[0].toDouble(), q[1].toDouble(), q[2].toDouble(), q[3].toDouble())
            synchronized(times) {
                times[count % SAMPLES] = event.timestamp
                values[count % SAMPLES] = quat
                count++
            }
            if (count % 3 == 0) _view.value = quat to Orientation.view(quat)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    @Synchronized
    fun start() {
        if (running || sensor == null) return
        running = manager.registerListener(listener, sensor, 10_000, Handler(thread.looper))
    }

    @Synchronized
    fun stop() {
        if (running) manager.unregisterListener(listener)
        running = false
        _view.value = null
        synchronized(times) { count = 0 }
    }

    /** The orientation when a frame was taken. Frames carry one of Android's two clocks, whichever is nearer. */
    fun at(timestampNs: Long): Quat? = synchronized(times) {
        val boot = SystemClock.elapsedRealtimeNanos()
        val mono = System.nanoTime()
        val ns = if (abs(timestampNs - boot) <= abs(timestampNs - mono)) timestampNs else timestampNs + boot - mono
        if (count == 0) return null
        var after: Int? = null
        for (i in count - 1 downTo maxOf(0, count - SAMPLES)) {
            val slot = i % SAMPLES
            if (times[slot] <= ns) {
                val next = after ?: return values[slot].takeIf { ns - times[slot] < STALE_NS }
                val t = (ns - times[slot]).toDouble() / (times[next] - times[slot]).coerceAtLeast(1)
                return Quat.blend(values[slot]!!, values[next]!!, t)
            }
            after = slot
        }
        null
    }

    private companion object {
        const val SAMPLES = 256
        const val STALE_NS = 100_000_000L
    }
}
