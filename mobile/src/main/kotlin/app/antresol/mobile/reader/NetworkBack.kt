package app.antresol.mobile.reader

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

/** Calls [send] each time the device gets a network, for as long as the process lives. */
fun whenNetworkIsBack(context: Context, send: () -> Unit) {
    val networks = context.getSystemService(ConnectivityManager::class.java) ?: return
    networks.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = send()
    })
}
