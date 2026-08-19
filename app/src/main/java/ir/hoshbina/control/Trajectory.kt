package ir.hoshbina.control

import kotlin.math.*

/**
 * یک نقطه در مسیر (موقعیت جهانی، زاویه، انحنا، فاصله از ابتدا).
 */
data class Waypoint(
    val x: Double, val y: Double,
    val heading: Double = 0.0,
    val curvature: Double = 0.0,
    val s: Double = 0.0,  // فاصله تجمعی از شروع
)

/**
 * مسیر polyline برای ناوبری (دنبال کردن خط).
 */
class Trajectory(points: List<Waypoint>) {
    val points: MutableList<Waypoint> = points.toMutableList()

    init {
        // اگر s یا heading/curvature محاسبه نشده بود، خودش محاسبه کند
        recompute()
    }

    fun recompute() {
        if (points.isEmpty()) return
        // s (فاصله تجمعی)
        points[0] = points[0].copy(s = 0.0)
        for (i in 1 until points.size) {
            val dx = points[i].x - points[i-1].x
            val dy = points[i].y - points[i-1].y
            val d = sqrt(dx*dx + dy*dy)
            points[i] = points[i].copy(s = points[i-1].s + d)
        }
        // heading
        for (i in 0 until points.size) {
            val h = when {
                i < points.size - 1 -> {
                    val dx = points[i+1].x - points[i].x
                    val dy = points[i+1].y - points[i].y
                    atan2(dy, dx)
                }
                else -> points[i-1].heading
            }
            points[i] = points[i].copy(heading = h)
        }
        // curvature
        for (i in 1 until points.size - 1) {
            val a = points[i-1]
            val b = points[i]
            val c = points[i+1]
            val ab = doubleArrayOf(b.x - a.x, b.y - a.y)
            val bc = doubleArrayOf(c.x - b.x, c.y - b.y)
            val dist_ab = sqrt(ab[0]*ab[0] + ab[1]*ab[1])
            val dist_bc = sqrt(bc[0]*bc[0] + bc[1]*bc[1])
            val denom = dist_ab * dist_bc
            val cross = ab[0]*bc[1] - ab[1]*bc[0]
            val curv = if (denom > 1e-6) 2.0 * cross / (denom * (dist_ab + dist_bc)) else 0.0
            points[i] = points[i].copy(curvature = curv)
        }
    }

    /** نزدیک‌ترین نقطه روی مسیر به (x,y) و فاصله جانبی و index */
    fun closestPoint(px: Double, py: Double): Quadruple<Int, Double, Double, Double> {
        var bestIdx = 0
        var bestDist = Double.MAX_VALUE
        var bestS = 0.0
        var bestHead = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i+1]
            val ax = a.x, ay = a.y
            val bx = b.x, by = b.y
            val abx = bx - ax
            val aby = by - ay
            val len2 = abx*abx + aby*aby
            if (len2 < 1e-12) continue
            var t = ((px - ax) * abx + (py - ay) * aby) / len2
            t = t.coerceIn(0.0, 1.0)
            val cx = ax + t*abx
            val cy = ay + t*aby
            val dx = px - cx
            val dy = py - cy
            val d = sqrt(dx*dx + dy*dy)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
                bestS = a.s + t * (b.s - a.s)
                bestHead = a.heading + t * (b.heading - a.heading)
            }
        }
        // sign lateral error: اگر نقطه سمت چپ مسیر باشد مثبت
        val a = points[bestIdx]
        val b = points[minOf(bestIdx+1, points.size-1)]
        val pathDx = b.x - a.x
        val pathDy = b.y - a.y
        val norm = sqrt(pathDx*pathDx + pathDy*pathDy)
        var lateralErr = bestDist
        if (norm > 1e-6) {
            // cross product sign
            val cross = pathDx * (py - a.y) - pathDy * (px - a.x)
            if (cross < 0) lateralErr = -bestDist
        }
        return Quadruple(bestIdx, lateralErr, bestS, bestHead)
    }

    /** نقطه lookahead در فاصله مشخص جلوتر از نزدیک‌ترین نقطه */
    fun lookaheadPoint(px: Double, py: Double, lookahead: Double): Triple<Double, Double, Int> {
        val (idx, _, s, _) = closestPoint(px, py)
        val targetS = s + lookahead
        // پیدا کردن بخشی که s در آن است
        for (i in idx until points.size - 1) {
            if (points[i+1].s >= targetS) {
                val segLen = points[i+1].s - points[i].s
                val t = if (segLen > 1e-6) (targetS - points[i].s) / segLen else 0.0
                val lx = points[i].x + t * (points[i+1].x - points[i].x)
                val ly = points[i].y + t * (points[i+1].y - points[i].y)
                return Triple(lx, ly, i)
            }
        }
        // انتهای مسیر
        val last = points.last()
        return Triple(last.x, last.y, points.size - 1)
    }

    /** انحنا در اندیس مشخص (با محدودیت) */
    fun curvatureAt(i: Int): Double {
        val idx = i.coerceIn(0, points.size - 1)
        return points[idx].curvature
    }

    fun totalLength(): Double = points.lastOrNull()?.s ?: 0.0

    data class Quadruple<out A, out B, out C, out D>(
        val first: A, val second: B, val third: C, val fourth: D
    )

    companion object {
        fun headingDiff(a: Double, b: Double): Double {
            var d = a - b
            while (d > PI) d -= 2*PI
            while (d < -PI) d += 2*PI
            return d
        }

        fun fromGpsPolyline(lats: DoubleArray, lons: DoubleArray, originLat: Double, originLon: Double): Trajectory {
            val points = mutableListOf<Waypoint>()
            for (i in lats.indices) {
                val x = (lons[i] - originLon) * 111320.0 * cos(originLat * PI / 180)
                val y = (lats[i] - originLat) * 111320.0
                points.add(Waypoint(x, y))
            }
            return Trajectory(points)
        }
    }
}
