package ir.hoshbina.control

import ir.hoshbina.control.actuators.HapticCommand
import ir.hoshbina.control.actuators.steeringToHaptic
import ir.hoshbina.control.lateral.FusedLateralController
import ir.hoshbina.control.longitudinal.SpeedController
import ir.hoshbina.control.prediction.EgoState
import ir.hoshbina.control.prediction.ObstacleObs
import ir.hoshbina.control.prediction.ObstaclePredictor
import ir.hoshbina.control.prediction.predictEgoPath
import ir.hoshbina.control.safety.minTtc
import ir.hoshbina.control.safety.ObstacleLocal
import ir.hoshbina.control.safety.recommendEvasion
import kotlin.math.*

data class ControlCommand(
    val steeringDeg: Double,
    val targetSpeedMps: Double,
    val shouldStop: Boolean,
    val cautionLevel: Int,
    val voiceHint: String,
    val haptic: HapticCommand,
    val motorSerial: String? = null,
    val debug: Map<String, Any?> = emptyMap(),
)

/**
 * کنترل‌کننده اصلی هوش‌بینا — در هر تیک (۱۰ بار در ثانیه) صدا زده می‌شود.
 * مشابه نسخه پایتون که تست شده، اما برای اجرای بومی روی اندروید.
 */
class HoshbinaNavController(
    val trajectory: Trajectory,
    private val voiceCooldownMs: Long = 1500L,
) {
    private val lat = FusedLateralController(trajectory)
    private val lon = SpeedController()
    private val predictor = ObstaclePredictor()
    private var lastVoiceTime = 0L
    private var lastVoiceMsg = ""

    /**
     * به‌روزرسانی کنترلر.
     * @param timeMs زمان فعلی (SystemClock.elapsedRealtime)
     * @param egoX/Y/Heading موقعیت جهانی (متر/رادیان)
     * @param speed سرعت فعلی m/s
     * @param obstacles لیست موانع در **دستگاه بدن** (x=جلو, y=چپ)
     * @param sendMotor اگر true، خروجی سریال موتور هم تولید می‌شود
     */
    fun tick(
        timeMs: Long,
        egoX: Double, egoY: Double, egoHeading: Double, speed: Double,
        obstacles: List<ObstacleObs>,
        sendMotor: Boolean = false,
    ): ControlCommand {
        val now = timeMs / 1000.0

        // ۱) محاسبه خطا روی مسیر
        val (idx, latErr, s, pathHead) = trajectory.closestPoint(egoX, egoY)
        val headErr = Trajectory.headingDiff(egoHeading, pathHead)
        val lookaheadDist = lat.pp.lookahead(speed)
        val (gx, gy, gi) = trajectory.lookaheadPoint(egoX, egoY, lookaheadDist)

        // تبدیل هدف جهانی به دستگاه بدن
        val dx = gx - egoX
        val dy = gy - egoY
        val cosH = cos(egoHeading)
        val sinH = sin(egoHeading)
        val lx = cosH * dx + sinH * dy
        val ly = -sinH * dx + cosH * dy

        val curvature = trajectory.curvatureAt(gi.coerceAtMost(trajectory.points.size - 2))

        // ۲) ردیابی موانع
        val tracks = predictor.update(obstacles, now)
        val ego = EgoState(0.0, 0.0, 0.0, speed)
        val egoPath = predictEgoPath(ego, steeringRate = lat.lastSteer * 0.3)

        // ۳) TTC و نزدیک‌ترین مانع
        val trackTriples = tracks.map { Triple(it.objId, it.x, it.y) }
        val ttc = minTtc(egoPath, tracks)
        val nearestDist = obstacles.minOfOrNull { it.dist }
        val nearestObs = obstacles.minByOrNull { it.dist }
        val nearestObsSpeed = nearestObs?.speedX

        var caution = 0
        var forceStop = false
        when {
            ttc != null && ttc < 1.2 -> {
                caution = 2; forceStop = true
            }
            ttc != null && ttc < 2.5 -> caution = 1
            nearestDist != null && nearestDist < 1.5 -> {
                caution = 2; forceStop = true
            }
            nearestDist != null && nearestDist < 3.0 -> caution = 1
        }

        // ۴) فرمان جانبی
        var steer = lat.compute(
            0.0, 0.0, 0.0, speed,
            lx, ly, latErr, headErr, curvature
        )

        // اصلاح گریز اضطراری
        val obsLocalList = obstacles.map { ObstacleLocal(it.x, it.y) }
        val evasion = recommendEvasion(egoPath, obsLocalList)
        if (caution >= 1 && evasion.direction != "NONE") {
            steer = (0.5 * steer + 0.5 * evasion.steerCorrection)
                .coerceIn(-35.0, 35.0)
        }

        // ۵) کنترل سرعت
        val targetV = lon.targetSpeedForContext(curvature, nearestDist, nearestObsSpeed, caution)
        val lonOut = lon.update(speed, targetV, dt = 0.1, forceStop = forceStop)
        val targetSpeedOut = lonOut["target_speed"] as Double
        val shouldStopOut = lonOut["should_stop"] as Boolean

        // ۶) صدا
        var (voice, _) = lat.steerToDirectionSentence(steer)
        when {
            caution >= 2 -> {
                voice = "ایست"
            }
            caution == 1 -> {
                voice = "احتیاط، $voice"
            }
        }
        // cooldown برای پیام‌های غیر ایست
        if (voice != "ایست" && (timeMs - lastVoiceTime) < voiceCooldownMs) {
            voice = ""
        } else if (voice.isNotEmpty()) {
            lastVoiceTime = timeMs
            lastVoiceMsg = voice
        }

        val haptic = steeringToHaptic(steer, caution)

        val motorCmd = if (sendMotor) {
            val mc = ir.hoshbina.control.actuators.steerToDiffDrive(targetSpeedOut, steer)
            mc.stop = mc.stop || forceStop || shouldStopOut
            ir.hoshbina.control.actuators.formatSerialCmd(mc)
        } else null

        return ControlCommand(
            steeringDeg = steer,
            targetSpeedMps = targetSpeedOut,
            shouldStop = forceStop || shouldStopOut,
            cautionLevel = caution,
            voiceHint = voice,
            haptic = haptic,
            motorSerial = motorCmd,
            debug = mapOf(
                "lateral_error_m" to latErr,
                "heading_error_deg" to Math.toDegrees(headErr),
                "curvature" to curvature,
                "ttc_s" to ttc,
                "nearest_obstacle_m" to nearestDist,
                "lookahead_m" to lookaheadDist,
                "tracks_count" to tracks.size,
                "last_voice" to lastVoiceMsg,
            ),
        )
    }

    fun reset() {
        lat.reset()
        lon.reset()
        predictor.reset()
    }
}
