package org.amnezia.awg.activity

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Чат с ИИ-помощником GOLOAi в стиле Telegram X: список диалогов с аватарками и
 * превью, анимированный фон, пузыри с временем и галочками, эмодзи-панель,
 * прикрепление фото/файлов, панель «Медиа/Документы/Ссылки».
 * Диалоги общие с веб-кабинетом (gup.goloai.ru/ai) и Telegram-ботом.
 */
class AiChatActivity : SiteBaseActivity() {

    private data class PendingAttachment(
        val id: Long,
        val fileName: String,
        val kind: String,
        val size: Long,
        // локальный снимок для мгновенной миниатюры без скачивания с сервера
        val localBitmap: Bitmap? = null,
    )

    private var conversationId: Long? = null
    private var sending = false
    private var uploading = false
    private val pendingAttachments = mutableListOf<PendingAttachment>()
    private val imageCache = HashMap<Long, Bitmap>()
    private var currentMessages = JSONArray()
    private var allConversations = JSONArray()

    private lateinit var listScreen: FrameLayout
    private lateinit var listColumn: LinearLayout
    private lateinit var listSubtitle: TextView
    private lateinit var listSearch: EditText
    private lateinit var chatScreen: LinearLayout
    private lateinit var messagesColumn: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendButton: MaterialButton
    private lateinit var attachButton: MaterialButton
    private lateinit var emojiPanel: ScrollView
    private lateinit var emojiGrid: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var titleText: TextView
    private lateinit var pendingRow: LinearLayout
    private var emojiTab = 0
    private var emojiSearchField: EditText? = null
    private var emojiTabButtons: Array<MaterialButton> = emptyArray()

