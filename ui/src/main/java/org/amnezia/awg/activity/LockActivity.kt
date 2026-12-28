package org.amnezia.awg.activity

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.lock.AppLock
import org.amnezia.awg.lock.AppLockBiometric
import org.amnezia.awg.lock.AppLockStore
import org.amnezia.awg.util.GoloAiAccount

/**
 * Экран подтверждения личности для уже авторизованного пользователя:
 * биометрия / PIN устройства через системный диалог либо собственный PIN приложения.
 */
class LockActivity : SiteBaseActivity() {
    private lateinit var errorView: TextView
    private lateinit var pinInput: EditText
    private lateinit var pinButton: MaterialButton
    private lateinit var biometricButton: MaterialButton
    private lateinit var secondaryActions: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var countdown: Runnable? = null
    private var promptInFlight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!hasSession()) {
            AppLock.reset()
            openLogin()
            return
        }
        setContentView(buildScreen())
        val biometricAvailable = AppLockBiometric.isAvailable(this)
        val pinSet = AppLockStore.hasPin(this)
        biometricButton.visibility = if (biometricAvailable) View.VISIBLE else View.GONE
        pinInput.visibility = if (pinSet) View.VISIBLE else View.GONE
        pinButton.visibility = if (pinSet) View.VISIBLE else View.GONE
        if (!pinSet) {
            secondaryActions.addView(
                textView(getString(R.string.lock_pin_not_set), 13f, pal.textSecondary),
                0
            )
        }
        if (!biometricAvailable && !pinSet) showError(getString(R.string.lock_no_methods))
        updateLockoutUi()
        if (biometricAvailable) handler.post { startBiometricPrompt() }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean = false

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    override fun onDestroy() {
        stopCountdown()
        super.onDestroy()
    }

    private fun buildScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            setBackgroundColor(pal.bg)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        column.addView(textView(getString(R.string.lock_title), 24f, pal.textPrimary, bold = true))
        column.addView(textView(getString(R.string.lock_subtitle), 14f, pal.textSecondary))

        errorView = textView("", 14f, ERROR_COLOR, bold = true).apply {
            setPadding(0, dp(10), 0, dp(6))
            visibility = View.GONE
        }
        column.addView(errorView)

        biometricButton = secondaryButton(View.generateViewId(), getString(R.string.lock_biometric)) {
            startBiometricPrompt()
        }.apply { layoutParams = linearParams(topMargin = 16) }
        column.addView(biometricButton)

        pinInput = field(getString(R.string.lock_pin_hint), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        pinInput.setTextSize(20f)
        pinInput.setPadding(dp(14), dp(14), dp(14), dp(14))
        column.addView(pinInput)

        pinButton = primaryButton(View.generateViewId(), getString(R.string.lock_pin_button)) {
            submitPin()
        }
        column.addView(pinButton)

        secondaryActions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = linearParams(topMargin = 8)
        }
        val forgot = linkView(getString(R.string.lock_forgot_pin)) { reauthenticate() }
        val relogin = linkView(getString(R.string.lock_relogin)) { reauthenticate() }
        secondaryActions.addView(forgot)
        secondaryActions.addView(relogin)
        column.addView(secondaryActions)

        root.addView(column)
        return root
    }

    private fun linearParams(topMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { this.topMargin = dp(topMargin) }

    private fun linkView(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(pal.accent)
        setPadding(dp(8), dp(10), dp(8), dp(10))
        setOnClickListener { onClick() }
    }

    private fun showError(message: String) {
        errorView.text = message
        errorView.visibility = View.VISIBLE
    }

    private fun clearError() {
        errorView.visibility = View.GONE
    }

    private fun startBiometricPrompt() {
        if (promptInFlight) return
        promptInFlight = true
        AppLockBiometric.authenticate(this, R.string.lock_prompt_title) { result ->
            promptInFlight = false
            if (isFinishing || isDestroyed) return@authenticate
            when (result) {
                AppLockBiometric.Result.Success -> unlock()
                AppLockBiometric.Result.Cancelled -> showError(getString(R.string.lock_error_cancelled))
                AppLockBiometric.Result.Unavailable -> {
                    biometricButton.visibility = View.GONE
                    if (!AppLockStore.hasPin(this)) showError(getString(R.string.lock_no_methods))
                    else showError(getString(R.string.lock_error_biometric_unavailable))
                }

                AppLockBiometric.Result.Failed -> showError(getString(R.string.lock_error_biometric_failed))
            }
        }
    }

    private fun submitPin() {
        val pin = pinInput.text.toString()
        if (pin.isEmpty()) {
            showError(getString(R.string.lock_pin_hint))
            return
        }
        when (val result = AppLockStore.verifyPin(this, pin)) {
            is AppLockStore.PinCheckResult.Success -> {
                pinInput.setText("")
                clearError()
                unlock()
            }

            is AppLockStore.PinCheckResult.Wrong -> {
                pinInput.setText("")
                showError(getString(R.string.lock_error_pin_wrong, result.attemptsLeft))
            }

            is AppLockStore.PinCheckResult.Locked -> {
                pinInput.setText("")
                startCountdown(result.remainingMs)
            }

            is AppLockStore.PinCheckResult.NotSet -> {
                pinInput.visibility = View.GONE
                pinButton.visibility = View.GONE
                secondaryActions.addView(textView(getString(R.string.lock_pin_not_set), 13f, pal.textSecondary), 0)
                showError(getString(R.string.lock_no_methods))
            }
        }
    }

    private fun updateLockoutUi() {
        val state = AppLockStore.lockoutState(this)
        val remaining = state.remainingMs(System.currentTimeMillis())
        if (state.isLocked(System.currentTimeMillis()) && remaining > 0) {
            startCountdown(remaining)
        }
    }

    private fun startCountdown(remainingMs: Long) {
        stopCountdown()
        setPinEnabled(false)
        val until = System.currentTimeMillis() + remainingMs
        val tick = object : Runnable {
            override fun run() {
                val left = until - System.currentTimeMillis()
                if (left <= 0) {
                    countdown = null
                    setPinEnabled(true)
                    clearError()
                    return
                }
                val seconds = ((left + 999) / 1000).toInt()
                val state = AppLockStore.lockoutState(this@LockActivity)
                showError(
                    if (state.lockoutCount > 1) getString(R.string.lock_error_locked_relogin, seconds)
                    else getString(R.string.lock_error_locked, seconds)
                )
                handler.postDelayed(this, 500L)
            }
        }
        countdown = tick
        handler.post(tick)
    }

    private fun stopCountdown() {
        countdown?.let { handler.removeCallbacks(it) }
        countdown = null
    }

    private fun setPinEnabled(enabled: Boolean) {
        pinInput.isEnabled = enabled
        pinButton.isEnabled = enabled
        pinButton.alpha = if (enabled) 1f else 0.5f
    }

    private fun unlock() {
        stopCountdown()
        AppLock.unlock()
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    /** «Войти заново» и «Забыли PIN?»: выход из аккаунта, PIN и блокировка очищаются. */
    private fun reauthenticate() {
        val app = this
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { GoloAiAccount.logout(app) } }
            AppLock.reset()
            openLogin()
        }
    }

    private fun openLogin() {
        startActivity(
            Intent(this, AccountActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    companion object {
        private val ERROR_COLOR = 0xFFE5484D.toInt()
    }
}
