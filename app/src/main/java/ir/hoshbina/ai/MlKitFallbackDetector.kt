package ir.hoshbina.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/**
 * دیتیکتور fallback از ML Kit گوگل که روی دستگاه اجرا می‌شود و
 * نیازی به مدل سفارشی ندارد. برای تست در روزهای اولیه پروژه مناسب است.
 *
 * نکته: خروجی ML Kit کلاس‌های عمومی (۱، ۲، ۳، ۴، ۵: fashion goods, food, home goods,
 * places, plants) را می‌دهد، بنابراین نمی‌تواند car/person را مستقیم تشخیص دهد.
 * این کلاس صرفاً برای تشخیص اینکه «چیزی در جلو هست و چقدر نزدیک است» استفاده می‌شود.
 */
class MlKitFallbackDetector {

    private val options = ObjectDetectorOptions.Builder()
        .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
        .enableMultipleObjects()
        .enableClassification()
        .build()

    private val detector: ObjectDetector = ObjectDetection.getClient(options)

    suspend fun detectProximity(bitmap: Bitmap, rotation: Int = 0): List<ProximityObject> {
        val image = InputImage.fromBitmap(bitmap, rotation)
        return suspendCoroutine { cont ->
            detector.process(image)
                .addOnSuccessListener { objs ->
                    cont.resume(objs.map { it.toProximity() })
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "ML Kit detection failed", e)
                    cont.resumeWithException(e)
                }
        }
    }

    private fun DetectedObject.toProximity(): ProximityObject {
        val box = boundingBox
        val w = box.width().toFloat()
        val h = box.height().toFloat()
        // اندازه bounding box تقریبی از فاصله می‌دهد
        // در رزولوشن 640x480، جسمی که ۸۰٪ تصویر را بپوشاند ≈ ۳۰ سانتی‌متر است
        val areaRatio = (w * h) / (640f * 480f)
        val distance = when {
            areaRatio > 0.5f -> 0.5f
            areaRatio > 0.3f -> 1.2f
            areaRatio > 0.15f -> 2.5f
            areaRatio > 0.07f -> 4f
            else -> 7f
        }
        val cx = box.centerX().coerceIn(0, 640) / 640f
        val sector = when {
            cx < 0.33f -> Detection.Sector.LEFT
            cx > 0.66f -> Detection.Sector.RIGHT
            else -> Detection.Sector.CENTER
        }
        val label = labels.firstOrNull()?.text ?: "object"
        return ProximityObject(label, distance, sector, areaRatio)
    }

    fun close() {
        detector.close()
    }

    companion object {
        private const val TAG = "MlKitFallback"
    }
}

data class ProximityObject(
    val label: String,
    val distanceMeters: Float,
    val sector: Detection.Sector,
    val areaRatio: Float
)