    private val photoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadUri(uri)
    }
    private val filePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "AI-помощник"
        if (!requireLogin()) return
        if (!GoloAiAccount.hasPermission(this, "ai:access")) {
            Toast.makeText(this, "Раздел недоступен для вашего аккаунта", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }

        // ================= экран списка диалогов =================
        listScreen = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val listScroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val listHeader = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(6))
        }
        listHeader.addView(textView("Чаты", 22f, pal.textPrimary, bold = true))
        listSubtitle = textView("AI-помощник GOLOAi", 13f, pal.textSecondary)
        listHeader.addView(listSubtitle)
        // строка поиска по диалогам (как «Поиск чатов» в Telegram)
        listSearch = EditText(this).apply {
            hint = "🔍  Поиск чатов"
            inputType = InputType.TYPE_CLASS_TEXT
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
            ).apply { topMargin = dp(10) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = applyConversationFilter()
            })
        }
        listHeader.addView(listSearch)
        listColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(90))
        }
        val listBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        listBody.addView(listHeader)
        listBody.addView(listColumn)
        listScroll.addView(listBody)
        listScreen.addView(listScroll)

        // круглая FAB с тематической анимированной SVG-иконкой (пузырь чата + искра ИИ)
        val fab = ImageView(this).apply {
            setImageResource(R.drawable.ic_chat_new_animated)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(15), dp(15), dp(15), dp(15))
            contentDescription = "Новый чат"
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.accent)
            }
            elevation = dp(6).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                marginEnd = dp(16)
                bottomMargin = dp(16)
            }
            setOnClickListener { startNewChat() }
        }
        listScreen.addView(fab)
        startVectorAnim(fab)

        // ================= экран чата =================
        chatScreen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        // солидная карточная шапка: круглые кнопки с анимированными SVG-иконками
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
            elevation = dp(2).toFloat()
        }
        toolbar.addView(circleIconButton(R.drawable.ic_chat_back_animated, "Назад к списку чатов") { showList() }, rowButtonParams())
        val titleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
        }
        titleText = textView("AI-помощник", 16f, pal.textPrimary, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            letterSpacing = 0.01f
        }
        titleBlock.addView(titleText)
        titleBlock.addView(textView("GOLOAi · ИИ-поддержка", 11f, pal.textSecondary).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        toolbar.addView(titleBlock)
        toolbar.addView(circleIconButton(R.drawable.ic_chat_more_animated, "Содержимое диалога") { showChatInfo() }, rowButtonParams())
        toolbar.addView(circleIconButton(R.drawable.ic_chat_person_animated, "Соединить с оператором") { confirmEscalation() }, rowButtonParams(withMargin = false))
        chatScreen.addView(toolbar)
        chatScreen.addView(divider())

        val chatFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        chatFrame.addView(BubbleBackgroundView(this))
        scroll = ScrollView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isFillViewport = true
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        messagesColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(64))
        }
        scroll.addView(messagesColumn)
        chatFrame.addView(scroll)

        val scrollDownButton = MaterialButton(this).apply {
            text = "↓"
            isAllCaps = false
            textSize = 16f
            cornerRadius = dp(999)
            backgroundTintList = ColorStateList.valueOf(pal.card)
            setTextColor(pal.textPrimary)
            strokeColor = ColorStateList.valueOf(pal.cardStroke)
            strokeWidth = dp(1)
            insetTop = 0
            insetBottom = 0
            elevation = dp(4).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                marginEnd = dp(12)
                bottomMargin = dp(12)
            }
            setOnClickListener { scrollToEnd() }
        }
        chatFrame.addView(scrollDownButton)
        scrollDownButton.visibility = View.GONE
        scroll.viewTreeObserver.addOnScrollChangedListener {
            val atBottom = !scroll.canScrollVertically(1)
            scrollDownButton.visibility = if (atBottom) View.GONE else View.VISIBLE
        }
        chatScreen.addView(chatFrame)

        statusText = textView("", 12f, pal.textSecondary).apply {
            setPadding(dp(16), dp(2), dp(16), dp(6))
            visibility = View.GONE
        }
        chatScreen.addView(statusText)

        pendingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(6), dp(12), dp(2))
            visibility = View.GONE
        }
        chatScreen.addView(pendingRow)

        // эмодзи-панель с вкладками «Эмодзи / Стикеры» и поиском
        emojiGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val emojiHeader = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
            setBackgroundColor(pal.card)
        }
        val emojiTabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val emojiTabButtons = arrayOf(
            smallButton("Эмодзи") { selectEmojiTab(0) },
            smallButton("Стикеры") { selectEmojiTab(1) },
        )
        this.emojiTabButtons = emojiTabButtons
        emojiTabButtons.forEachIndexed { index, button ->
            button.setOnClickListener { selectEmojiTab(index) }
            emojiTabs.addView(button, actionParams(withMargin = index < emojiTabButtons.size - 1))
        }
        emojiHeader.addView(emojiTabs)
        val emojiSearch = EditText(this).apply {
            hint = "🔍  Поиск"
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            textSize = 13f
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = buildEmojiPanel()
            })
        }
        emojiSearchField = emojiSearch
        emojiHeader.addView(emojiSearch)

        val emojiColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        emojiColumn.addView(emojiHeader)
        emojiColumn.addView(emojiGrid)
        emojiPanel = ScrollView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(230)
            )
            setBackgroundColor(pal.card)
            addView(emojiColumn)
        }
        chatScreen.addView(emojiPanel)
        buildEmojiPanel()

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(10), dp(8), dp(12), dp(12))
            setBackgroundColor(pal.card)
        }
        attachButton = roundIconButton("📎") { showAttachOptions() }
        inputRow.addView(attachButton)
        val emojiButton = roundIconButton("☺") { toggleEmojiPanel() }
        inputRow.addView(emojiButton)

        input = EditText(this).apply {
            hint = "Сообщение…"
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            isSingleLine = false
            maxLines = 4
            textSize = 15f
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = updateSendState()
            })
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        sendButton = MaterialButton(this).apply {
            text = "▶"
            isAllCaps = false
            textSize = 16f
            cornerRadius = dp(999)
            backgroundTintList = ColorStateList.valueOf(pal.accent)
            setTextColor(pal.onAccent)
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minHeight = dp(46)
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) }
            setOnClickListener { sendMessage() }
        }
        inputRow.addView(sendButton)
        chatScreen.addView(inputRow)

        root.addView(listScreen)
        root.addView(chatScreen)
        setContentView(root)
        updateSendState()
        loadConversations()
        handlePrefillMessage()
    }

    /** Открывает чат с предзаполненным сообщением (например, из контактов). */
    private fun handlePrefillMessage() {
        val prefill = intent.getStringExtra(EXTRA_PREFILL_MESSAGE) ?: return
        if (prefill.isBlank()) return
        input.setText(prefill)
        input.setSelection(prefill.length)
        openChatScreen()
        input.requestFocus()
        updateSendState()
    }

    // ---- переключение экранов ----

    private fun showList() {
        chatScreen.visibility = View.GONE
        listScreen.visibility = View.VISIBLE
        loadConversations()
    }

    private fun openChatScreen() {
        listScreen.visibility = View.GONE
        chatScreen.visibility = View.VISIBLE
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (chatScreen.visibility == View.VISIBLE) showList() else super.onBackPressed()
    }

    // ---- анимированный фон в стиле Telegram ----

    private inner class BubbleBackgroundView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 26000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { invalidate() }
        }

        init {
            animator.start()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val t = animator.animatedValue as Float
            val w = width.toFloat()
            val h = height.toFloat()
            for (i in 0 until 8) {
                val phase = i * 0.83
                val cx = w * (0.5f + 0.44f * Math.sin(2 * Math.PI * (t + phase)).toFloat())
                val cy = h * (0.5f + 0.46f * Math.cos(2 * Math.PI * (t * 0.7 + phase * 1.4)).toFloat())
                val radius = dp(16 + (i * 9) % 30).toFloat()
                paint.color = Color.argb(
                    14 + (i % 3) * 5,
                    Color.red(pal.accent),
                    Color.green(pal.accent),
                    Color.blue(pal.accent)
                )
                canvas.drawCircle(cx, cy, radius, paint)
            }
        }
    }

    // ---- список диалогов ----

    private fun loadConversations() {
        lifecycleScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { GoloAiAccount.listAiConversations(this@AiChatActivity) }
                allConversations = list
                renderConversationList(list)
            } catch (_: Throwable) {
                allConversations = JSONArray()
                listColumn.removeAllViews()
                listColumn.addView(emptyListHint())
                listSubtitle.text = "AI-помощник GOLOAi"
            }
        }
    }

    /** Фильтрует список диалогов по строке поиска (заголовок или превью). */
    private fun applyConversationFilter() {
        val query = listSearch.text.toString().trim().lowercase()
        if (query.isEmpty()) {
            renderConversationList(allConversations)
            return
        }
        val filtered = JSONArray()
        for (i in 0 until allConversations.length()) {
            val conv = allConversations.optJSONObject(i) ?: continue
            val title = conv.optString("title").lowercase()
            val preview = conv.optString("lastMessage").lowercase()
            if (title.contains(query) || preview.contains(query)) filtered.put(conv)
        }
        renderConversationList(filtered)
    }

    private fun renderConversationList(list: JSONArray) {
        listColumn.removeAllViews()
        if (list.length() == 0) {
            listColumn.addView(emptyListHint())
            listSubtitle.text = if (listSearch.text.toString().isBlank()) "Диалогов пока нет" else "Ничего не найдено"
            return
        }
        listSubtitle.text = "${list.length()} диалог(ов) · веб, приложение и Telegram-бот"
        for (i in 0 until list.length()) {
            val conv = list.optJSONObject(i) ?: continue
            val row = conversationRow(conv)
            listColumn.addView(row)
            animateIn(row)
        }
    }

    private fun conversationRow(conv: JSONObject): View {
        val id = conv.optLong("id")
        val title = conv.optString("title").ifEmpty { "Диалог" }
        val preview = conv.optString("lastMessage").ifEmpty { "Нет сообщений" }
        val time = timeOrDate(conv.optString("updatedAt"))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            isClickable = true
            val tv = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
        }
        val avatar = TextView(this).apply {
            text = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AVATAR_COLORS[(id.toInt() and 0x7fffffff) % AVATAR_COLORS.size])
            }
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        }
        row.addView(avatar)

        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12) }
        }
        mid.addView(textView(title, 15f, pal.textPrimary, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        mid.addView(textView(preview, 13f, pal.textSecondary).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(mid)

        row.addView(textView(time, 12f, pal.textSecondary))
        row.setOnClickListener { openConversation(id) }
        row.setOnLongClickListener {
            confirmDeleteConversation(id, title)
            true
        }
        return row
    }

    private fun openConversation(id: Long) {
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { GoloAiAccount.getAiConversation(this@AiChatActivity, id) }
                conversationId = id
                renderConversation(data)
                openChatScreen()
            } catch (e: Throwable) {
                Toast.makeText(this@AiChatActivity, e.message ?: "Не удалось открыть диалог", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmDeleteConversation(id: Long, title: String) {
        AlertDialog.Builder(this)
            .setTitle("Удалить диалог?")
            .setMessage("«$title» и его вложения будут удалены безвозвратно.")
            .setPositiveButton("Удалить") { _, _ ->
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { GoloAiAccount.deleteAiConversation(this@AiChatActivity, id) }
                        if (conversationId == id) {
                            conversationId = null
                            currentMessages = JSONArray()
                        }
                        loadConversations()
                    } catch (e: Throwable) {
                        Toast.makeText(this@AiChatActivity, e.message ?: "Ошибка удаления", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun startNewChat() {
        conversationId = null
        currentMessages = JSONArray()
        titleText.text = "AI-помощник"
        messagesColumn.removeAllViews()
        messagesColumn.addView(emptyHint())
        clearPendingAttachments()
        emojiPanel.visibility = View.GONE
        openChatScreen()
        scrollToEnd()
    }

    // ---- вложения ----

    private fun showAttachOptions() {
        if (pendingAttachments.size >= 8) {
            Toast.makeText(this, "Максимум 8 файлов на сообщение", Toast.LENGTH_SHORT).show()
            return
        }
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(20))
        }
        content.addView(textView("Прикрепить", 16f, pal.textPrimary, bold = true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        content.addView(attachRow("🖼", "Галерея", "Фото и видео") {
            sheet.dismiss()
            photoPicker.launch("image/*")
        })
        content.addView(attachRow("📄", "Файл", "Документы, txt, pdf и т.п.") {
            sheet.dismiss()
            filePicker.launch("*/*")
        })
        content.addView(textView(
            "До 8 файлов, максимум 15 МБ каждый. ИИ читает текстовые документы и учитывает их в ответе.",
            11f,
            pal.textSecondary
        ).apply { setPadding(0, dp(10), 0, 0) })
        sheet.setContentView(content)
        sheet.show()
    }

    private fun attachRow(icon: String, title: String, subtitle: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            val tv = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(pal.chipBg)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val iconView = TextView(this).apply {
            text = icon
            textSize = 20f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.accent)
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        }
        row.addView(iconView)
        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12) }
        }
        meta.addView(textView(title, 14f, pal.textPrimary, bold = true))
        meta.addView(textView(subtitle, 12f, pal.textSecondary))
        row.addView(meta)
        row.setOnClickListener { onClick() }
        return row
    }

    private fun uploadUri(uri: Uri) {
        lifecycleScope.launch {
            uploading = true
            updateSendState()
            statusText.visibility = View.VISIBLE
            statusText.text = "Загружаю файл…"
            try {
                val name = displayName(uri)
                val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                val bytes = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                }
                if (bytes.isEmpty()) throw IllegalStateException("Файл пустой")
                if (bytes.size > 15 * 1024 * 1024) throw IllegalStateException("Файл больше 15 МБ")
                if (pendingAttachments.size >= 8) throw IllegalStateException("Максимум 8 файлов на сообщение")
                val data = withContext(Dispatchers.IO) {
                    GoloAiAccount.uploadAiFile(this@AiChatActivity, name, bytes, mime)
                }
                val id = data.optLong("id")
                if (id <= 0) throw IllegalStateException("Сервер не принял файл")
                val kind = data.optString("kind", "file")
                // миниатюру показываем сразу из локального снимка — не ждём скачивание с сервера
                val localBitmap = if (kind == "image") {
                    withContext(Dispatchers.IO) {
                        val scaled = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { full ->
                            val maxSide = dp(360)
                            val scale = minOf(1f, maxSide.toFloat() / maxOf(full.width, full.height))
                            if (scale >= 1f) full else Bitmap.createScaledBitmap(
                                full,
                                (full.width * scale).toInt().coerceAtLeast(1),
                                (full.height * scale).toInt().coerceAtLeast(1),
                                true
                            )
                        }
                        if (scaled != null) imageCache[id] = scaled
                        scaled
                    }
                } else null
                pendingAttachments.add(
                    PendingAttachment(
                        id = id,
                        fileName = data.optString("fileName", name),
                        kind = kind,
                        size = data.optLong("size", bytes.size.toLong()),
                        localBitmap = localBitmap,
                    )
                )
                rebuildPendingRow()
            } catch (e: Throwable) {
                Toast.makeText(this@AiChatActivity, e.message ?: "Ошибка загрузки файла", Toast.LENGTH_LONG).show()
            } finally {
                uploading = false
                statusText.visibility = View.GONE
                updateSendState()
            }
        }
    }

    private fun displayName(uri: Uri): String {
        var name = "file"
        runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx) ?: "file"
            }
        }
        return name
    }

    private fun rebuildPendingRow() {
        pendingRow.removeAllViews()
        if (pendingAttachments.isEmpty()) {
            pendingRow.visibility = View.GONE
            return
        }
        pendingRow.visibility = View.VISIBLE
        val scrollRow = ScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (attachment in pendingAttachments.toList()) {
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(4), dp(4), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat()
                    setColor(pal.chipBg)
                    setStroke(dp(1), pal.cardStroke)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
            }
            chip.addView(textView("${if (attachment.kind == "image") "🖼" else "📄"} ${attachment.fileName}", 12f, pal.textPrimary))
            val remove = TextView(this).apply {
                text = " ✕ "
                textSize = 13f
                setTextColor(pal.textSecondary)
                setPadding(dp(6), 0, dp(8), 0)
                setOnClickListener {
                    pendingAttachments.removeAll { it.id == attachment.id }
                    rebuildPendingRow()
                    updateSendState()
                }
            }
            chip.addView(remove)
            row.addView(chip)
        }
        scrollRow.addView(row)
        pendingRow.addView(scrollRow)
    }

    private fun clearPendingAttachments() {
        pendingAttachments.clear()
        rebuildPendingRow()
        updateSendState()
    }

    // ---- эмодзи-панель ----

    private fun toggleEmojiPanel() {
        emojiPanel.visibility = if (emojiPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun selectEmojiTab(tab: Int) {
        emojiTab = tab
        emojiTabButtons.forEachIndexed { index, button ->
            button.alpha = if (index == tab) 1f else 0.55f
        }
        buildEmojiPanel()
    }

    private fun buildEmojiPanel() {
        emojiGrid.removeAllViews()
        val query = emojiSearchField?.text?.toString()?.trim()?.lowercase().orEmpty()
        if (emojiTab == 1) {
            // «Стикеры»: крупная сетка всех эмодзи (адаптация без внешних ассетов)
            val all = EMOJI_GROUPS.flatMap { it.second }
            var row: LinearLayout? = null
            for ((index, emoji) in all.withIndex()) {
                if (index % 6 == 0) {
                    row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    emojiGrid.addView(row)
                }
                val cell = TextView(this).apply {
                    text = emoji
                    textSize = 34f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, dp(6))
                    isClickable = true
                    val tv = TypedValue()
                    theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                    setBackgroundResource(tv.resourceId)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener { insertEmoji(emoji) }
                }
                row?.addView(cell)
            }
            return
        }
        // «Эмодзи»: группы, фильтруемые по названию группы
        for ((group, items) in EMOJI_GROUPS) {
            if (query.isNotEmpty() && !group.lowercase().contains(query)) continue
            emojiGrid.addView(textView(group, 11f, pal.textSecondary).apply {
                setPadding(dp(4), dp(6), dp(4), dp(2))
            })
            var row: LinearLayout? = null
            for ((index, emoji) in items.withIndex()) {
                if (index % 8 == 0) {
                    row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    emojiGrid.addView(row)
                }
                val cell = TextView(this).apply {
                    text = emoji
                    textSize = 24f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, dp(4))
                    isClickable = true
                    val tv = TypedValue()
                    theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                    setBackgroundResource(tv.resourceId)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener { insertEmoji(emoji) }
                }
                row?.addView(cell)
            }
        }
    }

    private fun insertEmoji(emoji: String) {
        val start = input.selectionStart.coerceIn(0, input.text.length)
        input.text.insert(start, emoji)
    }

    // ---- отправка сообщений ----

    private fun updateSendState() {
        val hasText = input.text.toString().isNotBlank()
        sendButton.isEnabled = !sending && !uploading && (hasText || pendingAttachments.isNotEmpty())
        sendButton.alpha = if (sendButton.isEnabled) 1f else 0.5f
        attachButton.isEnabled = !sending && !uploading && pendingAttachments.size < 8
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (sending || uploading) return
        if (text.isEmpty() && pendingAttachments.isEmpty()) return
        val attachmentIds = pendingAttachments.map { it.id }
        val attachmentViews = pendingAttachments.toList()
        input.setText("")
        clearPendingAttachments()
        sending = true
        updateSendState()

        messagesColumn.addView(userBubble(text, attachmentViews))
        scrollToEnd()
        statusText.visibility = View.VISIBLE
        statusText.text = "Помощник думает…"

        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    GoloAiAccount.sendAiChat(
                        this@AiChatActivity,
                        text.ifEmpty { "Посмотри прикреплённые файлы и ответь по ним." },
                        conversationId,
                        attachmentIds,
                    )
                }
                val newId = data.optLong("conversationId")
                if (newId > 0) {
                    conversationId = newId
                    if (titleText.text == "AI-помощник") {
                        titleText.text = text.take(60).ifEmpty { "Диалог с файлами" }
                    }
                }
                val message = data.optJSONObject("message")
                if (message != null) {
                    messagesColumn.addView(assistantCard(message))
                    currentMessages.put(message)
                }
            } catch (e: Throwable) {
                Toast.makeText(this@AiChatActivity, e.message ?: "Ошибка отправки", Toast.LENGTH_LONG).show()
            } finally {
                sending = false
                statusText.visibility = View.GONE
                updateSendState()
                scrollToEnd()
            }
        }
    }

    // ---- эскалация ----

    private fun confirmEscalation() {
        val id = conversationId ?: run {
            Toast.makeText(this, "Сначала отправьте сообщение", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Передать оператору?")
            .setMessage("Поддержка получит этот диалог и ответит вам здесь или в Telegram.")
            .setPositiveButton("Передать") { _, _ ->
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { GoloAiAccount.escalateAiConversation(this@AiChatActivity, id) }
                        Toast.makeText(this@AiChatActivity, "Запрос передан оператору", Toast.LENGTH_LONG).show()
                    } catch (e: Throwable) {
                        Toast.makeText(this@AiChatActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---- панель «Медиа / Документы / Ссылки» ----

    private fun showChatInfo() {
        val media = mutableListOf<PendingAttachment>()
        val docs = mutableListOf<PendingAttachment>()
        val links = mutableListOf<String>()
        for (i in 0 until currentMessages.length()) {
            val msg = currentMessages.optJSONObject(i) ?: continue
            val arr = msg.optJSONArray("attachments")
            if (arr != null) {
                for (j in 0 until arr.length()) {
                    val obj = arr.optJSONObject(j) ?: continue
                    val pa = PendingAttachment(
                        id = obj.optLong("id"),
                        fileName = obj.optString("fileName"),
                        kind = obj.optString("kind", "file"),
                        size = obj.optLong("size"),
                    )
                    if (pa.kind == "image") media.add(pa) else docs.add(pa)
                }
            }
            LINK_REGEX.findAll(msg.optString("content")).forEach { match ->
                links.add(match.value.trimEnd('.', ',', ';', ')'))
            }
        }

        // ---- карточка панели с анимированной шапкой и SVG-вкладками ----
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(10))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headerIconBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.accent)
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
        }
        val headerIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_info_sparkle_animated)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        headerIconBox.addView(headerIcon)
        header.addView(headerIconBox)
        val headerTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headerTexts.addView(textView("Содержимое диалога", 17f, pal.textPrimary, bold = true))
        headerTexts.addView(textView("Медиа, файлы и ссылки этого разговора", 12f, pal.textSecondary))
        header.addView(headerTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(header)
        startVectorAnim(headerIcon)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10); bottomMargin = dp(6) }
        }
        val tabDefs = listOf(
            Triple(R.drawable.ic_tab_media, "Медиа", media.size),
            Triple(R.drawable.ic_tab_files, "Файлы", docs.size),
            Triple(R.drawable.ic_tab_links, "Ссылки", links.size),
        )
        val tabChips = ArrayList<LinearLayout>()
        val tabIcons = ArrayList<ImageView>()
        val tabLabels = ArrayList<TextView>()

        fun select(which: Int) {
            tabChips.forEachIndexed { i, chip ->
                val selected = i == which
                (chip.background as GradientDrawable).apply {
                    setColor(if (selected) pal.accent else pal.chipBg)
                    setStroke(dp(1), if (selected) pal.accent else pal.cardStroke)
                }
                tabIcons[i].setColorFilter(if (selected) pal.onAccent else pal.textSecondary)
                tabLabels[i].setTextColor(if (selected) pal.onAccent else pal.textPrimary)
                // лёгкий «пружинный» отклик выбора
                chip.animate().cancel()
                chip.scaleX = 0.94f
                chip.scaleY = 0.94f
                chip.animate().scaleX(1f).scaleY(1f).setDuration(160L).start()
            }
            body.removeAllViews()
            when (which) {
                0 -> fillMediaTab(body, media)
                1 -> fillDocsTab(body, docs)
                else -> fillLinksTab(body, links)
            }
        }

        tabDefs.forEachIndexed { index, (iconRes, label, count) ->
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(9), dp(8), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(pal.chipBg)
                    setStroke(dp(1), pal.cardStroke)
                }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index < tabDefs.size - 1) marginEnd = dp(8)
                }
                setOnClickListener { select(index) }
            }
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setColorFilter(pal.textSecondary)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(6) }
            }
            chip.addView(icon)
            val labelView = textView("$label $count", 12f, pal.textPrimary, bold = true)
            chip.addView(labelView)
            tabChips.add(chip)
            tabIcons.add(icon)
            tabLabels.add(labelView)
            tabs.addView(chip)
        }
        content.addView(tabs)
        content.addView(body)
        select(0)

        val dialog = AlertDialog.Builder(this)
            .setView(content)
            .setPositiveButton("Закрыть", null)
            .create()
        dialog.show()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(pal.card)
            setStroke(dp(1), pal.cardStroke)
        })
    }

    private fun fillMediaTab(body: LinearLayout, media: List<PendingAttachment>) {
        if (media.isEmpty()) {
            body.addView(emptyTabHint(R.drawable.ic_tab_media, "Медиа пока нет"))
            return
        }
        var row: LinearLayout? = null
        for ((index, item) in media.withIndex()) {
            if (index % 3 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                }
                body.addView(row)
            }
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(pal.chipBg)
                }
                layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener { previewImage(item.id) }
            }
            loadThumbnail(item.id, image)
            row?.addView(image)
        }
    }

    private fun fillDocsTab(body: LinearLayout, docs: List<PendingAttachment>) {
        if (docs.isEmpty()) {
            body.addView(emptyTabHint(R.drawable.ic_tab_files, "Файлов пока нет"))
            return
        }
        for (item in docs) {
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(pal.chipBg)
                    setStroke(dp(1), pal.cardStroke)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6); topMargin = dp(6) }
            }
            val icon = ImageView(this).apply {
                setImageResource(R.drawable.ic_tab_files)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setColorFilter(pal.accent)
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) }
            }
            chip.addView(icon)
            chip.addView(
                textView("${item.fileName} · ${fmtBytes(item.size)}", 13f, pal.textPrimary),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            body.addView(chip)
        }
    }

    private fun fillLinksTab(body: LinearLayout, links: List<String>) {
        if (links.isEmpty()) {
            body.addView(emptyTabHint(R.drawable.ic_tab_links, "Ссылок пока нет"))
            return
        }
        for (link in links.distinct()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(pal.chipBg)
                    setStroke(dp(1), pal.cardStroke)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6); topMargin = dp(2) }
                isClickable = true
                val tv = TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                }
            }
            val icon = ImageView(this).apply {
                setImageResource(R.drawable.ic_tab_links)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setColorFilter(pal.accent)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
            }
            row.addView(icon)
            row.addView(
                textView(link, 13f, pal.accent),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            body.addView(row)
        }
    }

    /** Аккуратная заглушка пустой вкладки: векторная иконка + подпись по центру. */
    private fun emptyTabHint(iconRes: Int, text: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(20), 0, dp(12))
        }
        val iconBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setColorFilter(pal.textSecondary)
            setPadding(dp(13), dp(13), dp(13), dp(13))
        }
        iconBox.addView(icon)
        box.addView(iconBox)
        box.addView(textView(text, 13f, pal.textSecondary).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        return box
    }

    // ---- рендер чата ----

    private fun renderConversation(data: JSONObject) {
        messagesColumn.removeAllViews()
        val conversation = data.optJSONObject("conversation")
        val title = conversation?.optString("title").orEmpty()
        titleText.text = title.ifEmpty { "AI-помощник" }
        val messages = data.optJSONArray("messages") ?: JSONArray()
        currentMessages = messages
        if (messages.length() == 0) {
            messagesColumn.addView(emptyHint())
        }
        var lastDayKey = ""
        for (i in 0 until messages.length()) {
            val msg = messages.optJSONObject(i) ?: continue
            // разделитель дня между сообщениями (как «30 декабря» в Telegram)
            val dayKey = dayKeyOf(msg.optString("createdAt"))
            if (dayKey.isNotEmpty() && dayKey != lastDayKey) {
                messagesColumn.addView(daySeparator(msg.optString("createdAt")))
                lastDayKey = dayKey
            }
            if (msg.optString("role") == "user") {
                messagesColumn.addView(
                    userBubble(msg.optString("content"), attachmentsFromJson(msg.optJSONArray("attachments")))
                )
            } else {
                messagesColumn.addView(assistantCard(msg))
            }
        }
        scrollToEnd()
    }

    private fun dayKeyOf(iso: String?): String {
        val millis = parseTime(iso)
        if (millis <= 0) return ""
        return SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(millis))
    }

    /** Таблетка-разделитель дня: «Сегодня», «Вчера» или «30 декабря». */
    private fun daySeparator(iso: String?): View {
        val millis = parseTime(iso)
        val label = if (millis <= 0) "" else run {
            val date = Date(millis)
            val dayFmt = SimpleDateFormat("d MMMM", Locale("ru"))
            val today = Date()
            val oneDay = 24L * 60 * 60 * 1000
            when {
                SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(date) ==
                    SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(today) -> "Сегодня"
                today.time - millis in 0..(oneDay * 2) &&
                    SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(date) ==
                    SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(today.time - oneDay)) -> "Вчера"
                else -> dayFmt.format(date).replaceFirstChar { it.uppercase() }
            }
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10); bottomMargin = dp(6) }
        }
        if (label.isNotEmpty()) {
            wrapper.addView(
                textView(label, 12f, pal.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(14), dp(5), dp(14), dp(5))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(999).toFloat()
                        setColor(pal.card)
                        setStroke(dp(1), pal.cardStroke)
                    }
                }
            )
        }
        return wrapper
    }

    private fun attachmentsFromJson(array: JSONArray?): List<PendingAttachment> {
        if (array == null) return emptyList()
        val result = mutableListOf<PendingAttachment>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            result.add(
                PendingAttachment(
                    id = obj.optLong("id"),
                    fileName = obj.optString("fileName"),
                    kind = obj.optString("kind", "file"),
                    size = obj.optLong("size"),
                )
            )
        }
        return result
    }

    private fun nowLabel(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    private fun timeLabel(iso: String?): String {
        val millis = parseTime(iso)
        if (millis <= 0) return ""
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
    }

    private fun timeOrDate(iso: String?): String {
        val millis = parseTime(iso)
        if (millis <= 0) return ""
        val date = Date(millis)
        val dayFmt = SimpleDateFormat("dd.MM.yy", Locale.getDefault())
        return if (dayFmt.format(date) == dayFmt.format(Date())) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
        } else {
            dayFmt.format(date)
        }
    }

    private fun bubbleBackground(isUser: Boolean): GradientDrawable = GradientDrawable().apply {
        setColor(if (isUser) pal.accent else pal.card)
        setStroke(dp(1), if (isUser) pal.accent else pal.cardStroke)
        cornerRadius = dp(16).toFloat()
        // «хвост» в стиле Telegram: у пользователя маленький правый нижний угол, у ассистента — левый нижний
        cornerRadii = floatArrayOf(
            dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat(),
            if (isUser) dp(5).toFloat() else dp(16).toFloat(),
            if (isUser) dp(5).toFloat() else dp(16).toFloat(),
            if (isUser) dp(16).toFloat() else dp(5).toFloat(),
            if (isUser) dp(16).toFloat() else dp(5).toFloat(),
        )
    }

    private fun userBubble(text: String, attachments: List<PendingAttachment>): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(7))
            background = bubbleBackground(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(56) }
        }
        if (attachments.isNotEmpty()) bubble.addView(attachmentViews(attachments, isUser = true))
        if (text.isNotEmpty()) bubble.addView(textView(text, 14.5f, pal.onAccent))
        bubble.addView(
            textView("${nowLabel()}  ✓✓", 10f, pal.onAccent).apply {
                gravity = Gravity.END
                alpha = 0.75f
            }
        )
        row.addView(bubble)
        animateIn(row)
        return row
    }

    private fun assistantCard(msg: JSONObject): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val avatar = TextView(this).apply {
            text = "🤖"
            textSize = 16f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) }
        }
        row.addView(avatar)

        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(7))
            background = bubbleBackground(false)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(48) }
        }

        val attachments = attachmentsFromJson(msg.optJSONArray("attachments"))
        if (attachments.isNotEmpty()) bubble.addView(attachmentViews(attachments, isUser = false))

        val content = msg.optString("content")
        if (content.isNotEmpty()) bubble.addView(textView(content, 14.5f, pal.textPrimary))

        // источники из базы знаний
        val sources = msg.optJSONArray("sources")
        if (sources != null && sources.length() > 0) {
            val chips = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            for (i in 0 until minOf(sources.length(), 4)) {
                val source = sources.optJSONObject(i)?.optString("title").orEmpty()
                    .ifEmpty { sources.optJSONObject(i)?.optString("source").orEmpty() }
                if (source.isEmpty()) continue
                chips.addView(
                    badge("📄 ${source.take(28)}", pal.chipBg, pal.chipText),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(6); topMargin = dp(2); bottomMargin = dp(2) }
                )
            }
            bubble.addView(chips)
        }

        // время + оценка
        val messageId = msg.optLong("id")
        val feedback = msg.optJSONObject("feedback")
        val currentRating = feedback?.optInt("rating") ?: 0
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val goodButton = smallButton(if (currentRating == 1) "👍 учтено" else "👍") {}
        goodButton.setOnClickListener { rateMessage(messageId, 1, goodButton) }
        val badButton = smallButton(if (currentRating == -1) "👎 учтено" else "👎") {}
        badButton.setOnClickListener { rateMessage(messageId, -1, badButton) }
        val feedbackParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) }
        actions.addView(goodButton, feedbackParams)
        actions.addView(badButton, LinearLayout.LayoutParams(feedbackParams).apply { marginEnd = dp(10) })
        actions.addView(
            textView(timeLabel(msg.optString("createdAt")), 10f, pal.textSecondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) }
        )
        bubble.addView(actions)
        row.addView(bubble)
        animateIn(row)
        return row
    }

    /** Вложения внутри пузыря: изображения — миниатюры, файлы — чипы. */
    private fun attachmentViews(attachments: List<PendingAttachment>, isUser: Boolean): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        for (attachment in attachments) {
            if (attachment.kind == "image" && attachment.id > 0) {
                val image = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(pal.chipBg)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(180), dp(130)).apply { bottomMargin = dp(4) }
                    setOnClickListener { previewImage(attachment.id) }
                }
                column.addView(image)
                // локальный снимок (только что отправленное фото) показываем сразу
                val cached = imageCache[attachment.id] ?: attachment.localBitmap
                if (cached != null) {
                    imageCache[attachment.id] = cached
                    image.setImageBitmap(cached)
                } else {
                    loadThumbnail(attachment.id, image)
                }
            } else {
                column.addView(fileCard(attachment, isUser))
            }
        }
        return column
    }

    /** Карточка файла в стиле Telegram: круглая иконка, имя, размер и тип. */
    private fun fileCard(attachment: PendingAttachment, isUser: Boolean): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(if (isUser) Color.argb(46, 255, 255, 255) else pal.chipBg)
            }
            layoutParams = LinearLayout.LayoutParams(
                dp(220),
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        }
        val iconBg = if (isUser) Color.argb(70, 255, 255, 255) else pal.accent
        val icon = TextView(this).apply {
            text = "📄"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(if (isUser) pal.onAccent else pal.onAccent)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(iconBg)
            }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        card.addView(icon)
        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(10) }
        }
        val nameColor = if (isUser) pal.onAccent else pal.textPrimary
        val subColor = if (isUser) Color.argb(200, 255, 255, 255) else pal.textSecondary
        meta.addView(textView(attachment.fileName.ifEmpty { "файл" }, 13f, nameColor, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val ext = attachment.fileName.substringAfterLast('.', "").uppercase().ifEmpty { "FILE" }
        meta.addView(textView("${fmtBytes(attachment.size)} · $ext", 11f, subColor).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        card.addView(meta)
        return card
    }

    private fun loadThumbnail(attachmentId: Long, target: ImageView) {
        imageCache[attachmentId]?.let { target.setImageBitmap(it); return }
        lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    GoloAiAccount.fetchAiAttachmentBytes(this@AiChatActivity, attachmentId)
                }
                val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                if (bitmap != null) {
                    imageCache[attachmentId] = bitmap
                    target.setImageBitmap(bitmap)
                }
            } catch (_: Throwable) {
                // миниатюра не критична — остаётся заглушка
            }
        }
    }

    private fun previewImage(attachmentId: Long) {
        val preview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            imageCache[attachmentId]?.let { setImageBitmap(it) }
        }
        AlertDialog.Builder(this)
            .setView(preview)
            .setPositiveButton("Закрыть", null)
            .show()
        lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    GoloAiAccount.fetchAiAttachmentBytes(this@AiChatActivity, attachmentId)
                }
                val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                if (bitmap != null) {
                    imageCache[attachmentId] = bitmap
                    preview.setImageBitmap(bitmap)
                }
            } catch (_: Throwable) {
                // диалог остаётся пустым, закрытие доступно
            }
        }
    }

    private fun rateMessage(messageId: Long, rating: Int, button: MaterialButton) {
        if (messageId <= 0) return
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { GoloAiAccount.postAiFeedback(this@AiChatActivity, messageId, rating) }
                button.text = if (rating == 1) "👍 учтено" else "👎 учтено"
                button.isEnabled = false
            } catch (e: Throwable) {
                Toast.makeText(this@AiChatActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ---- view helpers ----

    private fun roundIconButton(label: String, onClick: () -> Unit) = MaterialButton(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        cornerRadius = dp(999)
        backgroundTintList = ColorStateList.valueOf(pal.chipBg)
        setTextColor(pal.textPrimary)
        strokeColor = ColorStateList.valueOf(pal.cardStroke)
        strokeWidth = dp(1)
        insetTop = 0
        insetBottom = 0
        minWidth = 0
        minHeight = dp(46)
        setPadding(0, 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(6) }
        setOnClickListener { onClick() }
    }

    /** Круглая кнопка тулбара с векторной/анимированной SVG-иконкой. */
    private fun circleIconButton(iconRes: Int, desc: String, onClick: () -> Unit): ImageView {
        val view = ImageView(this).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9), dp(9), dp(9), dp(9))
            contentDescription = desc
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setOnClickListener { onClick() }
        }
        startVectorAnim(view)
        return view
    }

    /** Запускает бесконечную анимацию AnimatedVectorDrawable, если она есть. */
    private fun startVectorAnim(view: ImageView) {
        view.post {
            val drawable = view.drawable as? android.graphics.drawable.Animatable ?: return@post
            runCatching { drawable.start() }
        }
    }

    private fun rowButtonParams(withMargin: Boolean = true) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { if (withMargin) marginEnd = dp(6) }

    private fun divider() = View(this).apply {
        setBackgroundColor(pal.cardStroke)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun emptyHint(): TextView = textView(
        "Спросите что угодно: тарифы, оплата, настройка VPN и роутеров, статус площадки.\n" +
            "Можно прикрепить фото или файл — 📎 слева от поля ввода.",
        13f,
        pal.textSecondary
    ).apply {
        setPadding(0, dp(24), 0, dp(8))
        gravity = Gravity.CENTER
    }

    private fun emptyListHint(): TextView = textView(
        "Диалогов пока нет.\nНажмите круглую кнопку с иконкой чата справа внизу, чтобы начать первый разговор с ИИ-помощником.",
        13f,
        pal.textSecondary
    ).apply {
        setPadding(dp(10), dp(30), dp(10), dp(8))
        gravity = Gravity.CENTER
    }

    private fun scrollToEnd() {
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    companion object {
        const val EXTRA_PREFILL_MESSAGE = "prefill_message"
        private val AVATAR_COLORS = intArrayOf(
            0xFF3E8EDE.toInt(), 0xFF9C27B0.toInt(), 0xFF00897B.toInt(), 0xFFE53935.toInt(),
            0xFFF4511E.toInt(), 0xFF3949AB.toInt(), 0xFF43A047.toInt(), 0xFFFB8C00.toInt(),
        )
        private val LINK_REGEX = Regex("https?://[\\w./?=&%#~+-]+")
        private val EMOJI_GROUPS = listOf(
            "Смайлы" to listOf(
                "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣",
                "😊", "😇", "🙂", "🙃", "😉", "😍", "🥰", "😘",
                "😎", "🤓", "🧐", "😏", "😌", "😔", "😟", "😢",
                "😭", "😤", "😠", "🤯", "😳", "🥺", "😱", "🤔",
            ),
            "Жесты и руки" to listOf(
                "👍", "👎", "👌", "🤌", "✌️", "🤞", "🫰", "🤟",
                "🤙", "🖐", "👆", "👇", "", "👏", "🙌",
                "🤝", "🙏", "💪", "👀", "🫶", "❤️", "💔", "❣️",
            ),
            "Животные и природа" to listOf(
                "🐶", "🐱", "🦊", "🐻", "🐼", "🐨", "🦁", "🐯",
                "🐸", "🐵", "🦄", "🐝", "🦋", "🌸", "🌺", "🌻",
                "🌳", "🌴", "🍀", "🌈", "☀️", "🌙", "⭐", "⚡",
            ),
            "Еда и разное" to listOf(
                "🍎", "🍕", "🍔", "🌮", "🍣", "🍩", "🍪", "🎂",
                "☕", "🍵", "🥤", "⚽", "🏀", "🎮", "🎧", "🎵",
                "🚀", "✈️", "🏠", "💼", "💻", "📱", "💡", "✅",
            ),
        )
    }
}