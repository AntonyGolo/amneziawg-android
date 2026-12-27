package org.amnezia.awg.router.core

import java.security.MessageDigest

/**
 * План автоматической настройки туннеля на роутере с обычным шеллом (OpenWrt, Linux)
 * через `awg-quick` / `wg-quick`. Каждый шаг идемпотентен: перед изменением выполняется
 * read-only проверка, при ошибке шаги откатываются в обратном порядке.
 */
object LinuxRouterPlan {
    data class Binaries(val show: String, val quick: String, val confDir: String)

    fun resolveBinaries(capabilities: RouterCapabilities): Binaries? = when {
        capabilities.hasAwgQuick || capabilities.hasAwg -> Binaries("awg", "awg-quick", "/etc/amneziawg")
        capabilities.hasWireguard -> Binaries("wg", "wg-quick", "/etc/wireguard")
        else -> null
    }

    fun sanitizeInterfaceName(value: String): String {
        val cleaned = value.map { ch -> if (ch.isLetterOrDigit() || ch == '_') ch else '_' }.joinToString("")
        return cleaned.take(15).ifEmpty { "awgrouter" }
    }

    fun build(
        interfaceName: String,
        config: String,
        capabilities: RouterCapabilities,
    ): ProvisioningPlan? {
        val binaries = resolveBinaries(capabilities) ?: return null
        val iface = sanitizeInterfaceName(interfaceName)
        val path = "${binaries.confDir}/$iface.conf"
        val hash = md5Hex(config)
        val fileCheck = "test \"\$(md5sum $path 2>/dev/null | cut -d' ' -f1)\" = \"$hash\""
        val steps = ArrayList<PlanStep>()

        steps.add(
            PlanStep(
                id = "config",
                title = "Записать конфиг туннеля",
                risk = Risk.LOW,
                check = fileCheck,
                apply = "mkdir -p ${binaries.confDir} && cat > $path <<'AWGEOF'\n$config\nAWGEOF\nchmod 600 $path",
                verify = fileCheck,
                rollback = "rm -f $path",
            )
        )
        steps.add(
            PlanStep(
                id = "up",
                title = "Поднять туннель $iface",
                risk = Risk.MEDIUM,
                check = "${binaries.show} show $iface >/dev/null 2>&1",
                apply = "${binaries.quick} up $iface",
                verify = "${binaries.show} show $iface >/dev/null 2>&1",
                rollback = "${binaries.quick} down $iface >/dev/null 2>&1 || true",
            )
        )
        autostartStep(iface, binaries, capabilities)?.let { steps.add(it) }

        return ProvisioningPlan("Настройка туннеля $iface на устройстве", steps)
    }

    private fun autostartStep(iface: String, binaries: Binaries, capabilities: RouterCapabilities): PlanStep? {
        val upCommand = "${binaries.quick} up $iface"
        return when {
            capabilities.hasSystemd -> {
                val unit = "/etc/systemd/system/$iface.service"
                val unitBody = buildString {
                    appendLine("[Unit]")
                    appendLine("Description=GOLOAi tunnel $iface")
                    appendLine("After=network-online.target")
                    appendLine("Wants=network-online.target")
                    appendLine("[Service]")
                    appendLine("Type=oneshot")
                    appendLine("RemainAfterExit=yes")
                    appendLine("ExecStart=$upCommand")
                    appendLine("ExecStop=${binaries.quick} down $iface")
                    appendLine("[Install]")
                    append("WantedBy=multi-user.target")
                }
                val check = "systemctl is-enabled $iface.service 2>/dev/null | grep -q enabled"
                PlanStep(
                    id = "autostart",
                    title = "Автозапуск туннеля (systemd)",
                    risk = Risk.LOW,
                    check = check,
                    apply = "cat > $unit <<'AWGEOF'\n$unitBody\nAWGEOF\nsystemctl daemon-reload && systemctl enable $iface.service",
                    verify = check,
                    rollback = "systemctl disable $iface.service >/dev/null 2>&1 || true; rm -f $unit; systemctl daemon-reload >/dev/null 2>&1 || true",
                )
            }
            capabilities.hasRcLocal -> {
                val check = "grep -q '$upCommand' /etc/rc.local 2>/dev/null"
                PlanStep(
                    id = "autostart",
                    title = "Автозапуск туннеля (/etc/rc.local)",
                    risk = Risk.LOW,
                    check = check,
                    apply = "grep -q '$upCommand' /etc/rc.local || sed -i '/^exit 0/i $upCommand' /etc/rc.local",
                    verify = check,
                    rollback = "sed -i '/$upCommand/d' /etc/rc.local 2>/dev/null || true",
                )
            }
            else -> null
        }
    }

    fun md5Hex(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
