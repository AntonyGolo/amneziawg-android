package org.amnezia.awg.router.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterProbeTest {
    private val openwrtProbe = """
#UN
Linux OpenWrt 5.15.150 #0 SMP Mon Feb 12 12:00:00 2024 aarch64 GNU/Linux
#AR
aarch64
#OSR
NAME="OpenWrt"
VERSION="23.05.3"
#OWR
DISTRIB_ID='OpenWrt'
DISTRIB_DESCRIPTION='OpenWrt 23.05.3 r23809-234f1a2efa'
DISTRIB_ARCH='aarch64_cortex-a53'
#MOD
Xiaomi Mi Router 4A Gigabit Edition
#RCL
yes
#BIN
yes:awg
yes:awg-quick
no:wg
no:wg-quick
yes:opkg
no:systemctl
no:uci
#END
""".trimIndent()

    @Test
    fun parsesLinuxProbe() {
        val probe = RouterProbe.parseLinuxProbe(openwrtProbe)
        assertEquals("OpenWrt 23.05.3 r23809-234f1a2efa", probe.openwrtRelease.lines().first { it.startsWith("DISTRIB_DESCRIPTION") }.substringAfter("=").trim('\''))
        assertEquals("Xiaomi Mi Router 4A Gigabit Edition", probe.model)
        assertTrue(probe.hasRcLocal)
        assertTrue(probe.binaries.contains("awg-quick"))
        assertFalse(probe.binaries.contains("systemctl"))
    }

    @Test
    fun classifiesOpenWrtWithAmneziawgAsFullSupport() {
        val info = RouterProbe.classify(RouterProbe.parseLinuxProbe(openwrtProbe))
        assertEquals(RouterPlatform.OPENWRT, info.platform)
        assertEquals("Xiaomi Mi Router 4A Gigabit Edition", info.model)
        assertEquals("OpenWrt 23.05.3 r23809-234f1a2efa", info.osVersion)
        assertEquals("aarch64", info.architecture)
        assertTrue(info.capabilities.hasAwgQuick)
        assertTrue(info.capabilities.hasPackageManager)
        assertEquals(SupportLevel.FULL, info.capabilities.supportLevel)
    }

    @Test
    fun wireguardOnlyRouterIsPartialSupport() {
        val probe = RouterProbe.LinuxProbe(
            uname = "Linux router 5.10.0 #1 SMP armv7l GNU/Linux",
            osRelease = "PRETTY_NAME=\"Debian 12\"",
            binaries = setOf("wg", "wg-quick"),
        )
        val info = RouterProbe.classify(probe)
        assertEquals(RouterPlatform.LINUX, info.platform)
        assertEquals(SupportLevel.PARTIAL, info.capabilities.supportLevel)
        assertFalse(info.capabilities.canAutoConfigure)
    }

    @Test
    fun shellWithoutVpnToolsIsGeneric() {
        val probe = RouterProbe.LinuxProbe(uname = "Linux router 4.9.0 armv7l GNU/Linux")
        assertEquals(SupportLevel.GENERIC, RouterProbe.classify(probe).capabilities.supportLevel)
    }

    @Test
    fun recognisesKeenetic() {
        val info = RouterProbe.classifyKeenetic("KeeneticOS version 4.1.2 built at ...")
        assertNotNull(info)
        assertEquals(RouterPlatform.KEENETIC, info?.platform)
    }

    @Test
    fun parsesKeeneticVersionAndModel() {
        val output = """
            KeeneticOS 4.2.1
            
              device: Giga (KN-1010)
              ndms: 4.2.1
        """.trimIndent()
        val info = RouterProbe.classifyKeenetic(output)
        assertNotNull(info)
        assertEquals("4.2.1", info?.osVersion)
        assertEquals("Giga (KN-1010)", info?.model)
        assertEquals(SupportLevel.GENERIC, info?.capabilities?.supportLevel)
    }

    @Test
    fun parsesRealKeeneticShowVersion() {
        val output = listOf(
            "\u001B[K",
            "          release: 5.01.C.5.0-0",
            "          sandbox: preview",
            "            title: 5.1.5",
            "             arch: aarch64",
            "              ndm: ",
            "                exact: 0-5a4d88b767",
            "           components: acl,base,chilli,",
            "                       dns-tls,openvpn,opkg,opkg-kmod-audio,",
            "                       vpnserver,wireguard,wpa-eap,",
            "                       zerotier",
            "     manufacturer: Keenetic Ltd.",
            "           vendor: Keenetic",
            "            model: WBR3000UAX (KN-4110)",
            "\u001B[K",
        ).joinToString("\n")
        val info = RouterProbe.classifyKeenetic(output)
        assertNotNull(info)
        assertEquals(RouterPlatform.KEENETIC, info?.platform)
        assertEquals("5.01.C.5.0-0", info?.osVersion)
        assertEquals("WBR3000UAX (KN-4110)", info?.model)
        assertEquals("aarch64", info?.architecture)
        assertTrue(info?.capabilities?.hasWireguard == true)
        assertTrue(info?.capabilities?.hasPackageManager == true)
        assertFalse(info?.capabilities?.canAutoConfigure == true)
        assertEquals(SupportLevel.PARTIAL, info?.capabilities?.supportLevel)
    }

    @Test
    fun recognisesRouterOs() {
        val info = RouterProbe.classifyRouterOs(
            "uptime: 1h\nversion: 7.14.3 (stable)\nboard-name: RB5009UG+S+\nplatform: MikroTik\narchitecture-name: arm64"
        )
        assertNotNull(info)
        assertEquals(RouterPlatform.ROUTEROS, info?.platform)
        assertEquals("7.14.3", info?.osVersion)
        assertEquals("RB5009UG+S+", info?.model)
    }

    @Test
    fun rejectsNonAsusOutput() {
        assertNull(RouterProbe.classifyAsus(""))
        assertNull(RouterProbe.classifyAsus("sh: nvram: not found"))
    }
}
