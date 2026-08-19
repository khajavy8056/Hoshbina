package ir.hoshbina.localization

import android.graphics.Bitmap
import android.util.Log
import ir.hoshbina.mapping.Keyframe3D
import ir.hoshbina.mapping.Map3D
import kotlin.math.sqrt

/**
 * تطبیق‌دهنده بصری محل (Visual Place Recognition)
 *
 * وظیفه: با گرفتن یک فریم دوربین زنده، تشخیص بدهد کاربر به کدام keyframe
 * از نقشه از پیش ضبط‌شده نزدیک است.
 *
 * در MVP: از یک هیستوگرام ساده ORB feature برای تطبیق استفاده می‌کنیم.
 * در نسخه پیشرفته: CosPlace / NetVLAD descriptor به صورت TFLite.
 */
class VisualPlaceRecognizer {

    private var currentMap: Map3D? = null
    private var keyframeDescriptors: List<FloatArray> = emptyList()

    fun loadMap(map: Map3D) {
        this.currentMap = map
        // TODO: در نسخه واقعی descriptorها از قبل در map ذخیره‌اند.
        // در MVP به صورت آنی compute می‌کنیم (برای نقشه‌های کوتاه کافی است).
        keyframeDescriptors = emptyList()
        Log.i(TAG, "VPR loaded map: ${map.name}, ${map.keyframes.size} keyframes")
    }

    /**
     * تطبیق.
     * @return بهترین keyframe و میزان اطمینان (0..1)، یا null اگر تطبیق خوبی پیدا نشد.
     */
    fun localize(frame: Bitmap): MatchResult? {
        val map = currentMap ?: return null
        if (map.keyframes.isEmpty()) return null

        // MVP: از شباهت رنگ/هیستوگرام ساده استفاده می‌کنیم.
        val qDesc = simpleColorDescriptor(frame)

        var bestIdx = -1
        var bestScore = Float.NEGATIVE_INFINITY
        for ((i, kf) in map.keyframes.withIndex()) {
            val thumb = kf.thumbnailPath?.let { path ->
                // TODO: بارگذاری بندانگشتی و compute descriptor
                null
            }
            if (thumb == null) continue
            val kDesc = simpleColorDescriptor(thumb)
            val sim = cosineSimilarity(qDesc, kDesc)
            if (sim > bestScore) {
                bestScore = sim
                bestIdx = i
            }
        }

        if (bestIdx == -1 || bestScore < 0.5f) {
            // اگر نتوانستیم تطبیق دهیم، null (گم‌شده)
            return null
        }

        val kf = map.keyframes[bestIdx]
        return MatchResult(
            keyframe = kf,
            confidence = bestScore,
            matchIndex = bestIdx
        )
    }

    /** Descriptor رنگ ساده بر اساس هیستوگرام ۴×۴×۴ = ۶۴ باین. */
    fun simpleDescriptor(bmp: Bitmap): FloatArray {
        val hist = FloatArray(64)
        val scaled = Bitmap.createScaledBitmap(bmp, 64, 64, true)
        var total = 0
        for (y in 0 until scaled.height) {
            for (x in 0 until scaled.width) {
                val p = scaled.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val rb = (r / 64).coerceIn(0, 3)
                val gb = (g / 64).coerceIn(0, 3)
                val bb = (b / 64).coerceIn(0, 3)
                hist[rb * 16 + gb * 4 + bb] += 1f
                total++
            }
        }
        // نرمالایز
        val norm = 1f / total.toFloat()
        for (i in hist.indices) hist[i] *= norm
        scaled.recycle()
        return hist
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f; var na = 0f; var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom == 0f) 0f else dot / denom
    }

    data class MatchResult(
        val keyframe: Keyframe3D,
        val confidence: Float,
        val matchIndex: Int
    )

    companion object {
        private const val TAG = "VPR"
    }
}
