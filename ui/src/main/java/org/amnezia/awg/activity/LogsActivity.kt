package org.amnezia.awg.activity

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class LogsActivity : SiteBaseActivity() {

    private lateinit var logsContainer: LinearLayout
    private var logsData: JSONObject? = null
    private var logsStats: JSONObject? = null
    private var logsSearch: String = ""
    private var logsType: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Logs"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        setContentView(scroll)
        logsContainer = contentColumn()
        content.addView(logsContainer)
        loadLogs()
    }

    private fun loadLogs() {
        logsContainer.removeAllViews()
        logsContainer.addView(textView("Загрузка логов...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val logs = GoloAiAccount.fetchLogs(
                        this@LogsActivity,
                        logsType,
                        null,
                        logsSearch.ifEmpty { null },
                        100,
                        0
                    )
                    val stats = runCatching { GoloAiAccount.fetchLogStats(this@LogsActivity) }.getOrNull()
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
        if (GoloAiAccount.hasPermission(this, "logs:clear")) {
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
                runAdminAction({ loadLogs() }) { GoloAiAccount.clearLogs(this) }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
