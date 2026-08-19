package ir.hoshbina.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.YuvImage
import android.media.Image
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import ir.hoshbina.voice.HapticAlertManager
import ir.hoshbina.voice.PersianVoiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * آنالایزر فریم‌های دوربین که برای هر فریم:
 *   ۱. تبدیل ImageProxy به Bitmap
 *   ۲. اجرای مدل تشخیص
 *   ۳. تجمیع تشخیص‌ها (عدم تکرار هشدارهای تکراری، جلوگیری از پشت سر هم صحبت کردن)
 *   ۴. تولید هشدار صوتی و لرزش
 */
/**
 * Listener که هر فریم تشخیص‌ها را برای ناوبری/لاگ دریافت می‌کند.
 */
fun interface DetectionsListener {
    fun onDetections(detections: List<Detection>, timestampMs: Long)
}

@OptIn(ExperimentalGetImage::class)
class FrameAnalyzer(
    private val detector: YoloObstacleDetector,
    private val voice: PersianVoiceManager,
    private val haptic: HapticAlertManager,
    private val scope: CoroutineScope
) : ImageAnalysis.Analyzer {

    private val isProcessing = AtomicBoolean(false)
    private var lastAlertTimeMs = 0L
    private var lastCriticalAlertTimeMs = 0L
    private var running = true
    private var detectionsListener: DetectionsListener? = null

    // برای اینکه هر مانع را در بازه زمانی مشخص هشدار ندهیم (جلوگیری از پرحرفی)
    private val cooldownByClass = mutableMapOf<ObstacleClass, Long>()
    private val ALERT_COOLDOWN_MS = 3500L
    private val CRITICAL_COOLDOWN_MS = 2000L

    private var alertJob: Job? = null
    @Volatile
    private var pendingAlerts: List<Detection> = emptyList()

    fun setDetectionsListener(listener: DetectionsListener?) {
        this.detectionsListener = listener
    }

    override fun analyze(imageProxy: ImageProxy) {
        if (!running) {
            imageProxy.close()
            return
        }
        if (isProcessing.get()) {
            imageProxy.close()
            return
        }
        isProcessing.set(true)
        try {
            val bitmap = imageProxy.toBitmap()
            val rotated = rotateBitmap(bitmap, imageProxy.imageInfo.rotationDegrees)
            bitmap.recycle()

            val detections = detector.detect(rotated)
            rotated.recycle()

            val ts = System.currentTimeMillis()
            pendingAlerts = detections

            // ارسال به کنترلر ناوبری (برای هدایت پیوسته + اجتناب از مانع)
            detectionsListener?.onDetections(detections, ts)

            scheduleAlerts(detections)
        } catch (e: Exception) {
            Log.e(TAG, "Frame analysis error", e)
        } finally {
            isProcessing.set(false)
            imageProxy.close()
        }
    }

    private fun scheduleAlerts(detections: List<Detection>) {
        val now = System.currentTimeMillis()

        // اولویت با بحرانی‌ترین مانع در نزدیک‌ترین فاصله
        val critical = detections.filter { it.obstacleClass.urgency == ObstacleClass.Urgency.CRITICAL }
            .filter { it.estimatedDistanceMeters <= it.obstacleClass.minimumAlertDistanceMeters }
            .minByOrNull { it.estimatedDistanceMeters }

        val high = detections.filter { it.obstacleClass.urgency == ObstacleClass.Urgency.HIGH }
            .filter { it.estimatedDistanceMeters <= it.obstacleClass.minimumAlertDistanceMeters }
            .minByOrNull { it.estimatedDistanceMeters }

        if (critical != null && now - lastCriticalAlertTimeMs > CRITICAL_COOLDOWN_MS) {
            val dir = directionText(critical.sector)
            val dist = distanceText(critical.estimatedDistanceMeters)
            voice.alertCritical("${critical.obstacleClass.labelFa}، $dir، $dist. توقف کنید.")
            haptic.criticalAlert()
            lastCriticalAlertTimeMs = now
            cooldownByClass[critical.obstacleClass] = now
        } else if (high != null) {
            val last = cooldownByClass[high.obstacleClass] ?: 0L
            if (now - last > ALERT_COOLDOWN_MS) {
                val dir = directionText(high.sector)
                val dist = distanceText(high.estimatedDistanceMeters)
                voice.alert("${high.obstacleClass.labelFa}، $dir، $dist")
                haptic.shortBuzz()
                cooldownByClass[high.obstacleClass] = now
            }
        }
    }

    private fun directionText(sector: Detection.Sector): String = when (sector) {
        Detection.Sector.LEFT -> "در سمت چپ"
        Detection.Sector.CENTER -> "در جلوی شما"
        Detection.Sector.RIGHT -> "در سمت راست"
    }

    private fun distanceText(meters: Float): String = when {
        meters < 2f -> "خیلی نزدیک"
        meters < 5f -> "حدود ${meters.roundToInt()} متر"
        else -> "${meters.roundToInt()} متر جلو"
    }

    private fun Float.roundToInt(): Int = this.toInt()

    fun stop() {
        running = false
        alertJob?.cancel()
    }

    companion object {
        private const val TAG = "FrameAnalyzer"
    }
}

/** تبدیل ImageProxy (YUV) به Bitmap */
@OptIn(ExperimentalGetImage::class)
fun ImageProxy.toBitmap(): Bitmap {
    val img: Image = image ?: throw IllegalStateException("Image is null")
    val yBuffer = img.planes[0].buffer
    val uBuffer = img.planes[1].buffer
    val vBuffer = img.planes[2].buffer

    val ySize = yBuffer.remaining()
    val uSize = uBuffer.remaining()
    val vSize = vBuffer.remaining()

    val nv21 = ByteArray(ySize + uSize + vSize)
    yBuffer.get(nv21, 0, ySize)
    vBuffer.get(nv21, ySize, vSize)
    uBuffer.get(nv21, ySize + vSize, uSize)

    val yuv = YuvImage(nv21, ImageFormat.NV21, img.width, img.height, null)
    val out = ByteArrayOutputStream()
    yuv.compressToJpeg(android.graphics.Rect(0, 0, img.width, img.height), 80, out)
    val bytes = out.toByteArray()
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}

fun rotateBitmap(bm: Bitmap, degrees: Int): Bitmap {
    if (degrees == 0) return bm
    val m = Matrix()
    m.postRotate(degrees.toFloat())
    return Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
}
