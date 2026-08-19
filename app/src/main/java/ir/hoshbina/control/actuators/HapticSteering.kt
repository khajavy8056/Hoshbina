package ir.hoshbina.control.actuators

/**
 * خروجی هاپتیک برای لرزش‌های تفاضلی چپ/راست (موتورهای ویبره در دسته واکر/موبایل).
 */
data class HapticCommand(
    val leftStrength: Float,   // 0..1
    val rightStrength: Float,  // 0..1
    val pattern: String,       // "CENTER","LEFT_SOFT","LEFT_HARD","RIGHT_SOFT","RIGHT_HARD","CONTINUOUS","STOP"
    val vibrationPattern: LongArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HapticCommand) return false
        return pattern == other.pattern &&
                leftStrength == other.leftStrength &&
                rightStrength == other.rightStrength &&
                vibrationPattern.contentEquals(other.vibrationPattern)
    }
    override fun hashCode(): Int {
        var result = leftStrength.hashCode()
        result = 31 * result + rightStrength.hashCode()
        result = 31 * result + pattern.hashCode()
        result = 31 * result + vibrationPattern.contentHashCode()
        return result
    }
}

fun steeringToHaptic(steerDeg: Double, caution: Int): HapticCommand {
    val absS = kotlin.math.abs(steerDeg)
    return when {
        caution >= 2 -> HapticCommand(
            1f, 1f, "CONTINUOUS",
            longArrayOf(0, 300, 100, 300) // تکرار SOS مانند
        )
        absS < 3.0 -> HapticCommand(0f, 0f, "CENTER", longArrayOf(0, 30))
        steerDeg > 0 -> { // چپ
            val strength = if (absS < 10) 0.3f else 0.8f
            val pat = if (absS < 10) "LEFT_SOFT" else "LEFT_HARD"
            HapticCommand(
                strength, 0f, pat,
                longArrayOf(0, (100 + absS.toInt()*5).toLong(), 80)
            )
        }
        else -> { // راست
            val strength = if (absS < 10) 0.3f else 0.8f
            val pat = if (absS < 10) "RIGHT_SOFT" else "RIGHT_HARD"
            HapticCommand(
                0f, strength, pat,
                longArrayOf(0, (100 + absS.toInt()*5).toLong(), 80)
            )
        }
    }
}
