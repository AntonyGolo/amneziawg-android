package org.amnezia.awg.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.FasonAccount
import org.amnezia.awg.util.FasonBilling

class PlansActivity : AppCompatActivity() {
    private lateinit var content: LinearLayout
    private var loading = false
    private var loggedIn = false

    private var packages: List<FasonBilling.FeaturePackage> = emptyList()
    private var grants: List<FasonBilling.FeatureGrant> = emptyList()
    private var usedIds: Set<Int> = emptySet()
    private var entitlements: FasonBilling.Entitlements? = null
    private var plan: FasonBilling.SubscriptionPlan? = null
    private var checkoutInfo: FasonBilling.CheckoutInfo? = null

    private var pendingScreenshot: ByteArray? = null
    private var pendingScreenshotName = "screenshot.jpg"
    private var pendingScreenshotMime = "image/jpeg"
    private var screenshotLabel: TextView? = null

    private val pickScreenshot = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readScreenshot(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Тарифы и функции"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        scroll.addView(content)
        setContentView(scroll)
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
        loggedIn = !FasonAccount.getToken(this).isNullOrEmpty()
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val pkgs = FasonBilling.getPackages(this@PlansActivity)
                    if (loggedIn) {
                        val my = FasonBilling.getMyPackages(this@PlansActivity)
                        val used = FasonBilling.getUsedPackageIds(this@PlansActivity)
                        val ent = FasonBilling.getEntitlements(this@PlansActivity)
                        val p = FasonBilling.getPlan(this@PlansActivity)
                        val ci = FasonBilling.getCheckoutInfo(this@PlansActivity)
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
        val packages: List<FasonBilling.FeaturePackage>,
        val grants: List<FasonBilling.FeatureGrant>,
        val usedIds: Set<Int>,
        val entitlements: FasonBilling.Entitlements?,
        val plan: FasonBilling.SubscriptionPlan?,
        val checkoutInfo: FasonBilling.CheckoutInfo?
    )

    // ---- rendering ----

    private fun renderLoading() {
        content.removeAllViews()
        content.addView(textView("Загрузка...", 15f))
    }

    private fun renderError(message: String) {
        content.removeAllViews()
        content.addView(textView("Ошибка: $message", 15f))
        content.addView(actionButton("Повторить") { load() })
    }

    private fun render() {
        content.removeAllViews()

        content.addView(sectionTitle("Тарифы и функции GOLOAi"))
        content.addView(
            textView(
                "Выберите тарифный пакет: функции и VPN-лимиты активируются сразу после оплаты.",
                13f
            )
        )

        if (!loggedIn) {
            content.addView(textView("Войдите в аккаунт, чтобы увидеть свой тариф и оплатить пакет.", 14f))
            content.addView(actionButton("Войти в аккаунт") {
                startActivity(Intent(this, AccountActivity::class.java))
            })
            renderPackagesSection()
            return
        }

        renderStatusSection()
        renderFeaturesSection()
        renderPackagesSection()
        renderSubscriptionSection()
        content.addView(actionButton("Обновить") { load() })
    }

    private fun renderStatusSection() {
        val ent = entitlements ?: return
        content.addView(sectionTitle("Ваш тариф"))
        content.addView(textView("Статус: ${ent.statusLabel.ifEmpty { ent.status }}", 14f, bold = true))
        content.addView(textView("Источник доступа: ${sourceLabel(ent.source)}", 13f))
        val activePackageNames = grants.map { it.packageName }.filter { it.isNotBlank() }.distinct()
        if (activePackageNames.isNotEmpty()) {
            content.addView(textView("Активные пакеты: ${activePackageNames.joinToString(", ")}", 13f))
        }
        grants.firstOrNull { !it.expiresAt.isNullOrEmpty() }?.let {
            content.addView(textView("Действует до: ${formatDate(it.expiresAt)}", 13f))
        }
        plan?.let { p ->
            if (p.status.isNotEmpty() && p.status != "none") {
                var line = "Подписка: ${p.statusLabel.ifEmpty { p.status }}"
                p.daysRemaining?.let { line += ", осталось дней: $it" }
                content.addView(textView(line, 13f))
            }
            if (!p.instructions.isBlank()) {
                content.addView(textView(p.instructions, 12f))
            }
        }
        content.addSpacing()
    }

    private fun renderFeaturesSection() {
        val ent = entitlements ?: return
        content.addView(sectionTitle("Функции по тарифу"))
        val known = CAPABILITY_ORDER.map { it.first }.toSet()
        for ((key, label) in CAPABILITY_ORDER) {
            addFeatureRow(label, ent.capabilities[key] == true)
        }
        for ((key, enabled) in ent.capabilities) {
            if (key !in known) addFeatureRow(key, enabled)
        }
        content.addSpacing()
    }

    private fun addFeatureRow(label: String, enabled: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, dp(3))
        }
        row.addView(textView(label, 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            textView(if (enabled) "Включено" else "Выключено", 13f, bold = true).apply {
                setTextColor(if (enabled) 0xFF1B7F3A.toInt() else 0xFF9A9A9A.toInt())
            }
        )
        content.addView(row)
    }

