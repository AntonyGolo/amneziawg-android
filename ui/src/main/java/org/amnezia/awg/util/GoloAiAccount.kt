package org.amnezia.awg.util

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.amnezia.awg.lock.AppLock
import org.amnezia.awg.lock.AppLockStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object GoloAiAccount {
    private const val PREFS = "goloai_account"
    private const val SECURE_PREFS = "goloai_account_secure"
    private const val LEGACY_PREFS = "fason_account"
    private const val LEGACY_SECURE_PREFS = "fason_account_secure"
    private const val KEY_SERVER = "server_url"
    private const val KEY_TOKEN = "token"
    private const val KEY_USERNAME = "username"
    private const val KEY_ROLE = "role"
    private const val KEY_PERMISSIONS = "permissions"

    private const val DEFAULT_SERVER = "https://gup.goloai.ru"

    private var cachedPrefs: SharedPreferences? = null

    private fun prefs(context: Context): SharedPreferences {
        val app = context.applicationContext
        cachedPrefs?.let { return it }
        val legacy = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val secure = try {
            val masterKey = MasterKey.Builder(app)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                app,
                SECURE_PREFS,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Throwable) {
            legacy
        }
        if (secure !== legacy) {
            if (secure.all.isEmpty()) {
                migrateFrom(app, secure, LEGACY_SECURE_PREFS, encrypted = true)
                migrateFrom(app, secure, LEGACY_PREFS, encrypted = false)
            }
            migrateFrom(app, secure, PREFS, encrypted = false)
        }
        cachedPrefs = secure
        return secure
    }

    private fun migrateFrom(app: Context, target: SharedPreferences, name: String, encrypted: Boolean) {
        val source = try {
            if (encrypted) {
                val masterKey = MasterKey.Builder(app)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    app,
                    name,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } else {
                app.getSharedPreferences(name, Context.MODE_PRIVATE)
            }
        } catch (e: Throwable) {
            return
        }
        if (source.all.isEmpty()) return
        val editor = target.edit()
        source.all.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
            }
        }
        editor.apply()
        source.edit().clear().apply()
    }

    fun getServerUrl(context: Context): String = DEFAULT_SERVER

    fun getToken(context: Context): String? = prefs(context).getString(KEY_TOKEN, null)

    fun getUsername(context: Context): String? = prefs(context).getString(KEY_USERNAME, null)

    fun getRole(context: Context): String = prefs(context).getString(KEY_ROLE, "user") ?: "user"

    fun getPermissions(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_PERMISSIONS, null) ?: return emptySet()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
        val result = HashSet<String>()
        for (i in 0 until array.length()) result.add(array.optString(i))
        return result
    }

    /**
     * Права всегда берутся из актуального набора, полученного с сервера (логин / /api/auth/me).
     * Обход через роль «admin» намеренно убран: сервер сам выдаёт админу полный список прав,
     * поэтому «залипшая» локальная роль больше не открывает разделы сверх тарифа пользователя.
     */
    fun hasPermission(context: Context, permission: String): Boolean =
        getPermissions(context).contains(permission)

    fun isAdmin(context: Context): Boolean = getRole(context) == "admin"

    fun save(
        context: Context,
        serverUrl: String,
        token: String?,
        username: String?,
        role: String? = null,
        permissions: Collection<String>? = null
    ) {
        val editor = prefs(context).edit()
            .putString(KEY_SERVER, serverUrl.trim().trimEnd('/'))
            .putString(KEY_TOKEN, token)
            .putString(KEY_USERNAME, username)
        if (role != null) editor.putString(KEY_ROLE, role)
        if (permissions != null) editor.putString(KEY_PERMISSIONS, JSONArray(permissions.toList()).toString())
        editor.apply()
    }

    fun clearToken(context: Context) {
        prefs(context).edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USERNAME)
            // Явно сбрасываем роль и права, чтобы «залипшая» роль admin
            // не давала доступ к разделам сверх тарифа следующего пользователя.
            .remove(KEY_ROLE)
            .remove(KEY_PERMISSIONS)
            .apply()
    }

    fun logout(context: Context) {
        val token = getToken(context)
        if (!token.isNullOrEmpty()) {
            runCatching { postJson("${getServerUrl(context)}/api/auth/logout", "{}", token) }
        }
        clearToken(context)
        AppLockStore.clear(context)
        AppLock.reset()
    }

    fun registerStatus(context: Context, serverUrl: String): Boolean {
        val base = serverUrl.trim().trimEnd('/')
        val root = getJson("$base/api/auth/register/status", null)
        return root.optJSONObject("data")?.optBoolean("enabled", false) ?: false
    }

    fun register(context: Context, serverUrl: String, username: String, email: String, password: String): RegisterOutcome {
        val base = serverUrl.trim().trimEnd('/')
        val body = JSONObject()
            .put("username", username)
            .put("email", email)
            .put("password", password)
            .put("deviceId", GoloAiUpdater.deviceId(context))
            .toString()
        val root = postJson("$base/api/auth/register", body, null)
        val data = root.optJSONObject("data") ?: root
        if (data.optBoolean("requiresEmailVerification", false)) {
            return RegisterOutcome.VerificationRequired(
                username = data.optString("username", username),
                email = data.optString("email", email)
            )
        }
        val result = toLoginResult(root, username)
        save(context, base, result.token, result.username, result.role, result.permissions)
        return RegisterOutcome.Success(result)
    }

    /** Возвращает null, если email подтверждён, но аккаунт ещё ждёт проверки администратором. */
    fun verifyEmail(context: Context, serverUrl: String, identifier: String, code: String): LoginResult? {
        val base = serverUrl.trim().trimEnd('/')
        val body = JSONObject().put("identifier", identifier).put("code", code).toString()
        val root = postJson("$base/api/auth/verify-email", body, null)
        val data = root.optJSONObject("data") ?: root
        if (data.optBoolean("requiresAdminVerification", false)) return null
        val result = toLoginResult(root, identifier)
        save(context, base, result.token, result.username, result.role, result.permissions)
        return result
    }

    fun resendVerification(context: Context, serverUrl: String, identifier: String) {
        val base = serverUrl.trim().trimEnd('/')
        val body = JSONObject().put("identifier", identifier).toString()
        postJson("$base/api/auth/resend-verification", body, null)
    }

    /** Отправляет код восстановления пароля на email аккаунта. */
    fun requestPasswordReset(context: Context, serverUrl: String, identifier: String) {
        val base = serverUrl.trim().trimEnd('/')
        val body = JSONObject().put("identifier", identifier.trim()).toString()
        postJson("$base/api/auth/password-reset/request", body, null)
    }

    /** Подтверждает код из письма и задаёт новый пароль. Все старые сессии отзываются сервером. */
    fun resetPassword(context: Context, serverUrl: String, identifier: String, code: String, newPassword: String) {
        val base = serverUrl.trim().trimEnd('/')
        val body = JSONObject()
            .put("identifier", identifier.trim())
            .put("code", code.trim())
            .put("newPassword", newPassword)
            .toString()
        postJson("$base/api/auth/password-reset/verify", body, null)
    }

    data class LoginResult(val token: String, val username: String, val role: String, val permissions: List<String>)
    data class VpnKeyResult(val config: String, val name: String, val address: String, val publicKey: String)

    sealed class LoginOutcome {
        data class Success(val result: LoginResult) : LoginOutcome()
        data class TwoFactorRequired(
            val challenge: String,
            val username: String,
            val methods: List<String>
        ) : LoginOutcome()
    }

    sealed class RegisterOutcome {
        data class VerificationRequired(val username: String, val email: String) : RegisterOutcome()
        data class Success(val result: LoginResult) : RegisterOutcome()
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
        save(context, base, result.token, result.username, result.role, result.permissions)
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
        save(context, base, result.token, result.username, result.role, result.permissions)
        return result
    }

    private fun toLoginResult(root: JSONObject, fallbackUsername: String): LoginResult {
        val data = root.optJSONObject("data") ?: root
        val token = data.optString("token", "")
        val user = data.optJSONObject("user") ?: data
        if (token.isEmpty()) throw IllegalStateException(root.optString("error", "Login failed"))
        val role = user.optString("role", "user")
        val uname = user.optString("username", fallbackUsername)
        val permissions = buildList {
            val arr = data.optJSONArray("permissions") ?: user.optJSONArray("permissions")
            if (arr != null) for (i in 0 until arr.length()) add(arr.optString(i))
        }
        return LoginResult(token, uname, role, permissions)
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
                in 200..299 -> {
                    val text = conn.inputStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
                    runCatching {
                        val data = JSONObject(text).optJSONObject("data")
                        if (data != null) {
                            val permissions = buildList {
                                val arr = data.optJSONArray("permissions")
                                if (arr != null) for (i in 0 until arr.length()) add(arr.optString(i))
                            }
                            save(
                                context,
                                getServerUrl(context),
                                token,
                                data.optString("username", getUsername(context)),
                                data.optString("role", getRole(context)),
                                permissions
                            )
                        }
                    }
                    true
                }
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

    fun fetchProfile(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val root = getJson("$base/api/users/me", token)
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun searchKnowledgeBase(context: Context, query: String): JSONArray {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val url = if (query.isBlank()) "$base/api/ai/kb" else "$base/api/ai/kb/search?q=${java.net.URLEncoder.encode(query, "UTF-8")}"
        val root = getJson(url, token)
        return root.optJSONArray("data") ?: JSONArray()
    }

    fun fetchDashboard(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val root = getJson("$base/api/dashboard", token)
        return root.optJSONObject("data") ?: throw IllegalStateException(root.optString("error", "Сервер не вернул данные дашборда"))
    }

    fun fetchServerMetrics(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val root = getJson("$base/api/server/metrics/live", token)
        return root.optJSONObject("data") ?: throw IllegalStateException(root.optString("error", "Сервер не вернул метрики"))
    }

    // ---- VPN Panel ----

    private const val VPN_PANEL = "/vpn-panel/v1"

    fun fetchVpnPanel(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val peers = getJson("$base$VPN_PANEL/peers", token)
        val summary = getJson("$base$VPN_PANEL/summary", token)
        val interfaces = getJson("$base$VPN_PANEL/interfaces", token)
        val health = try {
            getJson("$base$VPN_PANEL/health", token)
        } catch (e: Throwable) {
            JSONObject()
        }
        return JSONObject()
            .put("peers", peers)
            .put("summary", summary)
            .put("interfaces", interfaces)
            .put("health", health)
    }

    fun fetchVpnInterfaces(context: Context): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        return getJson("$base$VPN_PANEL/interfaces", token)
    }

    fun createPeer(
        context: Context,
        name: String,
        interfaceName: String,
        limitGb: Double,
        profile: String,
        ownerUserId: String? = null,
    ): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val body = JSONObject()
            .put("name", name)
            .put("interface", interfaceName)
            .put("limitGb", limitGb)
            .put("profile", profile)
        if (ownerUserId != null) body.put("ownerUserId", ownerUserId)
        return requestJson("POST", "$base$VPN_PANEL/peers", token, body.toString())
    }

    fun renamePeer(context: Context, publicKey: String, name: String): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val body = JSONObject().put("name", name).toString()
        return requestJson("PATCH", "$base$VPN_PANEL/peers/${encodeKey(publicKey)}/name", token, body)
    }

    fun setPeerLimit(context: Context, publicKey: String, limitGb: Double): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val body = JSONObject().put("limitGb", limitGb).toString()
        return requestJson("PATCH", "$base$VPN_PANEL/peers/${encodeKey(publicKey)}/limit", token, body)
    }

    fun setPeerProfile(context: Context, publicKey: String, profile: String): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val body = JSONObject().put("profile", profile).toString()
        return requestJson("POST", "$base$VPN_PANEL/peers/${encodeKey(publicKey)}/profile", token, body)
    }

    fun setPeerEnabled(context: Context, publicKey: String, enabled: Boolean): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val action = if (enabled) "enable" else "disable"
        return requestJson("POST", "$base$VPN_PANEL/peers/${encodeKey(publicKey)}/$action", token, null)
    }

    fun removePeer(context: Context, publicKey: String): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        return requestJson("DELETE", "$base$VPN_PANEL/peers/${encodeKey(publicKey)}", token, null)
    }

    /** Регистрирует роутер, настроенный из приложения, чтобы он появился в десктоп-панели. */
    fun registerRouter(
        context: Context,
        name: String,
        host: String,
        platform: String,
        model: String,
        osVersion: String,
        tunnelInterface: String,
        tunnelIp: String,
        peerName: String,
        peerPublicKey: String,
        peerInterface: String,
        config: String,
        autoConfigured: Boolean,
    ): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val body = JSONObject()
            .put("name", name)
            .put("host", host)
            .put("platform", platform)
            .put("model", model)
            .put("osVersion", osVersion)
            .put("tunnelInterface", tunnelInterface)
            .put("tunnelIp", tunnelIp)
            .put("peerName", peerName)
            .put("peerPublicKey", peerPublicKey)
            .put("peerInterface", peerInterface)
            .put("config", config)
            .put("autoConfigured", autoConfigured)
            .toString()
        return requestJson("POST", "$base/api/routers/register", token, body)
    }

    fun unregisterRouter(context: Context, peerPublicKey: String): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        return requestJson("DELETE", "$base/api/routers/by-peer/${encodeKey(peerPublicKey)}", token, null)
    }

    fun fetchPeerConfig(context: Context, publicKey: String): String {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        val root = getJson("$base$VPN_PANEL/peers/${encodeKey(publicKey)}/config", token)
        return root.optString("config", "")
    }

    fun fetchPeerHistory(context: Context, publicKey: String): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        return getJson("$base$VPN_PANEL/peers/${encodeKey(publicKey)}/history?limit=200", token)
    }

    fun fetchPeerActivity(context: Context, publicKey: String): JSONObject {
        val base = getServerUrl(context)
        val token = getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")
        return getJson("$base$VPN_PANEL/peers/${encodeKey(publicKey)}/activity?days=30&limit=200", token)
    }

    // ---- Admin: users ----

    fun fetchUsers(context: Context): JSONArray {
        val root = getJson("${getServerUrl(context)}/api/users", tokenOrThrow(context))
        return root.optJSONArray("data") ?: JSONArray()
    }

    fun fetchPermissionsSchema(context: Context): JSONObject {
        val root = getJson("${getServerUrl(context)}/api/users/permissions-schema", tokenOrThrow(context))
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun createUser(
        context: Context,
        username: String,
        email: String,
        password: String,
        role: String,
        permissions: List<String>? = null,
        validityDays: Int? = null
    ): JSONObject {
        val body = JSONObject()
            .put("username", username)
            .put("email", email)
            .put("password", password)
            .put("role", role)
        if (permissions != null) body.put("permissions", JSONArray(permissions))
        if (validityDays != null) body.put("validityDays", validityDays)
        return requestJson("POST", "${getServerUrl(context)}/api/users", tokenOrThrow(context), body.toString())
    }

    fun updateUser(context: Context, id: String, body: JSONObject): JSONObject =
        requestJson("PUT", "${getServerUrl(context)}/api/users/${encodeKey(id)}", tokenOrThrow(context), body.toString())

    fun updateUserPermissions(context: Context, id: String, permissions: List<String>): JSONObject =
        requestJson(
            "PUT",
            "${getServerUrl(context)}/api/users/${encodeKey(id)}/permissions",
            tokenOrThrow(context),
            JSONObject().put("permissions", JSONArray(permissions)).toString()
        )

    fun resetUserPassword(context: Context, id: String, password: String): JSONObject =
        requestJson(
            "PUT",
            "${getServerUrl(context)}/api/users/${encodeKey(id)}/password",
            tokenOrThrow(context),
            JSONObject().put("password", password).toString()
        )

    fun getUserSecret(context: Context, id: String): String {
        val root = getJson("${getServerUrl(context)}/api/users/${encodeKey(id)}/secret", tokenOrThrow(context))
        return root.optJSONObject("data")?.optString("deviceSecret", "") ?: ""
    }

    fun regenerateUserSecret(context: Context, id: String): String {
        val root = requestJson(
            "POST",
            "${getServerUrl(context)}/api/users/${encodeKey(id)}/regenerate-secret",
            tokenOrThrow(context),
            null
        )
        return root.optJSONObject("data")?.optString("deviceSecret", "") ?: ""
    }

    fun deleteUser(context: Context, id: String): JSONObject =
        requestJson("DELETE", "${getServerUrl(context)}/api/users/${encodeKey(id)}", tokenOrThrow(context), null)

    // ---- Admin: logs ----

    fun fetchLogs(context: Context, type: String?, category: String?, search: String?, limit: Int = 100, offset: Int = 0): JSONObject {
        val params = ArrayList<String>()
        if (!type.isNullOrEmpty()) params.add("type=${encodeKey(type)}")
        if (!category.isNullOrEmpty()) params.add("category=${encodeKey(category)}")
        if (!search.isNullOrEmpty()) params.add("search=${encodeKey(search)}")
        params.add("limit=$limit")
        params.add("offset=$offset")
        return getJson("${getServerUrl(context)}/api/logs?${params.joinToString("&")}", tokenOrThrow(context))
    }

    fun fetchLogStats(context: Context): JSONObject {
        val root = getJson("${getServerUrl(context)}/api/logs/stats", tokenOrThrow(context))
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun clearLogs(context: Context): JSONObject =
        requestJson("POST", "${getServerUrl(context)}/api/logs/clear", tokenOrThrow(context), null)

    // ---- Admin: payments ----

    fun fetchPaymentRequests(context: Context, status: String?, search: String?): JSONObject {
        val params = ArrayList<String>()
        if (!status.isNullOrEmpty()) params.add("status=${encodeKey(status)}")
        if (!search.isNullOrEmpty()) params.add("search=${encodeKey(search)}")
        val query = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val root = getJson("${getServerUrl(context)}/api/payments/requests$query", tokenOrThrow(context))
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun approvePaymentRequest(context: Context, id: Long, adminNote: String?): JSONObject =
        requestJson(
            "POST",
            "${getServerUrl(context)}/api/payments/requests/$id/approve",
            tokenOrThrow(context),
            JSONObject().put("adminNote", adminNote ?: "").toString()
        )

    fun rejectPaymentRequest(context: Context, id: Long, reason: String): JSONObject =
        requestJson(
            "POST",
            "${getServerUrl(context)}/api/payments/requests/$id/reject",
            tokenOrThrow(context),
            JSONObject().put("reason", reason).toString()
        )

    // ---- Admin: settings ----

    fun fetchConfig(context: Context): JSONObject {
        val root = getJson("${getServerUrl(context)}/api/config", tokenOrThrow(context))
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun setConfig(context: Context, key: String, value: String): JSONObject =
        requestJson(
            "POST",
            "${getServerUrl(context)}/api/config",
            tokenOrThrow(context),
            JSONObject().put("key", key).put("value", value).toString()
        )

    // ---- Admin: devices ----

    fun fetchDevices(context: Context): JSONObject {
        val root = getJson("${getServerUrl(context)}/api/clients", tokenOrThrow(context))
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun fetchDevicePage(context: Context, id: String, page: String): Any? {
        val root = getJson("${getServerUrl(context)}/api/client/${encodeKey(id)}/$page", tokenOrThrow(context))
        return root.opt("data")
    }

    fun sendDeviceCommand(
        context: Context,
        id: String,
        type: String,
        action: String,
        params: JSONObject? = null
    ): JSONObject =
        requestJson(
            "POST",
            "${getServerUrl(context)}/api/cmd/${encodeKey(id)}/$type/$action",
            tokenOrThrow(context),
            (params ?: JSONObject()).toString()
        )

    fun setDeviceGpsInterval(context: Context, id: String, interval: Int): JSONObject =
        requestJson(
            "POST",
            "${getServerUrl(context)}/api/gps/${encodeKey(id)}/$interval",
            tokenOrThrow(context),
            null
        )

    fun stopDeviceStreams(context: Context, id: String): JSONObject =
        requestJson(
            "POST",
            "${getServerUrl(context)}/api/client/${encodeKey(id)}/streams/stop",
            tokenOrThrow(context),
            null
        )

    fun clearDevicePage(context: Context, id: String, page: String): JSONObject =
        requestJson(
            "DELETE",
            "${getServerUrl(context)}/api/client/${encodeKey(id)}/data/$page",
            tokenOrThrow(context),
            null
        )

    fun deleteDevice(context: Context, id: String): JSONObject =
        requestJson("DELETE", "${getServerUrl(context)}/api/client/${encodeKey(id)}", tokenOrThrow(context), null)

    fun assignDevice(context: Context, id: String, ownerId: String): JSONObject =
        requestJson(
            "PUT",
            "${getServerUrl(context)}/api/client/${encodeKey(id)}/assign",
            tokenOrThrow(context),
            JSONObject().put("ownerId", ownerId).toString()
        )

    fun unassignDevice(context: Context, id: String): JSONObject =
        requestJson(
            "PUT",
            "${getServerUrl(context)}/api/client/${encodeKey(id)}/unassign",
            tokenOrThrow(context),
            null
        )

    // ---- Builder ----

    fun fetchBuilderServerUrl(context: Context): JSONObject {
        val root = getJson("${getServerUrl(context)}/api/builder/server-url", tokenOrThrow(context))
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun fetchBuilderStatus(context: Context): JSONObject? {
        val root = getJson("${getServerUrl(context)}/api/builder/status", tokenOrThrow(context))
        return root.optJSONObject("data")
    }

    fun startBuilderBuild(context: Context, fields: Map<String, String>): JSONObject {
        val boundary = "----GOLOAiBuilder${System.currentTimeMillis()}"
        val conn = (URL("${getServerUrl(context)}/api/builder/build").openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 600000
        conn.doOutput = true
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Authorization", "Bearer ${tokenOrThrow(context)}")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
            for ((key, value) in fields) {
                writer.write("--$boundary\r\n")
                writer.write("Content-Disposition: form-data; name=\"${key.replace("\"", "")}\"\r\n\r\n")
                writer.write(value)
                writer.write("\r\n")
            }
            writer.write("--$boundary--\r\n")
            writer.flush()
        }
        return readResponse(conn)
    }

    fun downloadBuiltApk(context: Context): ByteArray {
        val conn = (URL("${getServerUrl(context)}/api/builder/download").openConnection() as HttpURLConnection)
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 300000
        conn.setRequestProperty("Accept", "application/octet-stream")
        conn.setRequestProperty("Authorization", "Bearer ${tokenOrThrow(context)}")
        val code = conn.responseCode
        if (code !in 200..299) {
            val text = conn.errorStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            val msg = json?.optString("error", json.optString("message", "HTTP $code"))?.ifEmpty { "HTTP $code" }
                ?: text.take(200).ifEmpty { "HTTP $code" }
            throw IllegalStateException(msg)
        }
        return conn.inputStream.use { it.readBytes() }
    }

    // ---- VMS (Видеонаблюдение) ----

    fun fetchVmsCameras(context: Context): JSONArray {
        val root = getJson("${getServerUrl(context)}/api/vms/cameras", tokenOrThrow(context))
        return root.optJSONArray("data") ?: JSONArray()
    }

    fun fetchVmsEvents(context: Context, limit: Int = 100): JSONArray {
        val root = getJson("${getServerUrl(context)}/api/vms/events?limit=$limit", tokenOrThrow(context))
        return root.optJSONArray("data") ?: JSONArray()
    }

    fun fetchVmsRecordings(context: Context, cameraId: String? = null, limit: Int? = null): JSONArray {
        val params = ArrayList<String>()
        params.add("with_urls=true")
        if (!cameraId.isNullOrEmpty()) params.add("camera_id=${encodeKey(cameraId)}")
        if (limit != null) params.add("limit=$limit")
        val root = getJson(
            "${getServerUrl(context)}/api/vms/recordings?${params.joinToString("&")}",
            tokenOrThrow(context)
        )
        return root.optJSONArray("data") ?: JSONArray()
    }

    fun fetchVmsStorageStats(context: Context): JSONObject {
        val root = getJson("${getServerUrl(context)}/api/vms/settings/storage/stats", tokenOrThrow(context))
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun testVmsStorage(context: Context): JSONObject {
        val root = requestJson(
            "POST",
            "${getServerUrl(context)}/api/vms/settings/storage/test",
            tokenOrThrow(context),
            "{}"
        )
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun deleteVmsCamera(context: Context, id: String): JSONObject =
        requestJson("DELETE", "${getServerUrl(context)}/api/vms/cameras/${encodeKey(id)}", tokenOrThrow(context), null)

    fun testVmsCamera(context: Context, id: String): JSONObject {
        val root = requestJson(
            "POST",
            "${getServerUrl(context)}/api/vms/cameras/${encodeKey(id)}/test",
            tokenOrThrow(context),
            "{}"
        )
        return root.optJSONObject("data") ?: JSONObject()
    }

    // ---- AI-помощник ----

    fun fetchAiStatus(context: Context): JSONObject {
        val root = requestJson("GET", "${getServerUrl(context)}/api/ai/status", tokenOrThrow(context), null)
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun listAiConversations(context: Context): JSONArray {
        val root = requestJson("GET", "${getServerUrl(context)}/api/ai/conversations", tokenOrThrow(context), null)
        return root.optJSONArray("data") ?: JSONArray()
    }

    fun getAiConversation(context: Context, id: Long): JSONObject {
        val root = requestJson("GET", "${getServerUrl(context)}/api/ai/conversations/$id", tokenOrThrow(context), null)
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun createAiConversation(context: Context, title: String = "Новый диалог"): JSONObject {
        val root = requestJson(
            "POST",
            "${getServerUrl(context)}/api/ai/conversations",
            tokenOrThrow(context),
            JSONObject().put("title", title).toString()
        )
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun deleteAiConversation(context: Context, id: Long): JSONObject {
        val root = requestJson("DELETE", "${getServerUrl(context)}/api/ai/conversations/$id", tokenOrThrow(context), null)
        return root.optJSONObject("data") ?: JSONObject()
    }

    /** Отправка сообщения в чат ИИ. Ответ может идти долго (агентный цикл), таймаут 180 с. */
    fun sendAiChat(
        context: Context,
        message: String,
        conversationId: Long?,
        attachmentIds: List<Long> = emptyList(),
    ): JSONObject {
        val body = JSONObject()
            .put("message", message)
            .put("stream", false)
        if (conversationId != null && conversationId > 0) body.put("conversationId", conversationId)
        if (attachmentIds.isNotEmpty()) {
            val ids = JSONArray()
            attachmentIds.forEach { ids.put(it) }
            body.put("attachmentIds", ids)
        }
        val root = requestJson(
            "POST",
            "${getServerUrl(context)}/api/ai/chat",
            tokenOrThrow(context),
            body.toString(),
            channel = "app",
            readTimeoutMs = 180_000,
        )
        return root.optJSONObject("data") ?: JSONObject()
    }

    /** Загружает файл-вложение для чата ИИ (multipart, поле "file"). */
    fun uploadAiFile(context: Context, fileName: String, bytes: ByteArray, mimeType: String): JSONObject {
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\').ifEmpty { "file" }
        val boundary = "----goloaiBoundary${System.currentTimeMillis()}"
        val out = java.io.ByteArrayOutputStream()
        fun write(text: String) = out.write(text.toByteArray(Charsets.UTF_8))
        write("--$boundary\r\n")
        write("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n")
        write("Content-Type: $mimeType\r\n\r\n")
        out.write(bytes)
        write("\r\n--$boundary--\r\n")
        val root = requestMultipart(
            "${getServerUrl(context)}/api/ai/uploads",
            out.toByteArray(),
            "multipart/form-data; boundary=$boundary",
            tokenOrThrow(context),
        )
        return root.optJSONObject("data") ?: JSONObject()
    }

    /** Скачивает байты файла-вложения (для предпросмотра изображений). */
    fun fetchAiAttachmentBytes(context: Context, attachmentId: Long): ByteArray {
        val conn = (URL("${getServerUrl(context)}/api/ai/uploads/$attachmentId/file").openConnection() as HttpURLConnection)
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        val token = getToken(context)
        if (!token.isNullOrEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        val code = conn.responseCode
        if (code !in 200..299) {
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            val msg = runCatching { JSONObject(text).optString("error", text.take(200)) }.getOrNull().orEmpty()
            throw IllegalStateException(msg.ifEmpty { "HTTP $code" })
        }
        return conn.inputStream.use { it.readBytes() }
    }

    fun postAiFeedback(context: Context, messageId: Long, rating: Int, comment: String = ""): JSONObject {
        val body = JSONObject().put("rating", rating)
        if (comment.isNotEmpty()) body.put("comment", comment)
        val root = requestJson(
            "POST",
            "${getServerUrl(context)}/api/ai/messages/$messageId/feedback",
            tokenOrThrow(context),
            body.toString()
        )
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun escalateAiConversation(context: Context, id: Long): JSONObject {
        val root = requestJson(
            "POST",
            "${getServerUrl(context)}/api/ai/conversations/$id/escalate",
            tokenOrThrow(context),
            "{}"
        )
        return root.optJSONObject("data") ?: JSONObject()
    }

    fun fetchTelegramLinkStatus(context: Context): JSONObject {
        val root = requestJson("GET", "${getServerUrl(context)}/api/ai/telegram/status", tokenOrThrow(context), null)
        return root.optJSONObject("data") ?: JSONObject()
    }

    private fun tokenOrThrow(context: Context): String =
        getToken(context) ?: throw IllegalStateException("Сначала войдите в аккаунт")

    private fun encodeKey(publicKey: String): String =
        URLEncoder.encode(publicKey, "UTF-8").replace("+", "%20")

    private fun requestJson(
        method: String,
        url: String,
        token: String?,
        body: String?,
        channel: String? = null,
        readTimeoutMs: Int = 30_000,
    ): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = readTimeoutMs
        conn.setRequestProperty("Accept", "application/json")
        if (!token.isNullOrEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        if (!channel.isNullOrEmpty()) conn.setRequestProperty("X-Ai-Channel", channel)
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            OutputStreamWriter(conn.outputStream).use { it.write(body) }
        }
        return readResponse(conn)
    }

    private fun postJson(url: String, body: String, token: String?): JSONObject =
        requestJson("POST", url, token, body)

    private fun requestMultipart(url: String, body: ByteArray, contentType: String, token: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"
        conn.connectTimeout = 20000
        conn.readTimeout = 120000
        conn.doOutput = true
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Content-Type", contentType)
        if (!token.isNullOrEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        conn.outputStream.use { it.write(body) }
        return readResponse(conn)
    }

    private fun getJson(url: String, token: String?): JSONObject =
        requestJson("GET", url, token, null)

    private fun readResponse(conn: HttpURLConnection): JSONObject {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
        val json = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", text.take(500)) }
        if (code !in 200..299) {
            val msg = json.optString("error", json.optString("message", "HTTP $code")).ifEmpty { "HTTP $code" }
            if (code == 401) throw SessionExpiredException(msg)
            throw IllegalStateException(msg)
        }
        return json
    }

    /** Сервер отклонил токен сессии (истекла или отозвана) — нужно войти заново. */
    class SessionExpiredException(message: String) : IllegalStateException(message)

    fun isSessionExpiredError(error: Throwable): Boolean =
        error is SessionExpiredException ||
            error.message?.contains("Invalid or expired session", ignoreCase = true) == true
}
