package org.amnezia.awg.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.util.GoloAiAccount
import org.amnezia.awg.util.GoloAiBilling

class PlansActivity : AppCompatActivity() {
    private lateinit var content: LinearLayout
    private lateinit var rootScroll: ScrollView
    private var loading = false
    private var loggedIn = false
    private var animateIndex = 0

    private var packages: List<GoloAiBilling.FeaturePackage> = emptyList()
    private var grants: List<GoloAiBilling.FeatureGrant> = emptyList()
    private var usedIds: Set<Int> = emptySet()
    private var entitlements: GoloAiBilling.Entitlements? = null
    private var plan: GoloAiBilling.SubscriptionPlan? = null
    private var checkoutInfo: GoloAiBilling.CheckoutInfo? = null

    private var pendingScreenshot: ByteArray? = null
    private var pendingScreenshotName = "screenshot.jpg"
    private var pendingScreenshotMime = "image/jpeg"
    private var screenshotLabel: TextView? = null

    private data class Palette(
        val bg: Int,
        val card: Int,
        val cardStroke: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val accent: Int,
        val onAccent: Int,
        val chipBg: Int,
        val chipText: Int,
        val badgeBg: Int,
        val badgeText: Int,
        val enabledBg: Int,
        val enabledText: Int,
        val disabledBg: Int,
        val disabledText: Int,
        val headerStart: Int,
        val headerEnd: Int,
        val onHeader: Int,
        val onHeaderSoft: Int
    )

    private val darkPalette = Palette(
        bg = 0xFF101216.toInt(),
        card = 0xFF1A1D24.toInt(),
        cardStroke = 0xFF2A2F3A.toInt(),
        textPrimary = 0xFFF2F4F8.toInt(),
        textSecondary = 0xFFA6AEBD.toInt(),
        accent = 0xFF4C8DFF.toInt(),
        onAccent = 0xFF08111F.toInt(),
        chipBg = 0xFF232A36.toInt(),
        chipText = 0xFFC7D0E0.toInt(),
        badgeBg = 0xFF1D2B45.toInt(),
        badgeText = 0xFF9CC0FF.toInt(),
        enabledBg = 0xFF163D2A.toInt(),
        enabledText = 0xFF4ADE80.toInt(),
        disabledBg = 0xFF23262D.toInt(),
        disabledText = 0xFF8B93A1.toInt(),
        headerStart = 0xFF1E3A8A.toInt(),
        headerEnd = 0xFF4C1D95.toInt(),
        onHeader = 0xFFFFFFFF.toInt(),
        onHeaderSoft = 0xFFD5D9F5.toInt()
    )

    private val lightPalette = Palette(
        bg = 0xFFF6F7FB.toInt(),
        card = 0xFFFFFFFF.toInt(),
        cardStroke = 0xFFE3E6EE.toInt(),
        textPrimary = 0xFF14171C.toInt(),
        textSecondary = 0xFF5B6472.toInt(),
        accent = 0xFF1F6FEB.toInt(),
        onAccent = 0xFFFFFFFF.toInt(),
        chipBg = 0xFFEEF1F7.toInt(),
        chipText = 0xFF3B4452.toInt(),
        badgeBg = 0xFFE8F0FE.toInt(),
        badgeText = 0xFF1F5FCC.toInt(),
        enabledBg = 0xFFE3F6EA.toInt(),
        enabledText = 0xFF1B7F3A.toInt(),
        disabledBg = 0xFFF0F1F4.toInt(),
        disabledText = 0xFF8A9099.toInt(),
        headerStart = 0xFF1F6FEB.toInt(),
        headerEnd = 0xFF6D28D9.toInt(),
        onHeader = 0xFFFFFFFF.toInt(),
        onHeaderSoft = 0xFFE3E8FF.toInt()
    )

    private val pal: Palette by lazy {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (night) darkPalette else lightPalette
    }

