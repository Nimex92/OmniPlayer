package dev.nimex.omniplayer.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** ¿Hay conexión a internet ahora mismo? */
interface Connectivity {
    val online: StateFlow<Boolean>
}

/**
 * Conectividad real: escucha la red por defecto del sistema durante toda la vida de la app (una sola
 * instancia en `AppGraph`). Cuenta como «con red» si tiene internet validado.
 */
class AndroidConnectivity(context: Context) : Connectivity {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(isOnline(cm.getNetworkCapabilities(cm.activeNetwork)))
    override val online: StateFlow<Boolean> = state.asStateFlow()

    init {
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                state.value = isOnline(caps)
            }

            override fun onLost(network: Network) {
                state.value = false
            }
        })
    }

    private fun isOnline(caps: NetworkCapabilities?): Boolean =
        caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
