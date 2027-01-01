package org.amnezia.awg.activity

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONObject

/**
 * Профиль пользователя GOLOAi в стиле Telegram: аватар, имя, телефон, «О себе».
 */
class ProfileActivity : SiteBaseActivity() {

    private lateinit var contentColumn: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Профиль"
        if (!requireLogin()) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        val scroll = ScrollView(this)
        contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        scroll.addView(contentColumn)
        root.addView(scroll, LinearLayout.LayoutParams(0, 0, 1f).apply { weight = 1f })
        setContentView(root)

        loadProfile()
    }

    private fun loadProfile() {
        contentColumn.removeAllViews()
        contentColumn.addView(textView("Загрузка…", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val profile = withContext(Dispatchers.IO) { GoloAiAccount.fetchProfile(this@ProfileActivity) }
                renderProfile(profile)
            } catch (e: Throwable) {
                contentColumn.removeAllViews()
                contentColumn.addView(textView(e.message ?: "Ошибка загрузки профиля", 13f, pal.textSecondary))
            }
        }
    }

    private fun renderProfile(profile: JSONObject) {
        contentColumn.removeAllViews()

        // аватар
        val avatar = TextView(this).apply {
            text = "👤"
            textSize = 40f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.accent)
            }
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12)
            }
        }
        contentColumn.addView(avatar)

        // имя
        val name = profile.optString("name").ifEmpty { profile.optString("username").ifEmpty { "Пользователь" } }
        contentColumn.addView(textView(name, 20f, pal.textPrimary, bold = true).apply {
            gravity = Gravity.CENTER
        })

        // телефон
        val phone = profile.optString("phone")
        if (phone.isNotEmpty()) {
            contentColumn.addView(textView(phone, 14f, pal.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(12))
            })
        }

        // карточка «О себе»
        val about = profile.optString("about").ifEmpty { profile.optString("bio") }
        if (about.isNotEmpty()) {
            contentColumn.addView(sectionCard("О себе", about))
        }

        // информация
        val info = sectionCard("Информация", "")
        info.addView(infoRow("Имя пользователя", profile.optString("username")))
        info.addView(infoRow("Email", profile.optString("email")))
        info.addView(infoRow("Роль", profile.optString("role")))
        contentColumn.addView(info)

        // кнопки действий
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        val editButton = secondaryButton(0, "Редактировать") {
            Toast.makeText(this@ProfileActivity, "Редактирование профиля — скоро", Toast.LENGTH_SHORT).show()
        }
        actions.addView(editButton, actionParams(withMargin = true))
        val settingsButton = secondaryButton(0, "Настройки") {
            startActivity(android.content.Intent(this@ProfileActivity, SettingsActivity::class.java))
        }
        actions.addView(settingsButton, actionParams(withMargin = false))
        contentColumn.addView(actions)
    }

    private fun sectionCard(title: String, body: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        card.addView(textView(title, 12f, pal.textSecondary, bold = true))
        if (body.isNotEmpty()) {
            card.addView(textView(body, 14f, pal.textPrimary).apply {
                setPadding(0, dp(6), 0, 0)
            })
        }
        return card
    }

    private fun infoRow(label: String, value: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        row.addView(textView(label, 13f, pal.textSecondary).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(textView(value.ifEmpty { "—" }, 13f, pal.textPrimary))
        return row
    }
}