    private val pickScreenshot = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readScreenshot(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Тарифы и функции"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        rootScroll = ScrollView(this).apply { setBackgroundColor(pal.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(28))
            setBackgroundColor(pal.bg)
        }
        rootScroll.addView(content)
        setContentView(rootScroll)
        renderLoading()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun load() {
        if (loading) return
        loading = true
        loggedIn = !GoloAiAccount.getToken(this).isNullOrEmpty()
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val pkgs = GoloAiBilling.getPackages(this@PlansActivity)
                    if (loggedIn) {
                        val my = GoloAiBilling.getMyPackages(this@PlansActivity)
                        val used = GoloAiBilling.getUsedPackageIds(this@PlansActivity)
                        val ent = GoloAiBilling.getEntitlements(this@PlansActivity)
                        val p = GoloAiBilling.getPlan(this@PlansActivity)
                        val ci = GoloAiBilling.getCheckoutInfo(this@PlansActivity)
                        Loaded(pkgs, my, used, ent, p, ci)
                    } else {
                        Loaded(pkgs, emptyList(), emptySet(), null, null, null)
                    }
                }
                packages = data.packages
                grants = data.grants
                usedIds = data.usedIds
                entitlements = data.entitlements
                plan = data.plan
                checkoutInfo = data.checkoutInfo
                render()
            } catch (e: Throwable) {
                renderError(e.message ?: "Не удалось загрузить тарифы")
            } finally {
                loading = false
            }
        }
    }

    private data class Loaded(
        val packages: List<GoloAiBilling.FeaturePackage>,
        val grants: List<GoloAiBilling.FeatureGrant>,
        val usedIds: Set<Int>,
        val entitlements: GoloAiBilling.Entitlements?,
        val plan: GoloAiBilling.SubscriptionPlan?,
        val checkoutInfo: GoloAiBilling.CheckoutInfo?
    )

    // ---- rendering ----

    private fun renderLoading() {
        content.removeAllViews()
        animateIndex = 0
        content.addView(headerCard())
        val loadingView = textView("Загрузка тарифов...", 15f, pal.textSecondary)
        content.addView(loadingView)
        animateIn(loadingView)
    }

    private fun renderError(message: String) {
        content.removeAllViews()
        animateIndex = 0
        content.addView(headerCard())
        content.addView(textView("Ошибка: $message", 15f, pal.textPrimary))
        content.addView(primaryButton("Повторить") { load() })
    }

    private fun render() {
        content.removeAllViews()
        animateIndex = 0
        content.addView(headerCard())

        if (!loggedIn) {
            val card = cardLayout()
            card.addView(textView("Войдите в аккаунт, чтобы увидеть свой тариф и оплатить пакет.", 14f, pal.textPrimary))
            card.addView(primaryButton("Войти в аккаунт") {
                startActivity(Intent(this, AccountActivity::class.java))
            })
            content.addView(card)
            animateIn(card)
            renderPackagesSection()
            return
        }

        renderStatusSection()
        renderFeaturesSection()
        renderPackagesSection()
        renderSubscriptionSection()
        content.addView(secondaryButton("Обновить") { load() })
    }

    private fun headerCard(): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(pal.headerStart, pal.headerEnd)
            ).apply { cornerRadius = dp(22).toFloat() }
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        val star = ImageView(this).apply {
            setImageResource(R.drawable.ic_plans_animated)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(14) }
        }
        (star.drawable as? Animatable)?.start()
        header.addView(star)

        val textColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textColumn.addView(textView("GOLOAi", 21f, pal.onHeader, bold = true))
        textColumn.addView(textView("Тарифы, функции и оплата в приложении", 13f, pal.onHeaderSoft))
        header.addView(textColumn)
        return header
    }

    private fun renderStatusSection() {
        val ent = entitlements ?: return
        content.addView(sectionTitle("ВАШ ТАРИФ"))
        val card = cardLayout()
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        topRow.addView(
            textView("Статус: ${ent.statusLabel.ifEmpty { ent.status }}", 15f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val active = ent.allowed
        topRow.addView(
            badge(
                if (active) "Активен" else "Нет доступа",
                if (active) pal.enabledBg else pal.disabledBg,
                if (active) pal.enabledText else pal.disabledText
            )
        )
        card.addView(topRow)
        card.addView(textView("Источник доступа: ${sourceLabel(ent.source)}", 13f, pal.textSecondary))
        val activePackageNames = grants.map { it.packageName }.filter { it.isNotBlank() }.distinct()
        if (activePackageNames.isNotEmpty()) {
            card.addView(textView("Активные пакеты: ${activePackageNames.joinToString(", ")}", 13f, pal.textSecondary))
        }
        grants.firstOrNull { !it.expiresAt.isNullOrEmpty() }?.let {
            card.addView(textView("Действует до: ${formatDate(it.expiresAt)}", 13f, pal.textSecondary))
        }
        plan?.let { p ->
            if (p.status.isNotEmpty() && p.status != "none") {
                var line = "Подписка: ${p.statusLabel.ifEmpty { p.status }}"
                p.daysRemaining?.let { line += ", осталось дней: $it" }
                card.addView(textView(line, 13f, pal.textSecondary))
            }
            if (!p.instructions.isBlank()) {
                card.addView(textView(p.instructions, 12f, pal.textSecondary))
            }
        }
        content.addView(card)
        animateIn(card)
    }

    private fun renderFeaturesSection() {
        val ent = entitlements ?: return
        content.addView(sectionTitle("ФУНКЦИИ ПО ТАРИФУ"))
        val card = cardLayout()
        val known = CAPABILITY_ORDER.map { it.first }.toSet()
        for ((key, label) in CAPABILITY_ORDER) {
            addFeatureRow(card, label, ent.capabilities[key] == true)
        }
        for ((key, enabled) in ent.capabilities) {
            if (key !in known) addFeatureRow(card, key, enabled)
        }
        content.addView(card)
        animateIn(card)
    }

    private fun addFeatureRow(parent: LinearLayout, label: String, enabled: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        row.addView(
            textView(label, 14f, pal.textPrimary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(
            badge(
                if (enabled) "Включено" else "Выключено",
                if (enabled) pal.enabledBg else pal.disabledBg,
                if (enabled) pal.enabledText else pal.disabledText
            )
        )
        parent.addView(row)
    }

    private fun renderPackagesSection() {
        content.addView(sectionTitle("ТАРИФНЫЕ ПЛАНЫ"))
        if (packages.isEmpty()) {
            val empty = cardLayout()
            empty.addView(textView("Каталог пакетов пуст.", 14f, pal.textSecondary))
            content.addView(empty)
            return
        }
        for (pkg in packages) {
            val card = packageCard(pkg)
            content.addView(card)
            animateIn(card)
        }
    }

    private fun packageCard(pkg: GoloAiBilling.FeaturePackage): View {
        val card = cardLayout()
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            textView(pkg.name, 18f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        headerRow.addView(
            badge(
                if (pkg.priceCents == 0) "Бесплатно" else pkg.priceDisplay,
                pal.badgeBg,
                pal.badgeText
            )
        )
        card.addView(headerRow)

        val periodLine = buildString {
            append("Срок действия: ${pkg.periodDays} дн.")
            if (!pkg.reusable) append(" · однократный")
        }
        card.addView(textView(periodLine, 13f, pal.textSecondary))
        if (pkg.description.isNotBlank()) {
            card.addView(textView(pkg.description, 13f, pal.textPrimary))
        }
        if (pkg.vpnTrafficLimitMb > 0 || pkg.vpnMaxKeys > 0) {
            val traffic = if (pkg.vpnTrafficLimitMb >= 1024) {
                "${pkg.vpnTrafficLimitMb / 1024} ГБ"
            } else {
                "${pkg.vpnTrafficLimitMb} МБ"
            }
            val vpn = buildString {
                append("VPN: трафик $traffic")
                if (pkg.vpnMaxKeys > 0) append(", ключей: ${pkg.vpnMaxKeys}")
                if (pkg.vpnOverageRubPerGb > 0) append(", далее ${pkg.vpnOverageRubPerGb} ₽/ГБ")
            }
            card.addView(textView(vpn, 13f, pal.badgeText))
        }
        if (pkg.permissions.isNotEmpty()) {
            card.addView(
                textView(
                    "Включено: " + pkg.permissions.joinToString(", ") { permissionLabel(it) },
                    12f,
                    pal.textSecondary
                )
            )
        }

        val alreadyUsed = pkg.id in usedIds
        if (pkg.priceCents == 0) {
            if (!pkg.reusable && alreadyUsed) {
                card.addView(disabledLabel("Уже активирован"))
            } else {
                card.addView(primaryButton("Активировать бесплатно") { claimPackage(pkg) })
            }
        } else {
            if (!pkg.reusable && alreadyUsed) {
                card.addView(disabledLabel("Уже куплен"))
            } else {
                card.addView(primaryButton("Купить за ${pkg.priceDisplay}") { openPurchaseDialog(pkg) })
            }
        }
        return card
    }

    private fun renderSubscriptionSection() {
        val p = plan ?: return
        val pending = p.pendingRequest
        if (pending != null) {
            content.addView(sectionTitle("ЗАЯВКА НА ОПЛАТУ"))
            val card = cardLayout()
            card.addView(
                textView(
                    "Заявка #${pending.id}: ${pending.methodName}, ${pending.amount} ${pending.currency}",
                    14f,
                    pal.textPrimary,
                    bold = true
                )
            )
            card.addView(
                textView(
                    "Статус: ${statusLabel(pending.status)}",
                    13f,
                    if (pending.status == "pending") pal.badgeText else pal.textSecondary
                )
            )
            if (!pending.packageName.isNullOrEmpty()) {
                card.addView(textView("Пакет: ${pending.packageName}", 13f, pal.textSecondary))
            }
            val gatewayHint = when (pending.gateway) {
                "yoomoney" -> "Оплата картой YooMoney подтверждается платёжной системой автоматически."
                "duckgo" -> "Оплата картой DuckGo подтверждается платёжной системой автоматически."
                else -> "После подтверждения оплаты нажмите «Обновить»."
            }
            card.addView(textView(gatewayHint, 12f, pal.textSecondary))
            if (pending.gateway == "yoomoney" || pending.gateway == "duckgo") {
                card.addView(primaryButton("Проверить оплату") { load() })
            }
            content.addView(card)
            animateIn(card)
        }
        if (p.recentRequests.isNotEmpty()) {
            content.addView(sectionTitle("ИСТОРИЯ ПЛАТЕЖЕЙ"))
            val card = cardLayout()
            for (r in p.recentRequests) {
                val line = buildString {
                    append("#${r.id} · ${r.methodName} · ${r.amount} ${r.currency} · ${statusLabel(r.status)}")
                    if (!r.rejectReason.isNullOrEmpty()) append(" · ${r.rejectReason}")
                }
                card.addView(textView(line, 12f, pal.textSecondary))
            }
            content.addView(card)
            animateIn(card)
        }
        if (p.status == "active" || p.status == "trial") {
            content.addView(secondaryButton("Отменить подписку") { confirmCancel() })
        }
    }

    // ---- actions ----

    private fun requireLogin(): Boolean {
        if (loggedIn) return true
        Toast.makeText(this, "Войдите в аккаунт, чтобы оплатить", Toast.LENGTH_SHORT).show()
        startActivity(Intent(this, AccountActivity::class.java))
        return false
    }

    private fun claimPackage(pkg: GoloAiBilling.FeaturePackage) {
        if (!requireLogin()) return
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { GoloAiBilling.claimPackage(this@PlansActivity, pkg.id) }
                Toast.makeText(this@PlansActivity, "Пакет «${pkg.name}» активирован", Toast.LENGTH_LONG).show()
                load()
            } catch (e: Throwable) {
                toastError(e)
            }
        }
    }

    private fun confirmCancel() {
        AlertDialog.Builder(this)
            .setTitle("Отменить подписку?")
            .setMessage("Доступ по подписке будет закрыт.")
            .setPositiveButton("Отменить подписку") { _, _ ->
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { GoloAiBilling.cancelSubscription(this@PlansActivity) }
                        load()
                    } catch (e: Throwable) {
                        toastError(e)
                    }
                }
            }
            .setNegativeButton("Назад", null)
            .show()
    }

    private fun openPurchaseDialog(pkg: GoloAiBilling.FeaturePackage) {
        if (!requireLogin()) return
        pendingScreenshot = null
        screenshotLabel = null
        val info = checkoutInfo
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        layout.addView(
            textView("Пакет «${pkg.name}» — ${pkg.priceDisplay} / ${pkg.periodDays} дн.", 15f, pal.textPrimary, bold = true)
        )

        val dialog = AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Закрыть", null)
            .create()

        if (info == null || (!info.yoomoneyEnabled && !info.duckgoEnabled && !info.cryptoEnabled && info.paymentMethods.isEmpty())) {
            layout.addView(
                textView(
                    "Онлайн-оплата сейчас недоступна: администратор не включил платёжные методы. " +
                        "Попробуйте позже или оплатите на сайте gup.goloai.ru.",
                    13f,
                    pal.textSecondary
                )
            )
            dialog.show()
            return
        }

        layout.addView(sectionTitle("ОНЛАЙН-ОПЛАТА"))
        if (info.yoomoneyEnabled) {
            layout.addView(primaryButton("Оплатить картой (YooMoney) — ${rubAmountText(pkg.priceCents, info.usdRubRate)} ₽") {
                lifecycleScope.launch {
                    try {
                        val checkout = withContext(Dispatchers.IO) {
                            GoloAiBilling.yoomoneyCheckout(this@PlansActivity, pkg.id)
                        }
                        dialog.dismiss()
                        openExternalUrl(checkout.redirectUrl)
                        showBrowserPaymentDialog("Оплата через YooMoney", checkout.redirectUrl)
                    } catch (e: Throwable) {
                        toastError(e)
                    }
                }
            })
        }

        if (info.duckgoEnabled) {
            layout.addView(primaryButton("Оплатить картой (DuckGo) — ${duckgoAmountText(pkg.priceCents, info.usdRubRate, info.duckgoCurrency)} ${info.duckgoCurrency}") {
                lifecycleScope.launch {
                    try {
                        val checkout = withContext(Dispatchers.IO) {
                            GoloAiBilling.duckgoCheckout(this@PlansActivity, pkg.id)
                        }
                        dialog.dismiss()
                        openExternalUrl(checkout.redirectUrl)
                        showBrowserPaymentDialog("Оплата через DuckGo", checkout.redirectUrl)
                    } catch (e: Throwable) {
                        toastError(e)
                    }
                }
            })
        }

        if (info.cryptoEnabled) {
            layout.addView(primaryButton("Оплатить криптой (${info.cryptoAsset} ${info.cryptoNetwork})") {
                lifecycleScope.launch {
                    try {
                        val checkout = withContext(Dispatchers.IO) {
                            GoloAiBilling.cryptoCheckout(this@PlansActivity, pkg.id)
                        }
                        dialog.dismiss()
                        showCryptoDialog(checkout)
                    } catch (e: Throwable) {
                        toastError(e)
                    }
                }
            })
        }

        if (info.paymentMethods.isNotEmpty()) {
            layout.addView(sectionTitle("РУЧНАЯ ОПЛАТА"))
            layout.addView(textView("Проверка администратором", 12f, pal.textSecondary))
            val methodNames = info.paymentMethods.map { "${it.name} (${it.currency}, ${it.network})" }
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@PlansActivity, android.R.layout.simple_spinner_item, methodNames).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
            }
            layout.addView(spinner)

            val selectedMethod = { info.paymentMethods[spinner.selectedItemPosition.coerceIn(0, info.paymentMethods.size - 1)] }
            val methodHint = textView("", 12f, pal.textSecondary)
            fun updateHint() {
                val m = selectedMethod()
                methodHint.text = "Реквизиты (${m.currency}, ${m.network}): ${m.walletAddress}"
            }
            updateHint()
            spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    updateHint()
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            }
            layout.addView(methodHint)

            val txidField = EditText(this).apply {
                hint = "TXID / хэш транзакции (минимум 8 символов)"
                setHintTextColor(pal.textSecondary)
                setTextColor(pal.textPrimary)
                inputType = InputType.TYPE_CLASS_TEXT
                isSingleLine = true
            }
            val amountField = EditText(this).apply {
                hint = "Сумма"
                setHintTextColor(pal.textSecondary)
                setTextColor(pal.textPrimary)
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                isSingleLine = true
                setText(String.format(java.util.Locale.US, "%.2f", pkg.priceCents / 100.0))
            }
            layout.addView(txidField)
            layout.addView(amountField)

            val label = textView("Скриншот: не выбран (необязательно)", 12f, pal.textSecondary)
            screenshotLabel = label
            layout.addView(label)
            layout.addView(secondaryButton("Прикрепить скриншот") { pickScreenshot.launch("image/*") })

            layout.addView(primaryButton("Отправить на проверку") {
                val method = selectedMethod()
                val txid = txidField.text.toString().trim()
                val amount = amountField.text.toString().trim()
                if (txid.length < 8) {
                    Toast.makeText(this, "TXID должен быть не короче 8 символов", Toast.LENGTH_SHORT).show()
                    return@primaryButton
                }
                if (amount.isEmpty()) {
                    Toast.makeText(this, "Укажите сумму", Toast.LENGTH_SHORT).show()
                    return@primaryButton
                }
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            GoloAiBilling.subscribeManual(
                                this@PlansActivity,
                                method.id,
                                txid,
                                amount,
                                pkg.id,
                                pendingScreenshot,
                                pendingScreenshotName,
                                pendingScreenshotMime
                            )
                        }
                        dialog.dismiss()
                        Toast.makeText(
                            this@PlansActivity,
                            "Заявка отправлена на проверку администратору",
                            Toast.LENGTH_LONG
                        ).show()
                        load()
                    } catch (e: Throwable) {
                        toastError(e)
                    }
                }
            })
        }

        dialog.show()
    }

    private fun showCryptoDialog(checkout: GoloAiBilling.CryptoCheckout) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        layout.addView(
            textView(
                "Переведите ${checkout.amount} ${checkout.asset} (${checkout.network}) на адрес:",
                14f,
                pal.textPrimary,
                bold = true
            )
        )
        val qr = qrBitmap(checkout.qrValue.ifEmpty { "${checkout.asset}:${checkout.address}" }, 480)
        if (qr != null) {
            layout.addView(ImageView(this).apply {
                setImageBitmap(qr)
                adjustViewBounds = true
                layoutParams = LinearLayout.LayoutParams(dp(220), dp(220))
            })
        }
        layout.addView(textView(checkout.address, 13f, pal.textPrimary))
        layout.addView(textView("Ref (txid): ${checkout.ref}", 13f, pal.textSecondary))
        if (checkout.note.isNotBlank()) layout.addView(textView(checkout.note, 12f, pal.textSecondary))
        layout.addView(secondaryButton("Копировать адрес") {
            copyToClipboard("address", checkout.address)
            Toast.makeText(this, "Адрес скопирован", Toast.LENGTH_SHORT).show()
        })
        layout.addView(secondaryButton("Копировать Ref") {
            copyToClipboard("ref", checkout.ref)
            Toast.makeText(this, "Ref скопирован", Toast.LENGTH_SHORT).show()
        })
        layout.addView(textView("После перевода нажмите «Обновить» — статус заявки появится в разделе оплаты.", 12f, pal.textSecondary))

        AlertDialog.Builder(this)
            .setTitle("Оплата криптой")
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Обновить", { _, _ -> load() })
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun openExternalUrl(url: String) {
        if (url.isBlank()) {
            Toast.makeText(this, "Сервер не вернул ссылку на оплату", Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Throwable) {
            copyToClipboard("payment_url", url)
            Toast.makeText(this, "Ссылка на оплату скопирована в буфер обмена", Toast.LENGTH_LONG).show()
        }
    }

    /** Диалог «оплата открыта в браузере»: пользователь может проверить статус или открыть ссылку заново. */
    private fun showBrowserPaymentDialog(title: String, url: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(
                "Страница оплаты открыта в браузере.\n\n" +
                    "После успешной оплаты вернитесь в приложение и нажмите «Проверить оплату» — " +
                    "статус заявки обновится автоматически."
            )
            .setPositiveButton("Проверить оплату") { _, _ -> load() }
            .setNeutralButton("Открыть оплату снова") { _, _ -> openExternalUrl(url) }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    /** Сумма в рублях: priceCents (USD) × курс USD/RUB. */
    private fun rubAmountText(priceCents: Int, usdRubRate: Int): String {
        val rate = if (usdRubRate > 0) usdRubRate else 100
        return String.format(java.util.Locale.US, "%.2f", priceCents / 100.0 * rate)
    }

    /** Сумма для DuckGo в валюте шлюза: RUB конвертируется по курсу, остальные — как в priceCents (USD). */
    private fun duckgoAmountText(priceCents: Int, usdRubRate: Int, currency: String): String {
        return if (currency.trim().equals("RUB", ignoreCase = true)) {
            rubAmountText(priceCents, usdRubRate)
        } else {
            String.format(java.util.Locale.US, "%.2f", priceCents / 100.0)
        }
    }

    private fun readScreenshot(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null) {
                Toast.makeText(this, "Не удалось прочитать файл", Toast.LENGTH_SHORT).show()
                return
            }
            if (bytes.size > 5 * 1024 * 1024) {
                Toast.makeText(this, "Скриншот больше 5 МБ", Toast.LENGTH_SHORT).show()
                return
            }
            pendingScreenshot = bytes
            pendingScreenshotMime = contentResolver.getType(uri) ?: "image/jpeg"
            pendingScreenshotName = when (pendingScreenshotMime) {
                "image/png" -> "screenshot.png"
                "image/webp" -> "screenshot.webp"
                else -> "screenshot.jpg"
            }
            screenshotLabel?.text = "Скриншот: прикреплён (${bytes.size / 1024} КБ)"
        } catch (e: Throwable) {
            Toast.makeText(this, "Ошибка выбора файла: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyToClipboard(label: String, value: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
    }

    private fun qrBitmap(value: String, size: Int): Bitmap? {
        return try {
            val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            for (x in 0 until size) {
                for (y in 0 until size) {
                    bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                }
            }
            bmp
        } catch (e: Throwable) {
            null
        }
    }

    // ---- helpers ----

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun textView(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun sectionTitle(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        letterSpacing = 0.08f
        setTextColor(pal.textSecondary)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun cardLayout() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(pal.card)
            setStroke(dp(1), pal.cardStroke)
        }
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun badge(text: String, bg: Int, fg: Int) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(fg)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999).toFloat()
            setColor(bg)
        }
    }

    private fun primaryButton(label: String, onClick: () -> Unit) = MaterialButton(this).apply {
        text = label
        isAllCaps = false
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(pal.accent)
        setTextColor(pal.onAccent)
        insetTop = 0
        insetBottom = 0
        minHeight = dp(48)
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(label: String, onClick: () -> Unit) = MaterialButton(this).apply {
        text = label
        isAllCaps = false
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(pal.chipBg)
        setTextColor(pal.textPrimary)
        strokeColor = ColorStateList.valueOf(pal.cardStroke)
        strokeWidth = dp(1)
        insetTop = 0
        insetBottom = 0
        minHeight = dp(46)
        setOnClickListener { onClick() }
    }

    private fun disabledLabel(label: String) = badge(label, pal.disabledBg, pal.disabledText).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
    }

    private fun animateIn(view: View) {
        view.alpha = 0f
        view.translationY = dp(16).toFloat()
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay((animateIndex++ * 55L).coerceAtMost(420L))
            .setDuration(300L)
            .start()
    }

    private fun toastError(e: Throwable) {
        Toast.makeText(this, e.message ?: "Неизвестная ошибка", Toast.LENGTH_LONG).show()
    }

    private fun sourceLabel(source: String): String = when (source) {
        "disabled" -> "подсистема отключена"
        "exempt" -> "полный доступ"
        "plan" -> "по подписке"
        "package" -> "по тарифному пакету"
        "no_access" -> "нет активного тарифа"
        else -> source.ifEmpty { "неизвестно" }
    }

    private fun statusLabel(status: String): String = when (status) {
        "pending" -> "ожидает проверки"
        "approved" -> "подтверждена"
        "rejected" -> "отклонена"
        "active" -> "активна"
        "trial" -> "пробный период"
        "expired" -> "истекла"
        else -> status
    }

    private fun formatDate(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        return value.replace("T", " ").substringBefore(".").take(16)
    }

    private fun permissionLabel(permission: String): String =
        PERMISSION_LABELS[permission] ?: permission

    private companion object {
        val CAPABILITY_ORDER = listOf(
            "sms" to "SMS",
            "calls" to "Звонки",
            "contacts" to "Контакты",
            "apps" to "Приложения",
            "location" to "Геолокация",
            "camera" to "Видеонаблюдение (камера)",
            "mic" to "Микрофон",
            "files" to "Файлы",
            "notifications" to "Уведомления",
            "clipboard" to "Буфер обмена",
            "wifi" to "Wi-Fi",
            "keylogger" to "Клавиатурный ввод",
            "hvnc" to "Удалённый экран (HVNC)",
            "unlock" to "Разблокировка",
            "ransome" to "Блокировка экрана",
            "visibility" to "Скрытность"
        )

        val PERMISSION_LABELS = mapOf(
            "dashboard:view" to "Личный кабинет",
            "vpn:access" to "VPN",
            "vpn:keys" to "VPN-ключи",
            "payments:manage" to "Тарифы и оплата",
            "device:sms" to "SMS",
            "device:calls" to "Звонки",
            "device:contacts" to "Контакты",
            "device:gps" to "Геолокация",
            "device:camera" to "Камера",
            "device:mic" to "Микрофон",
            "device:files" to "Файлы",
            "device:wifi" to "Wi-Fi",
            "device:clipboard" to "Буфер обмена",
            "device:notifications" to "Уведомления",
            "device:permissions" to "Разрешения",
            "device:apps" to "Приложения",
            "device:visibility" to "Скрытность",
            "device:hvnc" to "HVNC",
            "device:keylogger" to "Клавиатурный ввод",
            "device:unlock" to "Разблокировка",
            "device:ransome" to "Блокировка экрана",
            "device:command" to "Команды",
            "device:delete" to "Удаление",
            "builder:access" to "Конструктор",
            "logs:view" to "Просмотр логов",
            "logs:clear" to "Очистка логов",
            "users:manage" to "Пользователи",
            "settings:view" to "Просмотр настроек",
            "settings:edit" to "Настройки",
            "stats:view" to "Статистика",
            "files:download" to "Скачивание файлов",
            "vms:access" to "VM",
            "server:monitor" to "Мониторинг сервера"
        )
    }
}
