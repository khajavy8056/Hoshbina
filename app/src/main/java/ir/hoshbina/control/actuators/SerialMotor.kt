package ir.hoshbina.control.actuators

import kotlin.math.abs

data class MotorCommand(
    var leftRpm: Double = 0.0,
    var rightRpm: Double = 0.0,
    var stop: Boolean = false,
)

/**
 * تبدیل سرعت خطی و فرمان (درجه) به RPM چپ/راست برای کیت چرخ‌دار تفاضلی.
 * فرمول ساده دیفرانسیل: ω = v/L * tan(δ)
 */
fun steerToDiffDrive(targetSpeed: Double, steerDeg: Double, wheelbase: Double = 0.45, wheelRadius: Double = 0.1): MotorCommand {
    if (targetSpeed <= 0.05) return MotorCommand(0.0, 0.0, true)
    val delta = Math.toRadians(steerDeg)
    // wheel speeds (m/s)
    val v = targetSpeed
    val d = wheelbase / 2.0
    val omega = (v / wheelbase) * kotlin.math.tan(delta)
    val vLeft = v - omega * d
    val vRight = v + omega * d
    // rpm
    val toRpm = 60.0 / (2.0 * Math.PI * wheelRadius)
    return MotorCommand(
        leftRpm = vLeft * toRpm,
        rightRpm = vRight * toRpm,
        stop = false,
    )
}

fun formatSerialCmd(cmd: MotorCommand): String {
    return if (cmd.stop) {
        "STOP\n"
    } else {
        "MOT L=%.2f R=%.2f\n".format(cmd.leftRpm, cmd.rightRpm)
    }
}
