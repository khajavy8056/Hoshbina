package ir.hoshbina.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import ir.hoshbina.HoshbinaApp
import ir.hoshbina.R
import ir.hoshbina.ai.FrameAnalyzer
import ir.hoshbina.ai.YoloObstacleDetector
import ir.hoshbina.camera.HoshbinaCameraManager
import ir.hoshbina.ai.toBitmap
import ir.hoshbina.navigation.NavigationService
import ir.hoshbina.route_recorder.RouteRecorder
import ir.hoshbina.sensors.HeadingTracker
import ir.hoshbina.sensors.LocationTracker
import ir.hoshbina.voice.HapticAlertManager
import ir.hoshbina.voice.PersianVoiceManager
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * صفحه اصلی هوش‌بینا.
 *
 * جریان:
 *   ۱. اپ باز می‌شود → "در حال تشخیص مکان"
 *   ۲. بعد از چند فریم → مکان اعلام می‌شود ("خانه، دقت ۹۷٪")
 *   ۳. منتظر می‌ماند کاربر مقصد را بگوید (دکمه میکروفن/دکمه بزرگ)
 *   ۴. مقصد را با صدا دریافت و تأیید می‌کند
 *   ۵. هدایت شروع می‌شود
 *   ۶. در هر لحظه می‌تواند اسکن مسیر جدید یا ثبت مکان جدید انجام دهد
 */
class MainActivity : AppCompatActivity() {

    private lateinit var voice: PersianVoiceManager
    private lateinit var haptic: HapticAlertManager
    private lateinit var detector: YoloObstacleDetector
    private lateinit var cameraManager: HoshbinaCameraManager
    private lateinit var locationTracker: LocationTracker
    private lateinit var headingTracker: HeadingTracker
    private lateinit var recorder: RouteRecorder
    private lateinit var vm: HomeViewModel

    // Views
    private lateinit var tvGreeting: TextView
    private lateinit var tvCurrentPlace: TextView
    private lateinit var tvStatus: TextView
    private lateinit var progressDetecting: ProgressBar
    private lateinit var previewView: PreviewView
    private lateinit var suggestionsContainer: LinearLayout
    private lateinit var mainButtons: LinearLayout
    private lateinit var btnSpeak: Button
    private lateinit var btnRecord: Button
    private lateinit var btnMarkPlace: Button
    private lateinit var btnSOS: Button

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val matches = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull()
            if (text != null) {
                onUserSpeech(text)
            } else {
                voice.inform("چیزی متوجه نشدم، دوباره بگویید.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val app = application as HoshbinaApp
        voice = app.voiceManager
        haptic = HapticAlertManager(this)
        detector = YoloObstacleDetector(this)
        cameraManager = HoshbinaCameraManager(this)
        locationTracker = LocationTracker(this)
        headingTracker = HeadingTracker(this)
        recorder = RouteRecorder(this, app.database) { null }
        vm = ViewModelProvider(this)[HomeViewModel::class.java]

        bindViews()
        requestPermissions()
    }

    private fun bindViews() {
        tvGreeting = findViewById(R.id.tvGreeting)
        tvCurrentPlace = findViewById(R.id.tvCurrentPlace)
        tvStatus = findViewById(R.id.tvStatus)
        progressDetecting = findViewById(R.id.progressDetecting)
        previewView = findViewById(R.id.previewView)
        suggestionsContainer = findViewById(R.id.suggestionsContainer)
        mainButtons = findViewById(R.id.mainButtons)
        btnSpeak = findViewById(R.id.btnSpeakDestination)
        btnRecord = findViewById(R.id.btnStartRecord)
        btnMarkPlace = findViewById(R.id.btnMarkPlace)
        btnSOS = findViewById(R.id.btnSOS)

        btnSpeak.setOnClickListener { listenForSpeech() }
        btnRecord.setOnClickListener { startRecordingFlow() }
        btnMarkPlace.setOnClickListener { registerCurrentPlace() }
        btnSOS.setOnClickListener { triggerSOS() }

        lifecycleScope.launch {
            vm.state.collectLatest { state -> render(state) }
        }
    }

    private fun render(state: AppState) {
        when (state) {
            is AppState.Booting -> {
                tvCurrentPlace.text = "در حال راه‌اندازی..."
                tvStatus.text = "چند لحظه صبر کنید..."
                progressDetecting.visibility = View.GONE
                btnSpeak.visibility = View.GONE
                suggestionsContainer.visibility = View.GONE
            }
            is AppState.DetectingLocation -> {
                tvCurrentPlace.text = state.bestGuess
                    ?.let { "به احتمال زیاد: $it" }
                    ?: "در حال تشخیص مکان..."
                tvStatus.text = "لطفاً دوربین را رو به جلو بگیرید."
                progressDetecting.visibility = View.VISIBLE
                progressDetecting.progress = (state.progress * 100).toInt()
                previewView.visibility = View.VISIBLE
                btnSpeak.visibility = View.GONE
                suggestionsContainer.visibility = View.GONE
            }
            is AppState.AskDestination -> {
                tvCurrentPlace.text = "📍 مکان: ${state.currentPlace}"
                tvStatus.text = "کجا می‌خواهید بروید؟"
                progressDetecting.visibility = View.GONE
                btnSpeak.visibility = View.VISIBLE
                suggestionsContainer.visibility = View.VISIBLE
                suggestionsContainer.removeAllViews()
                val hint = TextView(this).apply {
                    text = "یا یکی از این مسیرها را لمس کنید:"
                    textSize = 14f; setTextColor(0xFF8b949e.toInt())
                    gravity = android.view.Gravity.CENTER
                }
                suggestionsContainer.addView(hint)
                state.suggestions.take(4).forEach { name ->
                    val b = Button(this).apply {
                        text = "🚶 $name"
                        textSize = 18f
                        setOnClickListener { vm.onDestinationSpoken(name) }
                        setBackgroundColor(0xFF1f6feb.toInt())
                        setTextColor(0xFFFFFFFF.toInt())
                    }
                    val lp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        180
                    ).apply { setMargins(0, 8, 0, 8) }
                    suggestionsContainer.addView(b, lp)
                }
            }
            is AppState.Resolving -> {
                tvStatus.text = "در حال فهمیدن منظورتان..."
                btnSpeak.visibility = View.GONE
            }
            is AppState.Navigating -> {
                tvCurrentPlace.text = "🚶 ${state.currentPlace} → ${state.destination}"
                tvStatus.text = state.nextInstruction + "\n" +
                        state.distanceLeft.toString() + " متر باقی مانده"
                btnSpeak.visibility = View.GONE
                suggestionsContainer.visibility = View.GONE
                progressDetecting.visibility = View.GONE
                // فعال کردن تشخیص موانع
                startObstacleDetection()
            }
            is AppState.Recording -> {
                tvStatus.text = "🔴 در حال اسکن مسیر...";
                previewView.visibility = View.VISIBLE
                btnSpeak.visibility = View.GONE
                suggestionsContainer.visibility = View.GONE
            }
            is AppState.Lost -> {
                tvCurrentPlace.text = "❌ مکان شما شناسایی نشد";
                tvStatus.text = state.message + "\nکمی به اطراف بچرخید یا مسیر جدید اسکن کنید.";
                progressDetecting.visibility = View.GONE
                btnSpeak.visibility = View.GONE
            }
            is AppState.Error -> {
                tvStatus.text = "⚠ خطا: ${state.message}";
            }
        }
    }

