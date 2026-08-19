package ir.hoshbina.control.longitudinal

import kotlin.math.*

/**
 * کنترل‌کننده طولی سرعت (PID + محدودیت شتاب/کاهش سرعت در شرایط مختلف).
 */
class SpeedController(
    private val kp: Double = 0.4,
    private val ki: Double = 0.05,
    private val kd: Double = 0.1,
    private val maxSpeed: Double = 1.2,     // m/s (~4.3 km/h)
    private val minCautionSpeed: Double = 0.5,
    private val maxAccel: Double = 0.8,     // m/s²
    private val maxDecel: Double = -1.2,    // m/s² ترمز عادی
    private val emergencyDecel: Double = -3.0,
) {
    private var integral = 0.0
    private var lastError = 0.0
    var targetSpeed: Double = 0.9  // سرعت عادی پیاده‌روی
        private set
    var shouldStop: Boolean = false
        private set

    /**
     * محاسبه سرعت هدف بر اساس زمینه (انحنا، فاصله مانع، احتیاط).
     */
    fun targetSpeedForContext(
        curvature: Double,
        nearestObstacleDist: Double?,
        obstacleSpeed: Double?,
        caution: Int,
    ): Double {
        var v = maxSpeed
        // کاهش سرعت در پیچ
        val absCurv = abs(curvature)
        v *= (1.0 / (1.0 + 5.0 * absCurv)).coerceAtLeast(0.35)

        // کاهش سرعت در نزدیکی مانع
        if (nearestObstacleDist != null) {
            v = when {
                nearestObstacleDist < 2.0 -> minOf(v, 0.0)
                nearestObstacleDist < 4.0 -> minOf(v, minCautionSpeed)
                nearestObstacleDist < 6.0 -> minOf(v, maxSpeed * 0.6)
                else -> v
            }
        }
        // سطح احتیاط
        when (caution) {
            2 -> v = 0.0
            1 -> v = minOf(v, minCautionSpeed)
        }
        return v.coerceIn(0.0, maxSpeed)
    }

    /**
     * به‌روزرسانی PID.
     * @param dt ثانیه
     * @return دیکشنری با target_speed, accel, should_stop
     */
    fun update(currentSpeed: Double, target: Double, dt: Double, forceStop: Boolean = false): Map<String, Any> {
        targetSpeed = target
        if (forceStop) {
            shouldStop = true
            return mapOf(
                "target_speed" to 0.0,
                "accel" to emergencyDecel,
                "should_stop" to true,
            )
        }
        shouldStop = target < 0.05
        val err = target - currentSpeed
        integral += err * dt
        integral = integral.coerceIn(-0.5, 0.5)  // anti-windup
        val deriv = (err - lastError) / dt
        lastError = err
        var accel = kp*err + ki*integral + kd*deriv
        accel = accel.coerceIn(maxDecel, maxAccel)
        val newSpeed = (currentSpeed + accel * dt).coerceIn(0.0, maxSpeed)
        return mapOf(
            "target_speed" to newSpeed,
            "accel" to accel,
            "should_stop" to shouldStop,
        )
    }

    fun reset() {
        integral = 0.0
        lastError = 0.0
        targetSpeed = 0.9
        shouldStop = false
    }
}
