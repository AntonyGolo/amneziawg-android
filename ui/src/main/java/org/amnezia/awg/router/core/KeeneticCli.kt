package org.amnezia.awg.router.core

/**
 * Разбор ответов CLI KeeneticOS. Только чтение: набор команд диагностики
 * ничего не меняет на роутере.
 */
object KeeneticCli {
    val DIAGNOSTIC_COMMANDS = listOf("show version", "components list", "show interface")

    private val SECTION_LINE = Regex("^[A-Za-z0-9_-]+:")

    fun formatDiagnostics(
        results: List<Pair<String, CommandResult>>,
        perCommandLimit: Int = 4000,
        totalLimit: Int = 12000,
    ): String {
        val builder = StringBuilder()
        for ((command, result) in results) {
            builder.append("$ ").append(command)
            if (!result.ok) builder.append(" [код ").append(result.exitCode).append(']')
            builder.append('\n')
            val body = buildString {
                append(result.stdout.trim())
                if (result.stderr.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append("! ").append(result.stderr.trim())
                }
            }.trim()
            if (body.isEmpty()) builder.append("(пусто)")
            else builder.append(body.take(perCommandLimit))
            builder.append("\n\n")
        }
        return builder.toString().trim().take(totalLimit)
    }

    /** Список установленных компонентов из `show version` (секция `components:`). */
    fun componentsFromVersion(showVersion: String): List<String> {
        val lines = showVersion.replace("\r\n", "\n").split("\n")
        val start = lines.indexOfFirst { it.trim().startsWith("components:") }
        if (start < 0) return emptyList()
        val collected = StringBuilder(lines[start].trim().substringAfter("components:"))
        for (index in start + 1 until lines.size) {
            val trimmed = lines[index].trim()
            if (trimmed.isEmpty()) continue
            if (SECTION_LINE.containsMatchIn(trimmed)) break
            collected.append(',').append(trimmed)
        }
        return collected.toString()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains(':') && !it.contains(' ') }
            .distinct()
    }

    fun hasComponent(components: List<String>, name: String): Boolean =
        components.any { it.equals(name, ignoreCase = true) }

    fun wireguardComponentPresent(components: List<String>): Boolean =
        components.any { it.contains("wireguard", ignoreCase = true) }
}
