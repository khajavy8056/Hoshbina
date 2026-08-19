package ir.hoshbina.control.lateral

import ir.hoshbina.control.Trajectory
import kotlin.math.*

/**
 * ترکیب تطبیقی Pure Pursuit + Stanley.
 * در مسیر مستقیم Pure Pursuit سنگین‌تر، در پیچ‌ها Stanley وزن بیشتری می‌گیرد.
 */
class FusedLateralController(
    private val trajectory: Trajectory,
) {
    val pp = PurePursuitController()
    val stanley = StanleyController()
    var lastSteer: Double = 0.0
        private set

    /**
     * محاسبه فرمان نهایی.
     * @param egoX/Y/Heading موقعیت جهانی
     * @param speed m/s
     * @param localGx/Gy نقطه هدف در دستگاه بدن (جلو/چپ)
     * @param lateralError خطای جانبی (چپ مثبت)
     * @param headingError خطای هدینگ رادیان
     * @param curvature انحنا
     */
    fun compute(
        egoX: Double, egoY: Double, egoHeading: Double, speed: Double,
        localGx: Double, localGy: Double,
        lateralError: Double, headingError: Double,
        curvature: Double,
    ): Double {
        val steerPP = pp.compute(localGx, localGy)
        val steerSt = stanley.compute(lateralError, headingError, speed)

        // وزن تطبیقی بر اساس انحنا: در پیچ تند به Stanley بیشتر اعتماد می‌کنیم
        val absCurv = abs(curvature)
        val wStanley = (absCurv * 5.0).coerceIn(0.0, 0.7)  // max 70% وزن استنلی
        val wPP = 1.0 - wStanley

        var fused = wPP * steerPP + wStanley * steerSt

        // نرم‌سازی (smooth) برای لرزش کمتر
        val alpha = 0.6
        fused = alpha * fused + (1 - alpha) * lastSteer
        fused = fused.coerceIn(-35.0, 35.0)
        lastSteer = fused
        return fused
    }

    /** تبدیل درجه فرمان به جمله فارسی هدایت */
    fun steerToDirectionSentence(steerDeg: Double, distToTarget: Double? = null): Pair<String, String> {
        val absS = abs(steerDeg)
        val dir = if (steerDeg > 0) "چپ" else "راست"
        val voice = when {
            absS < 3.0 -> "مستقیم به جلو"
            absS < 8.0 -> "کمی به $dir برو"
            absS < 18.0 -> "به $dir بپیچ"
            absS < 30.0 -> "$dir تندتر"
            else -> "خیلی $dir"
        }
        val haptic = when {
            absS < 3.0 -> "CENTER"
            absS < 10.0 -> if (steerDeg > 0) "LEFT_SOFT" else "RIGHT_SOFT"
            else -> if (steerDeg > 0) "LEFT_HARD" else "RIGHT_HARD"
        }
        return Pair(voice, haptic)
    }

    fun reset() {
        pp.reset()
        stanley.reset()
        lastSteer = 0.0
    }
}