    private fun renderPackagesSection() {
        content.addView(sectionTitle("Тарифные планы"))
        if (packages.isEmpty()) {
            content.addView(textView("Каталог пакетов пуст.", 14f))
            return
        }
        for (pkg in packages) {
            content.addView(packageCard(pkg))
        }
        content.addSpacing()
    }

    private fun packageCard(pkg: FasonBilling.FeaturePackage): View {
        val card = cardLayout()
        card.addView(textView(pkg.name, 17f, bold = true))
        val priceLine = buildString {
            append(if (pkg.priceCents == 0) "Бесплатно" else pkg.priceDisplay)
            append(" · ${pkg.periodDays} дн.")
            if (!pkg.reusable) append(" · однократный")
        }
        card.addView(textView(priceLine, 14f, bold = true))
        if (pkg.description.isNotBlank()) {
            card.addView(textView(pkg.description, 13f))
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
            card.addView(textView(vpn, 13f))
        }
        if (pkg.permissions.isNotEmpty()) {
            card.addView(
                textView(
                    "Включено: " + pkg.permissions.joinToString(", ") { permissionLabel(it) },
                    12f
                )
            )
        }

        val alreadyUsed = pkg.id in usedIds
        if (pkg.priceCents == 0) {
            if (!pkg.reusable && alreadyUsed) {
                card.addView(disabledLabel("Уже активирован"))
            } else {
                card.addView(actionButton("Активировать бесплатно") { claimPackage(pkg) })
            }
        } else {
            if (!pkg.reusable && alreadyUsed) {
                card.addView(disabledLabel("Уже куплен"))
            } else {
                card.addView(actionButton("Купить за ${pkg.priceDisplay}") { openPurchaseDialog(pkg) })
            }
        }
        return card
    }

    private fun renderSubscriptionSection() {
        val p = plan ?: return
        val pending = p.pendingRequest
        if (pending != null) {
            content.addView(sectionTitle("Заявка на оплату"))
            content.addView(
                textView(
                    "Заявка #${pending.id}: ${pending.methodName}, ${pending.amount} ${pending.currency}, " +
                        "статус: ${statusLabel(pending.status)}",
                    13f
                )
            )
            if (!pending.packageName.isNullOrEmpty()) {
                content.addView(textView("Пакет: ${pending.packageName}", 13f))
            }
            content.addView(textView("После подтверждения оплаты нажмите «Обновить».", 12f))
            content.addSpacing()
        }
        if (p.recentRequests.isNotEmpty()) {
            content.addView(sectionTitle("История платежей"))
            for (r in p.recentRequests) {
                val line = buildString {
                    append("#${r.id} · ${r.methodName} · ${r.amount} ${r.currency} · ${statusLabel(r.status)}")
                    if (!r.rejectReason.isNullOrEmpty()) append(" · ${r.rejectReason}")
                }
                content.addView(textView(line, 12f))
            }
            content.addSpacing()
        }
        if (p.status == "active" || p.status == "trial") {
            content.addView(actionButton("Отменить подписку") { confirmCancel() })
        }
    }

    // ---- actions ----

