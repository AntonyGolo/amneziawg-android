package org.amnezia.awg.router

import org.amnezia.awg.router.core.CommandResult
import org.amnezia.awg.router.core.CommandRunner
import org.amnezia.awg.router.core.RouterPlatform
import org.amnezia.awg.router.core.RouterProbe
import org.amnezia.awg.router.core.SupportLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterDetectorTest {

    private class FakeRunner(private val handler: (String) -> CommandResult) : CommandRunner {
        val commands = ArrayList<String>()
        override fun run(command: String): CommandResult {
            commands.add(command)
            return handler(command)
        }
    }

    @Test
    fun keeneticCliDetectedWithoutPosixShell() {
        val runner = FakeRunner { command ->
            when {
                command.startsWith("uname") ->
                    CommandResult(127, "", "sh: uname: not found")
                command == "show version" ->
                    CommandResult(0, "KeeneticOS 4.2.1\n  device: Giga (KN-1010)\n", "")
                else -> CommandResult(1, "", "")
            }
        }
        val info = RouterDetector.detect(runner)
        assertEquals(RouterPlatform.KEENETIC, info.platform)
        assertEquals("4.2.1", info.osVersion)
        assertEquals("Giga (KN-1010)", info.model)
        assertEquals(SupportLevel.GENERIC, info.capabilities.supportLevel)
        assertTrue(info.diagnostics.contains("show version"))
        // Редиректы ломают CLI Keenetic — команд с 2>/dev/null быть не должно.
        assertTrue(runner.commands.none { it.contains("2>/dev/null") })
        // Тяжёлый POSIX-зонд не отправляется, пока не подтверждён Linux-шелл.
        assertTrue(runner.commands.none { it.contains(RouterProbe.MARKER_END) })
    }

    @Test
    fun openWrtDetectedWithFullSupport() {
        val probeOutput = """
            #UN
            Linux OpenWrt 5.15.150 #0 SMP aarch64 GNU/Linux
            #AR
            aarch64
            #OSR
            NAME="OpenWrt"
            #OWR
            DISTRIB_DESCRIPTION='OpenWrt 23.05.3 r23809-234f1a2efa'
            #MOD
            Xiaomi Mi Router 4A Gigabit Edition
            #RCL
            yes
            #BIN
            yes:awg-quick
            yes:opkg
            #END
        """.trimIndent()
        val runner = FakeRunner { command ->
            when {
                command.startsWith("uname") ->
                    CommandResult(0, "Linux OpenWrt 5.15.150 #0 SMP aarch64 GNU/Linux", "")
                else -> CommandResult(0, probeOutput, "")
            }
        }
        val info = RouterDetector.detect(runner)
        assertEquals(RouterPlatform.OPENWRT, info.platform)
        assertEquals(SupportLevel.FULL, info.capabilities.supportLevel)
    }

    @Test
    fun unknownPlatformKeepsDiagnostics() {
        val runner = FakeRunner { CommandResult(1, "", "unknown command") }
        val info = RouterDetector.detect(runner)
        assertEquals(RouterPlatform.UNKNOWN, info.platform)
        assertTrue(info.diagnostics.isNotEmpty())
    }
}
