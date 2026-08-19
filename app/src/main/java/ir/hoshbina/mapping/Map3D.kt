package ir.hoshbina.mapping

import android.graphics.Bitmap
import com.google.ar.core.Anchor
import com.google.ar.core.Pose
import com.google.ar.core.Session
import ir.hoshbina.ai.ObstacleClass
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable
import java.util.UUID

/**
 * مدل داده نقشه سه‌بعدی معنایی هوش‌بینا.
 *
 * این نقشه در فاز ضبط (فاز Teach) به دست می‌آید و در فاز هدایت (Repeat) برای
 * تطبیق و محلی‌سازی استفاده می‌شود.
 *
 * مختصات: دستگاه مختصات محلی ARCore (متر)، محور Y رو به بالا،
 * مبدأ اولین نقطه ضبط.
 */
data class Map3D(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "",
    var createdAt: Long = System.currentTimeMillis(),
    var totalLengthMeters: Float = 0f,
    /** نقاط کلیدی مسیر (Keyframe3D) - برای VPR و محلی‌سازی */
    val keyframes: MutableList<Keyframe3D> = mutableListOf(),
    /** موانع ثابت برچسب‌خورده */
    val obstacles: MutableList<Obstacle3D> = mutableListOf(),
    /** چندضلعی مسیر قابل پیاده‌روی (polyline در صفحه X-Z) */
    val pathCenterLine: MutableList<Vec3> = mutableListOf(),
    /** توصیفگرهای بصری فشرده (CosPlace) در هر keyframe */
    val visualDescriptors: MutableList<FloatArray> = mutableListOf()
) : Serializable {

    fun serialize(file: File) {
        ObjectOutputStream(FileOutputStream(file)).use { it.writeObject(this) }
    }

    companion object {
        fun deserialize(file: File): Map3D? = runCatching {
            ObjectInputStream(FileInputStream(file)).use { it.readObject() as Map3D }
        }.getOrNull()
    }
}

data class Keyframe3D(
    val id: String = UUID.randomUUID().toString(),
    val sequence: Int,
    /** موقعیت دوربین هنگام گرفتن این keyframe */
    val cameraPose: Pose,
    /** تصویر بندانگشتی فشرده (برای نمایش و بازبینی) */
    val thumbnailPath: String? = null,
    /** نوع نقطه کلیدی */
    val type: KeyframeType = KeyframeType.WAYPOINT,
    /** دستور صوتی که در این نقطه باید پخش شود */
    val voiceInstruction: String? = null,
    /** GPS جهانی در این نقطه (برای شروع محلی‌سازی و نزدیک شدن به مسیر) */
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val headingDegrees: Float = 0f
) : Serializable

enum class KeyframeType : Serializable {
    START, WAYPOINT, TURN_LEFT, TURN_RIGHT, CAUTION, CROSSWALK, STAIRS, DESTINATION
}

data class Obstacle3D(
    val id: String = UUID.randomUUID().toString(),
    val obstacleClass: ObstacleClass,
    /** مرکز مانع در فضای سه‌بعدی */
    val position: Vec3,
    /** ابعاد تقریبی (m) */
    val width: Float,
    val height: Float,
    val depth: Float,
    /** آیا در ضبط اولیه برچسب زده شده یا توسط کشف خودکار اضافه شده؟ */
    val autoDetected: Boolean = true,
    val note: String? = null
) : Serializable

/** بردار سه‌بعدی ساده */
data class Vec3(val x: Float, val y: Float, val z: Float) : Serializable {
    fun distanceTo(o: Vec3): Float {
        val dx = x - o.x; val dy = y - o.y; val dz = z - o.z
        return kotlin.math.sqrt(dx*dx + dy*dy + dz*dz)
    }
    operator fun plus(o: Vec3) = Vec3(x+o.x, y+o.y, z+o.z)
    operator fun minus(o: Vec3) = Vec3(x-o.x, y-o.y, z-o.z)
    operator fun times(s: Float) = Vec3(x*s, y*s, z*s)
}
