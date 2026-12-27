package org.amnezia.awg.router

import org.amnezia.awg.router.core.CommandRunner
import org.amnezia.awg.router.core.RouterInfo
import org.amnezia.awg.router.core.RouterPlatform
import org.amnezia.awg.router.core.RouterProbe

/**
 * Определение платформы и возможностей роутера по SSH. Все команды — только чтение.
 */
object RouterDetector {
    fun detect(runner: CommandRunner): RouterInfo {
        val linux = runner.run(RouterProbe.LINUX_PROBE_COMMAND)
        if (RouterProbe.hasProbeMarkers(linux.stdout)) {
            return RouterProbe.classify(RouterProbe.parseLinuxProbe(linux.stdout))
        }

        val uname = runner.run("uname -a 2>/dev/null")
        if (uname.ok && uname.stdout.contains("Linux")) {
            val probe = RouterProbe.LinuxProbe(uname = uname.stdout.trim())
            return RouterProbe.classify(probe)
        }

        val keenetic = runner.run("show version 2>/dev/null")
        if (keenetic.ok) {
            RouterProbe.classifyKeenetic(keenetic.text)?.let { return it }
        }

        val routerOs = runner.run("/system resource print 2>/dev/null")
        if (routerOs.ok) {
            RouterProbe.classifyRouterOs(routerOs.text)?.let { return it }
        }

        val asus = runner.run("nvram get productid 2>/dev/null")
        if (asus.ok) {
            RouterProbe.classifyAsus(asus.stdout)?.let { return it }
        }

        return RouterInfo(platform = RouterPlatform.UNKNOWN)
    }
}
