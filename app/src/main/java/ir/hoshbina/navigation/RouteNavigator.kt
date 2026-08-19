package ir.hoshbina.navigation

import android.location.Location
import android.util.Log
import ir.hoshbina.ai.Detection
import ir.hoshbina.control.HoshbinaNavController
import ir.hoshbina.control.NavigationLoop
import ir.hoshbina.control.Trajectory
import ir.hoshbina.control.Waypoint
import ir.hoshbina.data.Keyframe
import ir.hoshbina.data.KeyframeType
import ir.hoshbina.data.Route
import ir.hoshbina.sensors.HeadingTracker
import ir.hoshbina.sensors.LatLng
import ir.hoshbina.voice.HapticAlertManager
import ir.hoshbina.voice.PersianVoiceManager
import kotlin.math.*

/**
 * منطق هدایت کاربر روی یک مسیر از پیش ضبط‌شده.
 * حالا از کنترلر حرکتی پیشرفته (Pure Pursuit + Stanley + PID + پیش‌بینی موانع) استفاده می‌کند.
 */
class RouteNavigator(
    private val voice: PersianVoiceManager,
    private val haptic: HapticAlertManager
) {
    private var route: Route? = null
    private var keyframes: List<Keyframe> = emptyList()
    private var currentIdx = 0

    // برای جلوگیری از تکرار پیام
    private var lastAnnouncedIdx = -1
    private var lastOffRouteAnnouncement = 0L
    private var lastDistanceAnnounced = -1f

    /** آستانه مجاز انحراف از مسیر (متر) */
    private val offRouteThreshold = 8f

    /** آستانه رسیدن به keyframe (متر) */
    private val arrivalRadius = 6f

    // کنترلر حرکتی (با الهام از خودران‌ها)
    private var navLoop: NavigationLoop? = null
    private var originLat = 0.0
    private var originLon = 0.0

    fun start(route: Route, keyframes: List<Keyframe>) {
        this.route = route
        this.keyframes = keyframes.sortedBy { it.sequence }
        currentIdx = 0
        lastAnnouncedIdx = -1
        lastDistanceAnnounced = -1f

        // ساخت trajectory از keyframeها برای کنترلر
        if (keyframes.isNotEmpty()) {
            originLat = keyframes.first().lat
            originLon = keyframes.first().lng
            val waypoints = keyframes.map { kf ->
                val x = (kf.lng - originLon) * 111320.0 * cos(originLat * PI / 180.0)
                val y = (kf.lat - originLat) * 111320.0
                Waypoint(x, y)
            }
            val traj = Trajectory(waypoints)
            val controller = HoshbinaNavController(traj)
            navLoop = NavigationLoop(voice, haptic, controller)
        }

        voice.inform("مسیر ${route.name} آغاز شد. در ${keyframes.size} نقطه شما را راهنمایی می‌کنم.")
        announceNextKeyframe()
    }

    fun stop() {
        route = null
        keyframes = emptyList()
        currentIdx = 0
        navLoop = null
        haptic.cancel()
        voice.inform("پایان مسیریابی.")
    }

    /**
     * به‌روزرسانی موقعیت و جهت کاربر.
     * برای هدایت دقیق هر ۱۰۰ میلی‌ثانیه صدا زده شود.
     */
    fun update(userLocation: LatLng, userHeading: Float, detections: List<Detection>? = null) {
        if (keyframes.isEmpty()) return
        val loop = navLoop

        val target = keyframes.getOrNull(currentIdx) ?: return
        val dist = LatLng.distanceMeters(userLocation, LatLng(target.lat, target.lng))

        // بررسی انحراف از مسیر
        if (dist > offRouteThreshold) {
            announceOffRoute(userLocation, target)
        }

        // اگر کنترلر موجود است، از هدایت پیوسته آن استفاده می‌کنیم
        if (loop != null) {
            // تبدیل موقعیت به متر نسبی
            val x = (userLocation.lon - originLon) * 111320.0 * cos(originLat * PI / 180.0)
            val y = (userLocation.lat - originLat) * 111320.0
            val headingRad = Math.toRadians(userHeading.toDouble())
            loop.updateLocation(x, y, headingRad)

            // اگر تشخیص موانع هم داریم به کنترلر می‌دهیم
            if (detections != null) {
                loop.onDetections(System.currentTimeMillis(), detections, headingRad)
            }

            // بررسی رسیدن به keyframe
            if (dist < arrivalRadius && currentIdx != lastAnnouncedIdx) {
                announceArrival(target)
                lastAnnouncedIdx = currentIdx
                currentIdx++
                lastDistanceAnnounced = -1f
                if (currentIdx >= keyframes.size) {
                    voice.alertCritical("به مقصد رسیدید. مسیر به پایان رسید.")
                    haptic.criticalAlert()
                    stop()
                    return
                }
                announceNextKeyframe()
            }
            return
        }

        // ------ مسیر fallback قدیمی (اگر کنترلر ساخته نشده بود) ------
        val bearingToTarget = LatLng.bearingDegrees(userLocation, LatLng(target.lat, target.lng))
        val turn = HeadingTracker.turnDegrees(userHeading, bearingToTarget)

        val distBucket = (dist / 10f).toInt() * 10f
        if (dist < 25f && distBucket != lastDistanceAnnounced) {
            lastDistanceAnnounced = distBucket
            if (currentIdx > lastAnnouncedIdx) {
                val turnText = HeadingTracker.describeDirection(turn)
                voice.inform("$turnText. حدود ${dist.toInt()} متر تا نقطه بعدی")
            }
        }

        if (dist < arrivalRadius && currentIdx != lastAnnouncedIdx) {
            announceArrival(target)
            lastAnnouncedIdx = currentIdx
            currentIdx++
            lastDistanceAnnounced = -1f
            if (currentIdx < keyframes.size) {
                announceNextKeyframe()
            } else {
                voice.alertCritical("به مقصد رسیدید. مسیر به پایان رسید.")
                haptic.criticalAlert()
                route = null
                keyframes = emptyList()
            }
        }
    }

    private fun announceArrival(kf: Keyframe) {
        when (kf.type) {
            KeyframeType.TURN_LEFT -> {
                voice.alert("به چپ بپیچید")
                haptic.shortBuzz()
            }
            KeyframeType.TURN_RIGHT -> {
                voice.alert("به راست بپیچید")
                haptic.shortBuzz()
            }
            KeyframeType.CAUTION -> {
                voice.alertCritical("احتیاط. ${if (kf.voiceInstruction.isNotBlank()) kf.voiceInstruction else "مانع در مسیر"}")
                haptic.criticalAlert()
            }
            KeyframeType.CROSSWALK -> {
                voice.alertCritical("رسیدید به خط عابر پیاده. قبل از عبور از اطرافیان کمک بگیرید.")
                haptic.criticalAlert()
            }
            KeyframeType.DESTINATION -> {
                voice.alertCritical("به مقصد رسیدید.")
            }
            else -> {
                if (kf.voiceInstruction.isNotBlank()) voice.inform(kf.voiceInstruction)
            }
        }
    }

    private fun announceNextKeyframe() {
        val kf = keyframes.getOrNull(currentIdx) ?: return
        val dir = when (kf.type) {
            KeyframeType.TURN_LEFT -> "در نقطه بعدی به چپ"
            KeyframeType.TURN_RIGHT -> "در نقطه بعدی به راست"
            KeyframeType.CAUTION -> "احتیاط، نقطه هشدار"
            KeyframeType.CROSSWALK -> "تقاطع عابر پیاده"
            KeyframeType.DESTINATION -> "مقصد"
            else -> "مستقیم"
        }
        val remaining = keyframes.size - currentIdx - 1
        if (kf.type != KeyframeType.DESTINATION) {
            voice.inform("به سمت $dir ادامه دهید. $remaining نقطه باقی‌مانده")
        }
    }

    private fun announceOffRoute(me: LatLng, target: Keyframe) {
        val now = System.currentTimeMillis()
        if (now - lastOffRouteAnnouncement < 8000L) return
        lastOffRouteAnnouncement = now

        val bearingToTarget = LatLng.bearingDegrees(me, LatLng(target.lat, target.lng))
        // برای هدایت سمت مسیر: اگر target شمال ماست ولی منحرف شدم بگو به راست/چپ
        val headingNeeded = bearingToTarget // crude; برای MVP
        val dir = if (headingNeeded in 0f..180f) "به راست" else "به چپ"
        voice.alert("شما از مسیر منحرف شده‌اید. $dir متمایل شوید.")
        haptic.offRoute()
    }

    /** ارسال تشخیص‌های دوربین به حلقه کنترل (برای هدایت/اجتناب از مانع پیوسته) */
    fun feedDetections(detections: List<Detection>, userHeading: Float? = null) {
        val loop = navLoop ?: return
        val timeMs = System.currentTimeMillis()
        val head = userHeading?.let { Math.toRadians(it.toDouble()) }
        loop.onDetections(timeMs, detections, head)
    }

    fun isNavigating() = route != null
    fun currentRouteName() = route?.name ?: ""
    fun lastDebugInfo() = navLoop?.getLastCommand()?.debug
}
