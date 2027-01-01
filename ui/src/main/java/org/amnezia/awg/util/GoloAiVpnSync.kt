package org.amnezia.awg.util

import android.content.Context
import android.util.Log
import org.amnezia.awg.Application
import org.amnezia.awg.config.Config
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * Тихо подтягивает актуальный VPN-ключ из аккаунта GOLOAi и обновляет туннель.
 * Нужно для перевода пользователей на новую защиту 3.1 без ручных действий:
 * сервер сам выдаёт новый конфиг, приложение его применяет.
 */
object GoloAiVpnSync {
    private const val TAG = "GoloAiVpnSync"

    /** @return true, если конфиг туннеля изменился (или туннель создан). */
    suspend fun sync(context: Context): Boolean {
        if (GoloAiAccount.getToken(context).isNullOrEmpty()) return false
        val key = try {
            GoloAiAccount.fetchVpnKey(context)
        } catch (e: Throwable) {
            Log.d(TAG, "VPN key sync skipped: ${e.message}")
            return false
        }
        val tunnelName = sanitizeName(key.name.ifEmpty { "GOLOAiVPN" })
        val config = Config.parse(ByteArrayInputStream(key.config.toByteArray(StandardCharsets.UTF_8)))
        val manager = Application.getTunnelManager()
        val existing = manager.getTunnels().firstOrNull { it.name == tunnelName }
        if (existing == null) {
            val tunnel = manager.create(tunnelName, config)
            manager.setLastUsedTunnel(tunnel)
            Log.i(TAG, "VPN tunnel created: $tunnelName")
            return true
        }
        val current = runCatching { manager.getTunnelConfig(existing) }.getOrNull()
        if (current == config) return false
        manager.setTunnelConfig(existing, config)
        manager.setLastUsedTunnel(existing)
        Log.i(TAG, "VPN tunnel config updated: $tunnelName")
        return true
    }

    // Tunnel.NAME_PATTERN допускает только [a-zA-Z0-9_=+.-] и не длиннее 15 символов.
    fun sanitizeName(name: String): String {
        val cleaned = name.replace(Regex("[^a-zA-Z0-9_=+.-]"), "_").trim('_')
        return cleaned.ifEmpty { "GOLOAiVPN" }.take(15)
    }
}
