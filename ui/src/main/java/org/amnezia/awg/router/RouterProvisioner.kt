package org.amnezia.awg.router

import android.content.Context
import org.amnezia.awg.router.core.RouterConfigRewriter
import org.amnezia.awg.router.core.RouterPlatform
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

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
        val plainWireguard: Boolean,
        val extraAllowedIps: List<String>,
    )

    /** Интерфейс сервера, как его отдаёт vpn-panel: подсеть и признак обфускации. */
    data class ServerInterface(
        val name: String,
        val network: String,
        val obfuscated: Boolean,
    )

    fun listInterfaces(context: Context): List<ServerInterface> {
        val root = runCatching { GoloAiAccount.fetchVpnInterfaces(context) }.getOrNull() ?: return emptyList()
        val info: JSONArray = root.optJSONArray("info") ?: return emptyList()
        val result = ArrayList<ServerInterface>()
        for (index in 0 until info.length()) {
            val item: JSONObject = info.optJSONObject(index) ?: continue
            val name = item.optString("interface")
            if (name.isEmpty()) continue
            val obfuscation = item.optJSONObject("obfuscation")
            result.add(
                ServerInterface(
                    name = name,
                    network = item.optString("addressNetwork"),
                    obfuscated = obfuscation != null && obfuscation.length() > 0,
                )
            )
        }
        return result
    }

    /**
     * Для роутеров с нативным WireGuard (Keenetic, RouterOS, Asuswrt) нужен
     * необфусцированный интерфейс — обычный WireGuard. Для OpenWrt/Linux с awg-quick
     * подходит основной обфусцированный.
     */
    fun chooseInterface(
        interfaces: List<ServerInterface>,
        preferPlain: Boolean,
    ): ServerInterface? {
        if (interfaces.isEmpty()) return null
        if (preferPlain) {
            interfaces.firstOrNull { !it.obfuscated }?.let { return it }
        }
        return interfaces.firstOrNull { it.name == DEFAULT_INTERFACE }
            ?: interfaces.firstOrNull { it.obfuscated }
            ?: interfaces.first()
    }

    fun createPeer(context: Context, routerName: String, platform: RouterPlatform): PeerAccess {
        val peerName = sanitizePeerName(routerName)
        val interfaces = listInterfaces(context)
        val preferPlain = platform != RouterPlatform.OPENWRT && platform != RouterPlatform.LINUX
        val chosen = chooseInterface(interfaces, preferPlain)
        val interfaceName = chosen?.name ?: DEFAULT_INTERFACE

        // Пир роутера — инфраструктурный ключ, как и созданный из панели: владелец `admin`,
        // иначе синхронизация подписки отключит его вместе с пользовательскими ключами.
        val created = GoloAiAccount.createPeer(
            context = context,
            name = peerName,
            interfaceName = interfaceName,
            limitGb = 0.0,
            profile = "adult",
            ownerUserId = "admin",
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
        // Роутеру нужны маршруты и к своему пулу, и к пулам остальных туннелей (/24),
        // чтобы он мог отвечать клиентам (телефонам) из других подсетей.
        val ownNetwork = chosen?.network.orEmpty()
        val extraAllowedIps = interfaces
            .filter { it.name != interfaceName }
            .map { it.network }
            .filter { it.endsWith("/24") && it != ownNetwork }
            .distinct()

        return PeerAccess(
            interfaceName = created.optString("interface").ifEmpty { interfaceName },
            name = created.optString("name").ifEmpty { peerName },
            publicKey = publicKey,
            address = created.optString("address"),
            config = config,
            endpoint = created.optString("endpoint"),
            plainWireguard = chosen?.obfuscated == false,
            extraAllowedIps = extraAllowedIps,
        )
    }

    fun revoke(context: Context, publicKey: String) {
        if (publicKey.isEmpty()) return
        GoloAiAccount.removePeer(context, publicKey)
    }

    /** Конфиг для роутера: по умолчанию в туннель уходит только туннельная подсеть. */
    fun prepareRouterConfig(
        rawConfig: String,
        keepFullTunnel: Boolean,
        extraAllowedIps: List<String> = emptyList(),
    ): RouterConfigRewriter.Result = RouterConfigRewriter.forRouter(rawConfig, keepFullTunnel, extraAllowedIps)

    fun sanitizePeerName(name: String): String {
        val cleaned = name.trim().ifEmpty { "router" }
        return "router-" + cleaned.take(60)
    }
}
