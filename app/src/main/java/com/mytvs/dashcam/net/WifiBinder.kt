package com.mytvs.dashcam.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.DhcpInfo
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import com.mytvs.dashcam.model.LinkQuality
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Forces all app sockets (OkHttp + ExoPlayer) onto the camera's Wi-Fi network.
 *
 * The camera AP has NO internet, so Android keeps cellular as the default route and would
 * otherwise send requests to 192.168.0.1 out the cell radio -> they never reach the cam.
 * We request a Wi-Fi network WITHOUT requiring INTERNET and bindProcessToNetwork() to it.
 *
 * This is fix #1 for the blank-screen problem (the stock app's binding was fragile).
 */
class WifiBinder(context: Context) {
    private val app = context.applicationContext
    private val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var callback: ConnectivityManager.NetworkCallback? = null

    /** Bind to the current Wi-Fi network. [onBound] fires exactly once per call. */
    fun bind(onBound: (Boolean) -> Unit) {
        unbind()
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            // deliberately do NOT addCapability(NET_CAPABILITY_INTERNET) — cam AP has none
            .build()
        val answered = AtomicBoolean(false)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
                if (answered.compareAndSet(false, true)) onBound(true)
            }

            override fun onUnavailable() {
                if (answered.compareAndSet(false, true)) onBound(false)
            }
        }
        callback = cb
        // The timeout overload turns "no Wi-Fi at all" into a fast, definite answer.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            cm.requestNetwork(req, cb, BIND_TIMEOUT_MS)
        } else {
            cm.requestNetwork(req, cb)
        }
    }

    fun unbind() {
        cm.bindProcessToNetwork(null)
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
    }

    /**
     * Resolve the camera IP from DHCP, exactly like the firmware expects.
     * gateway first, then DHCP server, default 192.168.0.1 (this unit).
     */
    @Suppress("DEPRECATION")
    fun cameraIp(): String {
        val d: DhcpInfo? = wifi.dhcpInfo
        fun intToIp(i: Int) = "${i and 0xff}.${i shr 8 and 0xff}.${i shr 16 and 0xff}.${i shr 24 and 0xff}"
        val gw = d?.gateway?.let { intToIp(it) }
        if (!gw.isNullOrEmpty() && gw != "0.0.0.0") return gw
        val srv = d?.serverAddress?.let { intToIp(it) }
        if (!srv.isNullOrEmpty() && srv != "0.0.0.0") return srv
        return "192.168.0.1"
    }

    @Suppress("DEPRECATION")
    fun currentSsid(): String = wifi.connectionInfo?.ssid?.trim('"') ?: ""

    /** Signal strength and link rate — the usual reason a live stream stutters. */
    @Suppress("DEPRECATION")
    fun linkQuality(): LinkQuality {
        val info = wifi.connectionInfo ?: return LinkQuality()
        return LinkQuality(
            ssid = info.ssid?.trim('"').orEmpty(),
            rssi = info.rssi,
            linkSpeedMbps = info.linkSpeed.coerceAtLeast(0),
        )
    }

    /** True when the joined network looks like one of these cameras. */
    fun onCameraNetwork(): Boolean = currentSsid().startsWith("MYTVS", ignoreCase = true)

    private companion object {
        const val BIND_TIMEOUT_MS = 8_000
    }
}