    private fun listenForSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voice.inform("تشخیص گفتار در این دستگاه فعال نیست. از دکمه‌های روی صفحه استفاده کنید.")
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "مقصد خود را بگویید")
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "خطا در فعال‌سازی میکروفون", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onUserSpeech(text: String) {
        voice.inform("شنیدم: $text")
        vm.onDestinationSpoken(text)
    }

    private fun startObstacleDetection() {
        previewView.visibility = View.VISIBLE
        val analyzer = FrameAnalyzer(detector, voice, haptic, lifecycleScope)
        cameraManager.startLiveAnalysis(this, analyzer, previewView)
    }

    private fun startRecordingFlow() {
        val input = EditText(this).apply {
            hint = "نام مسیر (مثلاً خانه تا نانوایی)"
            textDirection = View.TEXT_DIRECTION_LOCALE
        }
        AlertDialog.Builder(this)
            .setTitle("اسکن مسیر جدید")
            .setMessage("نام این مسیر چه باشد؟")
            .setView(input)
            .setPositiveButton("شروع") { _, _ ->
                val name = input.text.toString().ifBlank { "مسیر جدید" }
                vm.startRecordingNewRoute(name)
                previewView.visibility = View.VISIBLE
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun registerCurrentPlace() {
        val input = EditText(this).apply {
            hint = "نام این مکان (مثلاً خانه، کلاس)"
            textDirection = View.TEXT_DIRECTION_LOCALE
        }
        AlertDialog.Builder(this)
            .setTitle("ثبت مکان جدید")
            .setMessage("چند ثانیه به اطراف بچرخید تا همه زوایا ثبت شود.")
            .setView(input)
            .setPositiveButton("ثبت") { _, _ ->
                voice.inform("مکان ${input.text} ثبت شد.")
                // TODO: Add place to PlaceGraph and keyframes
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun triggerSOS() {
        haptic.criticalAlert()
        voice.alertCritical("درخواست کمک اضطراری. در حال اطلاع به همراه شما.")
        // TODO: ارسال به backend و مخاطبان
    }

    // ---- Permissions ----
    private fun requestPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val need = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (need.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, need.toTypedArray(), REQ_PERMS)
        } else {
            onReady()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMS && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            onReady()
        } else {
            AlertDialog.Builder(this)
                .setMessage("برای کار کردن هوش‌بینا به همه دسترسی‌ها نیاز داریم")
                .setPositiveButton("تلاش مجدد") { _, _ -> requestPermissions() }
                .setCancelable(false).show()
        }
    }

    private fun onReady() {
        voice.initialize()
        detector.initialize()
        // شروع به گرفتن پیش‌نمایش دوربین برای محلی‌سازی
        cameraManager.startLiveAnalysis(this,
            { imageProxy ->
                val bmp = imageProxy.toBitmap()
                vm.feedCameraFrameForLocalization(bmp)
                imageProxy.close()
            }, previewView)
        // شروع به دنبال کردن سنسورها
        lifecycleScope.launch { locationTracker.locationFlow(1000).collectLatest { /* برای آینده */ } }
        vm.startApp()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (vm.state.value is AppState.Navigating) {
            AlertDialog.Builder(this)
                .setMessage("مسیریابی فعال است. توقف شود؟")
                .setPositiveButton("توقف") { _, _ ->
                    NavigationService.stop(this)
                    vm.stopNavigation()
                }
                .setNegativeButton("ادامه", null)
                .show()
        } else super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraManager.shutdown()
        detector.close()
    }

    companion object {
        private const val REQ_PERMS = 42
    }
}
