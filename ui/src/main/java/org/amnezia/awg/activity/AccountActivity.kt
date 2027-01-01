package org.amnezia.awg.activity

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.Application
import org.amnezia.awg.R
import org.amnezia.awg.config.Config
import org.amnezia.awg.lock.AppLock
import org.amnezia.awg.lock.AppLockStore
import org.amnezia.awg.lock.LockBackdropView
import org.amnezia.awg.lock.PinPolicy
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
    private lateinit var loginCard: LinearLayout
    private lateinit var registerCard: LinearLayout
    private lateinit var authTabs: LinearLayout
    private lateinit var tabLogin: TextView
    private lateinit var tabRegister: TextView
    private lateinit var emailVerifyCard: LinearLayout
    private lateinit var emailVerifyInfo: TextView
    private lateinit var emailCodeField: EditText
    private lateinit var emailVerifyButton: Button
    private lateinit var emailResendButton: Button
    private lateinit var logoutButton: Button
    private lateinit var pinButton: Button
    private lateinit var lockButton: Button
    private lateinit var statusText: TextView
    private lateinit var statusBadge: TextView

    private var registrationEnabled = false
    private var emailVerifyIdentifier: String? = null
    private var twoFactorDialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createContentView())
        title = "Аккаунт GOLOAi"

        val savedUser = GoloAiAccount.getUsername(this)
        val prefill = intent.getStringExtra(EXTRA_USERNAME) ?: savedUser
        if (!prefill.isNullOrEmpty()) usernameField.setText(prefill)

        if (hasSavedSession()) {
            showAuthSection(false)
            refreshStatus("Проверяем сохранённый вход...")
            validateSavedSession()
        } else {
            showAuthTab(true)
            showAuthSection(true)
            refreshStatus(intent.getStringExtra(EXTRA_MESSAGE))
        }

        loginButton.setOnClickListener { doLogin() }
        registerButton.setOnClickListener { doRegister() }
        emailVerifyButton.setOnClickListener { doVerifyEmail() }
        emailResendButton.setOnClickListener { doResendEmailCode() }
        tabLogin.setOnClickListener { showAuthTab(true) }
        tabRegister.setOnClickListener { showAuthTab(false) }
        findViewById<Button>(VIEW_GET_KEY).setOnClickListener { doGetKey() }
        findViewById<Button>(VIEW_PLANS).setOnClickListener {
            startActivity(Intent(this, PlansActivity::class.java))
        }
        logoutButton.setOnClickListener {
            GoloAiAccount.logout(this)
            passwordField.setText("")
            showAuthTab(true)
            showAuthSection(true)
            refreshStatus("Вы вышли из аккаунта")
            invalidateOptionsMenu()
        }
        pinButton.setOnClickListener { showPinDialog() }
        lockButton.setOnClickListener { lockApp() }
        findViewById<TextView>(VIEW_RECOVERY).setOnClickListener { openRecovery() }

        lifecycleScope.launch {
            val enabled = try {
                withContext(Dispatchers.IO) { GoloAiAccount.registerStatus(this@AccountActivity, serverUrl()) }
            } catch (e: Throwable) {
                false
            }
            registrationEnabled = enabled
            tabRegister.visibility = if (enabled) View.VISIBLE else View.GONE
            if (!enabled && tabRegister.isSelected) showAuthTab(true)
            updateTabs()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val result = super.onCreateOptionsMenu(menu)
        if (!hasSession()) menu.clear()
        return result
    }

    private fun hasSavedSession(): Boolean = !GoloAiAccount.getToken(this).isNullOrEmpty()

    private fun showAuthSection(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        authTabs.visibility = visibility
        if (!visible) {
            loginCard.visibility = View.GONE
            registerCard.visibility = View.GONE
            emailVerifyCard.visibility = View.GONE
        } else if (emailVerifyIdentifier != null) {
            loginCard.visibility = View.GONE
            registerCard.visibility = View.GONE
            emailVerifyCard.visibility = View.VISIBLE
        } else {
            showAuthTab(tabRegister.isSelected)
        }
        invalidateOptionsMenu()
    }

    private fun showAuthTab(login: Boolean) {
        emailVerifyIdentifier = null
        emailVerifyCard.visibility = View.GONE
        loginCard.visibility = if (login) View.VISIBLE else View.GONE
        registerCard.visibility = if (!login && registrationEnabled) View.VISIBLE else View.GONE
        if (!login && !registrationEnabled) loginCard.visibility = View.VISIBLE
        updateTabs()
    }

    private fun updateTabs() {
        val loginSelected = loginCard.visibility == View.VISIBLE
        tabLogin.isSelected = loginSelected
        tabRegister.isSelected = !loginSelected
        styleTab(tabLogin, loginSelected)
        styleTab(tabRegister, !loginSelected)
    }

    private fun styleTab(tab: TextView, selected: Boolean) {
        tab.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(if (selected) pal.accent else 0x00000000)
        }
        tab.setTextColor(if (selected) pal.onAccent else pal.textSecondary)
    }

    private fun showEmailVerification(identifier: String, message: String) {
        emailVerifyIdentifier = identifier
        emailVerifyInfo.text = message
        emailCodeField.setText("")
        authTabs.visibility = View.GONE
        loginCard.visibility = View.GONE
        registerCard.visibility = View.GONE
        emailVerifyCard.visibility = View.VISIBLE
    }

    private fun validateSavedSession() {
        lifecycleScope.launch {
            try {
                val valid = withContext(Dispatchers.IO) { GoloAiAccount.isSessionValid(this@AccountActivity) }
                if (valid) {
                    refreshStatus("Нажмите «Получить VPN-ключ и импортировать», чтобы загрузить ключ.")
                    showAuthSection(false)
                } else {
                    GoloAiAccount.clearToken(this@AccountActivity)
                    showAuthTab(true)
                    showAuthSection(true)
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
        pinButton.visibility = if (logged) View.VISIBLE else View.GONE
        lockButton.visibility = if (logged) View.VISIBLE else View.GONE
        if (logged) {
            pinButton.text = getString(
                if (AppLockStore.hasPin(this)) R.string.lock_pin_change_button
                else R.string.lock_pin_setup_button
            )
        }
    }

    private fun lockApp() {
        if (!hasSavedSession()) return
        AppLock.lock(this)
        startActivity(Intent(this, LockActivity::class.java))
    }

    private fun showPinDialog() {
        val hasPin = AppLockStore.hasPin(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val pinField = field(
            getString(R.string.lock_pin_setup_hint),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        val repeatField = field(
            getString(R.string.lock_pin_repeat_hint),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        val errorView = textView("", 12f, PIN_ERROR_COLOR).apply { visibility = View.GONE }
        column.addView(pinField)
        column.addView(repeatField)
        column.addView(errorView)

        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.lock_pin_dialog_title)
            .setView(column)
            .setNegativeButton(R.string.lock_cancel, null)
        if (hasPin) {
            builder.setNeutralButton(R.string.lock_pin_remove_button) { _, _ ->
                AppLockStore.clear(this)
                AppLock.reset()
                pinButton.text = getString(R.string.lock_pin_setup_button)
                Toast.makeText(this, R.string.lock_pin_removed, Toast.LENGTH_SHORT).show()
            }
        }
        builder.setPositiveButton(R.string.lock_save, null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val pin = pinField.text.toString()
                val repeat = repeatField.text.toString()
                val problem = PinPolicy.validate(pin)
                val message = when {
                    problem != null -> pinProblemText(problem)
                    pin != repeat -> getString(R.string.lock_pin_mismatch)
                    else -> null
                }
                if (message != null) {
                    errorView.text = message
                    errorView.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                if (AppLockStore.setPin(this, pin)) {
                    Toast.makeText(this, R.string.lock_pin_saved, Toast.LENGTH_SHORT).show()
                    pinButton.text = getString(R.string.lock_pin_change_button)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun pinProblemText(problem: PinPolicy.Problem): String = when (problem) {
        PinPolicy.Problem.TOO_SHORT -> getString(R.string.lock_pin_err_short)
        PinPolicy.Problem.TOO_LONG -> getString(R.string.lock_pin_err_long)
        PinPolicy.Problem.NOT_DIGITS -> getString(R.string.lock_pin_err_digits)
        PinPolicy.Problem.TOO_SIMPLE -> getString(R.string.lock_pin_err_simple)
    }

    private fun serverUrl(): String = GoloAiAccount.getServerUrl(this).trim().trimEnd('/')

    private fun setBusy(busy: Boolean) {
        loginButton.isEnabled = !busy
        registerButton.isEnabled = !busy
        emailVerifyButton.isEnabled = !busy
        emailResendButton.isEnabled = !busy
        findViewById<Button>(VIEW_GET_KEY).isEnabled = !busy
        logoutButton.isEnabled = !busy
    }

    private fun openRecovery() {
        val intent = Intent(this, RecoveryActivity::class.java)
        val typed = usernameField.text.toString().trim()
        if (typed.isNotEmpty()) intent.putExtra(RecoveryActivity.EXTRA_IDENTIFIER, typed)
        startActivity(intent)
    }

    private fun completeLogin(username: String, serverUrl: String) {
        GoloAiAccount.save(this, serverUrl, GoloAiAccount.getToken(this), username)
        emailVerifyIdentifier = null
        refreshStatus()
        Toast.makeText(this, "Вход выполнен", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK)
        if (intent.getBooleanExtra(EXTRA_RETURN_AFTER_LOGIN, false)) {
            finish()
            return
        }
        enterApp()
    }

    /** После входа — сразу в рабочее состояние: при установленном PIN сначала подтверждение личности. */
    private fun enterApp() {
        if (AppLockStore.hasPin(this)) {
            AppLock.lock(this)
            startActivity(Intent(this, LockActivity::class.java))
        } else {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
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
                    GoloAiAccount.login(this@AccountActivity, server, username, password)
                }
                when (outcome) {
                    is GoloAiAccount.LoginOutcome.Success -> completeLogin(outcome.result.username, server)
                    is GoloAiAccount.LoginOutcome.TwoFactorRequired -> {
                        statusText.text = "Требуется двухфакторная аутентификация"
                        showTwoFactorDialog(outcome.challenge, outcome.username, server)
                    }
                }
            } catch (e: Throwable) {
                val message = e.message ?: "неизвестная ошибка"
                if (message.contains("Email not verified", ignoreCase = true)) {
                    showEmailVerification(username, "Email не подтверждён. Введите 6-значный код из письма, отправленного на $username.")
                    refreshStatus("Требуется подтверждение email")
                } else if (message.contains("Account awaiting verification", ignoreCase = true)) {
                    refreshStatus("Аккаунт ожидает проверки администратором")
                } else {
                    refreshStatus("Ошибка входа: $message")
                }
            } finally {
                setBusy(false)
            }
        }
    }

    private fun showTwoFactorDialog(challenge: String, username: String, server: String) {
        twoFactorDialog?.dismiss()
        val dialog = Dialog(this)
        val root = FrameLayout(this).apply {
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        val card = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(26).toFloat()
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
            clipChildren = true
            clipToPadding = true
            elevation = dp(8).toFloat()
        }
        card.addView(
            LockBackdropView(this).apply {
                configure(pal.card, pal.accent, pal.headerEnd, pal.textPrimary)
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(22), dp(20), dp(14))
        }
        card.addView(
            column,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_shield_animated)
            setColorFilter(pal.accent)
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
        }
        column.addView(icon)
        runCatching { (icon.drawable as? Animatable)?.start() }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1500L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                icon.scaleX = 1f + 0.05f * f
                icon.scaleY = 1f + 0.05f * f
                icon.alpha = 1f - 0.22f * f
            }
            start()
        }

        column.addView(
            textView("Двухфакторная аутентификация", 19f, pal.textPrimary, bold = true)
                .apply { gravity = Gravity.CENTER_HORIZONTAL }
        )
        column.addView(
            textView(
                "Введите код из приложения-аутентификатора для входа в аккаунт $username",
                13f,
                pal.textSecondary
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(4), 0, dp(12))
            }
        )

        val codeField = field(
            "Код 2FA (6 цифр)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        )
        column.addView(codeField)
        val backupCheck = CheckBox(this).apply {
            text = "Использовать резервный код"
            textSize = 14f
            setTextColor(pal.textPrimary)
            buttonTintList = ColorStateList.valueOf(pal.accent)
            setPadding(0, dp(2), 0, dp(2))
        }
        column.addView(backupCheck)
        val errorView = textView("", 12f, PIN_ERROR_COLOR, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { topMargin = dp(4) }
        }
        column.addView(errorView)

        val confirmButton = primaryButton(View.generateViewId(), "Подтвердить") { }
        column.addView(confirmButton)
        val cannotSignIn = secondaryButton(View.generateViewId(), "Не могу войти") { }
        column.addView(cannotSignIn)
        val cancelLink = TextView(this).apply {
            text = "Отмена"
            textSize = 14f
            setTextColor(pal.textSecondary)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(10), dp(8), dp(4))
        }
        column.addView(cancelLink)

        cancelLink.setOnClickListener {
            dialog.dismiss()
            statusText.text = "Вход отменён"
        }
        cannotSignIn.setOnClickListener {
            dialog.dismiss()
            openRecovery()
        }
        confirmButton.setOnClickListener {
            val code = codeField.text.toString().trim()
            if (code.isEmpty()) {
                errorView.text = "Введите код подтверждения"
                return@setOnClickListener
            }
            val useBackup = backupCheck.isChecked
            confirmButton.isEnabled = false
            errorView.text = ""
            lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        GoloAiAccount.verifyTwoFactor(this@AccountActivity, server, challenge, code, useBackup)
                    }
                    dialog.dismiss()
                    completeLogin(result.username, server)
                } catch (e: Throwable) {
                    if (dialog.isShowing) {
                        confirmButton.isEnabled = true
                        errorView.text = "Ошибка подтверждения: ${e.message ?: "неизвестная ошибка"}"
                    }
                }
            }
        }

        dialog.setContentView(root)
        root.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.setOnShowListener {
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnCancelListener { statusText.text = "Вход отменён" }
        twoFactorDialog = dialog
        dialog.show()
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
                if (result == null) {
                    refreshStatus("Email подтверждён. Аккаунт ожидает проверки администратором")
                    Toast.makeText(this@AccountActivity, "Аккаунт ожидает проверки администратором", Toast.LENGTH_LONG).show()
                } else {
                    completeLogin(result.username, server)
                    Toast.makeText(this@AccountActivity, "Email подтверждён", Toast.LENGTH_SHORT).show()
                }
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

        authTabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        tabLogin = tabView("Вход")
        tabRegister = tabView("Регистрация")
        authTabs.addView(tabLogin, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        authTabs.addView(tabRegister, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(authTabs)

        loginCard = cardLayout()
        usernameField = field("Логин или email", InputType.TYPE_CLASS_TEXT)
        passwordField = field("Пароль", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        loginButton = primaryButton(VIEW_LOGIN, "Войти") { }
        val recoveryLink = TextView(this).apply {
            id = VIEW_RECOVERY
            text = "Не могу войти?"
            textSize = 14f
            setTextColor(pal.accent)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(10), dp(8), dp(4))
        }
        loginCard.addView(usernameField)
        loginCard.addView(passwordField)
        loginCard.addView(loginButton)
        loginCard.addView(recoveryLink)
        content.addView(loginCard)

        registerCard = cardLayout()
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

        content.addView(sectionTitle(getString(R.string.lock_section_title)))
        val securityCard = cardLayout()
        securityCard.addView(textView(getString(R.string.lock_section_hint), 12f, pal.textSecondary))
        pinButton = secondaryButton(VIEW_PIN, getString(R.string.lock_pin_setup_button)) { }
        pinButton.visibility = View.GONE
        securityCard.addView(pinButton)
        lockButton = secondaryButton(VIEW_LOCK, getString(R.string.lock_lock_button)) { }
        lockButton.visibility = View.GONE
        securityCard.addView(lockButton)
        content.addView(securityCard)
        animateIn(securityCard)

        loginCard.visibility = View.GONE
        registerCard.visibility = View.GONE
        scroll.addView(content)
        return scroll
    }

    private fun tabView(label: String) = TextView(this).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(10), 0, dp(10))
        isClickable = true
        isFocusable = true
    }

    companion object {
        const val EXTRA_USERNAME = "username"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_RETURN_AFTER_LOGIN = "return_after_login"
        private const val VIEW_LOGIN = 1001
        private const val VIEW_GET_KEY = 1002
        private const val VIEW_LOGOUT = 1003
        private const val VIEW_PLANS = 1005
        private const val VIEW_REGISTER = 1006
        private const val VIEW_VERIFY_EMAIL = 1007
        private const val VIEW_RESEND_CODE = 1008
        private const val VIEW_PIN = 1009
        private const val VIEW_LOCK = 1010
        private const val VIEW_RECOVERY = 1011
        private const val PIN_ERROR_COLOR = 0xFFE5484D.toInt()
    }
}
