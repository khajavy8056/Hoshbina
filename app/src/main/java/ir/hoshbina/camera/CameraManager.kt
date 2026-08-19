package ir.hoshbina.camera

import android.content.Context
import android.util.Log
import android.util.Size
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * مدیریت دوربین با CameraX.
 *
 * دو حالت استفاده دارد:
 *  ۱. حالت پیش‌نمایش (Preview) برای نمایش در صفحه.
 *  ۲. حالت آنالیز (ImageAnalysis) که هر فریم را به callback می‌دهد (برای تشخیص موانع).
 *  ۳. حالت ضبط ویدیو (VideoCapture) برای فاز "اسکن ویدیویی مسیر" توسط فرد بینا.
 */
class HoshbinaCameraManager(
    private val context: Context
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var videoCapture: VideoCapture? = null

    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    /**
     * راه‌اندازی دوربین برای حالت پیمایش زنده (تشخیص مانع).
     */
    fun startLiveAnalysis(
        lifecycleOwner: LifecycleOwner,
        analyzer: ImageAnalysis.Analyzer,
        previewView: PreviewView? = null
    ) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider
            provider.unbindAll()

            // انتخاب دوربین پشت
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

            // Preview
            preview = previewView?.let { pv ->
                Preview.Builder()
                    .setTargetResolution(Size(640, 480))
                    .build()
                    .also { it.setSurfaceProvider(pv.surfaceProvider) }
            }

            // Image Analysis
            imageAnalysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(640, 480))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }

            val useCases = mutableListOf<UseCase>()
            preview?.let { useCases.add(it) }
            imageAnalysis?.let { useCases.add(it) }

            camera = try {
                provider.bindToLifecycle(lifecycleOwner, cameraSelector, *useCases.toTypedArray())
            } catch (e: Exception) {
                Log.e(TAG, "Use case binding failed", e)
                null
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        cameraProvider?.unbindAll()
        camera = null
        preview = null
        imageAnalysis = null
        videoCapture = null
    }

    fun shutdown() {
        stop()
        analysisExecutor.shutdown()
    }

    companion object {
        private const val TAG = "HoshbinaCamera"
    }
}
