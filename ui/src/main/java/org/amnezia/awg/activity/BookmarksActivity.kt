package org.amnezia.awg.activity

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Закладки: сохранённые сообщения из чатов (локальное хранилище).
 */
class BookmarksActivity : SiteBaseActivity() {

    private lateinit var listColumn: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Закладки"
        if (!requireLogin()) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(headerCard("Закладки", "Сохранённые сообщения из чатов"))

        val scroll = ScrollView(this)
        listColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        scroll.addView(listColumn)
        root.addView(scroll, LinearLayout.LayoutParams(0, 0, 1f).apply { weight = 1f })

        setContentView(root)
        loadBookmarks()
    }

    private fun loadBookmarks() {
        listColumn.removeAllViews()
        val bookmarks = readBookmarks()
        if (bookmarks.isEmpty()) {
            listColumn.addView(
                textView("Закладок пока нет.\nДолгий тап по сообщению в чате — сохранить.", 13f, pal.textSecondary)
                    .apply { setPadding(0, dp(20), 0, dp(8)); gravity = Gravity.CENTER }
            )
            return
        }
        for (bookmark in bookmarks) {
            val row = bookmarkRow(bookmark)
            listColumn.addView(row)
            animateIn(row)
        }
    }

    private data class Bookmark(val conversationId: Long, val conversationTitle: String, val content: String, val savedAt: String)

    private fun prefs(): android.content.SharedPreferences =
        getSharedPreferences("goloai_bookmarks", Context.MODE_PRIVATE)

    private fun readBookmarks(): List<Bookmark> {
        val raw = prefs().getString("bookmarks", "[]") ?: "[]"
        val array = JSONArray(raw)
        val result = mutableListOf<Bookmark>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            result.add(
                Bookmark(
                    conversationId = obj.optLong("conversationId"),
                    conversationTitle = obj.optString("conversationTitle"),
                    content = obj.optString("content"),
                    savedAt = obj.optString("savedAt"),
                )
            )
        }
        return result.reversed()
    }

    private fun bookmarkRow(bookmark: Bookmark): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
        row.addView(textView(bookmark.conversationTitle.ifEmpty { "Диалог" }, 12f, pal.textSecondary, bold = true))
        row.addView(textView(bookmark.content, 14f, pal.textPrimary).apply {
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, dp(4))
        })
        row.addView(textView(bookmark.savedAt, 11f, pal.textSecondary).apply { gravity = Gravity.END })
        return row
    }

    companion object {
        /** Сохраняет сообщение в закладки (вызывается из чата). */
        fun saveBookmark(context: Context, conversationId: Long, conversationTitle: String, content: String) {
            val prefs = context.getSharedPreferences("goloai_bookmarks", Context.MODE_PRIVATE)
            val raw = prefs.getString("bookmarks", "[]") ?: "[]"
            val array = JSONArray(raw)
            array.put(
                JSONObject()
                    .put("conversationId", conversationId)
                    .put("conversationTitle", conversationTitle)
                    .put("content", content)
                    .put("savedAt", java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date()))
            )
            prefs.edit().putString("bookmarks", array.toString()).apply()
        }
    }
}