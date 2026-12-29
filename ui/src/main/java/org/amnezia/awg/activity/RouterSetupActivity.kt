package org.amnezia.awg.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.router.LocalDiscovery
import org.amnezia.awg.router.RouterDetector
import org.amnezia.awg.router.RouterProfileStore
import org.amnezia.awg.router.RouterProvisioner
import org.amnezia.awg.router.SshTransport
import org.amnezia.awg.router.core.CommandResult
import org.amnezia.awg.router.core.KeeneticCli
import org.amnezia.awg.router.core.KeeneticPlan
import org.amnezia.awg.router.core.LinuxRouterPlan
import org.amnezia.awg.router.core.ProvisioningEngine
import org.amnezia.awg.router.core.ProvisioningPlan
import org.amnezia.awg.router.core.RouterInfo
import org.amnezia.awg.router.core.RouterPlatform
import org.amnezia.awg.router.core.RouterProfile
import org.amnezia.awg.router.core.ServerErrors
import org.amnezia.awg.router.core.SupportLevel
import org.amnezia.awg.util.GoloAiAccount

/**
 * Локальное сопряжение роутера: найти шлюз, войти по SSH, определить платформу,
 * создать пир на сервере, применить туннель (если платформа позволяет) и сохранить профиль.
 */
class RouterSetupActivity : SiteBaseActivity() {

    private lateinit var nameField: EditText
    private lateinit var hostField: EditText
    private lateinit var portField: EditText
    private lateinit var userField: EditText
    private lateinit var passField: EditText
    private lateinit var sshSectionToggle: TextView
    private lateinit var sshFieldsContainer: LinearLayout
    private lateinit var sshUserField: EditText
    private lateinit var sshPassField: EditText
    private lateinit var keepFullCheck: CheckBox
    private lateinit var autoCheck: CheckBox
    private lateinit var statusText: TextView
    private lateinit var configText: TextView
    private lateinit var configCard: LinearLayout
    private lateinit var detectButton: View
    private lateinit var provisionButton: View
    private lateinit var cliProbeButton: View

