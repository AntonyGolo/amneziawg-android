package org.amnezia.awg.router.core

/**
 * Разбор вывода read-only зондирования роутера по SSH. Чистая логика без Android API,
 * чтобы её можно было проверить юнит-тестами.
 */
object RouterProbe {
    const val MARKER_UN = "#UN"
    const val MARKER_ARCH = "#AR"
    const val MARKER_OSR = "#OSR"
    const val MARKER_OWR = "#OWR"
    const val MARKER_MOD = "#MOD"
    const val MARKER_BIN = "#BIN"
    const val MARKER_RCL = "#RCL"
    const val MARKER_END = "#END"

    /**
     * Команда зондирования для роутеров с обычным шеллом (OpenWrt, Linux).
     * Только чтение: ничего не меняет и не устанавливает.
     */
    const val LINUX_PROBE_COMMAND = """
echo $MARKER_UN; uname -a 2>/dev/null
echo $MARKER_ARCH; uname -m 2>/dev/null
echo $MARKER_OSR; cat /etc/os-release 2>/dev/null
echo $MARKER_OWR; cat /etc/openwrt_release 2>/dev/null
echo $MARKER_MOD; cat /tmp/sysinfo/model 2>/dev/null
echo $MARKER_RCL; test -f /etc/rc.local && echo yes || echo no
echo $MARKER_BIN
for b in awg-quick wg-quick awg wg opkg systemctl uci; do
  command -v ${'$'}b >/dev/null 2>&1 && echo "yes:${'$'}b" || echo "no:${'$'}b"
done
echo $MARKER_END
"""

    data class LinuxProbe(
        val uname: String = "",
        val arch: String = "",
        val osRelease: String = "",
        val openwrtRelease: String = "",
        val model: String = "",
        val hasRcLocal: Boolean = false,
        val binaries: Set<String> = emptySet(),
    )

    fun parseLinuxProbe(output: String): LinuxProbe {
        val markers = listOf(
            MARKER_UN, MARKER_ARCH, MARKER_OSR, MARKER_OWR, MARKER_MOD, MARKER_RCL, MARKER_BIN, MARKER_END,
        )
        val sections = HashMap<String, StringBuilder>()
        var current: String? = null
        for (rawLine in output.replace("\r\n", "\n").split("\n")) {
            val line = rawLine.trim()
            val marker = markers.firstOrNull { line == it }
            if (marker != null) {
                current = marker
                sections.putIfAbsent(marker, StringBuilder())
                continue
            }
            if (current == null) continue
            val builder = sections[current] ?: continue
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append(line)
        }
        val binaries = HashSet<String>()
        sections[MARKER_BIN]?.toString()?.split('\n')?.forEach { entry ->
            val value = entry.trim()
            if (value.startsWith("yes:")) binaries.add(value.removePrefix("yes:").trim())
        }
        return LinuxProbe(
            uname = sections[MARKER_UN]?.toString().orEmpty().trim(),
            arch = sections[MARKER_ARCH]?.toString().orEmpty().trim(),
            osRelease = sections[MARKER_OSR]?.toString().orEmpty().trim(),
            openwrtRelease = sections[MARKER_OWR]?.toString().orEmpty().trim(),
            model = sections[MARKER_MOD]?.toString().orEmpty().trim(),
            hasRcLocal = sections[MARKER_RCL]?.toString()?.trim() == "yes",
            binaries = binaries,
        )
    }

    fun hasProbeMarkers(output: String): Boolean = output.contains(MARKER_END)

