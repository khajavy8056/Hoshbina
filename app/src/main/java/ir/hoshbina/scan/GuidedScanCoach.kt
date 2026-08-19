package ir.hoshbina.scan

import android.graphics.Bitmap
import ir.hoshbina.ai.Detection
import ir.hoshbina.narrator.VoiceCommand
import kotlin.math.abs

/**
 * مربی اسکن (Scan Coach)
 *
 * در طول فرایند اسکن مسیر توسط فرد بینا، به طور زنده کیفیت اسکن را ارزیابی می‌کند
 * و دستورات گام‌به‌گام می‌دهد تا:
 *   - گوشی در زاویه درست نگه داشته شده باشد
 *   - تمام کناره‌های مسیر دیده شوند
 *   - موانع مهم از قلم نیفتند
 *   - سرعت حرکت مناسب باشد
 *   - نور کافی باشد
 *
 * خروجی این ماژول به VoiceManager داده می‌شود تا گفته شود.
 */
class GuidedScanCoach {

    private enum class State {
        IDLE,
        READY,
        WAITING_FOR_START,
        WALKING,
        TURNING,
        DANGER_ZONE,
        FINISHED
    }

    private var state = State.IDLE
    private var lastAdvice = ""
    private var lastAdviceMs = 0L

    data class ScanFeedback(
        val message: String?,         // پیام صوتی برای گفتن (اگر null حرفی نزن)
        val priority: VoiceCommand.Priority = VoiceCommand.Priority.INFO,
        val uiHint: String = "",       // راهنمای UI
        val markableObstacle: MarkableObstacle? = null, // چیزی که باید علامت‌گذاری شود
        val isReadyForStart: Boolean = false,
        val coveragePct: Float = 0f    // درصد پوشش داده شده (برای UI progress)
    )

    data class MarkableObstacle(val label: String, val bbox: IntArray?)

    // Stateful metrics
    private var lastKeyframeDist = 0f
    private var recentCoverageLeft = 0f
    private var recentCoverageRight = 0f
    private var recentLightScore = 0f
    private var recentAngleScore = 0f
    private var lastWarningType = WarningType.NONE
    private var framesSinceStart = 0
    private var totalWalkedMeters = 0f

    enum class WarningType { NONE, TILT_UP, TILT_DOWN, TOO_FAST, LOW_LIGHT, NOT_MOVING, COVERAGE_LOW, OBSTACLE_DETECTED }

