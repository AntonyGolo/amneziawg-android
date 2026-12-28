package org.amnezia.awg.router.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeeneticPlanTest {
    private val peerConfig = listOf(
        "[Interface]",
        "# router-keenetic",
        "PrivateKey = qAM0NCbUNLnjkG//ZqqVlivHYgaWGkbH/aaaS5FKZ3g=",
        "Address = 172.16.18.3/32",
        "DNS = 1.1.1.1, 1.0.0.1",
        "MTU = 1280",
        "",
        "[Peer]",
        "PublicKey = fE2MJmXg+eNwYInTac45MSBxx40ZXox/YL9WFboBSXo=",
        "PresharedKey = loufJVbDrzKBoYRzxUv6D+6FG+0O6ZFYFt7P+NAiyfo=",
        "Endpoint = 157.22.205.217:51820",
        "AllowedIPs = 172.16.18.0/24, 172.16.17.0/24",
        "PersistentKeepalive = 25",
    ).joinToString("\n")

    @Test
    fun parsesPanelPeerConfig() {
        val config = KeeneticPlan.parseConfig(peerConfig)
        assertNotNull(config)
        config!!
        assertEquals("qAM0NCbUNLnjkG//ZqqVlivHYgaWGkbH/aaaS5FKZ3g=", config.privateKey)
        assertEquals("172.16.18.3", config.address)
        assertEquals(24, config.addressPrefix)
        assertEquals("fE2MJmXg+eNwYInTac45MSBxx40ZXox/YL9WFboBSXo=", config.serverPublicKey)
        assertEquals("loufJVbDrzKBoYRzxUv6D+6FG+0O6ZFYFt7P+NAiyfo=", config.presharedKey)
        assertEquals("157.22.205.217:51820", config.endpoint)
        assertEquals(listOf("172.16.18.0/24", "172.16.17.0/24"), config.allowedIps)
        assertEquals(25, config.keepalive)
    }

    @Test
    fun rejectsConfigWithoutPeer() {
        val broken = "[Interface]\nPrivateKey = abc\nAddress = 10.0.0.2/32\n"
        assertNull(KeeneticPlan.parseConfig(broken))
    }

    @Test
    fun convertsPrefixToMask() {
        assertEquals("255.255.255.0", KeeneticPlan.prefixToMask(24))
        assertEquals("255.255.240.0", KeeneticPlan.prefixToMask(20))
        assertEquals("255.255.255.255", KeeneticPlan.prefixToMask(32))
        assertEquals("0.0.0.0", KeeneticPlan.prefixToMask(0))
    }

    @Test
    fun buildsCommandsVerifiedOnRealKeenetic() {
        val config = KeeneticPlan.parseConfig(peerConfig)!!
        val plan = KeeneticPlan.build("Wireguard2", "GOLOAi router access", config)
        val commands = plan.steps.map { it.apply }

        assertTrue(commands.contains("interface Wireguard2"))
        assertTrue(commands.contains("interface Wireguard2 description \"GOLOAi router access\""))
        assertTrue(commands.contains("interface Wireguard2 security-level public"))
        assertTrue(commands.contains("interface Wireguard2 ip address 172.16.18.3 255.255.255.0"))
        assertTrue(commands.contains("interface Wireguard2 ip tcp adjust-mss pmtu"))
        assertTrue(commands.contains("interface Wireguard2 wireguard private-key ${config.privateKey}"))
        assertTrue(commands.contains("interface Wireguard2 wireguard peer ${config.serverPublicKey}"))
        assertTrue(commands.contains("interface Wireguard2 wireguard peer ${config.serverPublicKey} endpoint 157.22.205.217:51820"))
        assertTrue(commands.contains("interface Wireguard2 wireguard peer ${config.serverPublicKey} allow-ips 172.16.18.0 255.255.255.0"))
        assertTrue(commands.contains("interface Wireguard2 wireguard peer ${config.serverPublicKey} allow-ips 172.16.17.0 255.255.255.0"))
        // allow-ips не создаёт маршрут в таблице Keenetic — нужен статический маршрут, но только для чужих подсетей.
        assertTrue(commands.contains("ip route 172.16.17.0 255.255.255.0 Wireguard2"))
        assertFalse(commands.contains("ip route 172.16.18.0 255.255.255.0 Wireguard2"))
        assertEquals(
            "no ip route 172.16.17.0 255.255.255.0",
            plan.steps.first { it.id == "route-172.16.17.0/24" }.rollback,
        )
        assertTrue(commands.contains("interface Wireguard2 wireguard peer ${config.serverPublicKey} keepalive-interval 25"))
        assertTrue(commands.contains("interface Wireguard2 wireguard peer ${config.serverPublicKey} preshared-key ${config.presharedKey}"))
        assertTrue(commands.contains("interface Wireguard2 up"))
        assertTrue(commands.contains("system configuration save"))

        val create = plan.steps.first { it.id == "create" }
        assertEquals("show interface Wireguard2", create.check)
        assertEquals("no interface Wireguard2", create.rollback)
        assertEquals("show interface Wireguard2", plan.steps.first { it.id == "up" }.verify)
    }

    @Test
    fun skipsExistingInterfaceAndRollsBackOnFailure() {
        val config = KeeneticPlan.parseConfig(peerConfig)!!
        val plan = KeeneticPlan.build("Wireguard2", "test", config)
        val commands = ArrayList<String>()
        val runner = object : CommandRunner {
            override fun run(command: String): CommandResult {
                commands.add(command)
                // Интерфейс уже существует, но сохранение конфигурации падает.
                if (command == "system configuration save") return CommandResult(1, "", "save failed")
                return CommandResult(0, "", "")
            }
        }
        val result = ProvisioningEngine.apply(runner, plan)
        assertFalse(result.ok)
        // Шаг создания пропущен как уже выполненный, а откатывать нечего.
        assertFalse(commands.contains("interface Wireguard2"))
        assertEquals(ProvisioningEngine.Status.SATISFIED, result.outcomes.first().status)
        assertTrue(result.rolledBack)
    }
}
