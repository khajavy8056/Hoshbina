package ir.hoshbina.control.prediction

import kotlin.math.*

data class EgoState(
    val x: Double, val y: Double, val heading: Double, val speed: Double,
)

/**
 * پیش‌بینی مسیر ego در آینده (دایره چرخش ثابت بر اساس فرمان فعلی).
 * @return لیست جفت (x,y) در دستگاه بدن (ایگو همیشه در (0,0) و heading=0، پس این‌ها global-ish در local?)
 *         — خروجی در **دستگاه بدن کنونی** است.
 */
fun predictEgoPath(
    ego: EgoState,
    steeringRate: Double = 0.0,
    horizon: Double = 2.0,
    steps: Int = 10,
    wheelbase: Double = 0.45,
): List<Pair<Double, Double>> {
    val path = mutableListOf<Pair<Double, Double>>()
    path.add(Pair(0.0, 0.0))
    var x = 0.0
    var y = 0.0
    var heading = 0.0  // در local frame هدینگ صفر شروع می‌کنیم
    val dt = horizon / steps
    val v = ego.speed.coerceAtLeast(0.0)
    var steer = steeringRate // تقریب: نرخ فرمان/انحنا
    for (i in 1..steps) {
        // مدل دوچرخه
        val delta = steer.coerceIn(-35.0, 35.0) * PI / 180.0
        val dx = v * cos(heading) * dt
        val dy = v * sin(heading) * dt
        x += dx
        y += dy
        heading += (v / wheelbase) * tan(delta) * dt
        path.add(Pair(x, y))
    }
    return path
}
