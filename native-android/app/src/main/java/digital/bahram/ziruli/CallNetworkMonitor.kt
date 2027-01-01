package digital.bahram.ziruli

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * Observes the active network during a call. It never sends traffic or changes the user's
 * network settings; it only reports conditions that can affect ICE/TURN connectivity.
 */
class CallNetworkMonitor(
    context: Context,
    private val onNetworkChanged: (String) -> Unit
) {
    private val manager = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var closed = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = report(network)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = report(network)
        override fun onLost(network: Network) {
            if (!closed) onNetworkChanged("شبکه تماس تغییر کرد؛ منتظر اتصال جایگزین…")
        }
    }

    init {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { manager.registerNetworkCallback(request, callback) }
        report(manager.activeNetwork)
    }

    private fun report(network: Network?) {
        if (closed) return
        val caps = network?.let { manager.getNetworkCapabilities(it) }
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val transport = when {
            caps == null -> "نامشخص"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi‑Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "داده همراه"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "اترنت"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "شبکه دیگر"
        }
        val metered = manager.isActiveNetworkMetered
        val down = caps?.linkDownstreamBandwidthKbps ?: 0
        val up = caps?.linkUpstreamBandwidthKbps ?: 0
        val quality = when {
            !validated -> "اینترنت تأییدشده در دسترس نیست"
            down < 300 || up < 100 -> "پهنای‌باند کم"
            down < 1000 || up < 300 -> "پهنای‌باند محدود"
            else -> "پهنای‌باند مناسب"
        }
        val data = if (metered) "؛ شبکه حجمی" else "؛ شبکه غیرحجمی"
        onNetworkChanged("شبکه تماس: $transport؛ $quality$data")
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { manager.unregisterNetworkCallback(callback) }
    }
}
