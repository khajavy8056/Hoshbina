package ir.hoshbina.route_recorder

import android.content.Context
import android.graphics.Bitmap
import android.location.Location
import android.util.Log
import ir.hoshbina.data.*
import ir.hoshbina.sensors.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.LinkedList

/**
 * ضبط‌کننده مسیر توسط فرد بینا.
 *
 * طرز کار:
 *  1. کاربر (فرد بینا) startRecording(name) می‌زند.
 *  2. همان‌طور که در مسیر راه می‌رود، سیستم به‌طور منظم (هر ۵ متر یا هر ۱۰ درجه تغییر جهت)
 *     یک Keyframe ثبت می‌کند شامل: موقعیت GPS، جهت حرکت، تصویر thumbnail.
 *  3. کاربر می‌تواند در نقاط مهم (گردش، پله، تقاطع) به‌صورت دستی علامت بزند
 *     و دستور صوتی ضبط کند.
 *  4. در پایان، stopRecording() صدا زده می‌شود و همه چیز در Room DB ذخیره می‌گردد.
 */
class RouteRecorder(
    private val context: Context,
    private val db: AppDatabase,
    /** provider برای گرفتن آخرین موقعیت. اگر null باشد از GPS مستقیم استفاده می‌کند. */
    private val locationProvider: (suspend () -> Location?)? = null
) {
    private var currentRoute: Route? = null
    private val keyframes = LinkedList<Keyframe>()
    private var seq = 0
    private var lastLocation: LatLng? = null
    private var lastBearing: Float = 0f
    private var recordingJob: Job? = null
    private var recording = false

    private val keyframesDir: File by lazy {
        File(context.filesDir, "keyframes").also { it.mkdirs() }
    }

    fun startRecording(routeName: String, description: String = "", recordedBy: String = "caregiver") {
        currentRoute = Route(
            name = routeName,
            description = description,
            recordedBy = recordedBy
        )
        keyframes.clear()
        seq = 0
        lastLocation = null
        lastBearing = 0f
        recording = true
        Log.i(TAG, "Recording started: $routeName")
    }

    /**
     * هر بار که فریم + لوکیشن در دسترس است این متد فراخوانی می‌شود.
     * در صورت گذر از فاصله یا تغییر جهت کافی، keyframe جدید ساخته می‌شود.
     */
    fun onSample(loc: Location, bearing: Float, frame: Bitmap?) {
        if (!recording || currentRoute == null) return
        val ll = LatLng.fromLocation(loc)
        val prev = lastLocation
        val dist = if (prev != null) distance(prev, ll) else 100f

        val bearingChange = Math.abs(((bearing - lastBearing + 540) % 360) - 180)

        // هر ۵ متر یا هر ۱۵ درجه تغییر جهت، keyframe بزن
        val shouldAdd = prev == null || dist >= 5f || bearingChange >= 15f

        if (!shouldAdd) return

        // ذخیره thumbnail
        val imagePath = if (frame != null) {
            val file = File(keyframesDir, "${currentRoute!!.id}_kf_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out ->
                frame.compress(Bitmap.CompressFormat.JPEG, 70, out)
            }
            file.absolutePath
        } else null

        val type = when {
            prev == null -> KeyframeType.START
            bearingChange > 30f && bearing > lastBearing -> KeyframeType.TURN_RIGHT
            bearingChange > 30f -> KeyframeType.TURN_LEFT
            else -> KeyframeType.WAYPOINT
        }

        val distanceToPrev = if (prev != null) distance(prev, ll) else 0f

        keyframes.add(
            Keyframe(
                routeId = currentRoute!!.id,
                sequence = seq++,
                lat = ll.lat,
                lng = ll.lng,
                expectedHeading = bearing,
                type = type,
                voiceInstruction = "",
                imagePath = imagePath,
                distanceToNext = 0f // هنگام توقف تنظیم می‌شود
            )
        )
        lastLocation = ll
        lastBearing = bearing
    }

    /** علامت‌گذاری نقطه خاص (به‌صورت دستی توسط ضبط‌کننده) */
    fun markPoint(type: KeyframeType, instruction: String, loc: Location, bearing: Float, frame: Bitmap?) {
        if (!recording || currentRoute == null) return
        val ll = LatLng.fromLocation(loc)
        val imagePath = if (frame != null) {
            val file = File(keyframesDir, "${currentRoute!!.id}_mark_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out ->
                frame.compress(Bitmap.CompressFormat.JPEG, 75, out)
            }
            file.absolutePath
        } else null
        keyframes.add(
            Keyframe(
                routeId = currentRoute!!.id,
                sequence = seq++,
                lat = ll.lat,
                lng = ll.lng,
                expectedHeading = bearing,
                type = type,
                voiceInstruction = instruction,
                imagePath = imagePath,
            )
        )
    }

    /** اتمام ضبط و ذخیره در پایگاه داده */
    suspend fun stopRecording(): Route? {
        recording = false
        val route = currentRoute ?: return null
        if (keyframes.isEmpty()) {
            currentRoute = null
            return null
        }

        // تنظیم فاصله‌ها بین keyframes و علامت پایان
        val finalKfs = keyframes.toList()
        for (i in 0 until finalKfs.size - 1) {
            val a = LatLng(finalKfs[i].lat, finalKfs[i].lng)
            val b = LatLng(finalKfs[i + 1].lat, finalKfs[i + 1].lng)
            finalKfs[i] = finalKfs[i].copy(distanceToNext = distance(a, b))
        }
        // تغییر آخرین keyframe به DESTINATION اگر نبود
        val lastIdx = finalKfs.lastIndex
        finalKfs[lastIdx] = finalKfs[lastIdx].copy(type = KeyframeType.DESTINATION)

        // محاسبه طول کل
        val total = finalKfs.sumOf { it.distanceToNext.toDouble() }.toFloat()

        val finalRoute = route.copy(
            lengthMeters = total
        )

        val scope = CoroutineScope(Dispatchers.IO)
        scope.launch {
            db.routeDao().insertRoute(finalRoute)
            db.routeDao().insertKeyframes(finalKfs)
        }.join()

        currentRoute = null
        keyframes.clear()
        Log.i(TAG, "Route saved: ${finalRoute.name}, ${finalKfs.size} keyframes, ${total.toInt()}m")
        return finalRoute
    }

    fun isRecording() = recording
    fun currentKeyframeCount() = keyframes.size

    private fun distance(a: LatLng, b: LatLng): Float {
        val r = FloatArray(1)
        Location.distanceBetween(a.lat, a.lng, b.lat, b.lng, r)
        return r[0]
    }

    companion object {
        private const val TAG = "RouteRecorder"
    }
}
