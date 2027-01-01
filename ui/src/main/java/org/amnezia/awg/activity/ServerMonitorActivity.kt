package org.amnezia.awg.activity

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

/**
 * Мобильный аналог страницы /dashboard/server:
 * CPU, память, диск, сеть, load average и топ-процессы сервера.
 */
class ServerMonitorActivity : SiteBaseActivity() {

    private lateinit var container: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Server Monitor"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        setContentView(scroll)
        container = contentColumn()
        content.addView(container)
        load()
    }

    private fun load() {
        if (!hasSession()) return
        container.removeAllViews()
        container.addView(textView("Загрузка метрик сервера...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { GoloAiAccount.fetchServerMetrics(this@ServerMonitorActivity) }
                render(data)
            } catch (e: Throwable) {
                renderError(e.message ?: "неизвестная ошибка")
            }
        }
    }

    private fun render(data: JSONObject) {
        container.removeAllViews()

        val sample = data.optJSONObject("sample") ?: JSONObject()
        val cores = data.optInt("cores", 0)
        val uptimeSec = data.optLong("uptimeSec", 0L)
        val platform = data.optString("platform", "")
        val release = data.optString("release", "")
        val processes = data.optJSONArray("processes") ?: JSONArray()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            textView("Мониторинг сервера", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        headerRow.addView(smallButton("Обновить") { load() })
        container.addView(headerRow)

        val sysLine = listOf(platform, release).filter { it.isNotEmpty() }.joinToString(" · ")
        if (sysLine.isNotEmpty()) {
            container.addView(textView(sysLine, 12f, pal.textSecondary))
        }

        val cpu = sample.optDouble("cpu", 0.0)
        val memTotal = sample.optLong("memTotal", 0L)
        val memUsed = sample.optLong("memUsed", 0L)
        val diskTotal = sample.optLong("diskTotal", 0L)
        val diskUsed = sample.optLong("diskUsed", 0L)
        val memPct = pctOf(memUsed, memTotal)
        val diskPct = pctOf(diskUsed, diskTotal)

        val tiles = ArrayList<Triple<String, String, String?>>()
        tiles.add(Triple("CPU", "${fmt1(cpu)}%", "$cores ядер"))
        tiles.add(Triple("Память", fmtBytes(memUsed), "$memPct% из ${fmtBytes(memTotal)}"))
        tiles.add(Triple("Диск", fmtBytes(diskUsed), "$diskPct% из ${fmtBytes(diskTotal)}"))
        tiles.add(Triple("Аптайм", fmtDuration(uptimeSec), null))
        addGridTo(container, tiles)

        // CPU по ядрам
        val perCore = sample.optJSONArray("perCore")
        if (perCore != null && perCore.length() > 0) {
            container.addView(sectionTitle("CPU ПО ЯДРАМ"))
            for (i in 0 until perCore.length()) {
                val value = perCore.optDouble(i, 0.0)
                container.addView(coreRow(i + 1, value))
            }
        }

        // Нагрузка и сеть
        container.addView(sectionTitle("СИСТЕМА"))
        val load = sample.optJSONArray("load")
        if (load != null && load.length() >= 3) {
            container.addView(
                kvRow(
                    "Load average (1/5/15)",
                    "${fmt1(load.optDouble(0, 0.0))} / ${fmt1(load.optDouble(1, 0.0))} / ${fmt1(load.optDouble(2, 0.0))}"
                )
            )
        }
        container.addView(kvRow("Сеть ↓", "${fmtBytes(sample.optLong("netRx", 0L))}/с"))
        container.addView(kvRow("Сеть ↑", "${fmtBytes(sample.optLong("netTx", 0L))}/с"))
        container.addView(kvRow("Процессов", sample.optInt("procsRunning", 0).toString()))
        val temp = if (sample.isNull("temp")) null else sample.optDouble("temp", Double.NaN).let {
            if (it.isNaN()) null else it
        }
        if (temp != null) container.addView(kvRow("Температура", "${fmt1(temp)}°C"))
        val swapTotal = sample.optLong("swapTotal", 0L)
        if (swapTotal > 0) {
            container.addView(
                kvRow("Swap", "${fmtBytes(sample.optLong("swapUsed", 0L))} из ${fmtBytes(swapTotal)}")
            )
        }

        // Топ-процессы
        container.addView(sectionTitle("ТОП-ПРОЦЕССЫ"))
        if (processes.length() == 0) {
            container.addView(textView("Нет данных о процессах", 12f, pal.textSecondary))
        } else {
            for (i in 0 until processes.length()) {
                processes.optJSONObject(i)?.let { container.addView(processRow(it)) }
            }
        }
    }

    private fun coreRow(index: Int, value: Double): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val labelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        labelRow.addView(
            textView("Ядро $index", 12f, pal.textSecondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        labelRow.addView(textView("${fmt1(value)}%", 12f, pal.textPrimary, bold = true))
        column.addView(labelRow)
        column.addView(progressBar(value.toInt()))
        return column
    }

    private fun kvRow(label: String, value: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(
            textView(label, 13f, pal.textSecondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(textView(value, 13f, pal.textPrimary, bold = true))
        return row
    }

    private fun processRow(proc: JSONObject): View {
        val name = proc.optString("name").ifEmpty { "unknown" }
        val pid = proc.optInt("pid", 0)
        val cpu = proc.optDouble("cpu", 0.0)
        val mem = proc.optDouble("mem", 0.0)
        val rss = proc.optLong("rss", 0L)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(textView(name, 13f, pal.textPrimary, bold = true))
        column.addView(
            textView("pid $pid · CPU ${fmt1(cpu)}% · RAM ${fmt1(mem)}% · ${fmtBytes(rss)}", 11f, pal.textSecondary)
        )
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            badge(
                if (cpu >= 50) "нагрузка" else if (cpu >= 10) "активен" else "фон",
                if (cpu >= 50) pal.disabledBg else pal.chipBg,
                if (cpu >= 50) pal.disabledText else pal.textSecondary
            )
        )
        return row
    }

    private fun renderError(message: String) {
        container.removeAllViews()
        renderAdminError(container, "Мониторинг сервера", message) { load() }
    }

    private fun pctOf(used: Long, total: Long): Int =
        if (total > 0) Math.round(used * 100.0 / total).toInt() else 0

    private fun fmt1(value: Double): String {
        val rounded = Math.round(value * 10) / 10.0
        return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
    }
}