    private fun claimPackage(pkg: FasonBilling.FeaturePackage) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { FasonBilling.claimPackage(this@PlansActivity, pkg.id) }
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
                        withContext(Dispatchers.IO) { FasonBilling.cancelSubscription(this@PlansActivity) }
                        load()
                    } catch (e: Throwable) {
                        toastError(e)
                    }
                }
            }
            .setNegativeButton("Назад", null)
            .show()
    }

    private fun openPurchaseDialog(pkg: FasonBilling.FeaturePackage) {
        pendingScreenshot = null
        screenshotLabel = null
        val info = checkoutInfo
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        layout.addView(textView("Пакет «${pkg.name}» — ${pkg.priceDisplay} / ${pkg.periodDays} дн.", 14f, bold = true))

        val dialog = AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Закрыть", null)
            .create()

        if (info == null || (!info.yoomoneyEnabled && !info.cryptoEnabled && info.paymentMethods.isEmpty())) {
            layout.addView(
                textView(
                    "Онлайн-оплата сейчас недоступна: администратор не включил платёжные методы. " +
                        "Попробуйте позже или оплатите на сайте gup.goloai.ru.",
                    13f
                )
            )
            dialog.show()
            return
        }

        if (info.yoomoneyEnabled) {
            layout.addView(actionButton("Оплатить картой (YooMoney)") {
                lifecycleScope.launch {
                    try {
                        val checkout = withContext(Dispatchers.IO) {
                            FasonBilling.yoomoneyCheckout(this@PlansActivity, pkg.id)
                        }
                        dialog.dismiss()
                        openExternalUrl(checkout.redirectUrl)
                    } catch (e: Throwable) {
                        toastError(e)
                    }
                }
            })
        }

        if (info.cryptoEnabled) {
            layout.addView(actionButton("Оплатить криптой (${info.cryptoAsset} ${info.cryptoNetwork})") {
                lifecycleScope.launch {
                    try {
                        val checkout = withContext(Dispatchers.IO) {
                            FasonBilling.cryptoCheckout(this@PlansActivity, pkg.id)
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
            layout.addView(textView("Ручная оплата (проверка администратором)", 14f, bold = true))
            val methodNames = info.paymentMethods.map { "${it.name} (${it.currency}, ${it.network})" }
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@PlansActivity, android.R.layout.simple_spinner_item, methodNames).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
            }
            layout.addView(spinner)

            val selectedMethod = { info.paymentMethods[spinner.selectedItemPosition.coerceIn(0, info.paymentMethods.size - 1)] }
            val methodHint = textView("", 12f)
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
                inputType = InputType.TYPE_CLASS_TEXT
                isSingleLine = true
            }
            val amountField = EditText(this).apply {
                hint = "Сумма"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                isSingleLine = true
                setText(String.format(java.util.Locale.US, "%.2f", pkg.priceCents / 100.0))
            }
            layout.addView(txidField)
            layout.addView(amountField)

            val label = textView("Скриншот: не выбран (необязательно)", 12f)
            screenshotLabel = label
            layout.addView(label)
            layout.addView(actionButton("Прикрепить скриншот") { pickScreenshot.launch("image/*") })

            layout.addView(actionButton("Отправить на проверку") {
                val method = selectedMethod()
                val txid = txidField.text.toString().trim()
                val amount = amountField.text.toString().trim()
                if (txid.length < 8) {
                    Toast.makeText(this, "TXID должен быть не короче 8 символов", Toast.LENGTH_SHORT).show()
                    return@actionButton
                }
                if (amount.isEmpty()) {
                    Toast.makeText(this, "Укажите сумму", Toast.LENGTH_SHORT).show()
                    return@actionButton
                }
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            FasonBilling.subscribeManual(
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

    private fun showCryptoDialog(checkout: FasonBilling.CryptoCheckout) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        layout.addView(
            textView(
                "Переведите ${checkout.amount} ${checkout.asset} (${checkout.network}) на адрес:",
                14f,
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
        layout.addView(textView(checkout.address, 13f))
        layout.addView(textView("Ref (txid): ${checkout.ref}", 13f))
        if (checkout.note.isNotBlank()) layout.addView(textView(checkout.note, 12f))
        layout.addView(actionButton("Копировать адрес") {
            copyToClipboard("address", checkout.address)
            Toast.makeText(this, "Адрес скопирован", Toast.LENGTH_SHORT).show()
        })
        layout.addView(actionButton("Копировать Ref") {
            copyToClipboard("ref", checkout.ref)
            Toast.makeText(this, "Ref скопирован", Toast.LENGTH_SHORT).show()
        })
        layout.addView(textView("После перевода нажмите «Обновить» — статус заявки появится в разделе оплаты.", 12f))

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

    private fun textView(text: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun sectionTitle(text: String) = TextView(this).apply {
        this.text = text
        textSize = 19f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(14), 0, dp(6))
    }

    private fun cardLayout() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        setBackgroundColor(0xFFF1F1F1.toInt())
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
    }

    private fun actionButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun disabledLabel(label: String) = textView(label, 13f, bold = true).apply {
        setTextColor(0xFF777777.toInt())
    }

    private fun LinearLayout.addSpacing() {
        addView(View(this@PlansActivity), LinearLayout.LayoutParams(1, dp(8)))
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
            "vms:access" to "VM"
        )
    }
}
