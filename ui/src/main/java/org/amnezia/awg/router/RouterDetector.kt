package org.amnezia.awg.router

import org.amnezia.awg.router.core.CommandResult
import org.amnezia.awg.router.core.CommandRunner
import org.amnezia.awg.router.core.RouterInfo
import org.amnezia.awg.router.core.RouterPlatform
import org.amnezia.awg.router.core.RouterProbe

/**
 * Определение платформы и возможностей роутера по SSH. Все команды — только чтение.
 *
 * Команды отправляются без POSIX-редиректов (`2>/dev/null`): stderr и так идёт
 * в отдельный поток, а CLI Keenetic/RouterOS/Asuswrt редиректы не понимают и
 * молча отвечают ошибкой.
 */
object RouterDetector {
    private const val SNIPPET_LIMIT = 160

    fun detect(runner: CommandRunner): RouterInfo {
        val diagnostics = LinkedHashMap<String, String>()

        fun probe(label: String, command: String): CommandResult {
            val result = runCatching { runner.run(command) }.getOrElse { error ->
                diagnostics[label] = "ошибка: ${error.message ?: error::class.simpleName}"
                return CommandResult(-1, "", error.message.orEmpty())
            }
            diagnostics[label] = snippet(result.stdout.ifEmpty { result.stderr })
            return result
        }

        // 1. POSIX-шелл (Linux/OpenWrt/Asuswrt/Entware): сначала дешёвая проверка.
        val uname = probe("uname", "uname -a")
        if (uname.stdout.contains("Linux")) {
            val linux = probe("linux", RouterProbe.LINUX_PROBE_COMMAND)
            val info = if (RouterProbe.hasProbeMarkers(linux.stdout)) {
                RouterProbe.classify(RouterProbe.parseLinuxProbe(linux.stdout))
            } else {
                RouterProbe.classify(RouterProbe.LinuxProbe(uname = uname.stdout.trim()))
            }
            return info.copy(diagnostics = render(diagnostics))
        }

        // 2. KeeneticOS: ограниченный CLI, `uname` там не работает.
        val keenetic = probe("show version", "show version")
        if (keenetic.ok) {
            RouterProbe.classifyKeenetic(keenetic.text)?.let {
                return it.copy(diagnostics = render(diagnostics))
            }
        }

        // 3. MikroTik RouterOS.
        val routerOs = probe("system resource", "/system resource print")
        if (routerOs.ok) {
            RouterProbe.classifyRouterOs(routerOs.text)?.let {
                return it.copy(diagnostics = render(diagnostics))
            }
        }

        // 4. Asuswrt/Merlin.
        val asus = probe("nvram", "nvram get productid")
        if (asus.ok) {
            RouterProbe.classifyAsus(asus.stdout)?.let {
                return it.copy(diagnostics = render(diagnostics))
            }
        }

        return RouterInfo(platform = RouterPlatform.UNKNOWN).copy(diagnostics = render(diagnostics))
    }

    private fun snippet(text: String): String {
        val line = text.replace("\r\n", "\n").split("\n").firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return if (line.length > SNIPPET_LIMIT) line.take(SNIPPET_LIMIT) + "…" else line
    }

    private fun render(diagnostics: Map<String, String>): String =
        diagnostics.entries
            .filter { it.value.isNotBlank() }
            .joinToString("\n") { "${it.key}: ${it.value}" }
            .take(600)
}