    private var detected: RouterInfo? = null
    private var hostKey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Подключение роутера"
        if (!requireLogin()) return
        setContentView(buildContent())
        prefillGateway()
    }

    private fun buildContent(): View {
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        content.addView(headerCard("Подключение роутера", "Локально по SSH, доступ — из любой сети"))

        content.addView(sectionTitle("РОУТЕР В ВАШЕЙ СЕТИ"))
        val card = cardLayout()
        nameField = field("Название (например, Дом)", InputType.TYPE_CLASS_TEXT)
        nameField.setText("Роутер")
        hostField = field("IP роутера в локальной сети", InputType.TYPE_CLASS_TEXT)
        portField = field("Порт SSH", InputType.TYPE_CLASS_NUMBER)
        portField.setText("22")
        userField = field("Логин администратора (веб-интерфейс и SSH)", InputType.TYPE_CLASS_TEXT)
        userField.setText("root")
        passField = field("Пароль администратора", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        card.addView(nameField)
        card.addView(hostField)
        card.addView(portField)
        card.addView(userField)
        card.addView(passField)

        // У части роутеров SSH-пользователь отличается от админа веб-интерфейса —
        // блок раскрывается, только если это действительно нужно.
        sshSectionToggle = textView("Логин и пароль SSH отличаются от веб-интерфейса ▸", 13f, pal.accent, bold = true).apply {
            setPadding(0, dp(10), 0, dp(2))
            setOnClickListener { toggleSshSection() }
        }
        card.addView(sshSectionToggle)
        sshFieldsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        sshUserField = field("Логин SSH", InputType.TYPE_CLASS_TEXT)
        sshPassField = field("Пароль SSH", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        sshFieldsContainer.addView(sshUserField)
        sshFieldsContainer.addView(sshPassField)
        card.addView(sshFieldsContainer)

        detectButton = primaryButton(View.generateViewId(), "Найти шлюз и проверить роутер") {
            detectRouter()
        }
        card.addView(detectButton)
        content.addView(card)

        content.addView(sectionTitle("ПАРАМЕТРЫ ПОДКЛЮЧЕНИЯ"))
        val options = cardLayout()
        keepFullCheck = CheckBox(this).apply {
            text = "Весь трафик роутера через VPN (по умолчанию — только туннельная подсеть)"
            textSize = 13f
            setTextColor(pal.textPrimary)
            buttonTintList = ColorStateList.valueOf(pal.accent)
        }
        autoCheck = CheckBox(this).apply {
            text = "Применить настройки на роутере по SSH (если платформа поддерживается)"
            textSize = 13f
            setTextColor(pal.textPrimary)
            buttonTintList = ColorStateList.valueOf(pal.accent)
            isChecked = true
        }
        options.addView(keepFullCheck)
        options.addView(autoCheck)
        content.addView(options)

        content.addView(sectionTitle("СТАТУС"))
        val statusCard = cardLayout()
        statusText = textView("Роутер ещё не проверен.", 12f, pal.textSecondary).apply {
            setTextIsSelectable(true)
        }
        statusCard.addView(statusText)
        provisionButton = primaryButton(View.generateViewId(), "Создать VPN-доступ и настроить") {
            provisionRouter()
        }
        provisionButton.isEnabled = false
        provisionButton.alpha = 0.5f
        statusCard.addView(provisionButton)
        cliProbeButton = secondaryButton(View.generateViewId(), "Диагностика CLI Keenetic (только чтение)") {
            probeKeeneticCli()
        }
        cliProbeButton.visibility = View.GONE
        statusCard.addView(cliProbeButton)
        val statusActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        statusActions.addView(actionButton("Копировать статус") { copyStatus() }.apply {
            layoutParams = actionParams(true)
        })
        statusActions.addView(actionButton("Поделиться") { shareStatus() }.apply {
            layoutParams = actionParams(false)
        })
        statusCard.addView(statusActions)
        content.addView(statusCard)

        configCard = cardLayout()
        configCard.visibility = View.GONE
        configCard.addView(textView("КОНФИГ ДЛЯ РОУТЕРА", 12f, pal.textSecondary, bold = true))
        configCard.addView(textView(
            "Скопируйте или сохраните конфиг и импортируйте его в веб-интерфейсе роутера " +
                "в раздел WireGuard/AmneziaWG (или примените вручную по SSH).",
            12f,
            pal.textSecondary
        ))
        configText = TextView(this).apply {
            textSize = 11f
            setTextColor(pal.textPrimary)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = pill(pal.bg)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        configCard.addView(configText)
        content.addView(configCard)
        return scroll
    }

    private fun prefillGateway() {
        lifecycleScope.launch {
            val gateway = withContext(Dispatchers.IO) { LocalDiscovery.defaultGateway(this@RouterSetupActivity) }
            if (!gateway.isNullOrEmpty() && hostField.text.isNullOrEmpty()) {
                hostField.setText(gateway)
            }
        }
    }

    private fun appendStatus(line: String) {
        val current = statusText.text.toString()
        val next = if (current == "Роутер ещё не проверен.") line else "$current\n$line"
        statusText.text = next
    }

    private fun toggleSshSection() {
        val show = sshFieldsContainer.visibility != View.VISIBLE
        sshFieldsContainer.visibility = if (show) View.VISIBLE else View.GONE
        sshSectionToggle.text = if (show) {
            "Логин и пароль SSH отличаются от веб-интерфейса ▾"
        } else {
            "Логин и пароль SSH отличаются от веб-интерфейса ▸"
        }
    }

    private fun sshUsername(): String =
        sshUserField.text.toString().trim().ifEmpty { userField.text.toString().trim() }

    private fun sshPassword(): String =
        sshPassField.text.toString().ifEmpty { passField.text.toString() }

    private fun sshTransport(commandTimeoutMs: Int = 30_000): SshTransport = SshTransport(
        host = hostField.text.toString().trim(),
        port = portField.text.toString().trim().toIntOrNull() ?: 22,
        username = sshUsername(),
        password = sshPassword(),
        expectedHostKey = hostKey,
        commandTimeoutMs = commandTimeoutMs,
    )

    private fun detectRouter() {
        val host = hostField.text.toString().trim()
        if (host.isEmpty()) {
            Toast.makeText(this, "Укажите IP роутера", Toast.LENGTH_SHORT).show()
            return
        }
        detectButton.isEnabled = false
        provisionButton.isEnabled = false
        provisionButton.alpha = 0.5f
        statusText.text = "Проверяем роутер $host..."

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val open = LocalDiscovery.openPorts(host)
                    val transport = sshTransport()
                    try {
                        transport.connect()
                        val key = transport.hostKeyFingerprint
                        val info = RouterDetector.detect(transport)
                        Triple(info, key, open)
                    } finally {
                        transport.close()
                    }
                }
            }
            detectButton.isEnabled = true
            result.onSuccess { (info, key, open) ->
                detected = info
                hostKey = key
                val lines = StringBuilder()
                lines.appendLine("Открытые порты: ${open.joinToString(", ").ifEmpty { "нет" }}")
                lines.appendLine("Платформа: ${info.platform.label}${if (info.model.isNotEmpty()) " · ${info.model}" else ""}")
                if (info.osVersion.isNotEmpty()) lines.appendLine("Версия: ${info.osVersion}")
                if (info.architecture.isNotEmpty()) lines.appendLine("Архитектура: ${info.architecture}")
                val keeneticWireguard = info.platform == RouterPlatform.KEENETIC && info.capabilities.hasWireguard
                lines.appendLine("Уровень поддержки: " +
                    if (keeneticWireguard) SupportLevel.FULL.label else info.capabilities.supportLevel.label)
                lines.append("AmneziaWG: ${yesNo(info.capabilities.hasAwg || info.capabilities.hasAwgQuick)} · " +
                    "WireGuard: ${yesNo(info.capabilities.hasWireguard)} · " +
                    "opkg: ${yesNo(info.capabilities.hasPackageManager)}")
                if (info.platform == RouterPlatform.UNKNOWN) {
                    lines.appendLine()
                    lines.appendLine("Роутер ответил по SSH, но ни одна из известных команд (uname, show version, " +
                        "/system resource print) не дала ожидаемого ответа.")
                    if (info.diagnostics.isNotEmpty()) lines.appendLine("Ответы роутера:\n${info.diagnostics}")
                    lines.append("Можно продолжить: создать VPN-доступ и импортировать готовый конфиг в веб-интерфейсе роутера вручную.")
                }
                statusText.text = lines.toString().trimEnd()
                provisionButton.isEnabled = true
                provisionButton.alpha = 1f
                cliProbeButton.visibility = if (info.platform == RouterPlatform.KEENETIC) View.VISIBLE else View.GONE
            }.onFailure { error ->
                detected = null
                statusText.text = "Не удалось проверить роутер: ${describe(error)}"
            }
        }
    }

    private fun provisionRouter() {
        val info = detected ?: return
        if (GoloAiAccount.getToken(this).isNullOrEmpty()) {
            Toast.makeText(this, "Сначала войдите в аккаунт", Toast.LENGTH_SHORT).show()
            return
        }
        provisionButton.isEnabled = false
        provisionButton.alpha = 0.5f
        val name = nameField.text.toString().trim().ifEmpty { "Роутер" }
        val host = hostField.text.toString().trim()
        val keepFull = keepFullCheck.isChecked
        val keeneticWireguard = info.platform == RouterPlatform.KEENETIC && info.capabilities.hasWireguard
        val autoApply = autoCheck.isChecked && (info.capabilities.canAutoConfigure || keeneticWireguard)

        lifecycleScope.launch {
            val log = StringBuilder(statusText.text.toString())
            fun add(line: String) {
                runOnUiThread {
                    log.append('\n').append(line)
                    statusText.text = log.toString()
                }
            }
            var peer: RouterProvisioner.PeerAccess? = null
            var tunnelIp = ""
            var autoConfigured = false
            var tunnelInterface = ""
            var failure: String? = null
            var sessionExpired = false

            withContext(Dispatchers.IO) {
                try {
                    add("Создаём пир на сервере...")
                    peer = RouterProvisioner.createPeer(this@RouterSetupActivity, name, info.platform)
                    add("Интерфейс сервера: ${peer!!.interfaceName}" + if (peer!!.plainWireguard) " (обычный WireGuard, без обфускации)" else "")
                    val rewritten = RouterProvisioner.prepareRouterConfig(
                        peer!!.config, keepFull, peer!!.extraAllowedIps
                    )
                    tunnelIp = rewritten.tunnelIp.ifEmpty { peer!!.address }
                    if (autoApply && rewritten.tunnelCidr.isNotEmpty()) {
                        val transport = sshTransport()
                        try {
                            transport.connect()
                            val plan: ProvisioningPlan?
                            val iface: String
                            if (keeneticWireguard) {
                                val clientConfig = KeeneticPlan.parseConfig(rewritten.config)
                                if (clientConfig == null) {
                                    plan = null
                                    iface = ""
                                    add("Не удалось разобрать конфиг пира для Keenetic.")
                                } else {
                                    val running = transport.run("show running-config", feedPager = true).stdout
                                    iface = KeeneticCli.chooseWireguardInterfaceName(running, clientConfig.serverPublicKey)
                                    val guardError = KeeneticCli.tunnelSelfReconfigurationError(
                                        running, iface, host, clientConfig.address
                                    )
                                    if (guardError != null) {
                                        plan = null
                                        add(guardError)
                                    } else {
                                        plan = KeeneticPlan.build(iface, "GOLOAi router access", clientConfig)
                                    }
                                }
                            } else {
                                iface = LinuxRouterPlan.sanitizeInterfaceName(
                                    "awg_" + tunnelIp.substringAfterLast('.').ifEmpty { "router" }
                                )
                                plan = LinuxRouterPlan.build(iface, rewritten.config, info.capabilities)
                            }
                            if (plan != null) {
                                tunnelInterface = iface
                                add("Применяем настройку на роутере ($iface)...")
                                val result = ProvisioningEngine.apply(transport, plan) { outcome ->
                                    add("• ${outcome.step.title}: ${outcome.status.name}")
                                }
                                if (result.ok) {
                                    autoConfigured = true
                                    add("Туннель настроен на роутере.")
                                } else {
                                    failure = result.error ?: "ошибка применения плана"
                                    add("Ошибка применения: ${result.error.orEmpty()}" +
                                        if (result.rolledBack) " (изменения откачены)" else " (откат неполный)")
                                }
                            } else {
                                add("План не построен: платформа не поддерживает автоматическую настройку.")
                            }
                        } finally {
                            transport.close()
                        }
                    }
                } catch (e: Throwable) {
                    if (GoloAiAccount.isSessionExpiredError(e)) {
                        GoloAiAccount.clearToken(this@RouterSetupActivity)
                        sessionExpired = true
                        failure = "сессия истекла"
                    } else {
                        failure = describe(e)
                    }
                }
            }

            val access = peer
            if (access == null) {
                if (sessionExpired) {
                    statusText.text = log.toString() +
                        "\nСессия истекла. Войдите в аккаунт заново и повторите настройку."
                    provisionButton.isEnabled = true
                    provisionButton.alpha = 1f
                    startActivity(
                        Intent(this@RouterSetupActivity, AccountActivity::class.java)
                            .putExtra(AccountActivity.EXTRA_RETURN_AFTER_LOGIN, true)
                    )
                    return@launch
                }
                statusText.text = log.toString() + "\nНе удалось создать VPN-доступ: ${failure.orEmpty()}"
                provisionButton.isEnabled = true
                provisionButton.alpha = 1f
                return@launch
            }

            val rewritten = RouterProvisioner.prepareRouterConfig(access.config, keepFull, access.extraAllowedIps)
            val iface = tunnelInterface.ifEmpty {
                LinuxRouterPlan.sanitizeInterfaceName("awg_" + tunnelIp.substringAfterLast('.').ifEmpty { "router" })
            }

            val profile = RouterProfile(
                id = RouterProfileStore.newId(),
                name = name,
                host = host,
                port = portField.text.toString().trim().toIntOrNull() ?: 22,
                username = sshUsername(),
                password = sshPassword(),
                platform = info.platform,
                model = info.model,
                osVersion = info.osVersion,
                hostKey = hostKey.orEmpty(),
                supportLevel = if (autoConfigured || keeneticWireguard) SupportLevel.FULL else info.capabilities.supportLevel,
                tunnelInterface = iface,
                tunnelIp = tunnelIp,
                peerName = access.name,
                peerPublicKey = access.publicKey,
                config = rewritten.config,
                autoConfigured = autoConfigured,
                createdAt = System.currentTimeMillis(),
            )
            RouterProfileStore.save(this@RouterSetupActivity, profile)
            // Чтобы роутер было видно и в десктоп-панели — регистрируем профиль в аккаунте.
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        GoloAiAccount.registerRouter(
                            context = this@RouterSetupActivity,
                            name = profile.name,
                            host = profile.host,
                            platform = profile.platform.name.lowercase(),
                            model = profile.model,
                            osVersion = profile.osVersion,
                            tunnelInterface = profile.tunnelInterface,
                            tunnelIp = profile.tunnelIp,
                            peerName = profile.peerName,
                            peerPublicKey = profile.peerPublicKey,
                            peerInterface = access.interfaceName,
                            config = profile.config,
                            autoConfigured = profile.autoConfigured,
                        )
                    }
                }
            }

            configText.text = rewritten.config
            configCard.visibility = View.VISIBLE
            val summary = buildString {
                append(log.toString())
                append("\n\nГотово. Пир: ${access.name}")
                if (tunnelIp.isNotEmpty()) append("\nТуннельный IP роутера: $tunnelIp")
                append("\nПрофиль сохранён в разделе «Роутеры».")
                append(
                    if (autoConfigured) {
                        "\nВключите туннель в приложении и откройте http://$tunnelIp — это веб-интерфейс роутера из любой сети."
                    } else {
                        "\nАвтонастройка не выполнялась: импортируйте конфиг ниже в роутер вручную."
                    }
                )
            }
            statusText.text = summary
            provisionButton.isEnabled = true
            provisionButton.alpha = 1f
        }
    }

    /**
     * Только чтение: узнаём, что умеет CLI Keenetic (версия, компоненты, интерфейсы),
     * чтобы автоматическая настройка опиралась на реальные команды, а не на догадки.
     */
    private fun probeKeeneticCli() {
        cliProbeButton.isEnabled = false
        appendStatus("Читаем CLI Keenetic (только чтение)...")
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                val transport = sshTransport(commandTimeoutMs = 10_000)
                try {
                    transport.connect()
                    val results = KeeneticCli.DIAGNOSTIC_COMMANDS.map { cmd ->
                        cmd to runCatching { transport.run(cmd) }.getOrElse { error ->
                            CommandResult(-1, "", error.message.orEmpty())
                        }
                    }
                    val components = KeeneticCli.componentsFromVersion(
                        results.firstOrNull { it.first == "show version" }?.second?.stdout.orEmpty()
                    )
                    val runningConfig = runCatching {
                        transport.run("show running-config", feedPager = true).stdout
                    }.getOrDefault("")
                    val wireguardSections = KeeneticCli.wireguardConfigSections(runningConfig)
                    buildString {
                        appendLine("Компонентов в show version: ${components.size}")
                        appendLine("WireGuard-компонент: " +
                            if (KeeneticCli.wireguardComponentPresent(components)) "есть" else "нет")
                        appendLine("opkg: " + if (KeeneticCli.hasComponent(components, "opkg")) "есть" else "нет")
                        appendLine()
                        append(KeeneticCli.formatDiagnostics(results))
                        appendLine()
                        appendLine()
                        appendLine("WIREGUARD В КОНФИГУРАЦИИ (СЕКРЕТЫ СКРЫТЫ)")
                        append(wireguardSections.ifEmpty {
                            if (runningConfig.isBlank()) "(show running-config не вернул вывода)" else "(нет секций про wireguard)"
                        })
                    }
                } catch (e: Throwable) {
                    "Ошибка SSH: ${describe(e)}"
                } finally {
                    transport.close()
                }
            }
            cliProbeButton.isEnabled = true
            statusText.text = report
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("keenetic-cli", report))
            Toast.makeText(this@RouterSetupActivity, "Диагностика скопирована в буфер обмена", Toast.LENGTH_SHORT).show()
        }
    }

    private fun statusReport(): String = statusText.text.toString().trim()

    private fun copyStatus() {
        val report = statusReport()
        if (report.isEmpty()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("router-status", report))
        Toast.makeText(this, "Статус скопирован в буфер обмена", Toast.LENGTH_SHORT).show()
    }

    private fun shareStatus() {
        val report = statusReport()
        if (report.isEmpty()) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Подключение роутера")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        startActivity(Intent.createChooser(intent, "Поделиться статусом"))
    }

    private fun yesNo(value: Boolean): String = if (value) "да" else "нет"

    private fun describe(error: Throwable): String =
        ServerErrors.friendly(error.message ?: error::class.simpleName ?: "неизвестная ошибка")
}
