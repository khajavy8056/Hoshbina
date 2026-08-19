package ir.hoshbina.mapping

import java.io.Serializable
import java.util.UUID

/**
 * یک مکان ثابت (مثل «خانه»، «نانوایی»، «کلاس ریاضی»).
 * در گراف مکان‌ها، نودها Place و یال‌ها Route3D (مسیر بین دو مکان) هستند.
 */
data class Place(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** aliases / مترادف‌های فارسی برای درک گفتار: */
    val aliases: List<String> = emptyList(),
    /** keyframeهای این نقطه (۳۶۰ درجه) برای localize شدن روی آن */
    val anchorKeyframes: MutableList<Keyframe3D> = mutableListOf(),
    val createdAt: Long = System.currentTimeMillis(),
    val tags: MutableSet<String> = mutableSetOf()  // "home", "shop", "school", ...
) : Serializable {
    fun matches(query: String): Boolean {
        val q = query.trim().lowercase()
        if (name.lowercase() == q || name.lowercase().contains(q)) return true
        return aliases.any { it.lowercase() == q || it.lowercase().contains(q) }
    }
}

/**
 * یک یال در گراف مکان‌ها: مسیری که Place A را به Place B وصل می‌کند.
 * routeId اشاره به Map3D ضبط‌شده است.
 */
data class RouteEdge(
    val id: String = UUID.randomUUID().toString(),
    val fromPlaceId: String,
    val toPlaceId: String,
    val routeId: String,
    val lengthMeters: Float,
    val description: String = "",
    /** مسیر دوطرفه است؟ (اکثر مسیرها بله، مگر مسیر یک‌طرفه مثل پل‌هوایی) */
    val bidirectional: Boolean = true
) : Serializable

/**
 * گراف مکان‌ها و مسیرها.
 * با این گراف می‌توانیم از A به C حتی اگر مستقیم مسیر نداشته باشیم از طریق B برویم.
 */
class PlaceGraph : Serializable {
    val places = mutableMapOf<String, Place>()
    val edges = mutableListOf<RouteEdge>()

    fun addPlace(place: Place) { places[place.id] = place }

    fun addEdge(edge: RouteEdge) { edges.add(edge) }

    /** پیدا کردن مقصد با تطابق فازی روی نام/نام مستعار */
    fun findPlaceByName(query: String): Place? {
        val q = query.trim().lowercase()
        // تطابق دقیق اول
        places.values.firstOrNull { it.name.lowercase() == q }?.let { return it }
        // تطابق با alias
        places.values.firstOrNull { it.matches(q) }?.let { return it }
        // Levenshtein فازی ساده
        return places.values.minByOrNull { levenshtein(it.name.lowercase(), q) }
            ?.takeIf { levenshtein(it.name.lowercase(), q) <= 3 }
    }

    /** یافتن کوتاه‌ترین مسیر بین دو مکان (BFS کوتاه روی گراف) */
    fun shortestPath(fromId: String, toId: String): List<RouteEdge>? {
        if (fromId == toId) return emptyList()
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<Pair<String, List<RouteEdge>>>>()
        queue.add(fromId to emptyList())
        while (queue.isNotEmpty()) {
            val (cur, path) = queue.removeFirst()
            if (cur == toId) return path
            if (cur in visited) continue
            visited.add(cur)
            for (e in edges) {
                val next = when {
                    e.fromPlaceId == cur -> e.toPlaceId
                    e.bidirectional && e.toPlaceId == cur -> e.fromPlaceId
                    else -> continue
                }
                if (next !in visited) queue.add(next to path + e)
            }
        }
        return null
    }

    companion object {
        fun levenshtein(a: String, b: String): Int {
            val dp = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) dp[i][0] = i
            for (j in 0..b.length) dp[0][j] = j
            for (i in 1..a.length) for (j in 1..b.length) {
                val cost = if (a[i-1] == b[j-1]) 0 else 1
                dp[i][j] = minOf(dp[i-1][j] + 1, dp[i][j-1] + 1, dp[i-1][j-1] + cost)
            }
            return dp[a.length][b.length]
        }
    }
}
