package org.amnezia.awg.activity

import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import org.amnezia.awg.Application
import org.amnezia.awg.R
import org.amnezia.awg.config.Config
import org.amnezia.awg.util.FasonAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class AccountActivity : AppCompatActivity() {
    private lateinit var serverField: EditText
    private lateinit var usernameField: EditText
    private lateinit var passwordField: EditText
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createContentView())
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "Аккаунт"

        serverField.setText(FasonAccount.getServerUrl(this))
        val savedUser = FasonAccount.getUsername(this)
        if (!savedUser.isNullOrEmpty()) usernameField.setText(savedUser)
        refreshStatus()

        findViewById<Button>(VIEW_LOGIN).setOnClickListener { doLogin() }
        findViewById<Button>(VIEW_GET_KEY).setOnClickListener { doGetKey() }
        findViewById<Button>(VIEW_LOGOUT).setOnClickListener {
            FasonAccount.clearToken(this)
            refreshStatus("Вы вышли из аккаунта")
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun refreshStatus(extra: String? = null) {
        val user = FasonAccount.getUsername(this)
        val token = FasonAccount.getToken(this)
        val base = if (!token.isNullOrEmpty() && !user.isNullOrEmpty()) "Вход выполнен: " else "Статус: не выполнен вход"
        statusText.text = if (extra.isNullOrEmpty()) base else "\n"
    }

    private fun setBusy(busy: Boolean) {
        findViewById<Button>(VIEW_LOGIN).isEnabled = !busy
        findViewById<Button>(VIEW_GET_KEY).isEnabled = !busy
    }

    private fun doLogin() {
        val server = serverField.text.toString().trim().trimEnd('/')
        val username = usernameField.text.toString().trim()
        val password = passwordField.text.toString()
        if (server.isEmpty() || username.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Заполните сервер, логин и пароль", Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true)
        statusText.text = "Вход..."
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    FasonAccount.login(this@AccountActivity, server, username, password)
                }
                refreshStatus("Вход выполнен. Теперь можно получить VPN-ключ.")
                Toast.makeText(this@AccountActivity, "Вход выполнен", Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                finish()
            } catch (e: Throwable) {
                refreshStatus("Ошибка входа: ${e.message ?: "неизвестная ошибка"}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun doGetKey() {
        val server = serverField.text.toString().trim().trimEnd('/')
        if (server.isNotEmpty()) {
            FasonAccount.save(this, server, FasonAccount.getToken(this), FasonAccount.getUsername(this))
        }
        setBusy(true)
        statusText.text = "Получаем VPN-ключ по подписке..."
        lifecycleScope.launch {
            try {
                val key = withContext(Dispatchers.IO) { FasonAccount.fetchVpnKey(this@AccountActivity) }
                val tunnelName = sanitizeName(key.name.ifEmpty { "FasonVPN" })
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
                refreshStatus("VPN-ключ получен и импортирован:  ().")
                Toast.makeText(this@AccountActivity, "VPN-ключ импортирован", Toast.LENGTH_LONG).show()
            } catch (e: Throwable) {
                refreshStatus("Ошибка: ")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun sanitizeName(name: String): String {
        val cleaned = name.replace(Regex("[^a-zA-Z0-9_\\-=+. ]"), "_").trim()
        return cleaned.ifEmpty { "FasonVPN" }.take(32)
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
        content.addView(text("Аккаунт Fason / VPN", 22f))
        content.addView(text("Войдите в аккаунт, чтобы получить VPN-ключ по подписке и загрузить его в приложение.", 14f))
        serverField = field("Адрес сервера (https://...)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        usernameField = field("Логин", InputType.TYPE_CLASS_TEXT)
        passwordField = field("Пароль", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        statusText = text("Статус: не выполнен вход", 14f)
        content.addView(serverField)
        content.addView(usernameField)
        content.addView(passwordField)
        content.addView(button(VIEW_LOGIN, "Войти"))
        content.addView(button(VIEW_GET_KEY, "Получить VPN-ключ и импортировать"))
        content.addView(button(VIEW_LOGOUT, "Выйти из аккаунта"))
        content.addView(statusText)
        scroll.addView(content)
        return scroll
    }

    private companion object {
        const val VIEW_LOGIN = 1001
        const val VIEW_GET_KEY = 1002
        const val VIEW_LOGOUT = 1003
    }
}
