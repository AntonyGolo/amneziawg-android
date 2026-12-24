package org.amnezia.awg.activity

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

class PaymentsActivity : SiteBaseActivity() {

    private lateinit var paymentsContainer: LinearLayout
    private var paymentsData: JSONObject? = null
    private var paymentsStatus: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Payments"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        setContentView(scroll)
        paymentsContainer = contentColumn()
        content.addView(paymentsContainer)
        loadPayments()
    }

    private fun loadPayments() {
        paymentsContainer.removeAllViews()
        paymentsContainer.addView(textView("Загрузка платежей...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                paymentsData = withContext(Dispatchers.IO) {
                    GoloAiAccount.fetchPaymentRequests(this@PaymentsActivity, paymentsStatus, null)
                }
                renderPayments()
            } catch (e: Throwable) {
                renderAdminError(paymentsContainer, "Платежи", e.message ?: "неизвестная ошибка") { loadPayments() }
            }
        }
    }

    private fun renderPayments() {
        val data = paymentsData ?: return
        paymentsContainer.removeAllViews()
        val requests = data.optJSONArray("requests") ?: JSONArray()
        val counts = data.optJSONObject("counts") ?: JSONObject()

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Платежи (${requests.length()})", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Обновить") { loadPayments() })
        paymentsContainer.addView(header)
        paymentsContainer.addView(
            textView(
                "Ожидают: ${counts.optInt("pending")} · Одобрены: ${counts.optInt("approved")} · Отклонены: ${counts.optInt("rejected")}",
                12f,
                pal.textSecondary
            )
        )

        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val filters = listOf("" to "Все", "pending" to "Ожидают", "approved" to "Одобрены", "rejected" to "Отклонены")
        for ((index, pair) in filters.withIndex()) {
            val active = (paymentsStatus ?: "") == pair.first
            filterRow.addView(
                actionButton(pair.second) {
                    paymentsStatus = if (pair.first.isEmpty()) null else pair.first
                    loadPayments()
                }.apply {
                    if (active) backgroundTintList = ColorStateList.valueOf(pal.accent)
                    if (active) setTextColor(pal.onAccent)
                },
                actionParams(index < filters.size - 1)
            )
        }
        paymentsContainer.addView(filterRow)

        if (requests.length() == 0) {
            paymentsContainer.addView(textView("Заявок нет", 12f, pal.textSecondary).apply { setPadding(0, dp(8), 0, 0) })
        } else {
            for (i in 0 until requests.length()) {
                val request = requests.optJSONObject(i) ?: continue
                paymentsContainer.addView(paymentCard(request))
            }
        }
    }

    private fun paymentCard(request: JSONObject): View {
        val status = request.optString("status", "pending")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(
            textView(
                "${request.optString("username").ifEmpty { request.optString("userId") }} · ${request.optString("amount")} ${request.optString("currency")}",
                14f,
                pal.textPrimary,
                bold = true
            ),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val (bg, fg) = when (status) {
            "approved" -> pal.enabledBg to pal.enabledText
            "rejected" -> pal.disabledBg to pal.disabledText
            else -> pal.badgeBg to pal.badgeText
        }
        titleRow.addView(badge(status, bg, fg))
        box.addView(titleRow)
        box.addView(
            textView(
                "${request.optString("methodName")} · ${request.optString("network")} · ${request.optInt("periodDays")} дн.",
                11f,
                pal.textSecondary
            )
        )
        val packageName = request.optString("packageName")
        if (packageName.isNotEmpty()) box.addView(textView("Пакет: $packageName", 11f, pal.textSecondary))
        box.addView(textView("TXID: ${request.optString("txid")}", 11f, pal.textSecondary))
        box.addView(textView("Создана: ${formatDateTime(request.optString("createdAt"))}", 11f, pal.textSecondary))
        val note = request.optString("adminNote")
        if (note.isNotEmpty()) box.addView(textView("Комментарий: $note", 11f, pal.textSecondary))
        val reason = request.optString("rejectReason")
        if (reason.isNotEmpty()) box.addView(textView("Причина отказа: $reason", 11f, pal.textSecondary))
        if (request.optBoolean("hasScreenshot", false)) {
            box.addView(textView("Есть скриншот оплаты", 11f, pal.textSecondary))
        }
        if (status == "pending") {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            row.addView(actionButton("Одобрить") { confirmApprovePayment(request) }, actionParams(true))
            row.addView(actionButton("Отклонить") { showRejectPaymentDialog(request) }, actionParams(true))
            row.addView(View(this), actionParams(false))
            box.addView(row)
        }
        return box
    }

    private fun confirmApprovePayment(request: JSONObject) {
        val input = EditText(this).apply {
            hint = "Комментарий администратора (необязательно)"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Одобрить платёж #${request.optLong("id")}?")
            .setView(box)
            .setPositiveButton("Одобрить") { _, _ ->
                val note = input.text.toString().trim()
                runAdminAction({ loadPayments() }) {
                    GoloAiAccount.approvePaymentRequest(this, request.optLong("id"), note.ifEmpty { null })
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showRejectPaymentDialog(request: JSONObject) {
        val input = EditText(this).apply {
            hint = "Причина отказа"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Отклонить платёж #${request.optLong("id")}")
            .setView(box)
            .setPositiveButton("Отклонить") { _, _ ->
                val reason = input.text.toString().trim()
                if (reason.isEmpty()) {
                    Toast.makeText(this, "Укажите причину отказа", Toast.LENGTH_SHORT).show()
                } else {
                    runAdminAction({ loadPayments() }) {
                        GoloAiAccount.rejectPaymentRequest(this, request.optLong("id"), reason)
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
