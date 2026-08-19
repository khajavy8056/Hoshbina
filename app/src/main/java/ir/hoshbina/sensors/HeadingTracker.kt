package ir.hoshbina.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.roundToInt

/**
 * قطب‌نما - محاسبه جهت حرکت کاربر (azimuth) از سنسورهای ژیروسکوپ و شتاب‌سنج.
 * خروجی بر حسب درجه (۰ = شمال، ۹۰ = شرق، ۱۸۰ = جنوب، ۲۷۰ = غرب)
 */
class HeadingTracker(context: Context) {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer: Sensor? = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val rotation: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val lastAccelerometer = FloatArray(3)
    private val lastMagnetometer = FloatArray(3)
    private var haveAcc = false
    private var haveMag = false
    private var currentBearing = 0f

    @Suppress("MissingPermission")
    fun headingFlow(): Flow<Float> = callbackFlow {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        val rotationMatrix = FloatArray(9)
                        val orientation = FloatArray(3)
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        SensorManager.getOrientation(rotationMatrix, orientation)
                        // orientation[0] is azimuth in radians
                        val azimuth = (Math.toDegrees(orientation[0].toDouble()) + 360) % 360
                        currentBearing = azimuth.toFloat()
                        trySend(currentBearing)
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        System.arraycopy(event.values, 0, lastAccelerometer, 0, 3)
                        haveAcc = true
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        System.arraycopy(event.values, 0, lastMagnetometer, 0, 3)
                        haveMag = true
                    }
                }
                if (rotation == null && haveAcc && haveMag) {
                    val r = FloatArray(9)
                    val i = FloatArray(9)
                    if (SensorManager.getRotationMatrix(r, i, lastAccelerometer, lastMagnetometer)) {
                        val orient = FloatArray(3)
                        SensorManager.getOrientation(r, orient)
                        val azimuth = (Math.toDegrees(orient[0].toDouble()) + 360) % 360
                        currentBearing = azimuth.toFloat()
                        trySend(currentBearing)
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        if (rotation != null) {
            sm.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_GAME)
        } else {
            accelerometer?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
            magnetometer?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        }

        awaitClose {
            sm.unregisterListener(listener)
        }
    }

    companion object {
        /**
         * تفاوت زاویه بین heading کاربر و bearing مورد نظر. خروجی -180..180
         * مثبت = باید به راست بچرخد، منفی = به چپ.
         */
        fun turnDegrees(userHeading: Float, targetBearing: Float): Float {
            var diff = targetBearing - userHeading
            while (diff > 180f) diff -= 360f
            while (diff < -180f) diff += 360f
            return diff
        }

        fun describeDirection(turnDegrees: Float): String = when {
            turnDegrees > 30f -> "به راست بپیچید"
            turnDegrees > 10f -> "کمی به راست"
            turnDegrees < -30f -> "به چپ بپیچید"
            turnDegrees < -10f -> "کمی به چپ"
            else -> "مستقیم به جلو"
        }
    }
}
