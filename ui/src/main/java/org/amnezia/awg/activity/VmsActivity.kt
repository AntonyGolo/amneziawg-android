package org.amnezia.awg.activity

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

class VmsActivity : SiteBaseActivity() {

    private lateinit var camerasContainer: LinearLayout
    private lateinit var eventsContainer: LinearLayout
    private lateinit var recordingsContainer: LinearLayout
    private lateinit var storageContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Видеонаблюдение"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        content.addView(headerCard("Видеонаблюдение", "Камеры, события, записи и хранилище"))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Обзор", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Обновить") { loadVms() })
        content.addView(header)

        camerasContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        eventsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recordingsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        storageContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(camerasContainer)
        content.addView(eventsContainer)
        content.addView(recordingsContainer)
        content.addView(storageContainer)
        setContentView(scroll)
        loadVms()
    }

    private fun loadVms() {
        camerasContainer.removeAllViews()
        camerasContainer.addView(sectionTitle("КАМЕРЫ"))
        camerasContainer.addView(textView("Загрузка...", 12f, pal.textSecondary))
        eventsContainer.removeAllViews()
        recordingsContainer.removeAllViews()
        storageContainer.removeAllViews()

        lifecycleScope.launch {
            val cameras = runCatching { withContext(Dispatchers.IO) { GoloAiAccount.fetchVmsCameras(this@VmsActivity) } }
            val events = runCatching { withContext(Dispatchers.IO) { GoloAiAccount.fetchVmsEvents(this@VmsActivity, 50) } }
            val recordings = runCatching { withContext(Dispatchers.IO) { GoloAiAccount.fetchVmsRecordings(this@VmsActivity, null, 20) } }
            val storage = runCatching { withContext(Dispatchers.IO) { GoloAiAccount.fetchVmsStorageStats(this@VmsActivity) } }

            renderCameras(cameras)
            renderEvents(events)
            renderRecordings(recordings)
            renderStorage(storage)
        }
    }

    private fun renderCameras(result: Result<JSONArray>) {
        camerasContainer.removeAllViews()
        camerasContainer.addView(sectionTitle("КАМЕРЫ"))
        result.onSuccess { cameras ->
            if (cameras.length() == 0) {
                camerasContainer.addView(textView("Камер нет", 12f, pal.textSecondary))
                return
            }
            for (i in 0 until cameras.length()) {
                val camera = cameras.optJSONObject(i) ?: continue
                camerasContainer.addView(cameraCard(camera))
            }
        }.onFailure { error ->
            renderAdminError(camerasContainer, "Камеры", error.message ?: "неизвестная ошибка") { loadVms() }
        }
    }

    private fun cameraCard(camera: JSONObject): View {
        val id = camera.optString("id")
        val status = camera.optString("status", "offline")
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
            textView(camera.optString("name").ifEmpty { "Камера $id" }, 14f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val (bg, fg) = when (status) {
            "online" -> pal.enabledBg to pal.enabledText
            "error" -> pal.badgeBg to pal.badgeText
            else -> pal.disabledBg to pal.disabledText
        }
        titleRow.addView(badge(status, bg, fg))
        box.addView(titleRow)

        box.addView(textView("RTSP: ${camera.optString("rtspUrl").ifEmpty { "—" }}", 11f, pal.textSecondary))
        box.addView(
            textView(
                "Запись: ${camera.optString("recordMode")} · хранение: ${camera.optInt("retentionDays")} дн.",
                11f,
                pal.textSecondary
            )
        )
        val lastSeen = camera.optString("lastSeenAt")
        if (lastSeen.isNotEmpty()) box.addView(textView("Последняя активность: ${formatDateTime(lastSeen)}", 11f, pal.textSecondary))
        val lastError = camera.optString("lastError")
        if (lastError.isNotEmpty()) box.addView(textView("Ошибка: $lastError", 11f, pal.textSecondary))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        row.addView(
            actionButton("Проверить") {
                lifecycleScope.launch {
                    try {
                        val probe = withContext(Dispatchers.IO) { GoloAiAccount.testVmsCamera(this@VmsActivity, id) }
                        val ok = probe.optBoolean("ok")
                        val error = probe.optString("error")
                        Toast.makeText(
                            this@VmsActivity,
                            if (ok) "Камера доступна" else "Ошибка: ${error.ifEmpty { "неизвестно" }}",
                            Toast.LENGTH_LONG
                        ).show()
                    } catch (e: Throwable) {
                        Toast.makeText(this@VmsActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                    }
                }
            },
            actionParams(true)
        )
        row.addView(
            actionButton("Удалить") {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Удалить камеру?")
                    .setMessage("${camera.optString("name").ifEmpty { id }} будет удалена.")
                    .setPositiveButton("Удалить") { _, _ ->
                        runAdminAction({ loadVms() }) { GoloAiAccount.deleteVmsCamera(this, id) }
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            },
            actionParams(true)
        )
        row.addView(View(this), actionParams(false))
        box.addView(row)
        return box
    }

    private fun renderEvents(result: Result<JSONArray>) {
        eventsContainer.removeAllViews()
        eventsContainer.addView(sectionTitle("СОБЫТИЯ"))
        result.onSuccess { events ->
            if (events.length() == 0) {
                eventsContainer.addView(textView("Событий нет", 12f, pal.textSecondary))
                return
            }
            for (i in 0 until events.length()) {
                val event = events.optJSONObject(i) ?: continue
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(10).toFloat()
                        setColor(pal.chipBg)
                        setStroke(dp(1), pal.cardStroke)
                    }
                }
                val head = listOf(
                    event.optString("type").ifEmpty { "event" },
                    event.optString("cameraName").ifEmpty { event.optString("cameraId") },
                    formatDateTime(event.optString("timestamp"))
                ).filter { it.isNotEmpty() }.joinToString(" · ")
                box.addView(textView(head, 12f, pal.textPrimary, bold = true))
                val payload = event.opt("payload")
                if (payload != null && payload != JSONObject.NULL) {
                    val text = payload.toString()
                    if (text.isNotEmpty() && text != "{}") box.addView(textView(text.take(200), 11f, pal.textSecondary))
                }
                eventsContainer.addView(box)
            }
        }.onFailure { error ->
            eventsContainer.addView(textView("Не удалось загрузить события: ${error.message ?: "ошибка"}", 12f, pal.textSecondary))
        }
    }

    private fun renderRecordings(result: Result<JSONArray>) {
        recordingsContainer.removeAllViews()
        recordingsContainer.addView(sectionTitle("ЗАПИСИ"))
        result.onSuccess { recordings ->
            if (recordings.length() == 0) {
                recordingsContainer.addView(textView("Записей нет", 12f, pal.textSecondary))
                return
            }
            for (i in 0 until recordings.length()) {
                val recording = recordings.optJSONObject(i) ?: continue
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(10).toFloat()
                        setColor(pal.chipBg)
                        setStroke(dp(1), pal.cardStroke)
                    }
                }
                box.addView(
                    textView(
                        recording.optString("cameraName").ifEmpty { recording.optString("cameraId") },
                        12f,
                        pal.textPrimary,
                        bold = true
                    )
                )
                box.addView(
                    textView(
                        "${formatDateTime(recording.optString("startAt"))} – ${formatDateTime(recording.optString("endAt"))} · ${fmtBytes(recording.optLong("size", 0L))}",
                        11f,
                        pal.textSecondary
                    )
                )
                val url = recording.optString("url")
                if (url.isNotEmpty()) box.addView(textView(url.take(200), 11f, pal.textSecondary))
                recordingsContainer.addView(box)
            }
        }.onFailure { error ->
            recordingsContainer.addView(textView("Не удалось загрузить записи: ${error.message ?: "ошибка"}", 12f, pal.textSecondary))
        }
    }

    private fun renderStorage(result: Result<JSONObject>) {
        storageContainer.removeAllViews()
        storageContainer.addView(sectionTitle("ХРАНИЛИЩЕ"))
        result.onSuccess { stats ->
            val providers = stats.optJSONArray("providers") ?: JSONArray()
            if (providers.length() == 0) {
                storageContainer.addView(textView("Провайдеров нет", 12f, pal.textSecondary))
            } else {
                for (i in 0 until providers.length()) {
                    val provider = providers.optJSONObject(i) ?: continue
                    val box = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(6) }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(10).toFloat()
                            setColor(pal.chipBg)
                            setStroke(dp(1), pal.cardStroke)
                        }
                    }
                    box.addView(
                        textView(
                            "${provider.optString("provider")} · файлов: ${provider.optInt("count")} · ${fmtBytes(provider.optLong("bytes", 0L))}",
                            12f,
                            pal.textPrimary,
                            bold = true
                        )
                    )
                    val oldest = provider.optString("oldest")
                    val newest = provider.optString("newest")
                    if (oldest.isNotEmpty() || newest.isNotEmpty()) {
                        box.addView(
                            textView(
                                "Старейший: ${formatDateTime(oldest)} · новейший: ${formatDateTime(newest)}",
                                11f,
                                pal.textSecondary
                            )
                        )
                    }
                    storageContainer.addView(box)
                }
            }
            storageContainer.addView(
                textView("Ошибок загрузки за час: ${stats.optInt("uploadErrorsLastHour")}", 12f, pal.textSecondary)
                    .apply { setPadding(0, dp(6), 0, 0) }
            )
            val testButton = secondaryButton(View.generateViewId(), "Проверить хранилище") {
                lifecycleScope.launch {
                    try {
                        val test = withContext(Dispatchers.IO) { GoloAiAccount.testVmsStorage(this@VmsActivity) }
                        val ok = test.optBoolean("ok")
                        val backend = test.optString("backend")
                        val bot = test.optJSONObject("bot")
                        val botName = bot?.optString("username") ?: bot?.optString("name") ?: ""
                        val message = if (ok) {
                            "Хранилище доступно ($backend${if (botName.isNotEmpty()) ", бот: $botName" else ""})"
                        } else {
                            "Хранилище недоступно${if (backend.isNotEmpty()) " ($backend)" else ""}"
                        }
                        Toast.makeText(this@VmsActivity, message, Toast.LENGTH_LONG).show()
                    } catch (e: Throwable) {
                        Toast.makeText(this@VmsActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                    }
                }
            }
            storageContainer.addView(testButton)
        }.onFailure { error ->
            storageContainer.addView(textView("Не удалось загрузить хранилище: ${error.message ?: "ошибка"}", 12f, pal.textSecondary))
        }
    }
}
