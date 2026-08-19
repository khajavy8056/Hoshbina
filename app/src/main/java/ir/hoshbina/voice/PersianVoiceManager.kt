package ir.hoshbina.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.LinkedList
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * مدیریت پخش صدای فارسی روی دستگاه.
 *
 * - از TTS پیش‌فرض سیستم استفاده می‌کند (بیشتر گوشی‌ها صدای فارسی دارند).
 * - صف پیام‌ها دارد تا پیام‌ها روی هم نیفتند.
 * - اولویت‌بندی پیام‌ها (CRITICAL اول بالایی دارد).
 */
class PersianVoiceManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var initialized = false
    private var initFailed = false

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null

    // صف پیام‌ها
    private val queue = LinkedList<VoiceMessage>()
    private var speaking = false

    data class VoiceMessage(
        val text: String,
        val priority: Priority = Priority.NORMAL,
        val flushQueue: Boolean = false,
        val id: String = ""
    )

    enum class Priority {
        INFO, NORMAL, ALERT, CRITICAL
    }

    fun initialize() {
        if (initialized || initFailed) return
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val t = tts ?: return@TextToSpeech
                // تلاش برای ست کردن زبان فارسی
                val locales = t.availableLanguages ?: emptySet()
                val persianLocale =
                    locales.firstOrNull { it.language == "fa" } ?: Locale("fa", "IR")
                val result = t.setLanguage(persianLocale)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    // fallback به انگلیسی
                    Log.w(TAG, "Persian TTS not available, falling back to English")
                    t.setLanguage(Locale.US)
                }
                t.setSpeechRate(0.95f)
                t.setPitch(1.0f)
                t.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        synchronized(this@PersianVoiceManager) {
                            speaking = false
                            playNext()
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        synchronized(this@PersianVoiceManager) {
                            speaking = false
                            playNext()
                        }
                    }
                })
                initialized = true
                Log.i(TAG, "TTS initialized successfully")
            } else {
                initFailed = true
                Log.e(TAG, "TTS init failed with status $status")
            }
        }
    }

    /**
     * صحبت کردن. پیام به صف اضافه می‌شود.
     * @param flushQueue اگر true باشد، همه پیام‌های در صف لغو و این پیام فوراً پخش می‌شود (برای هشدارهای بحرانی)
     */
    fun speak(text: String, priority: Priority = Priority.NORMAL, flushQueue: Boolean = false) {
        if (!initialized) initialize()
        val msg = VoiceMessage(text, priority, flushQueue)
        synchronized(this) {
            if (flushQueue) {
                queue.clear()
                tts?.stop()
                speaking = false
            }
            // وارد کردن بر اساس اولویت
            var inserted = false
            val iter = queue.listIterator()
            while (iter.hasNext()) {
                if (iter.next().priority.ordinal < priority.ordinal) {
                    iter.previous()
                    iter.add(msg)
                    inserted = true
                    break
                }
            }
            if (!inserted) queue.addLast(msg)
            if (!speaking) playNext()
        }
    }

    fun alertCritical(text: String) = speak(text, Priority.CRITICAL, flushQueue = true)
    fun alert(text: String) = speak(text, Priority.ALERT)
    fun inform(text: String) = speak(text, Priority.INFO)
    fun say(text: String) = speak(text, Priority.NORMAL)

    private fun playNext() {
        val msg = synchronized(this) {
            if (queue.isEmpty()) { abandonAudioFocus(); return }
            queue.pollFirst()!!
        }
        requestAudioFocus()
        speaking = true
        val utteranceId = "hoshbina_${System.currentTimeMillis()}"
        val result = tts?.speak(msg.text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            Log.e(TAG, "TTS speak error")
            speaking = false
            playNext()
        }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener { /* handle focus changes */ }
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null, AudioManager.STREAM_NOTIFICATION,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    fun stop() {
        synchronized(this) {
            queue.clear()
            tts?.stop()
            speaking = false
            abandonAudioFocus()
        }
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        initialized = false
    }

    companion object {
        private const val TAG = "PersianVoiceManager"
    }
}
