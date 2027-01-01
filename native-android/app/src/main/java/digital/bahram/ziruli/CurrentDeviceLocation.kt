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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun getCurrentDeviceLocation(context: Context): Location = withTimeout(20_000L) {
    val fineGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarseGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    check(fineGranted || coarseGranted) { "برای ارسال موقعیت باید مجوز مکان را بدهی." }

    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val candidateProviders = buildList {
        if (fineGranted) add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
    }
    val enabledProviders = candidateProviders.filter { provider ->
        runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
    }
    check(enabledProviders.isNotEmpty()) { "مکان گوشی خاموش است؛ GPS یا Location را روشن کن." }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        suspendCancellableCoroutine { continuation ->
            val cancellation = CancellationSignal()
            continuation.invokeOnCancellation { cancellation.cancel() }
            fun requestProvider(index: Int) {
                if (!continuation.isActive) return
                if (index >= enabledProviders.size) {
                    continuation.resumeWithException(
                        IllegalStateException("گوشی موقعیت فعلی را پیدا نکرد؛ GPS یا اینترنت را روشن کن.")
                    )
                    return
                }
                try {
                    manager.getCurrentLocation(enabledProviders[index], cancellation, context.mainExecutor) { location ->
                        if (!continuation.isActive) return@getCurrentLocation
                        if (location != null) continuation.resume(location)
                        else requestProvider(index + 1)
                    }
                } catch (_: Exception) {
                    requestProvider(index + 1)
                }
            }
            requestProvider(0)
        }
    } else {
        withContext(Dispatchers.IO) {
            enabledProviders
                .mapNotNull { providerName -> runCatching { manager.getLastKnownLocation(providerName) }.getOrNull() }
                .maxByOrNull { it.time }
                ?: throw IllegalStateException("موقعیت فعلی در این نسخه از اندروید در دسترس نیست.")
        }
    }
}
