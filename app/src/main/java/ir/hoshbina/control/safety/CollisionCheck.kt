package ir.hoshbina.control.safety

import ir.hoshbina.control.prediction.TrackedObstacle
import kotlin.math.*

data class EvasionResult(
    val direction: String,  // "LEFT", "RIGHT", "NONE"
    val steerCorrection: Double,
    val minDist: Double?,
)

const val SAFE_RADIUS = 0.7  // متر شعاع ایمنی دور کاربر

/** حداقل Time-to-Collision (ثانیه) با هر مانع در آینده */
fun minTtc(
    egoPath: List<Pair<Double, Double>>,
    tracks: List<TrackedObstacle>,
    horizon: Double = 2.0,
    steps: Int = 10,
): Double? {
    if (tracks.isEmpty() || egoPath.size < 2) return null
    val dt = horizon / steps
    var minTtc: Double? = null
    for (ti in 0..steps) {
        val t = ti * dt
        val (ex, ey) = egoPath.getOrElse(ti) { egoPath.last() }
        for (tr in tracks) {
            val (ox, oy) = tr.predictAt(t)
            val d = hypot(ox - ex, oy - ey)
            if (d < SAFE_RADIUS) {
                if (minTtc == null || t < minTtc) minTtc = t
            }
        }
    }
    return minTtc
}

/** پیشنهاد فرار اضطراری به جهتی که فضای خالی دارد */
fun recommendEvasion(
    egoPath: List<Pair<Double, Double>>,
    obstacles: List<ObstacleLocal>,
    extraRadius: Double = 0.2,
): EvasionResult {
    if (obstacles.isEmpty()) return EvasionResult("NONE", 0.0, null)
    // فضای سمت چپ و راست تا ۳ متر جلو را بررسی می‌کنیم
    var minLeft = Double.MAX_VALUE
    var minRight = Double.MAX_VALUE
    var minAny = Double.MAX_VALUE
    for (o in obstacles) {
        if (o.x < 0 || o.x > 3.5) continue // فقط ۳.۵ متر جلو
        if (o.y > 0) { // چپ
            val d = o.y - SAFE_RADIUS
            if (d < minLeft) minLeft = d
        } else { // راست
            val d = -o.y - SAFE_RADIUS
            if (d < minRight) minRight = d
        }
        val dist = hypot(o.x, o.y)
        if (dist < minAny) minAny = dist
    }
    val leftClear = if (minLeft == Double.MAX_VALUE) 10.0 else minLeft
    val rightClear = if (minRight == Double.MAX_VALUE) 10.0 else minRight

    if (minAny > 2.5) return EvasionResult("NONE", 0.0, minAny)
    // انتخاب سمت بازتر
    val direction: String
    val correction: Double
    if (leftClear > rightClear + 0.3 && leftClear > 0.5) {
        direction = "LEFT"
        correction = 15.0  // درجه
    } else if (rightClear > leftClear + 0.3 && rightClear > 0.5) {
        direction = "RIGHT"
        correction = -15.0
    } else {
        direction = "NONE"
        correction = 0.0
    }
    return EvasionResult(direction, correction, minAny)
}

data class ObstacleLocal(val x: Double, val y: Double)
