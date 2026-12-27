package org.amnezia.awg.router

import android.content.Context
import org.amnezia.awg.router.core.RouterConfigRewriter
import org.amnezia.awg.util.GoloAiAccount

/**
 * Связь роутера с существующим AWG-сервером: пир создаётся и отзывается через
 * vpn-panel API (тот же путь, что и для обычных клиентов приложения).
 */
object RouterProvisioner {
    const val DEFAULT_INTERFACE = "awg0"

    data class PeerAccess(
        val interfaceName: String,
        val name: String,
        val publicKey: String,
        val address: String,
        val config: String,
        val endpoint: String,
    )

    fun createPeer(context: Context, routerName: String): PeerAccess {
        val peerName = sanitizePeerName(routerName)
        val created = GoloAiAccount.createPeer(
            context = context,
            name = peerName,
            interfaceName = DEFAULT_INTERFACE,
            limitGb = 0.0,
            profile = "adult",
        )
        val publicKey = created.optString("publicKey")
        val configFromCreate = created.optString("config")
        val config = if (configFromCreate.isNotEmpty()) {
            configFromCreate
        } else {
            GoloAiAccount.fetchPeerConfig(context, publicKey)
        }
        if (publicKey.isEmpty() || config.isEmpty()) {
            throw IllegalStateException("Панель не вернула ключ или конфиг пира")
        }
        return PeerAccess(
            interfaceName = created.optString("interface").ifEmpty { DEFAULT_INTERFACE },
            name = created.optString("name").ifEmpty { peerName },
            publicKey = publicKey,
            address = created.optString("address"),
            config = config,
            endpoint = created.optString("endpoint"),
        )
    }

    fun revoke(context: Context, publicKey: String) {
        if (publicKey.isEmpty()) return
        GoloAiAccount.removePeer(context, publicKey)
    }

    /** Конфиг для роутера: по умолчанию в туннель уходит только туннельная подсеть. */
    fun prepareRouterConfig(rawConfig: String, keepFullTunnel: Boolean): RouterConfigRewriter.Result =
        RouterConfigRewriter.forRouter(rawConfig, keepFullTunnel)

    fun sanitizePeerName(name: String): String {
        val cleaned = name.trim().ifEmpty { "router" }
        return "router-" + cleaned.take(60)
    }
}
