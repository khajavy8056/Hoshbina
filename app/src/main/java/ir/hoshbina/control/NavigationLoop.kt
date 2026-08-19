package ir.hoshbina.control

import android.util.Log
import ir.hoshbina.ai.Detection
import ir.hoshbina.control.prediction.ObstacleObs
import ir.hoshbina.voice.HapticAlertManager
import ir.hoshbina.voice.PersianVoiceManager
import kotlin.math.*

/**
 * حلقه اصلی ناوبری: تشخیص‌ها را می‌گیرد، به کنترلر می‌دهد، و خروجی را به صدا/هاپتیک تبدیل می‌کند.
 * این کلاس با CameraX و سنسورها کار می‌کند.
 */
class NavigationLoop(
    private val voice: PersianVoiceManager,
    private val haptic: HapticAlertManager,
    private val controller: HoshbinaNavController,
    private val cameraFovDeg: Double = 70.0,  // میدان دید دوربین
    private val cameraPitchDeg: Double = 15.0, // زاویه دوربین به پایین
) {
    // وضعیت حرکت تخمینی (برای شروع تا اینکه GPS/VIO دقیق بیاید)
    private var egoX = 0.0
    private var egoY = 0.0
    private var egoHeading = 0.0  // رادیان
    private var speed = 0.9  // m/s پیش‌فرض، بعداً از VIO یا step counter می‌آید
    private var lastCommand: ControlCommand? = null

    fun updateLocation(x: Double, y: Double, headingRad: Double, speedMps: Double? = null) {
        egoX = x; egoY = y; egoHeading = headingRad
        if (speedMps != null) speed = speedMps
    }

    /**
     * هر بار که تشخیص‌های دوربین آماده شد، این متد صدا زده می‌شود.
     * @return ControlCommand که شامل فرمان صوتی/لرزش/موتور است.
     */
    fun onDetections(
        timeMs: Long,
        detections: List<Detection>,
        compassHeadingRad: Double? = null,
    ): ControlCommand {
        if (compassHeadingRad != null) egoHeading = compassHeadingRad

        // تبدیل Detection ها به ObstacleObs (دستگاه بدن: x جلو، y چپ، متر)
        val obstacles = detections.mapNotNull { det ->
            val dist = det.estimatedDistanceMeters.toDouble()
            if (dist <= 0 || dist > 15) return@mapNotNull null  // خیلی دور یا نامعتبر

            // محاسبه موقعیت افقی در frame دوربین:
            // centerX از 0 (چپ) تا 1 (راست)
            val cx = det.boundingBox.centerX.toDouble()
            val horizontalFrac = cx - 0.5  // -0.5 (چپ) .. +0.5 (راست)
            // زاویه افقی از مرکز دوربین
            val angleRad = horizontalFrac * Math.toRadians(cameraFovDeg)
            val x = dist * cos(angleRad)  // جلو
            val yRaw = dist * sin(angleRad)
            val y = -yRaw  // چپ مثبت (چون angleRad در سمت راست مثبت است)

            // تخمین سرعت در فریم بعدی (با tracker کنترلر دقیق‌تر می‌شود)
            ObstacleObs(
                x = x.coerceIn(0.0, 15.0),
                y = y.coerceIn(-8.0, 8.0),
                dist = dist,
                speedX = 0.0,
                speedY = 0.0,
                cls = det.obstacleClass.id,
                confidence = det.confidence,
            )
        }

        // تیک کنترلر
        val cmd = controller.tick(
            timeMs = timeMs,
            egoX = egoX, egoY = egoY, egoHeading = egoHeading,
            speed = speed,
            obstacles = obstacles,
            sendMotor = false,  // در MVP موتور خاموش، فقط صدا/هاپتیک
        )

        // ارسال فرمان به خروجی‌ها
        if (cmd.voiceHint.isNotEmpty()) {
            when {
                cmd.shouldStop -> voice.alertCritical(cmd.voiceHint)
                cmd.cautionLevel >= 1 -> voice.alert(cmd.voiceHint)
                else -> voice.say(cmd.voiceHint)
            }
        }

        // هاپتیک تفاضلی
        if (cmd.shouldStop || cmd.cautionLevel >= 2) {
            haptic.criticalAlert()
        } else if (cmd.cautionLevel >= 1) {
            haptic.shortBuzz()
        } else {
            haptic.differential(cmd.haptic.leftStrength, cmd.haptic.rightStrength)
        }

        lastCommand = cmd
        return cmd
    }

    fun getLastCommand(): ControlCommand? = lastCommand

    /**
     * وقتی کاربر در حال حرکت است، موقعیت تخمینی را با dead reckoning آپدیت می‌کند.
     * در هر فریم (10Hz) صدا زده شود.
     */
    fun onTickDeadReckoning(dtSeconds: Double, headingRad: Double) {
        egoHeading = headingRad
        if (speed > 0.05) {
            egoX += speed * cos(egoHeading) * dtSeconds
            egoY += speed * sin(egoHeading) * dtSeconds
        }
    }

    fun reset() {
        egoX = 0.0; egoY = 0.0; egoHeading = 0.0; speed = 0.9
        controller.reset()
    }

    companion object {
        private const val TAG = "NavigationLoop"
    }
}
