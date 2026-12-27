package org.amnezia.awg.router.core

/**
 * Перевод технических ошибок сервера и SSH в понятные пользователю сообщения.
 * Чистая логика — проверяется юнит-тестами.
 */
object ServerErrors {
    fun friendly(raw: String): String {
        val text = raw.trim()
        val lower = text.lowercase()
        return when {
            lower.contains("does not include vpn key creation") ||
                lower.contains("does not include vpn keys") ->
                "На активном тарифе не включено создание VPN-ключей. " +
                    "Активируйте пакет с VPN-ключами (в админ-панели или в разделе «Тарифы») " +
                    "или войдите под администратором."

            lower.contains("vpn key limit") ->
                "Достигнут лимит VPN-ключей активного тарифа. Освободите ключ или расширьте пакет."

            lower.contains("vpn panel access is not enabled") ->
                "VPN-панель недоступна для этой учётной записи."

            lower.contains("auth fail") || lower.contains("authentication fail") ->
                "SSH: неверный логин или пароль."

            lower.contains("connection refused") ->
                "SSH: подключение отклонено — порт закрыт или SSH выключен на роутере."

            lower.contains("timeout") || lower.contains("timed out") ->
                "SSH: истекло время ожидания. Проверьте, что телефон в той же сети, что и роутер."

            lower.contains("unknownhost") || lower.contains("no such host") ->
                "SSH: адрес роутера не найден."

            else -> text.ifEmpty { "неизвестная ошибка" }
        }
    }
}
