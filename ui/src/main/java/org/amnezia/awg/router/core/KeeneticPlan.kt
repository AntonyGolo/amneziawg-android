package org.amnezia.awg.router.core

/**
 * Настройка нативного WireGuard-интерфейса KeeneticOS по SSH.
 *
 * Команды проверены на KeeneticOS 5.01 (WBR3000UAX): CLI принимает полный путь
 * одной строкой (`interface Wireguard2 ip address ...`), поэтому отдельный
 * интерактивный сеанс не нужен. Пир задаётся публичным ключом сервера.
 */
object KeeneticPlan {
    data class ClientConfig(
        val privateKey: String,
        val address: String,
        val addressPrefix: Int,
        val serverPublicKey: String,
        val presharedKey: String,
        val endpoint: String,
        val allowedIps: List<String>,
        val keepalive: Int,
    )

    fun parseConfig(config: String): ClientConfig? {
        var privateKey = ""
        var address = ""
        var addressPrefix = 24
        var serverPublicKey = ""
        var presharedKey = ""
        var endpoint = ""
        val allowedIps = ArrayList<String>()
        var keepalive = 25
        var peerSection = false
        for (rawLine in config.replace("\r\n", "\n").split("\n")) {
            val line = rawLine.trim()
            if (line.startsWith("[")) {
                peerSection = line.equals("[Peer]", ignoreCase = true)
                continue
            }
            val key = line.substringBefore('=', "").trim()
            val value = line.substringAfter('=', "").trim()
            if (key.isEmpty()) continue
            when {
                !peerSection && key.equals("PrivateKey", ignoreCase = true) -> privateKey = value
                !peerSection && key.equals("Address", ignoreCase = true) -> {
                    val first = value.split(',').firstOrNull()?.trim().orEmpty()
                    address = first.substringBefore('/')
                    addressPrefix = first.substringAfter('/', "").toIntOrNull() ?: 24
                }
                peerSection && key.equals("PublicKey", ignoreCase = true) -> serverPublicKey = value
                peerSection && key.equals("PresharedKey", ignoreCase = true) -> presharedKey = value
                peerSection && key.equals("Endpoint", ignoreCase = true) -> endpoint = value
                peerSection && key.equals("AllowedIPs", ignoreCase = true) ->
                    allowedIps.addAll(value.split(',').map { it.trim() }.filter { it.isNotEmpty() })
                peerSection && key.equals("PersistentKeepalive", ignoreCase = true) ->
                    keepalive = value.toIntOrNull() ?: 25
            }
        }
        if (privateKey.isEmpty() || address.isEmpty() || serverPublicKey.isEmpty() || endpoint.isEmpty()) return null
        return ClientConfig(
            privateKey = privateKey,
            address = address,
            // Клиентский конфиг отдаёт /32; роутеру нужна вся туннельная подсеть.
            addressPrefix = if (addressPrefix == 32) 24 else addressPrefix,
            serverPublicKey = serverPublicKey,
            presharedKey = presharedKey,
            endpoint = endpoint,
            allowedIps = allowedIps.ifEmpty { listOf("${address.substringBeforeLast('.')}.0/24") },
            keepalive = keepalive,
        )
    }

    fun build(
        interfaceName: String,
        description: String,
        config: ClientConfig,
        mssClamp: String = "pmtu",
    ): ProvisioningPlan {
        val peer = config.serverPublicKey
        val safeDescription = description.replace("\"", "").trim()
        val steps = ArrayList<PlanStep>()
        steps.add(
            PlanStep(
                id = "create",
                title = "Создать интерфейс $interfaceName",
                risk = Risk.LOW,
                check = "show interface $interfaceName",
                apply = "interface $interfaceName",
                rollback = "no interface $interfaceName",
            )
        )
        if (safeDescription.isNotEmpty()) {
            steps.add(step("description", "Описание интерфейса", "interface $interfaceName description \"$safeDescription\""))
        }
        steps.add(step("security", "Уровень доступа public", "interface $interfaceName security-level public"))
        steps.add(
            step(
                "address",
                "Адрес в туннеле ${config.address}/${config.addressPrefix}",
                "interface $interfaceName ip address ${config.address} ${prefixToMask(config.addressPrefix)}",
            )
        )
        if (mssClamp.isNotBlank()) {
            steps.add(step("mss", "MSS-clamp $mssClamp", "interface $interfaceName ip tcp adjust-mss $mssClamp"))
        }
        steps.add(step("private-key", "Приватный ключ интерфейса", "interface $interfaceName wireguard private-key ${config.privateKey}"))
        steps.add(step("peer", "Пир сервера", "interface $interfaceName wireguard peer $peer"))
        steps.add(step("endpoint", "Адрес сервера ${config.endpoint}", "interface $interfaceName wireguard peer $peer endpoint ${config.endpoint}"))
        for (cidr in config.allowedIps) {
            val network = cidr.substringBefore('/')
            val prefix = cidr.substringAfter('/', "24").toIntOrNull() ?: 24
            steps.add(
                step(
                    "allow-$cidr",
                    "Маршрут в туннель $cidr",
                    "interface $interfaceName wireguard peer $peer allow-ips $network ${prefixToMask(prefix)}",
                )
            )
        }
        // Keenetic использует allow-ips только для криптомаршрутизации и не создаёт по ним
        // маршруты в таблице: подсети помимо туннельной нужны отдельными статическими маршрутами.
        val tunnelSubnet = "${config.address.substringBeforeLast('.')}.0/${config.addressPrefix}"
        for (cidr in config.allowedIps) {
            if (cidr == tunnelSubnet) continue
            val network = cidr.substringBefore('/')
            val prefix = cidr.substringAfter('/', "24").toIntOrNull() ?: 24
            val mask = prefixToMask(prefix)
            steps.add(
                step(
                    "route-$cidr",
                    "Статический маршрут $cidr через $interfaceName",
                    "ip route $network $mask $interfaceName",
                    rollback = "no ip route $network $mask",
                )
            )
        }
        if (config.keepalive > 0) {
            steps.add(
                step(
                    "keepalive",
                    "Keepalive ${config.keepalive} с",
                    "interface $interfaceName wireguard peer $peer keepalive-interval ${config.keepalive}",
                )
            )
        }
        if (config.presharedKey.isNotEmpty()) {
            steps.add(
                step(
                    "preshared-key",
                    "Preshared-ключ пира",
                    "interface $interfaceName wireguard peer $peer preshared-key ${config.presharedKey}",
                )
            )
        }
        steps.add(
            PlanStep(
                id = "up",
                title = "Включить интерфейс",
                risk = Risk.MEDIUM,
                check = null,
                apply = "interface $interfaceName up",
                verify = "show interface $interfaceName",
            )
        )
        steps.add(step("save", "Сохранить конфигурацию", "system configuration save"))
        return ProvisioningPlan("Настройка WireGuard на Keenetic ($interfaceName)", steps)
    }

    private fun step(id: String, title: String, command: String, rollback: String? = null): PlanStep =
        PlanStep(id = id, title = title, risk = Risk.MEDIUM, check = null, apply = command, rollback = rollback)

    fun prefixToMask(prefix: Int): String {
        val clamped = prefix.coerceIn(0, 32)
        val bits = if (clamped == 0) 0L else (0xFFFFFFFFL shl (32 - clamped)) and 0xFFFFFFFFL
        return "${(bits shr 24) and 0xFF}.${(bits shr 16) and 0xFF}.${(bits shr 8) and 0xFF}.${bits and 0xFF}"
    }
}
