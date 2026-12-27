package org.amnezia.awg.router.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterConfigRewriterTest {
    private val clientConfig = listOf(
        "[Interface]",
        "# router-home",
        "PrivateKey = private-key-value",
        "Address = 172.16.17.12/32",
        "DNS = 1.1.1.1, 1.0.0.1",
        "MTU = 1280",
        "Jc = 5",
        "Jmin = 10",
        "Jmax = 50",
        "S1 = 30",
        "H1 = 123456",
        "I1 = <b 0x01>",
        "",
        "[Peer]",
        "PublicKey = public-key-value",
        "PresharedKey = preshared-key-value",
        "Endpoint = 157.22.205.217:443",
        "AllowedIPs = 0.0.0.0/0",
        "PersistentKeepalive = 25",
    ).joinToString("\n")

    @Test
    fun limitsRouterTrafficToTunnelSubnet() {
        val result = RouterConfigRewriter.forRouter(clientConfig)
        assertEquals("172.16.17.12", result.tunnelIp)
        assertEquals("172.16.17.0/24", result.tunnelCidr)
        assertTrue(result.config.contains("AllowedIPs = 172.16.17.0/24"))
        assertFalse(result.config.contains("AllowedIPs = 0.0.0.0/0"))
    }

    @Test
    fun addsExtraTunnelSubnetsForRouterSideRouting() {
        val result = RouterConfigRewriter.forRouter(
            clientConfig,
            extraAllowedIps = listOf("172.16.17.0/24", "10.0.0.0/24"),
        )
        assertTrue(result.config.contains("AllowedIPs = 172.16.17.0/24, 10.0.0.0/24"))
        assertFalse(result.config.contains("0.0.0.0/0"))
    }

    @Test
    fun keepsObfuscationCaseUntouched() {
        val result = RouterConfigRewriter.forRouter(clientConfig)
        for (line in listOf("Jc = 5", "Jmin = 10", "Jmax = 50", "S1 = 30", "H1 = 123456", "I1 = <b 0x01>")) {
            assertTrue("потеряна строка $line", result.config.contains(line))
        }
    }

    @Test
    fun fullTunnelOptionKeepsDefaultRoute() {
        val result = RouterConfigRewriter.forRouter(clientConfig, keepFullTunnel = true)
        assertTrue(result.config.contains("AllowedIPs = 0.0.0.0/0"))
    }

    @Test
    fun dropsIpv6DefaultRoute() {
        val withV6 = clientConfig.replace("AllowedIPs = 0.0.0.0/0", "AllowedIPs = 0.0.0.0/0, ::/0")
        assertFalse(RouterConfigRewriter.forRouter(withV6, keepFullTunnel = true).config.contains("::/0"))
    }

    @Test
    fun isIdempotent() {
        val once = RouterConfigRewriter.forRouter(clientConfig).config
        val twice = RouterConfigRewriter.forRouter(once).config
        assertEquals(once, twice)
        assertFalse(RouterConfigRewriter.forRouter(once).changed)
    }

    @Test
    fun addsKeepaliveWhenMissing() {
        val withoutKeepalive = clientConfig.replace("PersistentKeepalive = 25\n", "")
            .replace("\nPersistentKeepalive = 25", "")
        val result = RouterConfigRewriter.forRouter(withoutKeepalive)
        assertTrue(result.config.contains("PersistentKeepalive = 25"))
    }
}
