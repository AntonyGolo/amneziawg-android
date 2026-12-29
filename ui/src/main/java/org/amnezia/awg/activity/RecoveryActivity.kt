package org.amnezia.awg.activity

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.util.GoloAiAccount

/**
 * Восстановление доступа («Не могу войти»): код на email → новый пароль.
 * После смены пароля возвращает на экран входа с заполненным логином.
 */
class RecoveryActivity : SiteBaseActivity() {
    private lateinit var identifierField: EditText
    private lateinit var requestButton: Button
    private lateinit var codeCard: LinearLayout
    private lateinit var codeField: EditText
    private lateinit var newPasswordField: EditText
    private lateinit var repeatPasswordField: EditText
    private lateinit var resetButton: Button
    private lateinit var resendButton: Button
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildScreen())
        title = "Восстановление доступа"
        val prefill = intent.getStringExtra(EXTRA_IDENTIFIER)
        if (!prefill.isNullOrEmpty()) identifierField.setText(prefill)

        requestButton.setOnClickListener { requestCode() }
        resetButton.setOnClickListener { resetPassword() }
        resendButton.setOnClickListener { requestCode() }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean = false

    private fun buildScreen(): ScrollView {
        val scroll = ScrollView(this).apply { setBackgroundColor(pal.bg) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(28))
            setBackgroundColor(pal.bg)
        }
        content.addView(headerCard("Восстановление доступа", "Код на email и новый пароль"))

        content.addView(sectionTitle("ШАГ 1. КОД НА EMAIL"))
        val requestCard = cardLayout()
        requestCard.addView(
            textView(
                "Укажите логин или email аккаунта — отправим 6-значный код для смены пароля.",
                12f,
                pal.textSecondary
            )
        )
        identifierField = field("Логин или email", InputType.TYPE_CLASS_TEXT)
        requestCard.addView(identifierField)
        requestButton = primaryButton(VIEW_REQUEST, "Отправить код") { }
        requestCard.addView(requestButton)
        content.addView(requestCard)

        codeCard = cardLayout()
        codeCard.visibility = View.GONE
        codeCard.addView(textView("Шаг 2. Новый пароль", 15f, pal.textPrimary, bold = true))
        codeCard.addView(
            textView(
                "Введите код из письма и новый пароль (от 8 символов). После смены все старые сессии будут завершены.",
                12f,
                pal.textSecondary
            )
        )
        codeField = field("Код из письма (6 цифр)", InputType.TYPE_CLASS_NUMBER)
        newPasswordField = field(
            "Новый пароль",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        repeatPasswordField = field(
            "Повторите новый пароль",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        codeCard.addView(codeField)
        codeCard.addView(newPasswordField)
        codeCard.addView(repeatPasswordField)
        resetButton = primaryButton(VIEW_RESET, "Изменить пароль") { }
        codeCard.addView(resetButton)
        resendButton = secondaryButton(VIEW_RESEND, "Отправить код повторно") { }
        codeCard.addView(resendButton)
        content.addView(codeCard)

        statusText = textView("", 13f, pal.textSecondary).apply {
            setPadding(0, dp(8), 0, 0)
        }
        content.addView(statusText)

        val backToLogin = TextView(this).apply {
            text = "Вернуться ко входу"
            textSize = 14f
            setTextColor(pal.accent)
            setPadding(dp(8), dp(14), dp(8), dp(8))
            setOnClickListener { finish() }
        }
        content.addView(backToLogin)

        scroll.addView(content)
        return scroll
    }

    private fun serverUrl(): String = GoloAiAccount.getServerUrl(this).trim().trimEnd('/')

    private fun setBusy(busy: Boolean) {
        requestButton.isEnabled = !busy
        resetButton.isEnabled = !busy
        resendButton.isEnabled = !busy
    }

    private fun identifier(): String = identifierField.text.toString().trim()

    private fun requestCode() {
        val id = identifier()
        if (id.isEmpty()) {
            Toast.makeText(this, "Укажите логин или email", Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true)
        statusText.text = "Отправляем код..."
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    GoloAiAccount.requestPasswordReset(this@RecoveryActivity, serverUrl(), id)
                }
                codeCard.visibility = View.VISIBLE
                statusText.text = "Если аккаунт существует, на его email отправлен код подтверждения."
                Toast.makeText(this@RecoveryActivity, "Код отправлен на email", Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                statusText.text = "Не удалось отправить код: ${e.message ?: "неизвестная ошибка"}"
            } finally {
                setBusy(false)
            }
        }
    }

    private fun resetPassword() {
        val id = identifier()
        val code = codeField.text.toString().trim()
        val password = newPasswordField.text.toString()
        val repeat = repeatPasswordField.text.toString()
        val problem = when {
            code.length != 6 -> "Введите 6-значный код из письма"
            password.length < 8 -> "Пароль должен быть не короче 8 символов"
            password != repeat -> "Пароли не совпадают"
            else -> null
        }
        if (problem != null) {
            statusText.text = problem
            return
        }
        setBusy(true)
        statusText.text = "Меняем пароль..."
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    GoloAiAccount.resetPassword(this@RecoveryActivity, serverUrl(), id, code, password)
                }
                Toast.makeText(this@RecoveryActivity, "Пароль изменён", Toast.LENGTH_SHORT).show()
                startActivity(
                    Intent(this@RecoveryActivity, AccountActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(AccountActivity.EXTRA_USERNAME, id)
                        putExtra(AccountActivity.EXTRA_MESSAGE, "Пароль изменён. Войдите с новым паролем.")
                    }
                )
                finish()
            } catch (e: Throwable) {
                statusText.text = "Ошибка восстановления: ${e.message ?: "неизвестная ошибка"}"
            } finally {
                setBusy(false)
            }
        }
    }

    companion object {
        const val EXTRA_IDENTIFIER = "identifier"
        private const val VIEW_REQUEST = 1101
        private const val VIEW_RESET = 1102
        private const val VIEW_RESEND = 1103
    }
}
