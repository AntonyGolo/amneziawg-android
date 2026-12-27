package org.amnezia.awg.router.core

/**
 * Разбор ответов CLI KeeneticOS. Только чтение: набор команд диагностики
 * ничего не меняет на роутере.
 */
object KeeneticCli {
    // `components list` не включаем: CLI отдаёт его постранично и обрывает с кодом 122,
    // а полный список установленных компонентов уже есть в `show version`.
    val DIAGNOSTIC_COMMANDS = listOf("show version", "show interface")

    private val SECTION_LINE = Regex("^[A-Za-z0-9_-]+:")
    private val ANSI = Regex("\u001B\\[[0-9;?]*[A-Za-z]")

    /** В выводе CLI Keenetic есть управляющие последовательности (`ESC[K`) — в отчёте они лишние. */
    fun stripAnsi(text: String): String = ANSI.replace(text, "")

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
                append(stripAnsi(result.stdout).trim())
                if (result.stderr.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append("! ").append(stripAnsi(result.stderr).trim())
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
        val lines = stripAnsi(showVersion).replace("\r\n", "\n").split("\n")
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

    /**
     * Вырезает из `show running-config` секции верхнего уровня про WireGuard
     * (интерфейсы `interface Wireguard*` и т.п.) и маскирует секреты.
     * Остальной конфиг (пароли PPPoE, Wi-Fi, DDNS) в отчёт не попадает.
     */
    fun wireguardConfigSections(runningConfig: String, limit: Int = 4000): String {
        val lines = stripAnsi(runningConfig).replace("\r\n", "\n").split("\n")
        val blocks = ArrayList<StringBuilder>()
        var current: StringBuilder? = null
        for (line in lines) {
            val topLevel = line.isNotEmpty() && !line[0].isWhitespace()
            if (topLevel) {
                current = if (line.startsWith("!")) null else StringBuilder(line)
                current?.let { blocks.add(it) }
                continue
            }
            current?.append('\n')?.append(line)
        }
        return blocks
            .map { it.toString() }
            .filter { it.contains("wireguard", ignoreCase = true) }
            .joinToString("\n\n") { SecretMask.mask(it.trimEnd()) }
            .take(limit)
    }
}
