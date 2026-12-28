package org.amnezia.awg.router.core

/** Интерфейс `interface WireguardN` из `show running-config` KeeneticOS. */
data class KeeneticWireguardInterface(
    val name: String,
    val description: String = "",
    val address: String = "",
    val mssClamp: String = "",
    val enabled: Boolean = false,
    val hasPrivateKey: Boolean = false,
    val peers: List<String> = emptyList(),
)

/**
 * Разбор ответов CLI KeeneticOS. Только чтение: набор команд диагностики
 * ничего не меняет на роутере.
 */
object KeeneticCli {
    // `components list` не включаем: CLI отдаёт его постранично и обрывает с кодом 122,
    // а полный список установленных компонентов уже есть в `show version`.
    val DIAGNOSTIC_COMMANDS = listOf("show version", "show interface")

    private const val WIREGUARD_INTERFACE_PREFIX = "Wireguard"
    private val IP_ADDRESS = Regex("^ip address (\\S+) (\\S+)$")

    private val SECTION_LINE = Regex("^[A-Za-z0-9_-]+:")
    private val ANSI = Regex("\u001B\\[[0-9;?]*[A-Za-z]")

    /** В выводе CLI Keenetic есть управляющие последовательности (`ESC[K`) — в отчёте они лишние. */
    fun stripAnsi(text: String): String = ANSI.replace(text, "")

    fun formatDiagnostics(
        results: List<Pair<String, CommandResult>>,
        perCommandLimit: Int = 4000,
        totalLimit: Int = 12000,
    ): String {
        val builder = StringBuilder()
        for ((command, result) in results) {
            builder.append("$ ").append(command)
            if (!result.ok) builder.append(" [код ").append(result.exitCode).append(']')
            builder.append('\n')
            val body = buildString {
                append(stripAnsi(result.stdout).trim())
                if (result.stderr.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append("! ").append(stripAnsi(result.stderr).trim())
                }
            }.trim()
            if (body.isEmpty()) builder.append("(пусто)")
            else builder.append(body.take(perCommandLimit))
            builder.append("\n\n")
        }
        return builder.toString().trim().take(totalLimit)
    }

