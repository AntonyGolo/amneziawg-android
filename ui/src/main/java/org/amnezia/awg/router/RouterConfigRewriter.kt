package org.amnezia.awg.router.core

/**
 * Готовит конфиг пира, полученный от панели, для установки на роутер.
 *
 * Панель отдаёт клиентский конфиг с `AllowedIPs = 0.0.0.0/0` (весь трафик в туннель).
 * Роутеру по умолчанию нужен только доступ к туннельной подсети, иначе весь домашний
 * трафик уйдёт через VPN. Через [extraAllowedIps] добавляются подсети, до которых роутеру
 * нужно достучаться через туннель (например, пул клиентов основного awg0, чтобы роутер
 * мог отвечать телефонам). Параметры обфускации (`Jc`, `Jmin`, ..., `I1`) не трогаем —
 * регистр ключей важен для AmneziaWG.
 */
object RouterConfigRewriter {
    data class Result(
        val config: String,
        val tunnelIp: String,
        val tunnelCidr: String,
        val changed: Boolean,
    )

    fun forRouter(
        raw: String,
        keepFullTunnel: Boolean = false,
        extraAllowedIps: List<String> = emptyList(),
    ): Result {
        val lines = raw.replace("\r\n", "\n").split("\n").toMutableList()
        val tunnelIp = findTunnelIp(lines)
        val tunnelCidr = if (tunnelIp.isNotEmpty()) subnetOf(tunnelIp) else ""
        val allowedIpsValue = (listOf(tunnelCidr) + extraAllowedIps)
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")
        var changed = false
        var hasKeepalive = false
        var peerSection = false
        var allowedIpsReplaced = false

        for (index in lines.indices) {
            val line = lines[index]
            val trimmed = line.trim()
            if (trimmed.startsWith("[")) {
                peerSection = trimmed.equals("[Peer]", ignoreCase = true)
                continue
            }
            if (trimmed.startsWith("PersistentKeepalive", ignoreCase = true)) {
                hasKeepalive = true
                continue
            }
            if (!trimmed.startsWith("AllowedIPs", ignoreCase = true)) continue

            if (keepFullTunnel) {
                if (trimmed.contains("::")) {
                    lines[index] = "AllowedIPs = 0.0.0.0/0"
                    changed = true
                }
                allowedIpsReplaced = true
                continue
            }
            if (peerSection && allowedIpsValue.isNotEmpty() && !allowedIpsReplaced) {
                val replacement = "AllowedIPs = $allowedIpsValue"
                if (trimmed != replacement) changed = true
                lines[index] = replacement
                allowedIpsReplaced = true
            }
        }

        if (!allowedIpsReplaced && allowedIpsValue.isNotEmpty() && !keepFullTunnel) {
            val peerIndex = lines.indexOfFirst { it.trim().equals("[Peer]", ignoreCase = true) }
            if (peerIndex >= 0) {
                lines.add(peerIndex + 1, "AllowedIPs = $allowedIpsValue")
                changed = true
                allowedIpsReplaced = true
            }
        }

        if (!hasKeepalive) {
            val peerIndex = lines.indexOfFirst { it.trim().equals("[Peer]", ignoreCase = true) }
            if (peerIndex >= 0) {
                var insertAt = lines.size
                for (index in lines.indices) {
                    if (index > peerIndex && lines[index].trim().startsWith("[")) {
                        insertAt = index
                        break
                    }
                }
                lines.add(insertAt, "PersistentKeepalive = 25")
                changed = true
            }
        }

        val result = lines.joinToString("\n").trimEnd('\n') + "\n"
        return Result(result, tunnelIp, tunnelCidr, changed)
    }

    fun findTunnelIp(raw: String): String = findTunnelIp(raw.replace("\r\n", "\n").split("\n"))

    private fun findTunnelIp(lines: List<String>): String {
        for (line in lines) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("Address", ignoreCase = true)) continue
            val value = trimmed.substringAfter('=').trim()
            for (candidate in value.split(',')) {
                val ip = candidate.trim().substringBefore('/')
                if (isIpv4(ip)) return ip
            }
        }
        return ""
    }

    private fun subnetOf(ip: String): String {
        val octets = ip.split('.')
        if (octets.size != 4) return ""
        return "${octets[0]}.${octets[1]}.${octets[2]}.0/24"
    }

    private fun isIpv4(value: String): Boolean {
        val octets = value.split('.')
        if (octets.size != 4) return false
        return octets.all { part ->
            val number = part.toIntOrNull() ?: return@all false
            number in 0..255
        }
    }
}
