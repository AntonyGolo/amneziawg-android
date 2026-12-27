package org.amnezia.awg.activity

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import org.amnezia.awg.R
import org.amnezia.awg.router.RouterProfileStore
import org.amnezia.awg.router.core.RouterProfile
import org.amnezia.awg.router.core.SupportLevel

/**
 * Список привязанных роутеров. Добавление — локальное сопряжение по SSH в той же сети,
 * после чего роутер доступен из любого места через туннель.
 */
class RoutersActivity : SiteBaseActivity() {

    private lateinit var listContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Роутеры"
        if (!requireLogin()) return
        setContentView(buildContent())
        renderList()
    }

    override fun onResume() {
        super.onResume()
        if (::listContainer.isInitialized) renderList()
    }

    private fun buildContent(): View {
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        content.addView(
            headerCard(
                "Роутеры",
                "Локальная привязка роутера и доступ к нему из любой сети",
                R.drawable.ic_plans
            )
        )
        content.addView(
            primaryButton(View.generateViewId(), "Добавить роутер") {
                startActivity(Intent(this, RouterSetupActivity::class.java))
            }
        )
        content.addView(textView(
            "Приложение находит роутер в вашей сети, подключается к нему по SSH, определяет платформу " +
                "и настраивает туннель на ваш сервер. После этого роутер доступен по туннельному IP из любой сети.",
            12f,
            pal.textSecondary
        ))
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listContainer)
        return scroll
    }

    private fun renderList() {
        listContainer.removeAllViews()
        val profiles = RouterProfileStore.load(this)
        listContainer.addView(sectionTitle("МОИ РОУТЕРЫ"))
        if (profiles.isEmpty()) {
            listContainer.addView(textView("Пока ни одного роутера. Нажмите «Добавить роутер».", 12f, pal.textSecondary))
            return
        }
        for (profile in profiles) listContainer.addView(profileCard(profile))
    }

    private fun profileCard(profile: RouterProfile): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
        val title = textView(profile.name.ifEmpty { profile.host }, 16f, pal.textPrimary, bold = true)
        val level = badge(
            profile.supportLevel.label,
            if (profile.supportLevel == SupportLevel.FULL) pal.enabledBg else pal.badgeBg,
            if (profile.supportLevel == SupportLevel.FULL) pal.enabledText else pal.badgeText
        )
        box.addView(title)
        box.addView(level)
        box.addView(textView("${profile.platform.label}${if (profile.model.isNotEmpty()) " · ${profile.model}" else ""}", 12f, pal.textSecondary))
        box.addView(textView("LAN: ${profile.host}:${profile.port}", 12f, pal.textSecondary))
        box.addView(textView(
            if (profile.tunnelIp.isNotEmpty()) "Туннель: ${profile.tunnelIp}" else "Туннель не настроен",
            12f,
            if (profile.tunnelIp.isNotEmpty()) pal.enabledText else pal.textSecondary
        ))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        row.addView(actionButton("Открыть") {
            val intent = Intent(this, RouterDetailActivity::class.java)
            intent.putExtra(RouterDetailActivity.EXTRA_PROFILE_ID, profile.id)
            startActivity(intent)
        }, actionParams(true))
        row.addView(actionButton("Удалить") {
            RouterProfileStore.delete(this, profile.id)
            Toast.makeText(this, "Профиль удалён", Toast.LENGTH_SHORT).show()
            renderList()
        }, actionParams(false))
        box.addView(row)
        return box
    }
}
