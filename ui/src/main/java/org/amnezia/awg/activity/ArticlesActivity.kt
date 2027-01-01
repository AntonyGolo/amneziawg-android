package org.amnezia.awg.activity

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

/**
 * Статьи базы знаний GOLOAi: справка по платформе, настройке VPN и роутеров.
 */
class ArticlesActivity : SiteBaseActivity() {

    private lateinit var listColumn: LinearLayout
    private lateinit var searchInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Статьи"
        if (!requireLogin()) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(headerCard("Статьи", "База знаний GOLOAi · настройка VPN, роутеров, тарифов"))

        // поиск
        searchInput = EditText(this).apply {
            hint = "🔍  Поиск по статьям…"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            textSize = 14f
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(8) }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = loadArticles()
            })
        }
        root.addView(searchInput)

        val scroll = ScrollView(this)
        listColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        scroll.addView(listColumn)
        root.addView(scroll, LinearLayout.LayoutParams(0, 0, 1f).apply { weight = 1f })

        setContentView(root)
        loadArticles()
    }

    private fun loadArticles() {
        listColumn.removeAllViews()
        listColumn.addView(textView("Загрузка…", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val query = searchInput.text.toString().trim()
                val chunks = withContext(Dispatchers.IO) {
                    GoloAiAccount.searchKnowledgeBase(this@ArticlesActivity, query)
                }
                renderArticles(chunks)
            } catch (e: Throwable) {
                listColumn.removeAllViews()
                listColumn.addView(textView(e.message ?: "Ошибка загрузки", 13f, pal.textSecondary))
            }
        }
    }

    private fun renderArticles(chunks: JSONArray) {
        listColumn.removeAllViews()
        if (chunks.length() == 0) {
            listColumn.addView(
                textView("Ничего не найдено", 13f, pal.textSecondary)
                    .apply { setPadding(0, dp(20), 0, dp(8)); gravity = Gravity.CENTER }
            )
            return
        }
        for (i in 0 until chunks.length()) {
            val chunk = chunks.optJSONObject(i) ?: continue
            val row = articleRow(chunk)
            listColumn.addView(row)
            animateIn(row)
        }
    }

    private fun articleRow(chunk: JSONObject): View {
        val title = chunk.optString("title").ifEmpty { chunk.optString("source") }
        val content = chunk.optString("content")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        row.addView(textView("📄 $title", 14f, pal.textPrimary, bold = true))
        row.addView(textView(content, 13f, pal.textSecondary).apply {
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
        })
        row.setOnClickListener {
            // открыть полный текст в диалоге
            val intent = android.content.Intent(this, AiChatActivity::class.java).apply {
                putExtra(AiChatActivity.EXTRA_PREFILL_MESSAGE, "Расскажи подробнее про: $title\n\n$content")
            }
            startActivity(intent)
        }
        return row
    }
}