package org.amnezia.awg.util

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object FasonAccount {
    private const val PREFS = "fason_account"
    private const val KEY_SERVER = "server_url"
    private const val KEY_TOKEN = "token"
    private const val KEY_USERNAME = "username"

    private const val DEFAULT_SERVER = "https://gup.goloai.ru"

    fun getServerUrl(context: Context): String = DEFAULT_SERVER

    fun getToken(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TOKEN, null)

    fun getUsername(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_USERNAME, null)

    fun save(context: Context, serverUrl: String, token: String?, username: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SERVER, serverUrl.trim().trimEnd('/'))
            .putString(KEY_TOKEN, token)
            .putString(KEY_USERNAME, username)
            .apply()
    }

    fun clearToken(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().remove(KEY_TOKEN).remove(KEY_USERNAME).apply()
    }

    data class LoginResult(val token: String, val username: String, val role: String)
    data class VpnKeyResult(val config: String, val name: String, val address: String, val publicKey: String)

    sealed class LoginOutcome {
        data class Success(val result: LoginResult) : LoginOutcome()
        data class TwoFactorRequired(
            val challenge: String,
            val username: String,
            val methods: List<String>
        ) : LoginOutcome()
    }

    fun login(context: Context, serverUrl: String, username: String, password: String): LoginOutcome {
        val base = serverUrl.trim().trimEnd('/')
        val body = JSONObject().put("username", username).put("password", password).toString()
        val root = postJson("$base/api/auth/login", body, null)
        if (root.optBoolean("twoFactorRequired", false)) {
            val challenge = root.optString("challenge", "")
            if (challenge.isEmpty()) throw IllegalStateException("Сервер не вернул 2FA challenge")
            val methods = buildList {
                val arr = root.optJSONArray("twoFactorMethods")
                if (arr != null) for (i in 0 until arr.length()) add(arr.optString(i))
            }
            return LoginOutcome.TwoFactorRequired(
                challenge = challenge,
                username = root.optString("username", username),
                methods = methods
            )
        }
        val result = toLoginResult(root, username)
        save(context, base, result.token, result.username)
        return LoginOutcome.Success(result)
    }

    fun verifyTwoFactor(
        context: Context,
        serverUrl: String,
        challenge: String,
        code: String,
        useBackupCode: Boolean = false
    ): LoginResult {
        val base = serverUrl.trim().trimEnd('/')
        val endpoint = if (useBackupCode) "/api/auth/2fa/verify-backup-code" else "/api/auth/2fa/verify"
        val body = JSONObject().put("challenge", challenge).put("code", code).toString()
        val result = toLoginResult(postJson("$base$endpoint", body, null), "")
        save(context, base, result.token, result.username)
        return result
    }

    private fun toLoginResult(root: JSONObject, fallbackUsername: String): LoginResult {
        val data = root.optJSONObject("data") ?: root
        val token = data.optString("token", "")
        val user = data.optJSONObject("user") ?: data
        if (token.isEmpty()) throw IllegalStateException(root.optString("error", "Login failed"))
        val role = user.optString("role", "user")
        val uname = user.optString("username", fallbackUsername)
        return LoginResult(token, uname, role)
    }

    fun fetchVpnKey(context: Context): VpnKeyResult {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val root = getJson("$base/api/subscription/vpn-key", token)
        val data = root.optJSONObject("data") ?: throw IllegalStateException(root.optString("error", "No data"))
        val peer = data.optJSONObject("peer")
        val config = data.optString("config", "")
        if (config.isEmpty()) throw IllegalStateException("Сервер не вернул VPN-конфиг")
        return VpnKeyResult(
            config = config,
            name = peer?.optString("name", "GOLOAiVPN") ?: "GOLOAiVPN",
            address = peer?.optString("address", "") ?: "",
            publicKey = peer?.optString("publicKey", "") ?: ""
        )
    }

    fun isSessionValid(context: Context): Boolean {
        val token = getToken(context) ?: return false
        val conn = (URL("${getServerUrl(context)}/api/auth/me").openConnection() as HttpURLConnection)
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $token")
        return try {
            when (val code = conn.responseCode) {
                401, 403 -> false
                in 200..299 -> true
                else -> throw IllegalStateException("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun fetchEntitlements(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val root = getJson("$base/api/subscription/entitlements", token)
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun fetchDashboard(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val root = getJson("$base/api/dashboard", token)
        return root.optJSONObject("data") ?: throw IllegalStateException(root.optString("error", "Сервер не вернул данные дашборда"))
    }

    fun fetchVpnPanel(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val peers = getJson("$base/vpn-panel/v1/peers", token)
        val summary = getJson("$base/vpn-panel/v1/summary", token)
        val interfaces = getJson("$base/vpn-panel/v1/interfaces", token)
        val health = try {
            getJson("$base/vpn-panel/v1/health", token)
        } catch (e: Throwable) {
            JSONObject()
        }
        return JSONObject()
            .put("peers", peers)
            .put("summary", summary)
            .put("interfaces", interfaces)
            .put("health", health)
    }

    private fun postJson(url: String, body: String, token: String?): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Accept", "application/json")
        if (!token.isNullOrEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        OutputStreamWriter(conn.outputStream).use { it.write(body) }
        return readResponse(conn)
    }

    private fun getJson(url: String, token: String?): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("Accept", "application/json")
        if (!token.isNullOrEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        return readResponse(conn)
    }

    private fun readResponse(conn: HttpURLConnection): JSONObject {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
        val json = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", text.take(500)) }
        if (code !in 200..299) {
            val msg = json.optString("error", json.optString("message", "HTTP "))
            throw IllegalStateException(msg)
        }
        return json
    }
}
