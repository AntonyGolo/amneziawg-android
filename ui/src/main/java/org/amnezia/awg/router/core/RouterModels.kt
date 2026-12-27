package org.amnezia.awg.router.core

import org.json.JSONObject

enum class RouterPlatform(val label: String) {
    OPENWRT("OpenWrt"),
    KEENETIC("KeeneticOS"),
    ROUTEROS("RouterOS"),
    ASUSWRT("Asuswrt"),
    LINUX("Linux"),
    UNKNOWN("Неизвестно"),
    ;

    companion object {
        fun fromName(name: String?): RouterPlatform =
            entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}

enum class SupportLevel(val label: String) {
    /** Туннель настраивается по SSH автоматически. */
    FULL("Полная настройка"),

    /** Роутер поддерживает только ручной импорт готового конфига или требует доустановки пакетов. */
    PARTIAL("Частичная"),

    /** Доступна только диагностика по SSH, конфиг задаётся вручную. */
    GENERIC("Только диагностика"),

    /** Ни SSH, ни подходящего клиента — приложение ничего не настраивает. */
    UNSUPPORTED("Не поддерживается"),
}

data class RouterCapabilities(
    val shell: Boolean = false,
    val hasAwg: Boolean = false,
    val hasAwgQuick: Boolean = false,
    val hasWireguard: Boolean = false,
    val hasPackageManager: Boolean = false,
    val hasSystemd: Boolean = false,
    val hasRcLocal: Boolean = false,
) {
    /** Автоматическая настройка возможна через `awg-quick` (AmneziaWG) на шелле. */
    val canAutoConfigure: Boolean
        get() = shell && (hasAwgQuick || hasAwg)

    val supportLevel: SupportLevel
        get() = when {
            canAutoConfigure -> SupportLevel.FULL
            hasAwg || hasWireguard || hasPackageManager -> SupportLevel.PARTIAL
            shell -> SupportLevel.GENERIC
            else -> SupportLevel.UNSUPPORTED
        }
}

data class RouterInfo(
    val platform: RouterPlatform = RouterPlatform.UNKNOWN,
    val model: String = "",
    val osVersion: String = "",
    val architecture: String = "",
    val hostname: String = "",
    val capabilities: RouterCapabilities = RouterCapabilities(),
    /** Короткий след зондирования: что ответил роутер на пробные команды (для диагностики). */
    val diagnostics: String = "",
)

/**
 * Сохранённый роутер. [password] лежит только в шифрованном хранилище
 * (EncryptedSharedPreferences) и никогда не попадает в логи и UI.
 */
data class RouterProfile(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val platform: RouterPlatform,
    val model: String,
    val osVersion: String,
    val hostKey: String,
    val supportLevel: SupportLevel,
    val tunnelInterface: String,
    val tunnelIp: String,
    val peerName: String,
    val peerPublicKey: String,
    val config: String,
    val autoConfigured: Boolean,
    val createdAt: Long,
) {
    val webUrl: String
        get() = "http://${tunnelIp.ifEmpty { host }}"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("host", host)
        .put("port", port)
        .put("username", username)
        .put("password", password)
        .put("platform", platform.name)
        .put("model", model)
        .put("osVersion", osVersion)
        .put("hostKey", hostKey)
        .put("supportLevel", supportLevel.name)
        .put("tunnelInterface", tunnelInterface)
        .put("tunnelIp", tunnelIp)
        .put("peerName", peerName)
        .put("peerPublicKey", peerPublicKey)
        .put("config", config)
        .put("autoConfigured", autoConfigured)
        .put("createdAt", createdAt)

    companion object {
        fun fromJson(json: JSONObject?): RouterProfile? {
            val id = json?.optString("id").orEmpty()
            if (id.isEmpty()) return null
            return RouterProfile(
                id = id,
                name = json?.optString("name").orEmpty(),
                host = json?.optString("host").orEmpty(),
                port = json?.optInt("port", 22) ?: 22,
                username = json?.optString("username").orEmpty(),
                password = json?.optString("password").orEmpty(),
                platform = RouterPlatform.fromName(json?.optString("platform")),
                model = json?.optString("model").orEmpty(),
                osVersion = json?.optString("osVersion").orEmpty(),
                hostKey = json?.optString("hostKey").orEmpty(),
                supportLevel = SupportLevel.entries.firstOrNull { it.name == json?.optString("supportLevel") }
                    ?: SupportLevel.GENERIC,
                tunnelInterface = json?.optString("tunnelInterface").orEmpty(),
                tunnelIp = json?.optString("tunnelIp").orEmpty(),
                peerName = json?.optString("peerName").orEmpty(),
                peerPublicKey = json?.optString("peerPublicKey").orEmpty(),
                config = json?.optString("config").orEmpty(),
                autoConfigured = json?.optBoolean("autoConfigured", false) ?: false,
                createdAt = json?.optLong("createdAt", 0L) ?: 0L,
            )
        }
    }
}
