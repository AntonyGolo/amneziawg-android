package org.amnezia.awg.router.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeeneticCliTest {
    private val showVersion = listOf(
        "release: 5.01.C.5.0-0",
        "sandbox: preview",
        "arch: aarch64",
        "ndm:",
        "    exact: 0-5a4d88b767",
        "features:",
        "    wif_button,wif5ghz,vht2ghz,hwnat,hwnat_mib,link_agg,",
        "components:",
        "    dns-filter,dns-https,dns-tls,dot1x,eoip,exfat,",
        "    openvpn,opkg,opkg-kmod-audio,opkg-kmod-fs,",
        "    snmp,wireguard",
    ).joinToString("\n")

    @Test
    fun parsesComponentsSection() {
        val components = KeeneticCli.componentsFromVersion(showVersion)
        assertTrue(components.contains("opkg"))
        assertTrue(components.contains("wireguard"))
        assertTrue(components.contains("dns-filter"))
        assertFalse(components.contains("wif_button"))
        assertTrue(KeeneticCli.wireguardComponentPresent(components))
    }

    @Test
    fun reportsMissingWireguardComponent() {
        val withoutWg = showVersion.replace("    snmp,wireguard", "    snmp")
        val components = KeeneticCli.componentsFromVersion(withoutWg)
        assertFalse(KeeneticCli.wireguardComponentPresent(components))
        assertTrue(KeeneticCli.hasComponent(components, "opkg"))
    }

    @Test
    fun formatsDiagnosticsWithStderrAndExitCode() {
        val report = KeeneticCli.formatDiagnostics(
            listOf(
                "show version" to CommandResult(0, "release: 5.01", ""),
                "components list" to CommandResult(1, "", "Command not found"),
            )
        )
        assertTrue(report.contains("$ show version\nrelease: 5.01"))
        assertTrue(report.contains("$ components list [код 1]"))
        assertTrue(report.contains("! Command not found"))
    }

    @Test
    fun stripsAnsiEscapes() {
        val report = KeeneticCli.formatDiagnostics(
            listOf("show version" to CommandResult(0, "\u001B[K\n          release: 5.01.C.5.0-0\n", ""))
        )
        assertTrue(report.contains("release: 5.01.C.5.0-0"))
        assertFalse(report.contains("\u001B"))
    }

    @Test
    fun extractsOnlyWireguardConfigAndMasksSecrets() {
        val runningConfig = listOf(
            "!",
            "interface GigabitEthernet0",
            "    description \"ISP\"",
            "    ip address 192.168.20.1 255.255.255.0",
            "!",
            "interface Wireguard0",
            "    description \"to phone\"",
            "    security-level public",
            "    ip address 172.16.18.7 255.255.255.0",
            "    wireguard-config",
            "        private-key \"${'A'.toString().repeat(43)}=\"",
            "        address \"172.16.18.7/32\"",
            "        peer wireguard",
            "            endpoint 157.22.205.217:51820",
            "            allow-ips 172.16.18.0/24",
            "            public-key \"${'B'.toString().repeat(43)}=\"",
            "!",
            "user admin password 0123456789abcdef",
        ).joinToString("\n")
        val sections = KeeneticCli.wireguardConfigSections(runningConfig)
        assertTrue(sections.contains("interface Wireguard0"))
        assertTrue(sections.contains("endpoint 157.22.205.217:51820"))
        assertTrue(sections.contains("allow-ips 172.16.18.0/24"))
        assertFalse(sections.contains("A".repeat(20)))
        assertFalse(sections.contains("B".repeat(20)))
        assertFalse(sections.contains("192.168.20.1"))
        assertFalse(sections.contains("0123456789abcdef"))
    }

    @Test
    fun noWireguardSectionsGivesEmptyResult() {
        val config = "!\ninterface Bridge0\n    ip address 192.168.20.1 255.255.255.0\n!\n"
        assertTrue(KeeneticCli.wireguardConfigSections(config).isEmpty())
    }

    @Test
    fun emptyOutputIsMarked() {
        val report = KeeneticCli.formatDiagnostics(listOf("components list" to CommandResult(0, "", "")))
        assertEquals("$ components list\n(пусто)", report)
    }
}
