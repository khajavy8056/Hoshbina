package ir.hoshbina.narrator

import android.util.Log
import ir.hoshbina.ai.Detection
import ir.hoshbina.voice.HapticAlertManager
import ir.hoshbina.voice.PersianVoiceManager

/**
 * هماهنگ‌کننده نهایی: تشخیص‌ها + وضعیت مسیر → دستورات صوتی و لرزش
 * این لایه بین لایه بینایی و خروجی گفتار قرار می‌گیرد.
 */
class Narrator(
    private val voice: PersianVoiceManager,
    private val haptic: HapticAlertManager
) {
    private val policy = PolicyEngine()

    // وضعیت کنونی
    private var lastRouteState: RouteState? = null
    private var movingDetections = mutableMapOf<String, MovingTrack>()

    /**
     * هر فریم (یا هر ۲۰۰ میلی‌ثانیه) فراخوانی می‌شود.
     * @param rawDetections لیست تشخیص‌های این فریم از YOLO
     * @param route وضعیت کنونی روی نقشه (null = هنوز مسیر انتخاب نشده)
     */
    fun onScene(rawDetections: List<Detection>, route: RouteState?) {
        lastRouteState = route

        // تبدیل Detection به ObstacleSituation با track کردن اشیاء متحرک
        val situations = rawDetections.map { det ->
            val key = det.obstacleClass.name + "_" + det.sector.name
            val prev = movingDetections[key]
            val speed = if (prev != null) {
                val dd = det.estimatedDistanceMeters - prev.distance
                val dt = (System.currentTimeMillis() - prev.timeMs) / 1000f
                if (dt > 0f) -((dd / dt) * 3.6f) else 0f // km/h (منفی یعنی در حال نزدیک شدن)
            } else 0f
            val isMoving = kotlin.math.abs(speed) > 2f
            movingDetections[key] = MovingTrack(det.estimatedDistanceMeters, System.currentTimeMillis(), speed)
            ObstacleSituation(
                obstacleClass = det.obstacleClass,
                distanceMeters = det.estimatedDistanceMeters,
                sector = det.sector,
                isMoving = isMoving,
                speedKmh = speed,
                confidence = det.confidence
            )
        }

        // حذف trackهای قدیمی
        val now = System.currentTimeMillis()
        val dead = movingDetections.filter { now - it.value.timeMs > 800 }.keys
        dead.forEach { movingDetections.remove(it) }

        // Policy
        val commands = policy.generateCommands(situations, route)
        for (cmd in commands) {
            when (cmd.priority) {
                VoiceCommand.Priority.DANGER -> {
                    voice.alertCritical(cmd.text)
                    haptic.criticalAlert()
                }
                VoiceCommand.Priority.WARNING -> {
                    voice.alert(cmd.text)
                    when (cmd.vibrationPattern) {
                        VoiceCommand.VibrationPattern.SHORT -> haptic.shortBuzz()
                        VoiceCommand.VibrationPattern.DOUBLE -> haptic.offRoute()
                        else -> haptic.shortBuzz()
                    }
                }
                VoiceCommand.Priority.GUIDANCE -> {
                    voice.say(cmd.text)
                }
                VoiceCommand.Priority.INFO -> {
                    if (cmd.speakBargeIn) voice.inform(cmd.text) else {
                        // غیر مزاحم: در پایان صف اضافه کن
                        voice.inform(cmd.text)
                    }
                }
            }
        }
    }

    /** وقتی مسیر به کل قطع شد / کاربر توقف کرد */
    fun reset() {
        lastRouteState = null
        movingDetections.clear()
    }

    private data class MovingTrack(val distance: Float, val timeMs: Long, val lastSpeedKmh: Float)

    companion object {
        private const val TAG = "Narrator"
    }
}
