package org.amnezia.awg.activity

import android.graphics.drawable.GradientDrawable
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
import org.json.JSONObject

class SiteSettingsActivity : SiteBaseActivity() {

    private lateinit var settingsContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Settings"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        setContentView(scroll)
        settingsContainer = contentColumn()
        content.addView(settingsContainer)
        loadSettings()
    }

    private fun loadSettings() {
        settingsContainer.removeAllViews()
        settingsContainer.addView(textView("Загрузка настроек...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val config = withContext(Dispatchers.IO) { GoloAiAccount.fetchConfig(this@SiteSettingsActivity) }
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
        if (GoloAiAccount.hasPermission(this, "settings:edit")) {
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
                    runAdminAction({ loadSettings() }) { GoloAiAccount.setConfig(this, key, next) }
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
}
