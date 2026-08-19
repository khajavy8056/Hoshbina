package ir.hoshbina.control.lateral

import kotlin.math.*

/**
 * Pure Pursuit - برای حرکت مستقیم و تعقیب نقطه هدف.
 * مثل خودروی خودران، به یک نقطه در جلو نگاه می‌کند و زاویه فرمان را محاسبه می‌کند.
 */
class PurePursuitController(
    private val lookaheadMin: Double = 1.5,
    private val lookaheadMax: Double = 4.0,
    private val kSpeed: Double = 0.5,
    private val wheelbase: Double = 0.45, // فاصله پایه چرخ‌دار برای واکر
    private val maxSteerDeg: Double = 35.0,
) {
    var lastSteer: Double = 0.0
        private set

    /** محاسبه فاصله lookahead بر اساس سرعت */
    fun lookahead(speedMps: Double): Double {
        return (lookaheadMin + kSpeed * speedMps).coerceIn(lookaheadMin, lookaheadMax)
    }

    /**
     * محاسبه زاویه فرمان بر اساس نقطه هدف در دستگاه بدن.
     * @param lx فاصله نقطه هدف روبرویی (متر، جلو مثبت)
     * @param ly فاصله نقطه هدف افقی (متر، چپ مثبت)
     * @return زاویه فرمان به درجه (منفی=راست، مثبت=چپ)
     */
    fun compute(lx: Double, ly: Double): Double {
        if (lx < 0.1) {
            // هدف پشت سر، نگه داشتن آخرین فرمان
            return lastSteer
        }
        // فرمول Pure Pursuit: δ = atan(2*L*y / ld²)
        val ld2 = lx*lx + ly*ly
        val ld = sqrt(ld2)
        val alpha = atan2(ly, lx)  // زاویه انحراف هدف
        val steerRad = atan2(2.0 * wheelbase * sin(alpha), ld)
        val steerDeg = Math.toDegrees(steerRad)
        val clamped = steerDeg.coerceIn(-maxSteerDeg, maxSteerDeg)
        lastSteer = clamped
        return clamped
    }

    fun reset() {
        lastSteer = 0.0
    }
}
