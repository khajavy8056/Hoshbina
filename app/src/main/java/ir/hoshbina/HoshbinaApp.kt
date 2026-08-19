package ir.hoshbina

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import ir.hoshbina.data.AppDatabase
import ir.hoshbina.voice.PersianVoiceManager

/**
 * کلاس اصلی اپلیکیشن هوش‌بینا.
 * سرویس‌های سراسری مثل TTS و پایگاه‌داده اینجا مقداردهی اولیه می‌شوند.
 */
class HoshbinaApp : Application() {

    lateinit var voiceManager: PersianVoiceManager
        private set

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        voiceManager = PersianVoiceManager(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val navChannel = NotificationChannel(
            CHANNEL_NAVIGATION,
            "راهنمای مسیریابی",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "اعلان سرویس هدایت در حین حرکت"
        }
        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "هشدارهای خطر",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "هشدار موانع خطرناک (خودرو، پله، چاله)"
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(navChannel)
        nm.createNotificationChannel(alertChannel)
    }

    companion object {
        lateinit var instance: HoshbinaApp
            private set

        const val CHANNEL_NAVIGATION = "hoshbina_navigation"
        const val CHANNEL_ALERTS = "hoshbina_alerts"
        const val NOTIF_NAV_ID = 1001
        const val NOTIF_RECORD_ID = 1002
    }
}
