package ir.hoshbina.control.lateral

import kotlin.math.*

/**
 * Stanley Controller - برای تصحیح دقیق انحراف در پیچ‌ها و نزدیک بودن به مسیر.
 * برعکس Pure Pursuit، از خطای جانبی و خطای هدینگ استفاده می‌کند.
 */
class StanleyController(
    private val kE: Double = 2.0,       // بهره خطای جانبی
    private val kSoft: Double = 0.5,    // نرم‌کننده برای سرعت کم
    private val kYaw: Double = 1.0,     // بهره خطای هدینگ
    private val maxSteerDeg: Double = 35.0,
) {
    var lastSteer: Double = 0.0
        private set

    /**
     * محاسبه فرمان.
     * @param lateralError متر (مثبت = چپ، منفی = راست)
     * @param headingError رادیان (همان علامت lateralError)
     * @param speed m/s
     */
    fun compute(lateralError: Double, headingError: Double, speed: Double): Double {
        // correction heading
        val yawTerm = kYaw * headingError
        // correction cross-track
        val eTerm = atan2(kE * lateralError, kSoft + speed)
        val steerRad = yawTerm + eTerm
        val steerDeg = Math.toDegrees(steerRad)
        val clamped = steerDeg.coerceIn(-maxSteerDeg, maxSteerDeg)
        lastSteer = clamped
        return clamped
    }

    fun reset() { lastSteer = 0.0 }
}
