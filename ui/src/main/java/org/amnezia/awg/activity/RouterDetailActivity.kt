package org.amnezia.awg.activity

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.router.RouterProfileStore
import org.amnezia.awg.router.RouterProvisioner
import org.amnezia.awg.router.core.RouterProfile
import org.amnezia.awg.router.core.SupportLevel
import org.amnezia.awg.util.GoloAiAccount

/** Карточка привязанного роутера: доступ из любой сети и управление доступом. */
class RouterDetailActivity : SiteBaseActivity() {

    private lateinit var profile: RouterProfile
    private lateinit var configCard: LinearLayout
    private lateinit var infoContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        val found = RouterProfileStore.find(this, id)
        if (found == null) {
            Toast.makeText(this, "Профиль роутера не найден", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        profile = found
        title = profile.name.ifEmpty { "Роутер" }
        setContentView(buildContent())
        renderInfo()
        syncRegistration()
    }

    /** Профили, созданные до появления регистрации в аккаунте, досылаются в панель при открытии. */
    private fun syncRegistration() {
        val publicKey = profile.peerPublicKey
        if (publicKey.isEmpty()) return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    GoloAiAccount.registerRouter(
                        context = this@RouterDetailActivity,
                        name = profile.name,
                        host = profile.host,
                        platform = profile.platform.name.lowercase(),
                        model = profile.model,
                        osVersion = profile.osVersion,
                        tunnelInterface = profile.tunnelInterface,
                        tunnelIp = profile.tunnelIp,
                        peerName = profile.peerName,
                        peerPublicKey = publicKey,
                        peerInterface = "",
                        config = profile.config,
                        autoConfigured = profile.autoConfigured,
                    )
                }
            }
        }
    }

    private fun buildContent(): View {
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        content.addView(headerCard(profile.name.ifEmpty { profile.host }, "Доступ к роутеру из любой сети"))
        infoContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(infoContainer)

        content.addView(sectionTitle("ДОСТУП"))
        content.addView(primaryButton(View.generateViewId(), "Открыть веб-интерфейс") { openWebUi() })
        content.addView(secondaryButton(View.generateViewId(), "SSH-консоль") {
            val intent = Intent(this, RouterConsoleActivity::class.java)
            intent.putExtra(RouterConsoleActivity.EXTRA_PROFILE_ID, profile.id)
            startActivity(intent)
        })
        content.addView(secondaryButton(View.generateViewId(), "Показать конфиг туннеля") {
            configCard.visibility = if (configCard.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })

        configCard = cardLayout()
        configCard.visibility = View.GONE
        configCard.addView(textView("КОНФИГ ТУННЕЛЯ", 12f, pal.textSecondary, bold = true))
        configCard.addView(TextView(this).apply {
            text = profile.config
            textSize = 11f
            setTextColor(pal.textPrimary)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        })
        content.addView(configCard)

        content.addView(sectionTitle("УПРАВЛЕНИЕ ДОСТУПОМ"))
        content.addView(secondaryButton(View.generateViewId(), "Отозвать VPN-доступ") { revokeAccess() })
        content.addView(secondaryButton(View.generateViewId(), "Удалить профиль") {
            RouterProfileStore.delete(this, profile.id)
            Toast.makeText(this, "Профиль удалён", Toast.LENGTH_SHORT).show()
            finish()
        })
        content.addView(textView(
            "Чтобы открыть роутер по туннельному IP, включите туннель в приложении. " +
                "SSH роутера в интернет не пробрасывается — доступ только через туннель.",
            12f,
            pal.textSecondary
        ))
        return scroll
    }

    private fun renderInfo() {
        infoContainer.removeAllViews()
        val card = cardLayout()
        val level = profile.supportLevel
        card.addView(badge(
            level.label,
            if (level == SupportLevel.FULL) pal.enabledBg else pal.badgeBg,
            if (level == SupportLevel.FULL) pal.enabledText else pal.badgeText
        ))
        card.addView(textView("Платформа: ${profile.platform.label}", 13f, pal.textPrimary))
        if (profile.model.isNotEmpty()) card.addView(textView("Модель: ${profile.model}", 13f, pal.textPrimary))
        if (profile.osVersion.isNotEmpty()) card.addView(textView("Версия ОС: ${profile.osVersion}", 13f, pal.textPrimary))
        card.addView(textView("Локальный адрес: ${profile.host}:${profile.port}", 13f, pal.textPrimary))
        card.addView(textView(
            if (profile.tunnelIp.isNotEmpty()) "Туннельный IP: ${profile.tunnelIp}" else "Туннель не настроен",
            13f,
            if (profile.tunnelIp.isNotEmpty()) pal.enabledText else pal.textSecondary
        ))
        if (profile.peerPublicKey.isNotEmpty()) {
            card.addView(textView("Пир: ${profile.peerName}", 12f, pal.textSecondary))
        }
        if (profile.hostKey.isNotEmpty()) {
            card.addView(textView("Ключ хоста: ${profile.hostKey.take(23)}…", 11f, pal.textSecondary))
        }
        infoContainer.addView(card)
        if (profile.tunnelIp.isEmpty()) {
            infoContainer.addView(textView(
                "VPN-доступ не создан: импортируйте конфиг туннеля в роутер вручную и обновите профиль.",
                12f,
                pal.textSecondary
            ))
        }
    }

    private fun openWebUi() {
        val target = profile.tunnelIp.ifEmpty { profile.host }
        if (target.isEmpty()) {
            Toast.makeText(this, "Неизвестен адрес роутера", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("http://$target"))
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "Не удалось открыть браузер", Toast.LENGTH_SHORT).show()
        }
    }

    private fun revokeAccess() {
        val publicKey = profile.peerPublicKey
        if (publicKey.isEmpty()) {
            Toast.makeText(this, "Нет активного пира", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    RouterProvisioner.revoke(this@RouterDetailActivity, publicKey)
                    runCatching { GoloAiAccount.unregisterRouter(this@RouterDetailActivity, publicKey) }
                }
            }
            result.onSuccess {
                RouterProfileStore.save(
                    this@RouterDetailActivity,
                    profile.copy(peerPublicKey = "", peerName = "", config = "", autoConfigured = false)
                )
                profile = RouterProfileStore.find(this@RouterDetailActivity, profile.id) ?: profile
                Toast.makeText(this@RouterDetailActivity, "Доступ отозван", Toast.LENGTH_SHORT).show()
                renderInfo()
            }.onFailure { error ->
                Toast.makeText(
                    this@RouterDetailActivity,
                    "Не удалось отозвать: ${error.message ?: "ошибка"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "profileId"
    }
}