    /** Классифицирует вывод зондирования в платформу и возможности. */
    fun classify(probe: LinuxProbe): RouterInfo {
        val combined = (probe.osRelease + "\n" + probe.openwrtRelease).lowercase()
        val platform = when {
            combined.contains("openwrt") || combined.contains("lede") -> RouterPlatform.OPENWRT
            probe.uname.contains("Linux", ignoreCase = true) -> RouterPlatform.LINUX
            else -> RouterPlatform.UNKNOWN
        }
        val capabilities = RouterCapabilities(
            shell = probe.uname.isNotEmpty() || probe.openwrtRelease.isNotEmpty() || probe.osRelease.isNotEmpty(),
            hasAwg = "awg" in probe.binaries,
            hasAwgQuick = "awg-quick" in probe.binaries,
            hasWireguard = "wg" in probe.binaries || "wg-quick" in probe.binaries,
            hasPackageManager = "opkg" in probe.binaries,
            hasSystemd = "systemctl" in probe.binaries,
            hasRcLocal = probe.hasRcLocal,
        )
        return RouterInfo(
            platform = platform,
            model = probe.model,
            osVersion = osVersionOf(probe),
            architecture = probe.arch,
            hostname = "",
            capabilities = capabilities,
        )
    }

    private fun osVersionOf(probe: LinuxProbe): String {
        for (source in listOf(probe.openwrtRelease, probe.osRelease)) {
            for (line in source.split('\n')) {
                val trimmed = line.trim()
                if (trimmed.startsWith("DISTRIB_DESCRIPTION", ignoreCase = true) ||
                    trimmed.startsWith("PRETTY_NAME", ignoreCase = true)
                ) {
                    val value = trimmed.substringAfter('=').trim().trim('"', '\'')
                    if (value.isNotEmpty()) return value
                }
            }
        }
        return ""
    }

    /** Keenetic: `show version` возвращает строки с KeeneticOS/NDMS. */
    fun classifyKeenetic(output: String): RouterInfo? {
        val clean = KeeneticCli.stripAnsi(output)
        val lower = clean.lowercase()
        if (!lower.contains("ndms") && !lower.contains("keenetic")) return null
        val version = Regex("""(?i)(?:keeneticos|ndms)[\s:]+(?:version[\s:]+)?v?(\d[\w.\-]*)""")
            .find(clean)?.groupValues?.getOrNull(1).orEmpty()
            .ifEmpty { lineValue(clean, "release") }
        val model = Regex("""(?i)(?:device|model|hw)[\s:]+([^\n]+)""")
            .find(clean)?.groupValues?.getOrNull(1)?.trim()?.take(60).orEmpty()
        val architecture = lineValue(clean, "arch")
        val components = KeeneticCli.componentsFromVersion(clean)
        return RouterInfo(
            platform = RouterPlatform.KEENETIC,
            model = model,
            osVersion = version,
            architecture = architecture,
            hostname = "",
            capabilities = RouterCapabilities(
                shell = true,
                hasWireguard = KeeneticCli.wireguardComponentPresent(components),
                hasPackageManager = KeeneticCli.hasComponent(components, "opkg"),
            ),
        )
    }

    /** Значение строки вида `release: 5.01.C.5.0-0` из вывода `show version`. */
    private fun lineValue(output: String, key: String): String =
        Regex("""(?im)^\s*${Regex.escape(key)}\s*:\s*(\S+)""").find(output)?.groupValues?.getOrNull(1).orEmpty()

    /** MikroTik RouterOS: `/system resource print`. */
    fun classifyRouterOs(output: String): RouterInfo? {
        val lower = output.lowercase()
        if (!lower.contains("routeros") && !lower.contains("mikrotik")) return null
        val version = Regex("""(?i)version:\s*([\d.]+)""").find(output)?.groupValues?.getOrNull(1).orEmpty()
        val board = Regex("""(?i)board-name:\s*(.+)""").find(output)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val arch = Regex("""(?i)architecture-name:\s*(\S+)""").find(output)?.groupValues?.getOrNull(1).orEmpty()
        return RouterInfo(
            platform = RouterPlatform.ROUTEROS,
            model = board,
            osVersion = version,
            architecture = arch,
            hostname = "",
            capabilities = RouterCapabilities(shell = true),
        )
    }

    /** Asuswrt/Merlin: `nvram get productid`. */
    fun classifyAsus(output: String): RouterInfo? {
        val value = output.trim()
        if (value.isEmpty() || value.contains(' ') || value.length > 40) return null
        return RouterInfo(
            platform = RouterPlatform.ASUSWRT,
            model = value,
            osVersion = "",
            architecture = "",
            hostname = "",
            capabilities = RouterCapabilities(shell = true),
        )
    }
}
