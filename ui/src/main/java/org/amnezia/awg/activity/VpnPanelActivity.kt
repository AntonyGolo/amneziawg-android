package org.amnezia.awg.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

class VpnPanelActivity : SiteBaseActivity() {

    private lateinit var vpnContainer: LinearLayout
    private var vpnData: JSONObject? = null
    private val expandedPeers = HashSet<String>()
    private val peerHistory = HashMap<String, JSONObject>()
    private val peerActivity = HashMap<String, JSONObject>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "VPN Panel"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        setContentView(scroll)
        vpnContainer = contentColumn()
        content.addView(vpnContainer)
        loadVpnPanel()
    }

    // ---- VPN Panel (GET /vpn-panel/v1/*) ----

    private fun loadVpnPanel() {
        if (!hasSession()) return
        vpnContainer.removeAllViews()
        vpnContainer.addView(textView("Загрузка VPN Panel...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { GoloAiAccount.fetchVpnPanel(this@VpnPanelActivity) }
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
        addGridTo(vpnContainer, tiles)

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
        val canManage = GoloAiAccount.hasPermission(this, "vpn:access") || GoloAiAccount.isAdmin(this)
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
                runPeerAction { GoloAiAccount.setPeerEnabled(this, peer.optString("publicKey"), !enabled) }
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
                runPeerAction { GoloAiAccount.setPeerProfile(this, peer.optString("publicKey"), nextProfile) }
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

    private fun interfaceNamesOf(interfaces: JSONArray): List<String> = buildList {
        for (i in 0 until interfaces.length()) add(interfaces.optString(i))
    }

    private fun runPeerAction(action: () -> JSONObject) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                loadVpnPanel()
            } catch (e: Throwable) {
                showError(e)
            }
        }
    }

    private fun showError(e: Throwable) {
        if (GoloAiAccount.isSessionExpiredError(e)) {
            GoloAiAccount.clearToken(this)
            Toast.makeText(this, "Сессия истекла. Войдите снова.", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(this, AccountActivity::class.java)
                    .putExtra(AccountActivity.EXTRA_RETURN_AFTER_LOGIN, true)
            )
            return
        }
        Toast.makeText(this, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
    }

    private fun showPeerConfig(peer: JSONObject) {
        lifecycleScope.launch {
            try {
                val config = withContext(Dispatchers.IO) {
                    GoloAiAccount.fetchPeerConfig(this@VpnPanelActivity, peer.optString("publicKey"))
                }
                if (config.isEmpty()) {
                    Toast.makeText(this@VpnPanelActivity, "Конфиг не сохранён на сервере", Toast.LENGTH_LONG).show()
                } else {
                    showConfigDialog("Конфиг: ${peerLabel(peer)}", config)
                }
            } catch (e: Throwable) {
                showError(e)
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
                    runPeerAction { GoloAiAccount.renamePeer(this, peer.optString("publicKey"), name) }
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
                runPeerAction { GoloAiAccount.removePeer(this, peer.optString("publicKey")) }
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
                            GoloAiAccount.createPeer(this@VpnPanelActivity, name, iface, limitGb, profile)
                        }
                        val config = created.optString("config")
                        val address = created.optString("address")
                        if (config.isNotEmpty()) {
                            showConfigDialog("Пир создан: ${address.ifEmpty { name }}", config)
                        } else {
                            Toast.makeText(this@VpnPanelActivity, "Пир создан", Toast.LENGTH_SHORT).show()
                        }
                        loadVpnPanel()
                    } catch (e: Throwable) {
                        showError(e)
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
                val history = withContext(Dispatchers.IO) { GoloAiAccount.fetchPeerHistory(this@VpnPanelActivity, publicKey) }
                peerHistory[publicKey] = history
            } catch (e: Throwable) {
                peerHistory.remove(publicKey)
            }
            try {
                val activity = withContext(Dispatchers.IO) { GoloAiAccount.fetchPeerActivity(this@VpnPanelActivity, publicKey) }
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

    private fun renderVpnError(message: String) {
        vpnContainer.removeAllViews()
        vpnContainer.addView(textView("VPN Panel", 17f, pal.textPrimary, bold = true))
        vpnContainer.addView(textView("Не удалось загрузить VPN Panel", 15f, pal.textPrimary, bold = true))
        vpnContainer.addView(textView(message, 12f, pal.textSecondary))
        vpnContainer.addView(secondaryButton(View.generateViewId(), "Повторить") { loadVpnPanel() })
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
}
