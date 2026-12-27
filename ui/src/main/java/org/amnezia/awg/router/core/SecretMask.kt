package org.amnezia.awg.router.core

/** Маскирует секреты в строках, которые попадают в логи и на экран диагностики. */
object SecretMask {
    private val keyValue = Regex("""(?i)\b(private[-_ ]?key|preshared[-_ ]?key|password|passwd|secret|token)(\s*[:=]\s*)\S+""")
    private val base64Key = Regex("""\b[A-Za-z0-9+/]{42,43}=""")

    fun mask(text: String): String {
        val maskedValues = keyValue.replace(text) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}***"
        }
        return base64Key.replace(maskedValues, "***")
    }
}
