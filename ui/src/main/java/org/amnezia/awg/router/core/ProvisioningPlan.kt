package org.amnezia.awg.router.core

data class CommandResult(val exitCode: Int, val stdout: String, val stderr: String) {
    val ok: Boolean get() = exitCode == 0
    val text: String get() = stdout.ifBlank { stderr }
}

/** Транспорт выполнения команд на роутере (SSH в приложении, заглушка в тестах). */
interface CommandRunner {
    fun run(command: String): CommandResult
}

enum class Risk { LOW, MEDIUM, HIGH }

/**
 * Шаг плана настройки.
 *
 * [check] — read-only команда, возвращающая 0, если шаг уже выполнен (идемпотентность).
 * [apply] — изменяющая команда. [verify] — проверка результата после применения.
 * [rollback] — откат изменения шага.
 */
data class PlanStep(
    val id: String,
    val title: String,
    val risk: Risk,
    val check: String?,
    val apply: String,
    val verify: String? = null,
    val rollback: String? = null,
)

data class ProvisioningPlan(val title: String, val steps: List<PlanStep>)

object ProvisioningEngine {
    enum class Status { SATISFIED, PLANNED, APPLIED, FAILED, APPLIED_DESPITE_VERIFY }

    data class StepOutcome(val step: PlanStep, val status: Status, val output: String = "")

    data class Result(
        val ok: Boolean,
        val dryRun: Boolean,
        val outcomes: List<StepOutcome>,
        val error: String? = null,
        val rolledBack: Boolean = false,
    )

    /**
     * Применяет план: шаг, который уже выполнен ([PlanStep.check] вернул 0), пропускается.
     * При ошибке изменения или проверки откатывает уже применённые шаги в обратном порядке.
     */
    fun apply(
        runner: CommandRunner,
        plan: ProvisioningPlan,
        dryRun: Boolean = false,
        onStep: (StepOutcome) -> Unit = {},
    ): Result {
        val outcomes = ArrayList<StepOutcome>()
        val applied = ArrayList<PlanStep>()

        fun report(outcome: StepOutcome): StepOutcome {
            outcomes.add(outcome)
            onStep(outcome)
            return outcome
        }

        for (step in plan.steps) {
            val check = step.check
            if (check != null && runner.run(check).ok) {
                report(StepOutcome(step, Status.SATISFIED, "уже выполнено"))
                continue
            }
            if (dryRun) {
                report(StepOutcome(step, Status.PLANNED, "будет выполнено"))
                continue
            }
            val appliedResult = runner.run(step.apply)
            if (!appliedResult.ok) {
                report(StepOutcome(step, Status.FAILED, SecretMask.mask(appliedResult.text)))
                val rolledBack = rollbackAll(runner, applied)
                return Result(false, dryRun, outcomes, error = "шаг «${step.title}»: ${SecretMask.mask(appliedResult.text).trim()}", rolledBack = rolledBack)
            }
            val verify = step.verify
            if (verify != null) {
                val verifyResult = runner.run(verify)
                if (!verifyResult.ok) {
                    report(StepOutcome(step, Status.FAILED, "проверка не пройдена: ${SecretMask.mask(verifyResult.text).trim()}"))
                    val rolledBack = rollbackAll(runner, applied + step)
                    return Result(false, dryRun, outcomes, error = "проверка шага «${step.title}» не пройдена", rolledBack = rolledBack)
                }
            }
            applied.add(step)
            report(StepOutcome(step, Status.APPLIED, SecretMask.mask(appliedResult.text).trim()))
        }
        return Result(true, dryRun, outcomes)
    }

    private fun rollbackAll(runner: CommandRunner, applied: List<PlanStep>): Boolean {
        var ok = true
        for (step in applied.asReversed()) {
            val rollback = step.rollback ?: continue
            val result = runner.run(rollback)
            if (!result.ok) ok = false
        }
        return ok
    }
}
