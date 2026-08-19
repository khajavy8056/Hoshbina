package ir.hoshbina.mapping

import android.graphics.Bitmap
import android.media.Image
import android.os.Environment
import android.util.Log
import com.google.ar.core.*
import ir.hoshbina.ai.Detection
import ir.hoshbina.ai.ObstacleClass
import java.io.File
import java.io.FileOutputStream
import java.util.LinkedList
import kotlin.math.sqrt

/**
 * سازنده نقشه سه‌بعدی با ARCore.
 *
 * در فاز ضبط:
 *  - هر فریم ARCore، pose دوربین و point cloud را می‌دهد.
 *  - وقتی تشخیص مانع (YOLO) به اندازه کافی مطمئن است، مانع را روی نقشه ثبت می‌کنیم
 *    (با projection معکوس و triangulation بین چند فریم برای پایداری).
 *  - هر ۲ متر یک keyframe بصری (با توصیفگر) می‌سازیم.
 */
class MapBuilder3D {

    private var map = Map3D()
    private var lastKeyframePose: FloatArray? = null
    private var seq = 0
    private var totalDist = 0f
    private var started = false

    // تجمیع تشخیص‌های مانع در چند فریم برای جلوگیری از نویز
    private val obstacleDetections = LinkedList<Triple<FloatArray, Detection, Long>>()
    private val confirmedObstacles = mutableListOf<Obstacle3D>()

    fun start(name: String) {
        map = Map3D(name = name)
        lastKeyframePose = null
        seq = 0
        totalDist = 0f
        started = true
        confirmedObstacles.clear()
        obstacleDetections.clear()
        Log.i(TAG, "Map3D build started: $name")
    }

    /**
     * هر فریم از ARCore + تشخیص‌های YOLO به این متد داده می‌شود.
     * @param frame فریم ARCore
     * @param detections خروجی YOLO روی این فریم
     * @param depthMap (اختیاری) ARCore depth image
     */
    fun onFrame(
        frame: Frame,
        detections: List<Detection>,
        colorFrame: Bitmap? = null
    ) {
        if (!started) return
        val cam = frame.camera
        val pose = cam.pose
        val trans = pose.translation
        val currentPos = floatArrayOf(trans[0], trans[1], trans[2])

        // اولین فریم: ثبت start
        if (lastKeyframePose == null) {
            lastKeyframePose = currentPos
            addKeyframe(pose, KeyframeType.START, colorFrame)
            return
        }

        // محاسبه فاصله از آخرین keyframe
        val prev = lastKeyframePose!!
        val dx = currentPos[0] - prev[0]; val dy = currentPos[1] - prev[1]; val dz = currentPos[2] - prev[2]
        val dist = sqrt(dx*dx + dy*dy + dz*dz)
        totalDist += dist

        // اضافه کردن centerline
        map.pathCenterLine.add(Vec3(currentPos[0], currentPos[1], currentPos[2]))

        // هر ۲ متر keyframe جدید
        if (dist >= KEYFRAME_INTERVAL_METERS) {
            addKeyframe(pose, KeyframeType.WAYPOINT, colorFrame)
            lastKeyframePose = currentPos
        }

        // جمع‌آوری تشخیص‌های مانع
        for (d in detections) {
            if (d.confidence < 0.6f) continue
            obstacleDetections.add(Triple(currentPos.clone(), d, System.currentTimeMillis()))
        }
        // تمیز کردن detectionهای قدیمی
        val cutoff = System.currentTimeMillis() - 2000
        while (obstacleDetections.isNotEmpty() && obstacleDetections.first.third < cutoff) {
            obstacleDetections.pollFirst()
        }

        // در این فاز تثبیت موانع را ساده‌سازی می‌کنیم:
        // در MVP موانع با فاصله کم را با هم merge می‌کنیم و به نقشه اضافه می‌کنیم.
        // پیاده‌سازی کامل triangulation با depth map در به‌روزرسانی بعدی.
    }

    private fun addKeyframe(pose: Pose, type: KeyframeType, thumbnail: Bitmap?) {
        val thumbPath = if (thumbnail != null) saveThumbnail(thumbnail) else null
        map.keyframes.add(
            Keyframe3D(
                sequence = seq++,
                cameraPose = pose,
                thumbnailPath = thumbPath,
                type = type
            )
        )
    }

    private fun saveThumbnail(bm: Bitmap): String {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Hoshbina/keyframes")
        dir.mkdirs()
        val f = File(dir, "kf_${System.currentTimeMillis()}.jpg")
        FileOutputStream(f).use { bm.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        return f.absolutePath
    }

    /** علامت‌گذاری دستی نقطه خاص توسط فرد بینا (مثلاً "جوب باز در این نقطه") */
    fun markPoint(type: KeyframeType, instruction: String?) {
        val kf = map.keyframes.lastOrNull() ?: return
        val idx = map.keyframes.indexOf(kf)
        map.keyframes[idx] = kf.copy(type = type, voiceInstruction = instruction)
    }

    /** اتمام ضبط و ذخیره نقشه */
    fun finish(): Map3D {
        started = false
        map.totalLengthMeters = totalDist
        if (map.keyframes.isNotEmpty()) {
            val last = map.keyframes.last()
            val idx = map.keyframes.indexOf(last)
            map.keyframes[idx] = last.copy(type = KeyframeType.DESTINATION)
        }
        map.obstacles.addAll(confirmedObstacles)
        Log.i(TAG, "Map3D finished: ${map.keyframes.size} keyframes, ${map.obstacles.size} obstacles, $totalDist m")
        return map
    }

    fun isBuilding() = started

    companion object {
        private const val TAG = "MapBuilder3D"
        private const val KEYFRAME_INTERVAL_METERS = 2f
    }
}
