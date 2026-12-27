package org.amnezia.awg.router

import android.content.Context
import android.net.ConnectivityManager
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket

/** Обнаружение роутера в локальной сети: шлюз по умолчанию и проверка открытых портов. */
object LocalDiscovery {
    val MANAGEMENT_PORTS = listOf(22, 443, 80, 23)

    fun defaultGateway(context: Context): String? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = manager.activeNetwork ?: return null
        val properties = manager.getLinkProperties(network) ?: return null
        for (route in properties.routes) {
            if (!route.isDefaultRoute) continue
            val gateway = route.gateway
            if (gateway is Inet4Address && !gateway.isAnyLocalAddress) {
                return gateway.hostAddress
            }
        }
        return null
    }

    /** TCP-проверка порта: true, если порт отвечает. */
    fun probePort(host: String, port: Int, timeoutMs: Int = 600): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    } catch (e: Throwable) {
        false
    }

    fun openPorts(host: String, ports: List<Int> = MANAGEMENT_PORTS): List<Int> =
        ports.filter { probePort(host, it) }
}
