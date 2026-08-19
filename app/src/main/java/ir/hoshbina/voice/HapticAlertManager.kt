package ir.hoshbina.voice

import android.content.Context
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat

/**
 * مدیریت لرزش (Haptic Feedback).
 * برای هشدارهای فوری که نباید منتظر TTS بمانند.
 */
class HapticAlertManager(context: Context) {

    private val appContext = context.applicationContext
    private val vibrator: Vibrator by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    /** لرزش کوتاه برای هشدار نزدیک بودن مانع */
    fun shortBuzz() {
        vibrator.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    /** لرزش قوی برای هشدار خطر جدی */
    fun criticalAlert() {
        // الگو: wait 0ms, buzz 200, wait 100, buzz 300, wait 100, buzz 500
        val timings = longArrayOf(0, 200, 100, 300, 100, 500)
        val amplitudes = intArrayOf(0, 200, 0, 255, 0, 255)
        vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
    }

    /** دو لرزش پشت سر هم برای انحراف از مسیر */
    fun offRoute() {
        val timings = longArrayOf(0, 150, 100, 150)
        val amps = intArrayOf(0, 180, 0, 180)
        vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
    }

    /**
     * لرزش تفاضلی چپ/راست برای هدایت پیوسته.
     * در MVP فقط یک ویبراتور داریم، پس بر اساس سمت قوی‌تر، الگو و قدرت تغییر می‌کند.
     * بعداً با دو موتور ویبره در دسته واکر (چپ/راست) این به سیگنال مجزا برای هر موتور تبدیل می‌شود.
     */
    fun differential(leftStrength: Float, rightStrength: Float) {
        val l = leftStrength.coerceIn(0f, 1f)
        val r = rightStrength.coerceIn(0f, 1f)
        if (l < 0.05f && r < 0.05f) {
            vibrator.cancel()
            return
        }
        val durMs = (80 + (maxOf(l, r) * 120)).toLong()
        val amp = (50 + maxOf(l, r) * 200).toInt().coerceIn(30, 255)
        vibrator.vibrate(VibrationEffect.createOneShot(durMs, amp))
    }

    fun cancel() {
        vibrator.cancel()
    }
}
