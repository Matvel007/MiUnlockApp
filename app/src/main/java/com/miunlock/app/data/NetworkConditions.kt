package com.miunlock.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.miunlock.app.domain.ProxySettings

/** Условия сети, из-за которых Xiaomi отвечает «ошибка аккаунта» или заявка не доходит. */
data class NetworkConditions(
    val offline: Boolean = false,
    val vpn: Boolean = false,
    val privateDns: Boolean = false,
    val proxy: Boolean = false,
) {
    val isGood: Boolean get() = !offline && !vpn && !privateDns && !proxy

    override fun toString(): String =
        "интернет=${!offline}, VPN=$vpn, приватный DNS=$privateDns, прокси=$proxy"

    companion object {
        fun read(context: Context, proxy: ProxySettings): NetworkConditions {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager?.activeNetwork
            val capabilities = network?.let { manager.getNetworkCapabilities(it) }
            return NetworkConditions(
                offline = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true,
                vpn = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
                // Имя есть, только когда человек сам вписал сервер; автоматический режим не мешает.
                privateDns = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && network != null &&
                    !manager.getLinkProperties(network)?.privateDnsServerName.isNullOrBlank(),
                proxy = proxy.isEnabled,
            )
        }
    }
}
