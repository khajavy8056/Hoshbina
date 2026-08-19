package ir.hoshbina.narrator

import ir.hoshbina.ai.Detection
import ir.hoshbina.ai.ObstacleClass
import ir.hoshbina.ai.ObstacleClass.Urgency
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * موتور قوانین صوتی (Policy Engine) — ۹۰٪ دستورات با این قوانین ساده تولید می‌شوند.
 *
 * چرا قوانین ثابت به جای LLM؟
 *  - تضمین پاسخ فوری (زیر ۵ میلی‌ثانیه)
 *  - هیچ‌گاه توهم (hallucination) ندارد
 *  - رفتار قابل پیش‌بینی در موقعیت‌های بحرانی
 *  - بدون نیاز به اینترنت یا GPU قوی
 *
 * LLM فقط برای مواقع پیچیده و پاسخ به سؤالات کاربر صدا می‌شود.
 */
class PolicyEngine {

    // آخرین باری که هر کلاس مانع را هشدار دادیم (برای cooldown)
    private val lastAlertTime = mutableMapOf<ObstacleClass, Long>()
    private var lastGuidanceTime = 0L
    private var lastOffRouteTime = 0L

    /**
     * ورودی: لیست تشخیص‌های این فریم + وضعیت مسیر
     * خروجی: لیستی از دستورات صوتی که باید همین الان پخش شوند
     */
    fun generateCommands(
        obstacles: List<ObstacleSituation>,
        route: RouteState?,
        nowMs: Long = System.currentTimeMillis()
    ): List<VoiceCommand> {
        val commands = mutableListOf<VoiceCommand>()

        // ---- اولویت ۱: خطرات کشنده ----
        val immediateDanger = obstacles
            .filter { it.obstacleClass.urgency == Urgency.CRITICAL }
            .filter { isWithinDangerZone(it) }
            .minByOrNull { it.distanceMeters }

        if (immediateDanger != null && nowMs - (lastAlertTime[immediateDanger.obstacleClass] ?: 0) > DANGER_COOLDOWN_MS) {
            lastAlertTime[immediateDanger.obstacleClass] = nowMs
            commands += VoiceCommand(
                text = dangerPhrase(immediateDanger),
                priority = VoiceCommand.Priority.DANGER,
                vibrationPattern = VoiceCommand.VibrationPattern.CONTINUOUS,
                speakBargeIn = true
            )
            // در خطر فقط همان هشدار را می‌گوییم، بقیه صبر کنند
            return commands
        }

        // ---- اولویت ۲: انحراف بحرانی از مسیر ----
        if (route != null && !route.onRoute) {
            if (nowMs - lastOffRouteTime > OFFROUTE_COOLDOWN_MS) {
                lastOffRouteTime = nowMs
                val dir = if (route.lateralErrorMeters > 0) "به چپ" else "به راست"
                val dist = "%.1f".format(abs(route.lateralErrorMeters))
                commands += VoiceCommand(
                    text = "از مسیر منحرف شدی، $dir بگرد. $dist متر انحراف.",
                    priority = VoiceCommand.Priority.WARNING,
                    vibrationPattern = VoiceCommand.VibrationPattern.DOUBLE
                )
            }
        }

        // ---- اولویت ۳: هشدارهای معمولی موانع ----
        val warnable = obstacles
            .filter { it.obstacleClass.urgency == Urgency.HIGH }
            .filter { it.distanceMeters <= it.obstacleClass.minimumAlertDistanceMeters }
            .filter { (lastAlertTime[it.obstacleClass] ?: 0) + WARNING_COOLDOWN_MS < nowMs }
            .minByOrNull { it.distanceMeters }

        if (warnable != null) {
            lastAlertTime[warnable.obstacleClass] = nowMs
            commands += VoiceCommand(
                text = warningPhrase(warnable),
                priority = VoiceCommand.Priority.WARNING,
                vibrationPattern = VoiceCommand.VibrationPattern.SHORT
            )
        }

        // ---- اولویت ۴: هدایت مسیر (گردش‌ها و رسیدن به مقصد) ----
        if (route != null) {
            if (route.atDestination) {
                if (nowMs - lastGuidanceTime > 10000) {
                    lastGuidanceTime = nowMs
                    commands += VoiceCommand(
                        text = "به مقصد رسیدی!",
                        priority = VoiceCommand.Priority.INFO,
                        vibrationPattern = VoiceCommand.VibrationPattern.TRIPLE
                    )
                }
            } else if (route.upcomingWarning != null && nowMs - lastGuidanceTime > 4000) {
                lastGuidanceTime = nowMs
                commands += VoiceCommand(
                    text = route.upcomingWarning,
                    priority = VoiceCommand.Priority.WARNING,
                    vibrationPattern = VoiceCommand.VibrationPattern.SHORT
                )
            } else if (nowMs - lastGuidanceTime > 6000) {
                // هدایت جهت پیوسته
                val dirText = directionPhrase(route)
                if (dirText != null) {
                    lastGuidanceTime = nowMs
                    commands += VoiceCommand(
                        text = dirText,
                        priority = VoiceCommand.Priority.GUIDANCE,
                        vibrationPattern = VoiceCommand.VibrationPattern.NONE
                    )
                }
            }
        }

        // ---- اولویت ۵: اطلاعیه‌های کم‌اولویت (فقط اگر چیزی نگفته باشیم) ----
        if (commands.isEmpty()) {
            val info = obstacles
                .filter { it.obstacleClass.urgency == Urgency.MEDIUM || it.obstacleClass.urgency == Urgency.LOW }
                .filter { it.distanceMeters <= it.obstacleClass.minimumAlertDistanceMeters }
                .filter { (lastAlertTime[it.obstacleClass] ?: 0) + INFO_COOLDOWN_MS < nowMs }
                .minByOrNull { it.distanceMeters }
            if (info != null && nowMs - lastGuidanceTime > 8000) {
                lastAlertTime[info.obstacleClass] = nowMs
                commands += VoiceCommand(
                    text = infoPhrase(info),
                    priority = VoiceCommand.Priority.INFO,
                    vibrationPattern = VoiceCommand.VibrationPattern.NONE,
                    speakBargeIn = false
                )
            }
        }

        return commands
    }

