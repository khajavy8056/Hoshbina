package ir.hoshbina.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.support.common.FileUtil
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp
import java.io.Closeable
import java.nio.MappedByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * تشخیص موانع با مدل TFLite YOLOv8n روی دستگاه.
 *
 * خروجی مدل YOLOv8n تنسوری به شکل [1, 84, N] است که
 *   - 4 عدد اول = cx, cy, w, h (نرمالایز نسبت به تصویر ورودی مدل)
 *   - 80 عدد بعدی = امتیاز کلاس‌های COCO
 *
 * در فاز اول اگر مدل آماده YOLO در assets موجود نباشد، دیتیکتور به حالت
 * ML Kit Object Detection fallback می‌کند (به کلاس MlKitObjectDetector مراجعه شود).
 */
class YoloObstacleDetector(context: Context) : Closeable {

    private val appContext = context.applicationContext
    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null
    private var modelBuffer: MappedByteBuffer? = null

    private val inputSize = 640  // YOLOv8n پیش‌فرض 640x640
    private val imageProcessor = ImageProcessor.Builder()
        .add(ResizeOp(inputSize, inputSize, ResizeOp.ResizeMethod.BILINEAR))
        .build()

    private var inputTensor = TensorImage()
    private var outputBuffer: Array<Array<FloatArray>>? = null

    var isReady = false
        private set

    var inferenceMs: Long = 0L
        private set

    fun initialize(): Boolean {
        return try {
            modelBuffer = try {
                FileUtil.loadMappedFile(appContext, MODEL_FILENAME)
            } catch (e: Exception) {
                Log.w(TAG, "مدل $MODEL_FILENAME در assets پیدا نشد. دیتیکتور در حالت غیرفعال باقی می‌ماند. e: ${e.message}")
                isReady = false
                return false
            }

            val options = Interpreter.Options().apply {
                setNumThreads(4)
                setUseXNNPACK(true)
                val compat = CompatibilityList()
                if (compat.isDelegateSupportedOnThisDevice) {
                    gpuDelegate = GpuDelegate(compat.bestOptionsForThisDevice)
                    addDelegate(gpuDelegate)
                    Log.i(TAG, "GPU delegate فعال شد")
                } else {
                    Log.i(TAG, "GPU پشتیبانی نمی‌شود، روی CPU اجرا می‌شود")
                }
            }

            interpreter = Interpreter(modelBuffer!!, options)

            // آماده‌سازی بافر خروجی
            val outShape = interpreter!!.getOutputTensor(0).shape()
            // انتظار: [1, 84, N]
            val numClassesPlusBox = outShape[1]
            val numCandidates = outShape[2]
            outputBuffer = Array(1) {
                Array(numClassesPlusBox) { FloatArray(numCandidates) }
            }

            isReady = true
            Log.i(TAG, "YOLO model loaded. Output shape: ${outShape.toList()}")
            true
        } catch (e: Exception) {
            Log.e(TAG, "خطا در بارگذاری مدل YOLO", e)
            isReady = false
            false
        }
    }

    /**
     * روی یک فریم (Bitmap) اجرای استنتاج انجام می‌دهد و لیست تشخیص‌ها را برمی‌گرداند.
     * @param bitmap تصویر ورودی (هر اندازه‌ای - داخل متد resize می‌شود)
     * @param confidenceThreshold حداقل اطمینان
     * @param iouThreshold آستانه NMS
     */
    fun detect(
        bitmap: Bitmap,
        confidenceThreshold: Float = 0.45f,
        iouThreshold: Float = 0.5f
    ): List<Detection> {
        val interp = interpreter ?: return emptyList()
        if (!isReady) return emptyList()

        val start = SystemClock.elapsedRealtime()

        inputTensor.load(bitmap)
        val processed = imageProcessor.process(inputTensor)

        // اجرای inference
        interp.run(processed.buffer, outputBuffer)

        // پارس خروجی YOLOv8
        val raw = outputBuffer!![0]
        val numFeatures = raw.size          // 84
        val numCandidates = raw[0].size     // N (مثلاً 8400)

        val detections = mutableListOf<ParsedDetection>()

        for (i in 0 until numCandidates) {
            // پیدا کردن بهترین کلاس
            var bestClass = -1
            var bestScore = Float.MIN_VALUE
            for (c in 4 until numFeatures) {
                val s = raw[c][i]
                if (s > bestScore) {
                    bestScore = s
                    bestClass = c - 4
                }
            }

            if (bestScore < confidenceThreshold) continue

            // COCO class id شروع از 0 است. اندیس c-4 برابر 0..79
            val obsClass = ObstacleClass.fromCocoId(bestClass) ?: continue
            if (obsClass !in ObstacleClass.MVP_ACTIVE) continue

            val cx = raw[0][i] / inputSize.toFloat()
            val cy = raw[1][i] / inputSize.toFloat()
            val w = raw[2][i] / inputSize.toFloat()
            val h = raw[3][i] / inputSize.toFloat()

            val left = (cx - w / 2f).coerceIn(0f, 1f)
            val top = (cy - h / 2f).coerceIn(0f, 1f)
            val right = (cx + w / 2f).coerceIn(0f, 1f)
            val bottom = (cy + h / 2f).coerceIn(0f, 1f)

            val bbox = BoundingBox(left, top, right, bottom)
            val distance = estimateDistance(obsClass, bbox)
            val sector = sectorFrom(bbox.centerX)

            detections += ParsedDetection(obsClass, bestScore, bbox, distance, sector)
        }

        // NMS ساده
        val nms = nonMaxSuppression(detections, iouThreshold)

        inferenceMs = SystemClock.elapsedRealtime() - start

        return nms
    }

