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
    }

    private fun validateSavedSession() {
        lifecycleScope.launch {
            try {
                val valid = withContext(Dispatchers.IO) { FasonAccount.isSessionValid(this@AccountActivity) }
                if (valid) {
                    refreshStatus("Нажмите «Получить VPN-ключ и импортировать», чтобы загрузить ключ.")
                    loadDashboard()
                    loadVpnPanel()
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