    private fun isWithinDangerZone(obs: ObstacleSituation): Boolean {
        val threshold = when (obs.obstacleClass) {
            ObstacleClass.CAR, ObstacleClass.TRUCK, ObstacleClass.BUS -> {
                // خودرو متحرک با سرعت، زودتر هشدار بده
                if (obs.isMoving && obs.speedKmh > 5f) 15f else 6f
            }
            ObstacleClass.MOTORCYCLE -> if (obs.isMoving) 12f else 4f
            ObstacleClass.STAIRS -> 4f
            ObstacleClass.POTHOLE -> 3.5f
            ObstacleClass.TRAFFIC_LIGHT, ObstacleClass.STOP_SIGN -> 4f
            else -> 3f
        }
        return obs.distanceMeters <= threshold
    }

    private fun dangerPhrase(o: ObstacleSituation): String {
        val dir = sectorPhrase(o.sector)
        val moving = if (o.isMoving) " در حال نزدیک شدن" else ""
        return when (o.obstacleClass) {
            ObstacleClass.CAR, ObstacleClass.TRUCK, ObstacleClass.BUS -> {
                "توقف کن! خودرو$moving $dir، ${distPhrase(o.distanceMeters)}."
            }
            ObstacleClass.MOTORCYCLE -> "احتیاط! موتور$moving $dir، ${distPhrase(o.distanceMeters)}."
            ObstacleClass.STAIRS -> "پله! ${distPhrase(o.distanceMeters)} جلو."
            ObstacleClass.POTHOLE -> "چاله$dir! به آرامی دور بزن."
            ObstacleClass.TRAFFIC_LIGHT -> "چراغ راهنمایی، توقف کن."
            ObstacleClass.STOP_SIGN -> "تقاطع، توقف."
            else -> "${o.obstacleClass.labelFa}$dir، توقف!"
        }
    }

    private fun warningPhrase(o: ObstacleSituation): String {
        val dir = sectorPhrase(o.sector)
        return when (o.obstacleClass) {
            ObstacleClass.POLE -> "تیر چراغ برق$dir، ${distPhrase(o.distanceMeters)}."
            ObstacleClass.CURB -> "جدول$dir."
            ObstacleClass.FIRE_HYDRANT, ObstacleClass.BENCH -> "مانع$dir، کمی دور شو."
            ObstacleClass.MOTORCYCLE -> "موتور پارک شده$dir، ${distPhrase(o.distanceMeters)}."
            else -> "${o.obstacleClass.labelFa}$dir، ${distPhrase(o.distanceMeters)}."
        }
    }

    private fun infoPhrase(o: ObstacleSituation): String {
        val dir = sectorPhrase(o.sector)
        return "${o.obstacleClass.labelFa} $dir، ${distPhrase(o.distanceMeters)}."
    }

    private fun directionPhrase(r: RouteState): String? {
        val err = r.lateralErrorMeters
        val turn = r.nextTurnDirection
        val distTurn = r.distanceToNextTurnMeters
        val correction = when {
            err > 1.0f -> "کمی به چپ برو."
            err > 0.4f -> "کمی متمایل به چپ."
            err < -1.0f -> "کمی به راست برو."
            err < -0.4f -> "کمی متمایل به راست."
            else -> null
        }
        if (correction != null) return correction
        if (distTurn in 1f..10f) {
            val dirWord = when (turn) {
                RouteState.TurnDirection.LEFT -> "به چپ بپیچ"
                RouteState.TurnDirection.SLIGHT_LEFT -> "کمی به چپ"
                RouteState.TurnDirection.RIGHT -> "به راست بپیچ"
                RouteState.TurnDirection.SLIGHT_RIGHT -> "کمی به راست"
                RouteState.TurnDirection.U_TURN -> "دور بزن"
                RouteState.TurnDirection.STRAIGHT -> "مستقیم ادامه بده"
            }
            return "در ${distTurn.roundToInt()} متر، $dirWord."
        }
        return null // همه چیز خوب، نیازی به حرف زدن نیست
    }

    private fun sectorPhrase(s: Detection.Sector): String = when (s) {
        Detection.Sector.LEFT -> "سمت چپ"
        Detection.Sector.CENTER -> "در جلو"
        Detection.Sector.RIGHT -> "سمت راست"
    }

    private fun distPhrase(m: Float): String = when {
        m < 1.5f -> "یک قدم"
        m < 3f -> "${m.roundToInt()} قدم"
        else -> "${m.roundToInt()} متر"
    }

    companion object {
        private const val DANGER_COOLDOWN_MS = 2000L
        private const val WARNING_COOLDOWN_MS = 3500L
        private const val INFO_COOLDOWN_MS = 6000L
        private const val OFFROUTE_COOLDOWN_MS = 5000L
    }
}
