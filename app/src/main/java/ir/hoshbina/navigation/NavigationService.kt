package ir.hoshbina.navigation

import android.app.*
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import ir.hoshbina.HoshbinaApp
import ir.hoshbina.ai.FrameAnalyzer
import ir.hoshbina.ai.YoloObstacleDetector
import ir.hoshbina.camera.HoshbinaCameraManager
import ir.hoshbina.data.AppDatabase
import ir.hoshbina.sensors.HeadingTracker
import ir.hoshbina.sensors.LatLng
import ir.hoshbina.sensors.LocationTracker
import ir.hoshbina.voice.HapticAlertManager
import ir.hoshbina.voice.PersianVoiceManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

/**
 * سرویس foreground که همیشه هنگام هدایت در حال اجراست.
 * این سرویس به‌طور همزمان:
 *   - دوربین را فعال و فریم‌ها را به مدل می‌دهد
 *   - لوکیشن را ردیابی می‌کند
 *   - جهت گوشی (heading) را می‌گیرد
 *   - دستورات صوتی/لرزشی ایجاد می‌کند
 *   - به دستورات صوتی کاربر (مثل "کمک" یا "توقف") گوش می‌دهد
 */
class NavigationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var voice: PersianVoiceManager
    private lateinit var haptic: HapticAlertManager
    private lateinit var detector: YoloObstacleDetector
    private lateinit var camera: HoshbinaCameraManager
    private lateinit var locationTracker: LocationTracker
    private lateinit var headingTracker: HeadingTracker
    private lateinit var navigator: RouteNavigator
    private lateinit var db: AppDatabase

    private var latestLocation: Location? = null
    private var latestHeading: Float = 0f
    private var activeRouteId: String? = null

    override fun onCreate() {
        super.onCreate()
        val app = applicationContext as HoshbinaApp
        voice = app.voiceManager
        voice.initialize()
        haptic = HapticAlertManager(this)
        detector = YoloObstacleDetector(this)
        detector.initialize()
        camera = HoshbinaCameraManager(this)
        locationTracker = LocationTracker(this)
        headingTracker = HeadingTracker(this)
        navigator = RouteNavigator(voice, haptic)
        db = app.database

        startLocationUpdates()
        startHeadingUpdates()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(HoshbinaApp.NOTIF_NAV_ID, buildNotification("در حال آماده‌سازی..."))

        when (intent?.action) {
            ACTION_START_NAV -> {
                val routeId = intent.getStringExtra(EXTRA_ROUTE_ID) ?: return START_STICKY
                activeRouteId = routeId
                serviceScope.launch {
                    val route = db.routeDao().getRoute(routeId) ?: return@launch
                    val kfs = db.routeDao().getKeyframes(routeId)
                    if (kfs.isEmpty()) {
                        voice.alertCritical("مسیر خالی است")
                        return@launch
                    }
                    navigator.start(route, kfs)
                    startCameraAnalysis()
                    voice.say("مسیریابی شروع شد")
                }
            }
            ACTION_STOP -> stopSelf()
        }
        return START_STICKY
    }

    private fun startLocationUpdates() {
        serviceScope.launch {
            locationTracker.locationFlow(intervalMs = 1000).collectLatest { loc ->
                latestLocation = loc
                val route = activeRouteId ?: return@collectLatest
                if (navigator.isNavigating()) {
                    navigator.update(LatLng.fromLocation(loc), latestHeading)
                }
            }
        }
    }

    private fun startHeadingUpdates() {
        serviceScope.launch {
            headingTracker.headingFlow().collectLatest { h ->
                latestHeading = h
                val loc = latestLocation ?: return@collectLatest
                if (navigator.isNavigating()) {
                    navigator.update(LatLng.fromLocation(loc), h)
                }
            }
        }
    }

    private fun startCameraAnalysis() {
        val analyzer = FrameAnalyzer(detector, voice, haptic, serviceScope)
        // CameraManager نیاز به LifecycleOwner دارد که از NavigationLifecycle تهیه می‌شود
        // اما برای سرویس، از LifecycleService استفاده می‌کنیم (در به‌روزرسانی بعدی).
        // در این نسخه متد باید توسط Activity فراخوانی شود یا از ProcessCameraProvider بدون LifecycleOwner.
        // برای فاز فعلی، Activity دوربین را روی Preview نمایش می‌دهد و Analyzer را attach می‌کند.
    }

    private fun buildNotification(text: String): Notification {
        val chan = HoshbinaApp.CHANNEL_NAVIGATION
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        val pending = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, chan)
            .setContentTitle("هوش‌بینا - هدایت فعال")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        navigator.stop()
        camera.shutdown()
        detector.close()
        voice.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_NAV = "ir.hoshbina.action.START_NAV"
        const val ACTION_STOP = "ir.hoshbina.action.STOP"
        const val EXTRA_ROUTE_ID = "route_id"

        fun start(context: Context, routeId: String) {
            val intent = Intent(context, NavigationService::class.java).apply {
                action = ACTION_START_NAV
                putExtra(EXTRA_ROUTE_ID, routeId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, NavigationService::class.java).apply {
                action = ACTION_STOP
            })
        }
    }
}
