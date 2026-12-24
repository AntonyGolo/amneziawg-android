package org.amnezia.awg.activity

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

class DashboardActivity : SiteBaseActivity() {

    private lateinit var dashboardContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Dashboard"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        setContentView(scroll)
        dashboardContainer = contentColumn()
        content.addView(dashboardContainer)
        loadDashboard()
    }

    private fun loadDashboard() {
        if (!hasSession()) return
        dashboardContainer.removeAllViews()
        dashboardContainer.addView(textView("Загрузка Dashboard...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { GoloAiAccount.fetchDashboard(this@DashboardActivity) }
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
        headerRow.addView(smallButton("Обновить") { loadDashboard() })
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

        addGridTo(dashboardContainer, tiles)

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
        dashboardContainer.addView(secondaryButton(View.generateViewId(), "Повторить") { loadDashboard() })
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
}
