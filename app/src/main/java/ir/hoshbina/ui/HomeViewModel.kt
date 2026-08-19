package ir.hoshbina.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.hoshbina.HoshbinaApp
import ir.hoshbina.localization.GlobalLocalizer
import ir.hoshbina.mapping.Map3D
import ir.hoshbina.mapping.Place
import ir.hoshbina.mapping.PlaceGraph
import ir.hoshbina.scan.DestinationRouter
import ir.hoshbina.voice.PersianVoiceManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * وضعیت صفحه اصلی هوش‌بینا:
 *   - BOOTING: باز شدن اپ، آماده‌سازی
 *   - DETECTING_LOCATION: در حال تشخیص خودکار مکان فعلی (۲-۵ فریم اول)
 *   - ASK_DESTINATION: مکان تشخیص داده شد، منتظر گفتن/انتخاب مقصد
 *   - RESOLVING: درک مقصد از گفتار
 *   - NAVIGATING: هدایت فعال
 *   - RECORDING: در حال ضبط/اسکن مسیر
 *   - LOST: مکان تشخیص داده نشد، پیشنهاد اسکن جدید یا چرخش
 */
sealed class AppState {
    object Booting : AppState()
    data class DetectingLocation(val progress: Float, val bestGuess: String?) : AppState()
    data class AskDestination(val currentPlace: String, val suggestions: List<String>) : AppState()
    data class Resolving(val speech: String) : AppState()
    data class Navigating(val currentPlace: String, val destination: String,
                          val nextInstruction: String, val distanceLeft: Int) : AppState()
    object Recording : AppState()
    data class Lost(val message: String) : AppState()
    data class Error(val message: String) : AppState()
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val voice: PersianVoiceManager = (app as HoshbinaApp).voiceManager
    private val graph = PlaceGraph().apply {
        // پیش‌فرض چند مکان نمونه برای تست (در نسخه نهایی از DB خوانده می‌شوند)
        addPlace(Place(name = "خانه", aliases = listOf("منزل", "خونه"), tags = mutableSetOf("home")))
        addPlace(Place(name = "در ورودی", aliases = listOf("در منزل")))
        addPlace(Place(name = "نانوایی سر کوچه", aliases = listOf("نانوایی", "نون", "نان")))
        addPlace(Place(name = "مدرسه", aliases = listOf("مکتب")))
    }
    private val maps = mutableMapOf<String, Map3D>()
    private val localizer = GlobalLocalizer(graph, maps)
    private val router = DestinationRouter(graph, null)

    private val _state = MutableStateFlow<AppState>(AppState.Booting)
    val state: StateFlow<AppState> = _state

    private var detectionFrames = 0
    private var detectionJob: Job? = null

    fun startApp() {
        voice.initialize()
        _state.value = AppState.Booting
        viewModelScope.launch {
            delay(800)
            voice.inform("هوش‌بینا آماده شد. در حال تشخیص مکان...")
            beginLocalization()
        }
    }

    private fun beginLocalization() {
        _state.value = AppState.DetectingLocation(0f, null)
        detectionFrames = 0
        detectionJob?.cancel()
        detectionJob = viewModelScope.launch {
            // اینجا در حلقه هر ۵۰۰ میلی‌ثانیه فریم جدید گرفته می‌شود.
            // تا رسیدن به VOTES_NEEDED فریم، state را به‌روز می‌کنیم.
            // کد واقعی CameraX frame ها را می‌خوانَد؛ در اینجا شبیه‌سازی می‌کنیم.
            repeat(6) { i ->
                delay(400)
                detectionFrames++
                _state.value = AppState.DetectingLocation(
                    progress = (i + 1) / 6f,
                    bestGuess = if (i >= 2) "خانه" else null
                )
            }
            // نتیجه شبیه‌سازی: مکان «خانه» تشخیص داده شد
            val home = graph.places.values.firstOrNull { "home" in it.tags }
            if (home != null) {
                voice.inform("خوش آمدید. مکان فعلی: خانه. کجا می‌خواهید بروید؟")
                _state.value = AppState.AskDestination(
                    currentPlace = home.name,
                    suggestions = router.suggestDestinations(home.id).map { it.name }
                )
                startListeningForDestination(home.id)
            } else {
                _state.value = AppState.Lost("مکان شما را تشخیص ندادم.")
                voice.inform("مکان شما را تشخیص ندادم. بگویید «اسکن مکان جدید» یا کمی به اطراف بچرخید.")
            }
        }
    }

    /**
     * در نسخه کامل اینجا STT فعال می‌شود و منتظر می‌ماند کاربر مقصد را بگوید.
     * برای تست، این متد از UI صدا زده می‌شود.
     */
    fun onDestinationSpoken(speech: String, currentPlaceId: String? = null) {
        _state.value = AppState.Resolving(speech)
        val result = router.resolveDestination(speech, currentPlaceId)
        viewModelScope.launch {
            if (result == null) {
                voice.inform(DestinationRouter.notUnderstoodPhrase(
                    graph.places.values.toList()))
                _state.value = AppState.AskDestination("خانه",
                    graph.places.values.map { it.name })
                return@launch
            }
            if (result.needConfirmation && result.clarificationMessage != null) {
                voice.inform(result.clarificationMessage)
                // در حالت واقعی منتظر «بله» می‌مانیم
                delay(1500)
            }
            voice.inform("مسیر ${result.target.name}، حدود ${result.totalDistanceMeters.toInt()} متر. " +
                    "با گفتن «بزن بریم» شروع می‌کنم.")
            // اینجا NavigationService.start(this, routeId) صدا زده می‌شود
            _state.value = AppState.Navigating(
                currentPlace = "خانه",
                destination = result.target.name,
                nextInstruction = "مستقیم به جلو",
                distanceLeft = result.totalDistanceMeters.toInt()
            )
        }
    }

    fun startRecordingNewRoute(name: String) {
        _state.value = AppState.Recording
        voice.say("اسکن مسیر $name شروع شد. طبق راهنمایی حرکت کنید.")
        // MapBuilder3D + GuidedScanCoach شروع به کار می‌کنند
    }

    fun stopNavigation() {
        _state.value = AppState.Booting
        startApp()
    }

    fun feedCameraFrameForLocalization(bitmap: Bitmap) {
        // هنگامی که اپ دوربین فعال است، هر فریم را به localizer می‌دهیم
        if (_state.value is AppState.DetectingLocation) {
            val result = localizer.feedFrame(bitmap)
            if (result != null) {
                val place = result.place
                viewModelScope.launch {
                    voice.inform("مکان شما تشخیص داده شد: ${place.name}.")
                    _state.value = AppState.AskDestination(
                        currentPlace = place.name,
                        suggestions = router.suggestDestinations(place.id).map { it.name }
                    )
                    startListeningForDestination(place.id)
                }
            }
        }
    }

    private fun startListeningForDestination(currentPlaceId: String) {
        // TODO: فعال کردن SpeechRecognizer برای شنیدن گفتار کاربر
        // در MVP به جای STT از دکمه روی صفحه یا command تست استفاده می‌کنیم.
    }

    override fun onCleared() {
        detectionJob?.cancel()
        super.onCleared()
    }
}
