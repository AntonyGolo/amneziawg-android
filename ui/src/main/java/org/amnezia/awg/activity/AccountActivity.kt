package org.amnezia.awg.activity

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.Application
import org.amnezia.awg.config.Config
import org.amnezia.awg.util.GoloAiAccount
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class AccountActivity : SiteBaseActivity() {
    private lateinit var usernameField: EditText
    private lateinit var passwordField: EditText
    private lateinit var loginButton: Button
    private lateinit var emailField: EditText
    private lateinit var regUsernameField: EditText
    private lateinit var regPasswordField: EditText
    private lateinit var registerButton: Button
    private lateinit var registerCard: LinearLayout
    private lateinit var emailVerifyCard: LinearLayout
    private lateinit var emailVerifyInfo: TextView
    private lateinit var emailCodeField: EditText
    private lateinit var emailVerifyButton: Button
    private lateinit var emailResendButton: Button
    private lateinit var logoutButton: Button
    private lateinit var codeField: EditText
    private lateinit var backupCodeCheck: CheckBox
    private lateinit var verifyButton: Button
    private lateinit var statusText: TextView
    private lateinit var statusBadge: TextView
    private lateinit var twoFactorCard: LinearLayout
    private lateinit var sectionsCard: LinearLayout
    private lateinit var sectionsContainer: LinearLayout

    private var pendingChallenge: String? = null
    private var registrationEnabled = false
    private var emailVerifyIdentifier: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createContentView())
        title = "Аккаунт GOLOAi"

        val savedUser = GoloAiAccount.getUsername(this)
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
        registerButton.setOnClickListener { doRegister() }
        verifyButton.setOnClickListener { doVerify() }
        emailVerifyButton.setOnClickListener { doVerifyEmail() }
        emailResendButton.setOnClickListener { doResendEmailCode() }
        findViewById<Button>(VIEW_GET_KEY).setOnClickListener { doGetKey() }
        findViewById<Button>(VIEW_PLANS).setOnClickListener {
            startActivity(Intent(this, PlansActivity::class.java))
        }
        logoutButton.setOnClickListener {
            GoloAiAccount.logout(this)
            passwordField.setText("")
            showLoginForm(true)
            refreshStatus("Вы вышли из аккаунта")
            invalidateOptionsMenu()
        }

        lifecycleScope.launch {
            val enabled = try {
                withContext(Dispatchers.IO) { GoloAiAccount.registerStatus(this@AccountActivity, serverUrl()) }
            } catch (e: Throwable) {
                false
            }
            registrationEnabled = enabled
            registerCard.visibility = if (enabled && loginButton.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val result = super.onCreateOptionsMenu(menu)
        if (!hasSession()) menu.clear()
        return result
    }

    private fun hasSavedSession(): Boolean = !GoloAiAccount.getToken(this).isNullOrEmpty()

    private fun showLoginForm(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        usernameField.visibility = visibility
        passwordField.visibility = visibility
        loginButton.visibility = visibility
        registerCard.visibility = if (visible && registrationEnabled) View.VISIBLE else View.GONE
        regUsernameField.visibility = visibility
        emailField.visibility = visibility
        regPasswordField.visibility = visibility
        registerButton.visibility = visibility
        if (!visible || emailVerifyIdentifier == null) emailVerifyCard.visibility = View.GONE
        sectionsCard.visibility = if (visible) View.GONE else View.VISIBLE
        if (!visible) renderSections()
        invalidateOptionsMenu()
    }

    private fun showEmailVerification(identifier: String, message: String) {
        emailVerifyIdentifier = identifier
        emailVerifyInfo.text = message
        emailCodeField.setText("")
        usernameField.visibility = View.GONE
        passwordField.visibility = View.GONE
        loginButton.visibility = View.GONE
        registerCard.visibility = View.GONE
        emailVerifyCard.visibility = View.VISIBLE
    }

    private fun renderSections() {
        sectionsContainer.removeAllViews()
        val entries = ArrayList<Pair<String, Class<*>>>()
        if (GoloAiAccount.hasPermission(this, "dashboard:view")) entries.add("Dashboard" to DashboardActivity::class.java)
        if (GoloAiAccount.hasPermission(this, "device:view")) entries.add("Devices" to DevicesActivity::class.java)
        if (GoloAiAccount.hasPermission(this, "users:manage")) entries.add("Users" to UsersActivity::class.java)
        if (GoloAiAccount.hasPermission(this, "builder:access")) entries.add("Builder" to BuilderActivity::class.java)
        if (GoloAiAccount.hasPermission(this, "settings:view")) entries.add("Settings" to SiteSettingsActivity::class.java)
        if (GoloAiAccount.hasPermission(this, "logs:view")) entries.add("Logs" to LogsActivity::class.java)
        if (GoloAiAccount.hasPermission(this, "vpn:access") || GoloAiAccount.hasPermission(this, "vpn:keys")) {
            entries.add("VPN Panel" to VpnPanelActivity::class.java)
        }
        if (GoloAiAccount.hasPermission(this, "vms:access")) entries.add("Видеонаблюдение" to VmsActivity::class.java)
        if (GoloAiAccount.hasPermission(this, "payments:manage")) entries.add("Payments" to PaymentsActivity::class.java)
        entries.add("Роутеры" to RoutersActivity::class.java)

        if (entries.isEmpty()) {
            sectionsContainer.addView(textView("Дополнительные разделы недоступны для вашей роли.", 12f, pal.textSecondary))
            return
        }
        for ((label, target) in entries) {
            sectionsContainer.addView(
                secondaryButton(View.generateViewId(), label) {
                    startActivity(Intent(this, target))
                }
            )
        }
    }

    private fun validateSavedSession() {
        lifecycleScope.launch {
            try {
                val valid = withContext(Dispatchers.IO) { GoloAiAccount.isSessionValid(this@AccountActivity) }
                if (valid) {
                    refreshStatus("Нажмите «Получить VPN-ключ и импортировать», чтобы загрузить ключ.")
                    showLoginForm(false)
                } else {
                    GoloAiAccount.clearToken(this@AccountActivity)
                    showLoginForm(true)
                    refreshStatus("Сессия истекла, войдите снова")
                }
            } catch (e: Throwable) {
                refreshStatus("Не удалось проверить сессию: ${e.message ?: "неизвестная ошибка"}")
            }
        }
    }

    private fun refreshStatus(extra: String? = null) {
        val user = GoloAiAccount.getUsername(this)
        val token = GoloAiAccount.getToken(this)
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
        logoutButton.visibility = if (logged) View.VISIBLE else View.GONE
    }

    private fun serverUrl(): String = GoloAiAccount.getServerUrl(this).trim().trimEnd('/')

    private fun setBusy(busy: Boolean) {
        loginButton.isEnabled = !busy
        registerButton.isEnabled = !busy
        verifyButton.isEnabled = !busy
        emailVerifyButton.isEnabled = !busy
        emailResendButton.isEnabled = !busy
        findViewById<Button>(VIEW_GET_KEY).isEnabled = !busy
        logoutButton.isEnabled = !busy
    }

    private fun showTwoFactor(visible: Boolean) {
        twoFactorCard.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun completeLogin(username: String, serverUrl: String) {
        GoloAiAccount.save(this, serverUrl, GoloAiAccount.getToken(this), username)
        showTwoFactor(false)
        emailVerifyIdentifier = null
        showLoginForm(false)
        pendingChallenge = null
        refreshStatus("Разделы доступны в меню ⋮ справа вверху.")
        Toast.makeText(this, "Вход выполнен", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK)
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
                    GoloAiAccount.login(this@AccountActivity, server, username, password)
                }
                when (outcome) {
                    is GoloAiAccount.LoginOutcome.Success -> completeLogin(outcome.result.username, server)
                    is GoloAiAccount.LoginOutcome.TwoFactorRequired -> {
                        pendingChallenge = outcome.challenge
                        showTwoFactor(true)
                        statusText.text = "Требуется двухфакторная аутентификация. " +
                                "Введите код из приложения-аутентификатора."
                    }
                }
            } catch (e: Throwable) {
                val message = e.message ?: "неизвестная ошибка"
                if (message.contains("Email not verified", ignoreCase = true)) {
                    showEmailVerification(username, "Email не подтверждён. Введите 6-значный код из письма, отправленного на $username.")
                    refreshStatus("Требуется подтверждение email")
                } else {
                    refreshStatus("Ошибка входа: $message")
                }
            } finally {
                setBusy(false)
            }
        }
    }

    private fun doRegister() {
        val server = serverUrl()
        val username = regUsernameField.text.toString().trim()
        val email = emailField.text.toString().trim()
        val password = regPasswordField.text.toString()
        if (username.isEmpty() || email.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Заполните логин, email и пароль", Toast.LENGTH_SHORT).show()
            return
        }
        if (password.length < 8) {
            Toast.makeText(this, "Пароль должен быть не короче 8 символов", Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true)
        statusText.text = "Регистрация..."
        lifecycleScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    GoloAiAccount.register(this@AccountActivity, server, username, email, password)
                }
                when (outcome) {
                    is GoloAiAccount.RegisterOutcome.VerificationRequired -> {
                        showEmailVerification(
                            outcome.email,
                            "Код подтверждения отправлен на ${outcome.email}. Введите 6-значный код из письма."
                        )
                        refreshStatus("Подтвердите email, чтобы завершить регистрацию")
                    }
                    is GoloAiAccount.RegisterOutcome.Success -> {
                        completeLogin(outcome.result.username, server)
                        Toast.makeText(this@AccountActivity, "Аккаунт создан", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Throwable) {
                refreshStatus("Ошибка регистрации: ${e.message ?: "неизвестная ошибка"}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun doVerifyEmail() {
        val identifier = emailVerifyIdentifier ?: return
        val code = emailCodeField.text.toString().trim()
        if (code.length != 6) {
            Toast.makeText(this, "Введите 6-значный код из письма", Toast.LENGTH_SHORT).show()
            return
        }
        val server = serverUrl()
        setBusy(true)
        statusText.text = "Проверяем код..."
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    GoloAiAccount.verifyEmail(this@AccountActivity, server, identifier, code)
                }
                completeLogin(result.username, server)
                Toast.makeText(this@AccountActivity, "Email подтверждён", Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                refreshStatus("Ошибка подтверждения: ${e.message ?: "неизвестная ошибка"}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun doResendEmailCode() {
        val identifier = emailVerifyIdentifier ?: return
        val server = serverUrl()
        setBusy(true)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    GoloAiAccount.resendVerification(this@AccountActivity, server, identifier)
                }
                Toast.makeText(this@AccountActivity, "Код отправлен повторно", Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                refreshStatus("Ошибка отправки кода: ${e.message ?: "неизвестная ошибка"}")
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
                    GoloAiAccount.verifyTwoFactor(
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
                val key = withContext(Dispatchers.IO) { GoloAiAccount.fetchVpnKey(this@AccountActivity) }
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

    private fun createContentView(): ScrollView {
        animateIndex = 0
        val scroll = ScrollView(this).apply { setBackgroundColor(pal.bg) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(28))
            setBackgroundColor(pal.bg)
        }

        content.addView(headerCard("GOLOAi", "Аккаунт и VPN-ключ по подписке"))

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
        content.addView(loginCard)
        animateIn(loginCard)

        registerCard = cardLayout()
        registerCard.visibility = View.GONE
        registerCard.addView(textView("Регистрация", 15f, pal.textPrimary, bold = true))
        registerCard.addView(textView("Создайте аккаунт GOLOAi прямо в приложении.", 12f, pal.textSecondary))
        regUsernameField = field("Логин (3–30 символов: буквы, цифры, _)", InputType.TYPE_CLASS_TEXT)
        emailField = field("Email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        regPasswordField = field("Пароль (от 8 символов)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        registerCard.addView(regUsernameField)
        registerCard.addView(emailField)
        registerCard.addView(regPasswordField)
        registerButton = primaryButton(VIEW_REGISTER, "Создать аккаунт") { }
        registerCard.addView(registerButton)
        content.addView(registerCard)
        animateIn(registerCard)

        emailVerifyCard = cardLayout()
        emailVerifyCard.visibility = View.GONE
        emailVerifyCard.addView(textView("Подтверждение email", 15f, pal.textPrimary, bold = true))
        emailVerifyInfo = textView("", 12f, pal.textSecondary)
        emailVerifyCard.addView(emailVerifyInfo)
        emailCodeField = field("Код из письма (6 цифр)", InputType.TYPE_CLASS_NUMBER)
        emailVerifyCard.addView(emailCodeField)
        emailVerifyButton = primaryButton(VIEW_VERIFY_EMAIL, "Подтвердить email") { }
        emailVerifyCard.addView(emailVerifyButton)
        emailResendButton = secondaryButton(VIEW_RESEND_CODE, "Отправить код повторно") { }
        emailVerifyCard.addView(emailResendButton)
        content.addView(emailVerifyCard)
        animateIn(emailVerifyCard)

        sectionsCard = cardLayout()
        sectionsCard.visibility = View.GONE
        sectionsCard.addView(textView("Разделы", 15f, pal.textPrimary, bold = true))
        sectionsCard.addView(textView("Также доступны в меню ⋮ справа вверху", 12f, pal.textSecondary))
        sectionsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        sectionsCard.addView(sectionsContainer)
        content.addView(sectionsCard)
        animateIn(sectionsCard)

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
        logoutButton = secondaryButton(VIEW_LOGOUT, "Выйти из аккаунта") { }
        logoutButton.visibility = View.GONE
        actionsCard.addView(logoutButton)
        content.addView(actionsCard)
        animateIn(actionsCard)

        showTwoFactor(false)
        scroll.addView(content)
        return scroll
    }

    private companion object {
        const val VIEW_LOGIN = 1001
        const val VIEW_GET_KEY = 1002
        const val VIEW_LOGOUT = 1003
        const val VIEW_VERIFY = 1004
        const val VIEW_PLANS = 1005
        const val VIEW_REGISTER = 1006
        const val VIEW_VERIFY_EMAIL = 1007
        const val VIEW_RESEND_CODE = 1008
    }
}
