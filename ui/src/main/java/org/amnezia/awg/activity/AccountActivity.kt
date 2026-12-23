package org.amnezia.awg.activity

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import org.amnezia.awg.Application
import org.amnezia.awg.config.Config
import org.amnezia.awg.util.FasonAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class AccountActivity : AppCompatActivity() {
    private lateinit var usernameField: EditText
    private lateinit var passwordField: EditText
    private lateinit var loginButton: Button
    private lateinit var codeField: EditText
    private lateinit var backupCodeCheck: CheckBox
    private lateinit var verifyButton: Button
    private lateinit var statusText: TextView

    private var pendingChallenge: String? = null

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
    }

    private fun validateSavedSession() {
        lifecycleScope.launch {
            try {
                val valid = withContext(Dispatchers.IO) { FasonAccount.isSessionValid(this@AccountActivity) }
                if (valid) {
                    refreshStatus("Нажмите «Получить VPN-ключ и импортировать», чтобы загрузить ключ.")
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
        val base = if (!token.isNullOrEmpty() && !user.isNullOrEmpty()) {
            "Вход выполнен: $user"
        } else {
            "Статус: не выполнен вход"
        }
        statusText.text = if (extra.isNullOrEmpty()) base else "$base\n$extra"
    }

    private fun serverUrl(): String = FasonAccount.getServerUrl(this).trim().trimEnd('/')

    private fun setBusy(busy: Boolean) {
        loginButton.isEnabled = !busy
        verifyButton.isEnabled = !busy
        findViewById<Button>(VIEW_GET_KEY).isEnabled = !busy
        findViewById<Button>(VIEW_LOGOUT).isEnabled = !busy
    }

    private fun showTwoFactor(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        codeField.visibility = visibility
        backupCodeCheck.visibility = visibility
        verifyButton.visibility = visibility
    }

    private fun completeLogin(username: String, serverUrl: String) {
        FasonAccount.save(this, serverUrl, FasonAccount.getToken(this), username)
        showTwoFactor(false)
        showLoginForm(false)
        pendingChallenge = null
        refreshStatus("Теперь можно получить VPN-ключ.")
        Toast.makeText(this, "Вход выполнен", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK)
        finish()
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

    private fun createContentView(): ScrollView {
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 20)
        }
        fun text(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
        }
        fun field(hint: String, type: Int) = EditText(this).apply {
            this.hint = hint
            inputType = type
            isSingleLine = true
        }
        fun button(id: Int, label: String) = Button(this).apply {
            this.id = id
            text = label
        }
        content.addView(text("Аккаунт GOLOAi / VPN", 22f))
        content.addView(text("Войдите в аккаунт, чтобы получить VPN-ключ по подписке и загрузить его в приложение.", 14f))
        usernameField = field("Логин", InputType.TYPE_CLASS_TEXT)
        passwordField = field("Пароль", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        codeField = field(
            "Код 2FA из приложения-аутентификатора",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        )
        backupCodeCheck = CheckBox(this).apply {
            text = "Использовать резервный код"
        }
        verifyButton = button(VIEW_VERIFY, "Подтвердить код")
        statusText = text("Статус: не выполнен вход", 14f)
        loginButton = button(VIEW_LOGIN, "Войти")
        content.addView(usernameField)
        content.addView(passwordField)
        content.addView(loginButton)
        content.addView(codeField)
        content.addView(backupCodeCheck)
        content.addView(verifyButton)
        content.addView(button(VIEW_GET_KEY, "Получить VPN-ключ и импортировать"))
        content.addView(button(VIEW_PLANS, "Тарифы и функции"))
        content.addView(button(VIEW_LOGOUT, "Выйти из аккаунта"))
        content.addView(statusText)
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
    }
}
