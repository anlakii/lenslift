package app.lenslift

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import app.lenslift.core.Transport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.Socket
import java.net.URL

enum class JoinPhase { IDLE, JOINING, JOINED, FAILED }

data class WifiJoin(val phase: JoinPhase = JoinPhase.IDLE, val ssid: String = "", val message: String = "")

/**
 * Reaches the camera over Wi-Fi. The camera's access point has no internet,
 * so Android keeps routing traffic over mobile data: every socket is bound
 * to the Wi-Fi network instead. The app can also join the camera's Wi-Fi by
 * itself (Android asks the user to confirm); leaving it returns the phone to
 * its usual network.
 */
class CameraNetwork(context: Context, private val onChange: () -> Unit) : Transport {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    @Volatile private var anyWifi: Network? = null
    @Volatile private var joined: Network? = null
    private var joinCallback: ConnectivityManager.NetworkCallback? = null

    /** What the app last asked to join, so a working camera can be remembered for Quick connect. */
    @Volatile var requested: Pair<String, String>? = null
        private set

    private val _join = MutableStateFlow(WifiJoin())
    val join: StateFlow<WifiJoin> = _join.asStateFlow()

    private val _onWifi = MutableStateFlow(false)
    val onWifi: StateFlow<Boolean> = _onWifi.asStateFlow()

    init {
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                anyWifi = network
                _onWifi.value = true
                onChange()
            }

            override fun onLost(network: Network) {
                if (anyWifi == network) {
                    anyWifi = null
                    _onWifi.value = false
                }
            }
        })
    }

    private fun network(): Network? = joined ?: anyWifi

    override fun open(url: URL): HttpURLConnection =
        (network()?.openConnection(url) ?: url.openConnection(Proxy.NO_PROXY)) as HttpURLConnection

    override fun udpSocket(): DatagramSocket = DatagramSocket().also { s -> network()?.let { runCatching { it.bindSocket(s) } } }

    override fun tcpSocket(): Socket = Socket(Proxy.NO_PROXY).also { s -> network()?.let { runCatching { it.bindSocket(s) } } }

    override fun <T> multicast(block: () -> T): T {
        val lock = wifi.createMulticastLock("lenslift-ssdp").apply { setReferenceCounted(false) }
        runCatching { lock.acquire() }
        try {
            return block()
        } finally {
            runCatching { lock.release() }
        }
    }

    /** Joins the camera's Wi-Fi, e.g. SSID "DIRECT-AbCd:ILCE-6600". */
    @Synchronized
    fun connect(ssid: String, password: String) {
        leave(silent = true)
        requested = ssid to password
        val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).apply {
            if (password.isNotEmpty()) setWpa2Passphrase(password)
        }.build()
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                joined = network
                _join.value = WifiJoin(JoinPhase.JOINED, ssid, "Connected to $ssid")
                onChange()
            }

            override fun onUnavailable() {
                _join.value = WifiJoin(JoinPhase.FAILED, ssid, "Couldn't join $ssid: check the name and password, and that the camera shows its connection screen")
                synchronized(this@CameraNetwork) { if (joinCallback === this) joinCallback = null }
            }

            override fun onLost(network: Network) {
                if (joined == network) {
                    joined = null
                    _join.value = WifiJoin(JoinPhase.FAILED, ssid, "Lost the camera's Wi-Fi")
                }
            }
        }
        joinCallback = cb
        _join.value = WifiJoin(JoinPhase.JOINING, ssid, "Joining $ssid…")
        try {
            cm.requestNetwork(req, cb)
        } catch (e: Exception) {
            joinCallback = null
            _join.value = WifiJoin(JoinPhase.FAILED, ssid, e.message ?: "Couldn't request the network")
        }
    }

    /** Leaves the camera's Wi-Fi; Android returns to the usual network. */
    @Synchronized
    fun leave(silent: Boolean = false) {
        joinCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        joinCallback = null
        joined = null
        if (!silent) _join.value = WifiJoin()
    }
}
