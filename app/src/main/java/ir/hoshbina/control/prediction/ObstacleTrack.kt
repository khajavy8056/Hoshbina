package ir.hoshbina.control.prediction

/**
 * ردیابی یک مانع با فیلتر آلفا-بتا (ساده و سریع روی دستگاه).
 */
data class ObstacleObs(
    val x: Double,  // متر (جلو مثبت)
    val y: Double,  // متر (چپ مثبت)
    val dist: Double,
    val speedX: Double = 0.0,
    val speedY: Double = 0.0,
    val cls: String = "obstacle",
    val confidence: Float = 0.7f,
)

data class TrackedObstacle(
    val objId: Int,
    var x: Double, var y: Double,
    var vx: Double, var vy: Double,
    var lastSeen: Double,
    var age: Double = 0.0,
    val cls: String = "obstacle",
) {
    /** پیش‌بینی مکان در t ثانیه آینده */
    fun predictAt(t: Double): Pair<Double, Double> {
        return Pair(x + vx * t, y + vy * t)
    }
}

class ObstaclePredictor(
    private val timeHorizon: Double = 2.0,
    private val maxTrackAge: Double = 1.0,  // ثانیه؛ بعد از این زمان حذف می‌شود
    private val alpha: Double = 0.7,
    private val beta: Double = 0.4,
) {
    private val tracks = mutableMapOf<Int, TrackedObstacle>()
    private var nextId = 1
    private var lastUpdateTime: Double = Double.NaN

    fun update(obsList: List<ObstacleObs>, now: Double): List<TrackedObstacle> {
        val dt = if (lastUpdateTime.isNaN()) 0.1 else (now - lastUpdateTime).coerceIn(0.05, 0.3)
        lastUpdateTime = now

        // پیش‌بینی همه ردها برای تطبیق
        for (tr in tracks.values) {
            tr.x += tr.vx * dt
            tr.y += tr.vy * dt
            tr.age += dt
        }

        // تطبیق داده‌ها با نزدیک‌ترین رد
        val unmatched = obsList.toMutableList()
        val matchedKeys = mutableSetOf<Int>()
        for (tr in tracks.values) {
            var best: ObstacleObs? = null
            var bestDist = 1.2  // متر آستانه تطبیق
            for (o in unmatched) {
                val d = kotlin.math.hypot(o.x - tr.x, o.y - tr.y)
                if (d < bestDist) {
                    bestDist = d
                    best = o
                }
            }
            if (best != null) {
                unmatched.remove(best)
                matchedKeys.add(tr.objId)
                // Update با فیلتر آلفا-بتا
                val dx = best.x - tr.x
                val dy = best.y - tr.y
                tr.x += alpha * dx
                tr.y += alpha * dy
                tr.vx += (beta * dx) / dt
                tr.vy += (beta * dy) / dt
                tr.lastSeen = now
                tr.age = 0.0
            }
        }

        // حذف ردهای قدیمی
        val toRemove = tracks.values.filter { now - it.lastSeen > maxTrackAge }.map { it.objId }
        toRemove.forEach { tracks.remove(it) }

        // اضافه کردن موانع جدید
        for (o in unmatched) {
            val id = nextId++
            tracks[id] = TrackedObstacle(
                objId = id,
                x = o.x, y = o.y,
                vx = o.speedX, vy = o.speedY,
                lastSeen = now,
                cls = o.cls,
            )
        }

        return tracks.values.toList()
    }

    fun reset() {
        tracks.clear()
        nextId = 1
        lastUpdateTime = Double.NaN
    }
}
