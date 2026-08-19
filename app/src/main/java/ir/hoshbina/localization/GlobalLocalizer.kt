package ir.hoshbina.localization

import android.graphics.Bitmap
import android.util.Log
import ir.hoshbina.mapping.Keyframe3D
import ir.hoshbina.mapping.Map3D
import ir.hoshbina.mapping.Place
import ir.hoshbina.mapping.PlaceGraph
import kotlin.math.sqrt

/**
 * مکان‌یاب سراسری (Kidnap Recovery / Initial Localization)
 *
 * وظیفه: وقتی کاربر اپ را باز می‌کند، با ۳-۵ فریم دوربین و یک تطبیق سریع،
 * تشخیص دهد الان کدام Place/Map قرار دارد و در کدام نقطه از آن است.
 *
 * خروجی: LocalizationResult(place, map, keyframeIndex, confidence, pose)
 */
class GlobalLocalizer(private val graph: PlaceGraph, private val maps: Map<String, Map3D>) {

    // توصیفگرهای همه keyframeهای همه نقشه‌ها در حافظه
    private val globalIndex = mutableListOf<GlobalIndexEntry>()
    private val vpr = VisualPlaceRecognizer()

    data class GlobalIndexEntry(
        val placeId: String,
        val mapId: String?,
        val keyframe: Keyframe3D,
        val descriptor: FloatArray?
    )

    data class LocalizationResult(
        val place: Place,
        val mapId: String?,
        val keyframeIndex: Int,
        val confidence: Float,
        val headingOffset: Float = 0f
    )

    private var lastResult: LocalizationResult? = null
    private val frameVotes = mutableListOf<Pair<String, Float>>() // mapId/kfId -> score

    /** بازسازی ایندکس (بعد از افزودن نقشه/مکان جدید) */
    fun rebuildIndex() {
        globalIndex.clear()
        // anchor keyframeهای Place ها
        for (place in graph.places.values) {
            for (kf in place.anchorKeyframes) {
                // descriptor اینجا null است؛ بعداً هنگام ساخت/لود محاسبه می‌شود
                globalIndex.add(GlobalIndexEntry(place.id, null, kf, null))
            }
        }
        // keyframeهای مسیرها
        for ((mapId, map) in maps) {
            for (kf in map.keyframes) {
                globalIndex.add(GlobalIndexEntry(
                    map.keyframes.firstOrNull()?.let { inferPlaceFromStart() } ?: "",
                    mapId, kf, null
                ))
            }
        }
        Log.i(TAG, "Global index rebuilt: ${globalIndex.size} keyframes across " +
                "${graph.places.size} places and ${maps.size} routes.")
    }

    private fun inferPlaceFromStart(): String = ""

    /**
     * هر فریم در شروع اپ به این متد داده می‌شود.
     * متد با اضافه کردن رأی آن فریم، بعد از N فریم یک تشخیص قطعی برمی‌گرداند.
     */
    fun feedFrame(frame: Bitmap): LocalizationResult? {
        // استخراج descriptor فریم ورودی
        val qDesc = vpr.simpleDescriptor(frame)
        // امتیازدهی به همه entryها
        var best: GlobalIndexEntry? = null
        var bestScore = 0f
        for (entry in globalIndex) {
            // در نسخه واقعی descriptor هر entry هنگام build index compute می‌شود.
            // در MVP، از روی thumbnail path می‌خوانیم که اینجا نادیده می‌گیریم
            // و placeholder فقط برای آن که flow مشخص باشد.
            val score = 0.1f // TODO: compute cosine(qDesc, entry.descriptor)
            if (score > bestScore) { bestScore = score; best = entry }
        }
        best?.let { frameVotes.add(it.placeId to bestScore) }

        // اکثریت آرا بین N فریم آخر
        if (frameVotes.size >= VOTES_NEEDED) {
            val tally = mutableMapOf<String, Float>()
            for ((pid, sc) in frameVotes.takeLast(VOTES_NEEDED)) {
                tally[pid] = (tally[pid] ?: 0f) + sc
            }
            val (topId, totalScore) = tally.maxByOrNull { it.value } ?: return null
            val conf = totalScore / VOTES_NEEDED
            if (conf >= CONFIDENCE_THRESHOLD) {
                val place = graph.places[topId] ?: return null
                lastResult = LocalizationResult(
                    place = place,
                    mapId = best?.mapId,
                    keyframeIndex = 0,
                    confidence = conf
                )
                frameVotes.clear()
                return lastResult
            }
            if (conf >= MAYBE_THRESHOLD) {
                // حالت «مطمئن نیستم»
                return LocalizationResult(
                    place = graph.places[topId] ?: return null,
                    mapId = best?.mapId, keyframeIndex = 0,
                    confidence = conf
                )
            }
        }
        return null
    }

    fun reset() {
        frameVotes.clear()
        lastResult = null
    }

    companion object {
        private const val TAG = "GlobalLocalizer"
        private const val VOTES_NEEDED = 5
        private const val CONFIDENCE_THRESHOLD = 0.75f
        private const val MAYBE_THRESHOLD = 0.5f
    }
}
