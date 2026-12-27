package org.amnezia.awg.router.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvisioningEngineTest {
    private class FakeRunner(
        private val responses: (String) -> CommandResult,
    ) : CommandRunner {
        val executed = ArrayList<String>()
        override fun run(command: String): CommandResult {
            executed.add(command)
            return responses(command)
        }
    }

    private val caps = RouterCapabilities(hasAwg = true, hasAwgQuick = true, hasRcLocal = true)
    private val config = "[Interface]\nPrivateKey = secret\nAddress = 172.16.17.12/32\n[Peer]\nAllowedIPs = 172.16.17.0/24\n"

    @Test
    fun buildsPlanForAmneziawgRouter() {
        val plan = LinuxRouterPlan.build("awg_12", config, caps)
        assertEquals(listOf("config", "up", "autostart"), plan?.steps?.map { it.id })
        assertTrue(plan!!.steps.first().apply.contains("/etc/amneziawg/awg_12.conf"))
        assertTrue(plan.steps[1].apply == "awg-quick up awg_12")
    }

    @Test
    fun usesWireguardPathsWhenOnlyWireguardPresent() {
        val plan = LinuxRouterPlan.build("wg0", config, RouterCapabilities(hasWireguard = true))
        assertEquals(listOf("config", "up"), plan?.steps?.map { it.id })
        assertTrue(plan!!.steps.first().apply.contains("/etc/wireguard/wg0.conf"))
    }

    @Test
    fun sanitizesInterfaceName() {
        assertEquals("awg_12", LinuxRouterPlan.sanitizeInterfaceName("awg_12"))
        assertEquals("awg_router_1", LinuxRouterPlan.sanitizeInterfaceName("awg/router-1"))
        assertEquals("awgrouter", LinuxRouterPlan.sanitizeInterfaceName(""))
    }

    @Test
    fun skipsSatisfiedStepsOnRepeatRun() {
        val plan = ProvisioningPlan(
            "test",
            listOf(
                PlanStep("one", "Шаг 1", Risk.LOW, check = "check1", apply = "apply1"),
                PlanStep("two", "Шаг 2", Risk.LOW, check = "check2", apply = "apply2"),
            ),
        )
        val runner = FakeRunner { command ->
            when (command) {
                "check1" -> CommandResult(0, "ok", "")
                "check2" -> CommandResult(1, "", "not yet")
                else -> CommandResult(0, "applied", "")
            }
        }
        val result = ProvisioningEngine.apply(runner, plan)
        assertTrue(result.ok)
        assertEquals(
            listOf(ProvisioningEngine.Status.SATISFIED, ProvisioningEngine.Status.APPLIED),
            result.outcomes.map { it.status },
        )
        assertFalse(runner.executed.contains("apply1"))
        assertTrue(runner.executed.contains("apply2"))
    }

    @Test
    fun dryRunDoesNotApplyAnything() {
        val plan = ProvisioningPlan(
            "test",
            listOf(PlanStep("one", "Шаг 1", Risk.LOW, check = "check1", apply = "apply1")),
        )
        val runner = FakeRunner { command -> if (command == "check1") CommandResult(1, "", "") else CommandResult(0, "", "") }
        val result = ProvisioningEngine.apply(runner, plan, dryRun = true)
        assertTrue(result.ok)
        assertEquals(listOf("check1"), runner.executed)
        assertEquals(ProvisioningEngine.Status.PLANNED, result.outcomes.single().status)
    }

    @Test
    fun rollsBackAppliedStepsOnFailure() {
        val plan = ProvisioningPlan(
            "test",
            listOf(
                PlanStep("one", "Шаг 1", Risk.LOW, check = "check1", apply = "apply1", verify = "verify1", rollback = "rollback1"),
                PlanStep("two", "Шаг 2", Risk.MEDIUM, check = "check2", apply = "apply2", verify = "verify2", rollback = "rollback2"),
            ),
        )
        val runner = FakeRunner { command ->
            when (command) {
                "check1", "check2" -> CommandResult(1, "", "")
                "apply1", "verify1" -> CommandResult(0, "ok", "")
                "apply2" -> CommandResult(0, "ok", "")
                "verify2" -> CommandResult(1, "", "interface is down")
                else -> CommandResult(0, "", "")
            }
        }
        val result = ProvisioningEngine.apply(runner, plan)
        assertFalse(result.ok)
        assertTrue(result.rolledBack)
        assertEquals(
            listOf("rollback2", "rollback1"),
            runner.executed.filter { it.startsWith("rollback") },
        )
    }
}
