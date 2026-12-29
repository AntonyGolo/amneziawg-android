package org.amnezia.awg.activity

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.lock.AppLock
import org.amnezia.awg.lock.AppLockBiometric
import org.amnezia.awg.lock.AppLockStore
import org.amnezia.awg.lock.LockBackdropView
import org.amnezia.awg.lock.PulseRingView
import org.amnezia.awg.util.GoloAiAccount

/**
 * Экран подтверждения личности для уже авторизованного пользователя:
 * иконка отпечатка (системный BiometricPrompt) и собственный PIN приложения с цифровой клавиатурой.
 */
class LockActivity : SiteBaseActivity() {
    private lateinit var errorView: TextView
    private lateinit var fingerprintButton: View
    private lateinit var pinPanel: LinearLayout
    private lateinit var secondaryActions: LinearLayout
    private val pinDots = mutableListOf<View>()
    private val keypadKeys = mutableListOf<View>()
    private var confirmKey: View? = null
    private val pin = StringBuilder()
    private val handler = Handler(Looper.getMainLooper())
    private var countdown: Runnable? = null
    private var promptInFlight = false
    private var pinLength = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!hasSession()) {
            AppLock.reset()
            openLogin()
            return
        }
        pinLength = AppLockStore.getPinLength(this)
        setContentView(buildScreen())
        val biometricAvailable = AppLockBiometric.isAvailable(this)
        val pinSet = AppLockStore.hasPin(this)
        fingerprintButton.visibility = if (biometricAvailable) View.VISIBLE else View.GONE
        pinPanel.visibility = if (pinSet) View.VISIBLE else View.GONE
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
        val root = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        root.addView(
            LockBackdropView(this).apply {
                configure(pal.bg, pal.accent, pal.headerEnd, pal.textPrimary)
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(18), dp(24), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val fingerprintHolder = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(112), dp(112)).apply {
                topMargin = dp(4)
                bottomMargin = dp(6)
            }
            contentDescription = getString(R.string.lock_biometric)
            setOnClickListener { startBiometricPrompt() }
        }
        fingerprintHolder.addView(
            PulseRingView(this).apply { configure(pal.accent) },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val fingerprintIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_fingerprint_animated)
            setColorFilter(pal.accent)
            scaleType = ImageView.ScaleType.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = FrameLayout.LayoutParams(dp(88), dp(88), Gravity.CENTER)
        }
        fingerprintHolder.addView(fingerprintIcon)
        runCatching { (fingerprintIcon.drawable as? Animatable)?.start() }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1500L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                fingerprintIcon.scaleX = 1f + 0.05f * f
                fingerprintIcon.scaleY = 1f + 0.05f * f
                fingerprintIcon.alpha = 1f - 0.22f * f
            }
            start()
        }
        fingerprintButton = fingerprintHolder
        column.addView(fingerprintHolder)

        column.addView(centeredText(getString(R.string.lock_title), 22f, pal.textPrimary, bold = true))
        column.addView(centeredText(getString(R.string.lock_subtitle), 13f, pal.textSecondary))

        errorView = centeredText("", 13f, ERROR_COLOR, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { topMargin = dp(4) }
        }
        column.addView(errorView)

        pinPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        pinPanel.addView(centeredText(getString(R.string.lock_pin_prompt), 14f, pal.textSecondary).apply {
            setPadding(0, 0, 0, dp(10))
        })
        pinPanel.addView(buildDots())
        pinPanel.addView(buildKeypad())
        column.addView(pinPanel)

        secondaryActions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        secondaryActions.addView(linkView(getString(R.string.lock_forgot_pin)) { showForgotPinDialog() })
        secondaryActions.addView(linkView(getString(R.string.lock_cannot_sign_in)) { openRecovery() })
        column.addView(secondaryActions)

        scroll.addView(column)
        root.addView(scroll)
        return root
    }

    private fun centeredText(text: String, size: Float, color: Int, bold: Boolean = false) =
        textView(text, size, color, bold).apply { gravity = Gravity.CENTER_HORIZONTAL }

    private fun buildDots(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        repeat(PIN_MAX) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                    marginStart = dp(8)
                    marginEnd = dp(8)
                }
            }
            pinDots.add(dot)
            row.addView(dot)
        }
        updateDots()
        return row
    }

    private fun updateDots() {
        pinDots.forEachIndexed { index, dot ->
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (index < pin.length) {
                    setColor(pal.accent)
                } else {
                    setColor(0x00000000)
                    setStroke(dp(2), pal.cardStroke)
                }
            }
        }
    }

    private fun buildKeypad(): View {
        val keypad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9")
        )
        for (digits in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for (digit in digits) row.addView(digitKey(digit))
            keypad.addView(row)
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottom.addView(iconKey(R.drawable.ic_check, getString(R.string.lock_pin_confirm)) { submitPin() }.also { confirmKey = it })
        confirmKey?.visibility = if (pinLength == 0) View.VISIBLE else View.INVISIBLE
        bottom.addView(digitKey("0"))
        bottom.addView(iconKey(R.drawable.ic_backspace, getString(R.string.lock_pin_delete)) { deleteDigit() })
        keypad.addView(bottom)
        updateConfirmKey()
        return keypad
    }

    private fun digitKey(digit: String) = keyView().apply {
        addView(TextView(this@LockActivity).apply {
            text = digit
            textSize = 24f
            setTextColor(pal.textPrimary)
            setTypeface(typeface, Typeface.NORMAL)
        })
        setOnClickListener {
            if (pin.length < PIN_MAX) {
                pin.append(digit)
                updateDots()
                updateConfirmKey()
                clearError()
                if (pinLength in PIN_MIN..PIN_MAX && pin.length == pinLength) {
                    handler.postDelayed({ submitPin() }, 120L)
                }
            }
        }
    }

    private fun iconKey(iconRes: Int, description: String, onClick: () -> Unit) = keyView().apply {
        addView(ImageView(this@LockActivity).apply {
            setImageResource(iconRes)
            setColorFilter(pal.textPrimary)
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        })
        contentDescription = description
        setOnClickListener { onClick() }
    }

    private fun keyView() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(pal.chipBg)
            setStroke(dp(1), pal.cardStroke)
        }
        layoutParams = LinearLayout.LayoutParams(dp(58), dp(58)).apply {
            marginStart = dp(9)
            marginEnd = dp(9)
            topMargin = dp(4)
            bottomMargin = dp(4)
        }
        keypadKeys.add(this)
    }

    private fun deleteDigit() {
        if (pin.isNotEmpty()) {
            pin.deleteCharAt(pin.length - 1)
            updateDots()
            updateConfirmKey()
            clearError()
        }
    }

    private fun updateConfirmKey() {
        if (pinLength != 0) {
            confirmKey?.isEnabled = false
            return
        }
        val enabled = pin.length >= PIN_MIN
        confirmKey?.let {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.4f
        }
    }

    private fun linkView(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(pal.accent)
        setPadding(dp(8), dp(10), dp(8), dp(10))
        setOnClickListener { onClick() }
    }

    private fun showError(message: String) {
        errorView.text = message
    }

    private fun clearError() {
        errorView.text = ""
    }

    private fun showForgotPinDialog() {
        val biometric = AppLockBiometric.isAvailable(this)
        val builder = AlertDialog.Builder(this)
            .setTitle("Забыли PIN?")
            .setMessage(
                if (biometric) {
                    "PIN можно сбросить после подтверждения личности устройства — биометрия или пароль экрана."
                } else {
                    "Сбросить PIN без входа в аккаунт нельзя. Войдите в аккаунт заново — PIN и сессия будут удалены."
                }
            )
            .setNegativeButton("Отмена", null)
        if (biometric) {
            builder.setPositiveButton("Подтвердить") { _, _ -> startBiometricPrompt(resetPin = true) }
            builder.setNeutralButton("Войти заново") { _, _ -> confirmLogout() }
        } else {
            builder.setPositiveButton("Войти заново") { _, _ -> confirmLogout() }
        }
        builder.show()
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Выйти из аккаунта?")
            .setMessage("Сессия и PIN будут удалены. После этого можно войти заново или восстановить доступ по email.")
            .setPositiveButton("Выйти") { _, _ -> reauthenticate() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun startBiometricPrompt(resetPin: Boolean = false) {
        if (promptInFlight) return
        promptInFlight = true
        AppLockBiometric.authenticate(this, R.string.lock_prompt_title) { result ->
            promptInFlight = false
            if (isFinishing || isDestroyed) return@authenticate
            when (result) {
                AppLockBiometric.Result.Success -> {
                    if (resetPin) {
                        AppLockStore.clear(this)
                        clearPin()
                    }
                    unlock()
                }
                AppLockBiometric.Result.Cancelled -> clearError()
                AppLockBiometric.Result.Unavailable -> {
                    fingerprintButton.visibility = View.GONE
                    if (!AppLockStore.hasPin(this)) showError(getString(R.string.lock_no_methods))
                    else showError(getString(R.string.lock_error_biometric_unavailable))
                }

                AppLockBiometric.Result.Failed -> showError(getString(R.string.lock_error_biometric_failed))
            }
        }
    }

    private fun submitPin() {
        if (pin.length < PIN_MIN) {
            showError(getString(R.string.lock_pin_hint))
            return
        }
        when (val result = AppLockStore.verifyPin(this, pin.toString())) {
            is AppLockStore.PinCheckResult.Success -> {
                pinLength = pin.length
                clearPin()
                clearError()
                unlock()
            }

            is AppLockStore.PinCheckResult.Wrong -> {
                clearPin()
                showError(getString(R.string.lock_error_pin_wrong, result.attemptsLeft))
            }

            is AppLockStore.PinCheckResult.Locked -> {
                clearPin()
                startCountdown(result.remainingMs)
            }

            is AppLockStore.PinCheckResult.NotSet -> {
                pinPanel.visibility = View.GONE
                secondaryActions.addView(textView(getString(R.string.lock_pin_not_set), 13f, pal.textSecondary), 0)
                showError(getString(R.string.lock_no_methods))
            }
        }
    }

    private fun clearPin() {
        pin.setLength(0)
        updateDots()
        updateConfirmKey()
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
        keypadKeys.forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.5f
        }
        if (enabled) updateConfirmKey() else confirmKey?.let {
            it.isEnabled = false
            it.alpha = 0.4f
        }
    }

    private fun unlock() {
        stopCountdown()
        AppLock.unlock()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    /** «Забыли PIN?»: выход из аккаунта, PIN и блокировка очищаются. */
    private fun reauthenticate() {
        val app = this
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { GoloAiAccount.logout(app) } }
            AppLock.reset()
            openLogin()
        }
    }

    /** «Не могу войти»: сброс локальной сессии и переход к восстановлению доступа по email. */
    private fun openRecovery() {
        val app = this
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { GoloAiAccount.logout(app) } }
            AppLock.reset()
            startActivity(
                Intent(this@LockActivity, RecoveryActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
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
        private const val PIN_MIN = 4
        private const val PIN_MAX = 6
        private val ERROR_COLOR = 0xFFE5484D.toInt()
    }
}
