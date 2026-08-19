package ir.hoshbina.narrator

import ir.hoshbina.ai.Detection
import ir.hoshbina.ai.ObstacleClass
import ir.hoshbina.ai.ObstacleClass.Urgency

/**
 * توصیف یک مانع با تمام اطلاعات مورد نیاز برای تولید جمله
 */
data class ObstacleSituation(
    val obstacleClass: ObstacleClass,
    val distanceMeters: Float,
    val sector: Detection.Sector,
    val isMoving: Boolean,
    val speedKmh: Float,
    val confidence: Float
)

/**
 * وضعیت مسیریابی نسبت به مسیر از پیش ضبط‌شده
 */
data class RouteState(
    val onRoute: Boolean,
    val lateralErrorMeters: Float, // انحراف افقی از خط میانی (مثبت = راست، منفی = چپ)
    val distanceToNextTurnMeters: Float,
    val nextTurnDirection: TurnDirection,
    val upcomingWarning: String?, // هشدار از پیش ضبط‌شده در نقشه (مثلاً «چاله در ۵ متر»)
    val atDestination: Boolean,
    val atCrosswalk: Boolean,
    val pedestrianLight: PedestrianLight?
) {
    enum class TurnDirection { LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, STRAIGHT, U_TURN }
    enum class PedestrianLight { RED, GREEN, UNKNOWN }
}

/**
 * دستور صوتی نهایی برای کاربر
 */
data class VoiceCommand(
    val text: String,
    val priority: Priority,
    val vibrationPattern: VibrationPattern,
    val speakBargeIn: Boolean = true // اگر true بود، صحبت فعلی را قطع کن
) {
    enum class Priority { INFO, GUIDANCE, WARNING, DANGER }
    enum class VibrationPattern { NONE, SHORT, DOUBLE, TRIPLE, CONTINUOUS }
}