    /**
     * تخمین فاصله تقریبی با استفاده از اندازه ظاهری (apparent size) یک جسم
     * که ابعاد فیزیکی تقریبی‌اش را می‌دانیم.
     * فرض: میدان دید افقی دوربین حدود ۷۰ درجه و ارتفاع گوشی حدود ۱.۴ متر است.
     */
    private fun estimateDistance(oc: ObstacleClass, box: BoundingBox): Float {
        // ابعاد تقریبی واقعی (متر)
        val realHeightMeters = when (oc) {
            ObstacleClass.PERSON -> 1.7f
            ObstacleClass.CAR -> 1.5f
            ObstacleClass.MOTORCYCLE -> 1.1f
            ObstacleClass.BICYCLE -> 1.1f
            ObstacleClass.BUS, ObstacleClass.TRUCK -> 3.0f
            ObstacleClass.TRAFFIC_LIGHT -> 0.5f
            ObstacleClass.STOP_SIGN -> 0.6f
            ObstacleClass.FIRE_HYDRANT -> 0.8f
            ObstacleClass.POLE -> 2.0f
            ObstacleClass.BENCH -> 0.9f
            else -> 1.5f
        }
        // FOV تقریبی ۷۰ درجه عمودی و ورودی مربعی → ارتفاع زاویه‌ای = box.height * 70 درجه
        val angleDeg = box.height * 70f
        if (angleDeg < 1f) return 50f  // خیلی دور
        val fRad = Math.toRadians(angleDeg.toDouble())
        return (realHeightMeters / (2.0 * kotlin.math.tan(fRad / 2.0))).toFloat()
    }

    private fun sectorFrom(centerX: Float): Detection.Sector = when {
        centerX < 0.33f -> Detection.Sector.LEFT
        centerX > 0.66f -> Detection.Sector.RIGHT
        else -> Detection.Sector.CENTER
    }

    private fun nonMaxSuppression(boxes: List<ParsedDetection>, iouThresh: Float): List<Detection> {
        val sorted = boxes.sortedByDescending { it.confidence }.toMutableList()
        val keep = mutableListOf<Detection>()
        while (sorted.isNotEmpty()) {
            val cur = sorted.removeAt(0)
            keep += cur.toDetection()
            val it = sorted.iterator()
            while (it.hasNext()) {
                val other = it.next()
                if (other.obstacleClass == cur.obstacleClass && iou(cur.box, other.box) > iouThresh) {
                    it.remove()
                }
            }
        }
        return keep
    }

    private fun iou(a: BoundingBox, b: BoundingBox): Float {
        val ix1 = max(a.left, b.left)
        val iy1 = max(a.top, b.top)
        val ix2 = min(a.right, b.right)
        val iy2 = min(a.bottom, b.bottom)
        val iw = max(0f, ix2 - ix1)
        val ih = max(0f, iy2 - iy1)
        val inter = iw * ih
        val union = a.area + b.area - inter
        return if (union <= 0f) 0f else inter / union
    }

    override fun close() {
        interpreter?.close()
        interpreter = null
        gpuDelegate?.close()
        gpuDelegate = null
        modelBuffer = null
        isReady = false
    }

    private data class ParsedDetection(
        val obstacleClass: ObstacleClass,
        val confidence: Float,
        val box: BoundingBox,
        val distance: Float,
        val sector: Detection.Sector
    ) {
        fun toDetection() = Detection(obstacleClass, confidence, box, distance, sector)
    }

    companion object {
        private const val TAG = "YoloObstacleDetector"
        const val MODEL_FILENAME = "yolov8n_hoshbina.tflite"
    }
}
