package org.amnezia.awg.activity

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch
import org.amnezia.awg.R
import org.amnezia.awg.z2k.Z2kDetect

/**
 * Диагностика DPI: проверяет с устройства (с точки зрения оператора), режет ли
 * соединение и каким именно способом, и подбирает приём обхода через z2k-detect.
 */
class DiagnosticsActivity : SiteBaseActivity() {

    private lateinit var targetField: EditText
    private lateinit var runButton: MaterialButton
    private lateinit var statusText: TextView
    private lateinit var resultContainer: LinearLayout
    private var helloMode = "modern"
    private val helloButtons = LinkedHashMap<String, MaterialButton>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Диагностика DPI"
        setContentView(buildContent())
    }

    private fun buildContent(): View {
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        content.addView(headerCard("Диагностика DPI", "Проверка блокировок с вашего оператора", R.drawable.ic_router))

        content.addView(textView(
            "Укажите домен или адрес host:port — инструмент измерит, как оператор обрабатывает " +
                "соединение, и подберёт приём обхода. Пробы идут с устройства (мобильный интернет/Wi-Fi). " +
                "Проверка может занять до 1–2 минут.",
            12f, pal.textSecondary
        ))

        targetField = field("Домен или host:port (например, www.youtube.com)", InputType.TYPE_CLASS_TEXT).apply {
            setText("www.youtube.com")
        }
        content.addView(targetField)

        content.addView(sectionTitle("ПРИВЕТСТВИЕ TLS"))
        content.addView(buildHelloRow())

        runButton = primaryButton(View.generateViewId(), "Проверить") { runCheck() }
        content.addView(runButton)

        statusText = textView("", 12f, pal.textSecondary)
        content.addView(statusText)

        resultContainer = contentColumn()
        content.addView(resultContainer)
        return scroll
    }

    private fun buildHelloRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val labels = listOf("modern" to "Modern (1.3)", "legacy" to "Legacy (1.2)", "both" to "Оба")
        for ((mode, label) in labels) {
            val button = smallButton(label) { selectHello(mode) }
            button.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            helloButtons[mode] = button
            row.addView(button)
        }
        selectHello("modern")
        return row
    }

    private fun selectHello(mode: String) {
        helloMode = mode
        for ((m, button) in helloButtons) {
            val selected = m == mode
            button.backgroundTintList = ColorStateList.valueOf(if (selected) pal.accent else pal.chipBg)
            button.setTextColor(if (selected) pal.onAccent else pal.textPrimary)
        }
    }

    private fun runCheck() {
        val target = Z2kDetect.normalizeTarget(targetField.text.toString())
        if (target == null) {
            Toast.makeText(this, "Некорректный адрес. Пример: www.youtube.com или 1.2.3.4:443", Toast.LENGTH_LONG).show()
            return
        }
        if (!Z2kDetect.isAvailable(this)) {
            Toast.makeText(this, "Диагностика недоступна на этом устройстве (нет бинарника для ABI)", Toast.LENGTH_LONG).show()
            return
        }
        runButton.isEnabled = false
        statusText.text = "Проверяю… (до 1–2 минут)"
        resultContainer.removeAllViews()
        lifecycleScope.launch {
            val outcome = runCatching {
                Z2kDetect.classify(this@DiagnosticsActivity, target, helloMode)
            }
            runButton.isEnabled = true
            statusText.text = ""
            outcome.onSuccess { renderResult(it) }
            outcome.onFailure { error ->
                Toast.makeText(
                    this@DiagnosticsActivity,
                    error.message ?: "Не удалось выполнить проверку",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun renderResult(result: Z2kDetect.Result) {
        resultContainer.removeAllViews()
        val card = cardLayout()

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val (label, bg, fg) = verdictBadge(result.verdict)
        header.addView(badge(label, bg, fg))
        header.addView(textView(result.target, 14f, pal.textPrimary, bold = true).apply {
            setPadding(dp(10), 0, 0, 0)
        })
        card.addView(header)

        if (result.reason.isNotEmpty()) {
            card.addView(textView(result.reason, 13f, pal.textPrimary).apply {
                setPadding(0, dp(8), 0, 0)
            })
        }
        result.strategy?.let {
            card.addView(textView("Приём обхода: $it", 13f, pal.enabledText, bold = true).apply {
                setPadding(0, dp(8), 0, 0)
                setTextIsSelectable(true)
            })
        }
        result.duration?.let {
            card.addView(textView("Время проверки: $it", 12f, pal.textSecondary))
        }
        result.boundary?.let {
            card.addView(textView("Граница сигнатуры: байт $it", 12f, pal.textSecondary))
        }
        result.reassembles?.let {
            card.addView(textView("Пересборка: ${if (it) "есть" else "нет"}", 12f, pal.textSecondary))
        }
        result.response?.let {
            if (it.reason.isNotEmpty()) {
                card.addView(textView("Ответное направление: ${it.verdict} — ${it.reason}", 12f, pal.textSecondary))
            }
        }
        for (note in result.notes) {
            card.addView(textView("Оговорка: $note", 12f, pal.textSecondary))
        }
        resultContainer.addView(card)

        val rawCard = cardLayout()
        rawCard.addView(textView("СЫРОЙ ОТВЕТ", 12f, pal.textSecondary, bold = true))
        rawCard.addView(TextView(this).apply {
            text = result.raw
            textSize = 11f
            setTextColor(pal.textPrimary)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        })
        resultContainer.addView(rawCard)
    }

    private fun verdictBadge(verdict: String): Triple<String, Int, Int> = when (verdict) {
        "clear" -> Triple("ПРОХОДИТ", pal.enabledBg, pal.enabledText)
        "inconclusive", "flaky", "" -> Triple("НЕОПРЕДЕЛЁННО", pal.badgeBg, pal.badgeText)
        else -> Triple("БЛОКИРУЕТСЯ", 0xFF3B1A1A.toInt(), 0xFFFF8A8A.toInt())
    }
}
