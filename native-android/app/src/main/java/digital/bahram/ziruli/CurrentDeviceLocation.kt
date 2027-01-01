package digital.bahram.ziruli

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun getCurrentDeviceLocation(context: Context): Location = withTimeout(20_000L) {
    val fineGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarseGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    check(fineGranted || coarseGranted) { "برای ارسال موقعیت باید مجوز مکان را بدهی." }

    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val provider = if (fineGranted && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
        LocationManager.GPS_PROVIDER
    } else {
        LocationManager.NETWORK_PROVIDER
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        suspendCancellableCoroutine { continuation ->
            val cancellation = CancellationSignal()
            continuation.invokeOnCancellation { cancellation.cancel() }
            try {
                manager.getCurrentLocation(provider, cancellation, context.mainExecutor) { location ->
                    if (!continuation.isActive) return@getCurrentLocation
                    if (location != null) {
                        continuation.resume(location)
                    } else {
                        continuation.resumeWithException(IllegalStateException("گوشی موقعیت فعلی را پیدا نکرد؛ GPS یا اینترنت را روشن کن."))
                    }
                }
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    } else {
        withContext(Dispatchers.IO) {
            val candidates = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
                .mapNotNull { providerName -> runCatching { manager.getLastKnownLocation(providerName) }.getOrNull() }
            candidates.maxByOrNull { it.time }
                ?: throw IllegalStateException("موقعیت فعلی در این نسخه از اندروید در دسترس نیست.")
        }
    }
}
