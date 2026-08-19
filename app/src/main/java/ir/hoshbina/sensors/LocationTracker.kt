package ir.hoshbina.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filterNotNull

/**
 * ردیابی موقعیت GPS به صورت پیوسته با FusedLocationProvider.
 */
class LocationTracker(context: Context) {

    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    @SuppressLint("MissingPermission")
    fun locationFlow(intervalMs: Long = 1000L): Flow<Location> = callbackFlow {
        val hasPerm = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            close(IllegalStateException("No location permission"))
            return@callbackFlow
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it) }
            }
        }

        client.requestLocationUpdates(request, callback, Looper.getMainLooper())

        awaitClose {
            client.removeLocationUpdates(callback)
        }
    }.filterNotNull()

    /**
     * محاسبه فاصله متر بین دو نقطه (فرمول haversine).
     */
    companion object {
        fun distanceMeters(a: LatLng, b: LatLng): Float {
            val res = FloatArray(1)
            Location.distanceBetween(a.lat, a.lng, b.lat, b.lng, res)
            return res[0]
        }

        /** یاتاقان (bearing) از a به b بر حسب درجه (۰-۳۶۰) */
        fun bearingDegrees(a: LatLng, b: LatLng): Float {
            val res = FloatArray(2)
            Location.distanceBetween(a.lat, a.lng, b.lat, b.lng, res)
            return res[1]
        }
    }
}

data class LatLng(val lat: Double, val lng: Double) {
    companion object {
        fun fromLocation(loc: Location) = LatLng(loc.latitude, loc.longitude)
    }
    fun toAndroidLocation(): Location = Location("").also { it.latitude = lat; it.longitude = lng }
}
