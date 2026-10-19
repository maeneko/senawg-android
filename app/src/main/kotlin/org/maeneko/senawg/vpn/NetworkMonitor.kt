package org.maeneko.senawg.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The physical networks (Wi-Fi, mobile, Ethernet) the tunnel's own packets can leave through. With the VPN up the
 * system's default network is the VPN itself, so the underlying one has to be tracked separately: the endpoint is
 * looked up on it, and when it changes the tunnel's sockets are reopened.
 */
class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val networks = LinkedHashSet<Network>()
    private var started = false
    private var listener: (() -> Unit)? = null

    private val _available = MutableStateFlow(true)

    /** False while the device has no network to carry the tunnel's packets. */
    val available: StateFlow<Boolean> = _available

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed { networks += network }
        override fun onLost(network: Network) = changed { networks -= network }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = changed { }
    }

    private fun changed(update: () -> Unit) {
        synchronized(networks) {
            update()
            _available.value = networks.isNotEmpty()
        }
        listener?.invoke()
    }

    /** Called on every change of the set of networks or of their capabilities, on a system thread. */
    fun setListener(onChange: (() -> Unit)?) {
        listener = onChange
    }

    @Synchronized
    fun start() {
        if (started) return
        started = true
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        cm.registerNetworkCallback(request, callback)
    }

    /**
     * The DNS servers the physical network hands out: where a name that goes around the VPN is asked. Loopback and link-local
     * entries are dropped (they cannot be reached from here).
     */
    fun dnsServers(): List<String> {
        val network = best() ?: return emptyList()
        val servers = cm.getLinkProperties(network)?.dnsServers.orEmpty()
        return servers.filter { !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress && !it.isMulticastAddress }
            .mapNotNull { it.hostAddress?.substringBefore('%') }
    }

    /** The network's DNS is encrypted and pinned to a host name (Private DNS, strict mode): a question never reaches a resolver of ours. */
    fun strictPrivateDns(): Boolean {
        val lp = cm.getLinkProperties(best() ?: return false) ?: return false
        return Build.VERSION.SDK_INT >= 28 && lp.isPrivateDnsActive && lp.privateDnsServerName != null
    }

    /** Whether the network a download would use is paid by the megabyte (mobile data); true too when there is none. */
    fun metered(): Boolean {
        val caps = cm.getNetworkCapabilities(best() ?: return true) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** The network to prefer: validated first, then Wi-Fi and Ethernet over mobile data; null when there is none. */
    fun best(): Network? = synchronized(networks) {
        networks.maxByOrNull { n ->
            val caps = cm.getNetworkCapabilities(n)
            var score = 0
            if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) score += 4
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) score += 2
            if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true) score += 1
            score
        }
    }
}
