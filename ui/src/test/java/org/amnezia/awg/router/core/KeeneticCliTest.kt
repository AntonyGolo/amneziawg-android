package org.amnezia.awg.router.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    private val realRunningConfig = listOf(
        "!",
        "interface GigabitEthernet0",
        "    ip address 192.168.10.1 255.255.255.0",
        "!",
        "interface Wireguard0",
        "    security-level public",
        "    down",
        "!",
        "interface Wireguard1",
        "    description test",
        "    security-level public",
        "    ip address 10.10.10.1 255.255.240.0",
        "    ip tcp adjust-mss pmtu",
        "    up",
        "!",
    ).joinToString("\n")

    @Test
    fun parsesRealKeeneticWireguardInterfaces() {
        val interfaces = KeeneticCli.wireguardInterfaces(realRunningConfig)
        assertEquals(listOf("Wireguard0", "Wireguard1"), interfaces.map { it.name })

        val first = interfaces[0]
        assertEquals("", first.description)
        assertEquals("", first.address)
        assertFalse(first.enabled)
        assertFalse(first.hasPrivateKey)

        val second = interfaces[1]
        assertEquals("test", second.description)
        assertEquals("10.10.10.1/20", second.address)
        assertEquals("pmtu", second.mssClamp)
        assertTrue(second.enabled)
    }

    @Test
    fun picksNextFreeWireguardInterfaceName() {
        assertEquals("Wireguard2", KeeneticCli.nextWireguardInterfaceName(realRunningConfig))
        assertEquals(
            "Wireguard1",
            KeeneticCli.nextWireguardInterfaceName("interface Wireguard0\n    up\n!\n")
        )
        assertEquals("Wireguard0", KeeneticCli.nextWireguardInterfaceName("!\ninterface Bridge0\n    up\n"))
    }

    @Test
    fun reusesInterfaceConnectedToSameServer() {
        val serverKey = "fE2MJmXg+eNwYInTac45MSBxx40ZXox/YL9WFboBSXo="
        val config = listOf(
            "interface Wireguard1",
            "    description test",
            "    ip address 10.10.10.1 255.255.240.0",
            "    up",
            "!",
            "interface Wireguard2",
            "    description \"GOLOAi router access\"",
            "    security-level public",
            "    ip address 172.16.18.3 255.255.255.0",
            "    wireguard peer $serverKey",
            "        endpoint 157.22.205.217:51820",
            "        keepalive-interval 25",
            "    !",
            "    up",
            "!",
        ).joinToString("\n")
        val parsed = KeeneticCli.wireguardInterfaces(config)
        assertEquals(listOf(serverKey), parsed[1].peers)
        assertEquals("Wireguard2", KeeneticCli.chooseWireguardInterfaceName(config, serverKey))
        // Другой сервер — берём следующий свободный, чтобы не ломать чужой туннель.
        assertEquals("Wireguard0", KeeneticCli.chooseWireguardInterfaceName(config, "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="))
    }

    @Test
    fun refusesReconfigurationThroughOwnTunnel() {
        val config = listOf(
            "interface Wireguard2",
            "    ip address 172.16.18.3 255.255.255.0",
            "    up",
            "!",
        ).joinToString("\n")
        // SSH через туннель, новый адрес другой — отказываем.
        assertNotNull(KeeneticCli.tunnelSelfReconfigurationError(config, "Wireguard2", "172.16.18.3", "172.16.18.4"))
        // SSH по локальному адресу — можно.
        assertNull(KeeneticCli.tunnelSelfReconfigurationError(config, "Wireguard2", "192.168.10.1", "172.16.18.4"))
        // Адрес не меняется — можно.
        assertNull(KeeneticCli.tunnelSelfReconfigurationError(config, "Wireguard2", "172.16.18.3", "172.16.18.3"))
        // Новый интерфейс — можно.
        assertNull(KeeneticCli.tunnelSelfReconfigurationError(config, "Wireguard0", "172.16.18.3", "172.16.18.4"))
    }

    @Test
    fun detectsPrivateKeyInInterfaceSection() {
        val config = listOf(
            "interface Wireguard2",
            "    security-level public",
            "    wireguard private-key \"AAAA\"",
            "    up",
        ).joinToString("\n")
        val iface = KeeneticCli.wireguardInterfaces(config).single()
        assertTrue(iface.hasPrivateKey)
        assertTrue(iface.enabled)
    }

    @Test
    fun emptyOutputIsMarked() {
        val report = KeeneticCli.formatDiagnostics(listOf("components list" to CommandResult(0, "", "")))
        assertEquals("$ components list\n(пусто)", report)
    }
}