    /** Список установленных компонентов из `show version` (секция `components:`). */
    fun componentsFromVersion(showVersion: String): List<String> {
        val lines = stripAnsi(showVersion).replace("\r\n", "\n").split("\n")
        val start = lines.indexOfFirst { it.trim().startsWith("components:") }
        if (start < 0) return emptyList()
        val collected = StringBuilder(lines[start].trim().substringAfter("components:"))
        for (index in start + 1 until lines.size) {
            val trimmed = lines[index].trim()
            if (trimmed.isEmpty()) continue
            if (SECTION_LINE.containsMatchIn(trimmed)) break
            collected.append(',').append(trimmed)
        }
        return collected.toString()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains(':') && !it.contains(' ') }
            .distinct()
    }

    fun hasComponent(components: List<String>, name: String): Boolean =
        components.any { it.equals(name, ignoreCase = true) }

    fun wireguardComponentPresent(components: List<String>): Boolean =
        components.any { it.contains("wireguard", ignoreCase = true) }

    /**
     * Секции `interface WireguardN` из `show running-config`: имя, описание, адрес,
     * MSS-clamp, состояние и наличие приватного ключа.
     */
    fun wireguardInterfaces(runningConfig: String): List<KeeneticWireguardInterface> {
        val result = ArrayList<KeeneticWireguardInterface>()
        for (block in topLevelBlocks(runningConfig)) {
            val header = block.first()
            if (!header.startsWith("interface ")) continue
            val name = header.substringAfter("interface ").trim()
            if (!name.startsWith(WIREGUARD_INTERFACE_PREFIX, ignoreCase = true)) continue
            var description = ""
            var address = ""
            var mssClamp = ""
            var enabled = false
            var hasPrivateKey = false
            val peers = ArrayList<String>()
            for (line in block.drop(1)) {
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("description ") -> description = trimmed.substringAfter("description ").trim().trim('"')
                    trimmed == "up" -> enabled = true
                    trimmed == "down" -> enabled = false
                    trimmed.startsWith("ip tcp adjust-mss ") -> mssClamp = trimmed.substringAfter("ip tcp adjust-mss ").trim()
                    trimmed.contains("private-key") -> hasPrivateKey = true
                    trimmed.startsWith("wireguard peer ") ->
                        peers.add(trimmed.removePrefix("wireguard peer ").trim())
                    else -> {
                        val match = IP_ADDRESS.find(trimmed)
                        if (match != null) {
                            val prefix = maskToPrefix(match.groupValues[2])
                            address = if (prefix != null) "${match.groupValues[1]}/$prefix" else match.groupValues[1]
                        }
                    }
                }
            }
            result.add(
                KeeneticWireguardInterface(
                    name = name,
                    description = description,
                    address = address,
                    mssClamp = mssClamp,
                    enabled = enabled,
                    hasPrivateKey = hasPrivateKey,
                    peers = peers,
                )
            )
        }
        return result
    }

    /**
     * Имя интерфейса для автонастройки: уже существующий `WireguardN`, который
     * соединён с тем же сервером (иначе Keenetic не даст поднять второй интерфейс
     * в той же подсети), либо первый свободный.
     */
    fun chooseWireguardInterfaceName(runningConfig: String, serverPublicKey: String): String {
        val existing = wireguardInterfaces(runningConfig)
            .firstOrNull { iface -> iface.peers.any { it == serverPublicKey } }
        return existing?.name ?: nextWireguardInterfaceName(runningConfig)
    }

    /** Первое свободное имя `WireguardN`, начиная с N = 0. */
    fun nextWireguardInterfaceName(runningConfig: String): String {
        val taken = wireguardInterfaces(runningConfig)
            .mapNotNull { it.name.drop(WIREGUARD_INTERFACE_PREFIX.length).toIntOrNull() }
            .toSet()
        var index = 0
        while (index in taken) index++
        return "$WIREGUARD_INTERFACE_PREFIX$index"
    }

    /**
     * Автонастройка не должна оборвать собственное SSH-соединение: если SSH идёт через
     * туннельный адрес существующего интерфейса, а новый пир получит другой адрес,
     * смена адреса убьёт соединение посреди плана. Возвращает текст ошибки или null.
     */
    fun tunnelSelfReconfigurationError(
        runningConfig: String,
        interfaceName: String,
        sshHost: String,
        newAddress: String,
    ): String? {
        val existing = wireguardInterfaces(runningConfig).firstOrNull { it.name == interfaceName } ?: return null
        val existingIp = existing.address.substringBefore('/')
        if (existingIp.isEmpty() || existingIp != sshHost || existingIp == newAddress) return null
        return "SSH-подключение идёт через туннельный адрес роутера ($existingIp), " +
            "а новый пир получит адрес $newAddress — перенастройка оборвала бы связь. " +
            "Подключитесь по локальному адресу роутера в домашней сети"
    }

    private fun topLevelBlocks(config: String): List<List<String>> {
        val lines = stripAnsi(config).replace("\r\n", "\n").split("\n")
        val blocks = ArrayList<MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in lines) {
            val topLevel = line.isNotEmpty() && !line[0].isWhitespace()
            if (topLevel) {
                current = if (line.startsWith("!")) null else mutableListOf(line)
                current?.let { blocks.add(it) }
                continue
            }
            current?.add(line)
        }
        return blocks
    }

    private fun maskToPrefix(mask: String): Int? {
        val parts = mask.split('.')
        if (parts.size != 4) return null
        var bits = 0
        for (part in parts) {
            val octet = part.toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            bits += Integer.bitCount(octet)
        }
        return bits
    }

    /**
     * Вырезает из `show running-config` секции верхнего уровня про WireGuard
     * (интерфейсы `interface Wireguard*` и т.п.) и маскирует секреты.
     * Остальной конфиг (пароли PPPoE, Wi-Fi, DDNS) в отчёт не попадает.
     */
    fun wireguardConfigSections(runningConfig: String, limit: Int = 4000): String {
        return topLevelBlocks(runningConfig)
            .map { it.joinToString("\n") }
            .filter { it.contains("wireguard", ignoreCase = true) }
            .joinToString("\n\n") { SecretMask.mask(it.trimEnd()) }
            .take(limit)
    }
}