    /**
     * هر فریم از اسکن به این متد داده می‌شود.
     * @param frame بیت‌مپ فعلی (برای تخمین کیفیت)
     * @param cameraPitch زاویه عمودی دوربین نسبت به افق (درجه) — از ARCore یا IMU
     * @param walkedSinceLastKf متر طی شده از آخرین keyframe
     * @param detections لیست تشخیص‌های موانع در این فریم
     * @param hasArCore ARCore در دسترس است؟
     */
    fun onFrame(
        frame: Bitmap,
        cameraPitch: Float,
        speedMs: Float,
        walkedSinceLastKf: Float,
        detections: List<Detection>,
        hasArCore: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): ScanFeedback {
        framesSinceStart++
        lastKeyframeDist = walkedSinceLastKf
        totalWalkedMeters += speedMs * 0.04f // تخمین در ۴۰ میلی‌ثانیه
        recentAngleScore = cameraPitch

        // تحلیل کیفیت تصویر
        val brightness = averageBrightness(frame)
        recentLightScore = brightness

        // بررسی زاویه دوربین
        val angleMsg = when {
            cameraPitch > 35 -> "گوشی را کمی بالاتر بیاورید، زیاد به پایین نگاه می‌کنید."
            cameraPitch < -5 -> "گوشی را کمی پایین‌تر بیاورید، آسمان/بالا در دید نیست."
            else -> null
        }

        // بررسی سرعت حرکت
        val speedKmh = speedMs * 3.6f
        val speedMsg = when {
            speedKmh > 7f -> "کمی آرام‌تر بروید، تند حرکت می‌کنید."
            speedMs == 0f && framesSinceStart > 100 && state == State.WALKING ->
                "آماده‌اید؟ به آرامی شروع به حرکت کنید."
            else -> null
        }

        // بررسی نور
        val lightMsg = when {
            brightness < 40 -> "نور محیط کم است، اسکن ممکن است دقت پایینی داشته باشد."
            brightness > 230 -> "نور خیلی زیاد/روشنی مستقیم است، کمی از سایه استفاده کنید."
            else -> null
        }

        // بررسی مانع قابل علامت‌گذاری
        val markable = findMarkableObstacle(detections)

        // آماده بودن برای شروع (حالت اولیه)
        if (state == State.IDLE || state == State.READY) {
            val isReady = angleMsg == null && lightMsg == null
            if (isReady && state == State.READY) {
                return transitionTo(State.WAITING_FOR_START,
                    "آماده‌ام. ۳، ۲، ۱، به آرامی حرکت کنید.",
                    VoiceCommand.Priority.GUIDANCE, nowMs)
            }
            val prep = when {
                angleMsg != null -> angleMsg
                lightMsg != null -> lightMsg
                else -> "یک لحظه ثابت بایستید تا محیط را تشخیص دهم."
            }
            state = State.READY
            return ScanFeedback(prep, VoiceCommand.Priority.INFO, "آماده‌سازی...", isReadyForStart = false)
        }

        if (state == State.WAITING_FOR_START && speedMs > 0.3f) {
            state = State.WALKING
            return ScanFeedback("شروع حرکت ثبت شد.", VoiceCommand.Priority.GUIDANCE, "در حال اسکن...")
        }

        // ترکیب پیام‌ها با cooldown
        val primaryMsg = when {
            markable != null -> {
                state = State.DANGER_ZONE
                "توجه: ${markable.label} جلو، به عنوان نقطه خطر ثبت کنم؟"
            }
            angleMsg != null && canSpeak(nowMs, 4000) -> angleMsg
            lightMsg != null && canSpeak(nowMs, 8000) -> lightMsg
            speedMsg != null && canSpeak(nowMs, 5000) -> speedMsg
            walkedSinceLastKf >= 4f && canSpeak(nowMs, 2000) -> "چند ثانیه توقف، اطراف را کامل می‌بینم."
            else -> null
        }
        if (primaryMsg != null) lastAdviceMs = nowMs
        return ScanFeedback(
            primaryMsg,
            if (primaryMsg?.contains("توجه") == true) VoiceCommand.Priority.WARNING
            else VoiceCommand.Priority.INFO,
            "در حال اسکن... ${totalWalkedMeters.toInt()} متر",
            markableObstacle = markable
        )
    }

    /** وقتی کاربر تأیید کرد که این نقطه علامت‌گذاری شود */
    fun onUserConfirmedMark() {
        state = State.WALKING
    }

    fun reset() {
        state = State.IDLE
        framesSinceStart = 0
        totalWalkedMeters = 0f
        lastAdvice = ""
        lastAdviceMs = 0L
    }

    private fun transitionTo(newState: State, msg: String,
                              prio: VoiceCommand.Priority, nowMs: Long): ScanFeedback {
        state = newState
        lastAdviceMs = nowMs
        return ScanFeedback(msg, prio, newState.name, isReadyForStart = newState == State.WAITING_FOR_START)
    }

    private fun canSpeak(now: Long, cooldown: Long) = now - lastAdviceMs > cooldown

    private fun findMarkableObstacle(detections: List<Detection>): MarkableObstacle? {
        // برای موانعی که به نظر می‌رسد باید علامت‌گذاری شوند
        val critical = detections.firstOrNull {
            it.obstacleClass.urgency == ir.hoshbina.ai.ObstacleClass.Urgency.CRITICAL &&
                    it.estimatedDistanceMeters < 5f
        } ?: return null
        return MarkableObstacle(critical.obstacleClass.labelFa, null)
    }

    private fun averageBrightness(bmp: Bitmap): Float {
        // sampling سریع
        var sum = 0L; var count = 0
        val step = 20
        for (y in 0 until bmp.height step step) {
            for (x in 0 until bmp.width step step) {
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 0xff
                val g = (p shr 8) and 0xff
                val b = p and 0xff
                sum += ((r + g + b) / 3)
                count++
            }
        }
        return sum / count.toFloat()
    }
}
