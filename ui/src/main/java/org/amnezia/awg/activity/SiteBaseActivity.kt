package org.amnezia.awg.activity

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.util.GoloAiAccount
import org.amnezia.awg.util.GoloAiPalette
import org.amnezia.awg.util.GoloAiTheme
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Common base for all site pages: GOLOAi palette, shared view builders and the
 * overflow menu (three dots) that navigates between the site sections.
 */
abstract class SiteBaseActivity : AppCompatActivity() {

    protected val pal: GoloAiPalette by lazy { GoloAiTheme.palette(this) }
    protected var animateIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    protected fun hasSession(): Boolean = !GoloAiAccount.getToken(this).isNullOrEmpty()

    // ---- overflow menu ----

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (!hasSession()) return false
        menu.add(Menu.NONE, MENU_MAIN, 0, "Main")
        if (GoloAiAccount.hasPermission(this, "dashboard:view")) menu.add(Menu.NONE, MENU_DASHBOARD, 1, "Dashboard")
        if (GoloAiAccount.hasPermission(this, "device:view")) menu.add(Menu.NONE, MENU_DEVICES, 2, "Devices")
        if (GoloAiAccount.hasPermission(this, "users:manage")) menu.add(Menu.NONE, MENU_USERS, 3, "Users")
        if (GoloAiAccount.hasPermission(this, "builder:access")) menu.add(Menu.NONE, MENU_BUILDER, 4, "Builder")
        if (GoloAiAccount.hasPermission(this, "settings:view")) menu.add(Menu.NONE, MENU_SETTINGS, 5, "Settings")
        if (GoloAiAccount.hasPermission(this, "logs:view")) menu.add(Menu.NONE, MENU_LOGS, 6, "Logs")
        if (GoloAiAccount.hasPermission(this, "vpn:access") || GoloAiAccount.hasPermission(this, "vpn:keys")) {
            menu.add(Menu.NONE, MENU_VPN, 7, "VPN Panel")
        }
        menu.add(Menu.NONE, MENU_ROUTERS, 10, "Роутеры")
        if (GoloAiAccount.hasPermission(this, "vms:access")) menu.add(Menu.NONE, MENU_VMS, 8, "Видеонаблюдение")
        if (GoloAiAccount.hasPermission(this, "payments:manage")) menu.add(Menu.NONE, MENU_PAYMENTS, 9, "Payments")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            MENU_MAIN -> {
                navigate(MainActivity::class.java)
                true
            }
            MENU_DASHBOARD -> {
                navigate(DashboardActivity::class.java)
                true
            }
            MENU_DEVICES -> {
                navigate(DevicesActivity::class.java)
                true
            }
            MENU_USERS -> {
                navigate(UsersActivity::class.java)
                true
            }
            MENU_BUILDER -> {
                navigate(BuilderActivity::class.java)
                true
            }
            MENU_SETTINGS -> {
                navigate(SiteSettingsActivity::class.java)
                true
            }
            MENU_LOGS -> {
                navigate(LogsActivity::class.java)
                true
            }
            MENU_VPN -> {
                navigate(VpnPanelActivity::class.java)
                true
            }
            MENU_ROUTERS -> {
                navigate(RoutersActivity::class.java)
                true
            }
            MENU_VMS -> {
                navigate(VmsActivity::class.java)
                true
            }
            MENU_PAYMENTS -> {
                navigate(PaymentsActivity::class.java)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun navigate(target: Class<*>) {
        if (target.isInstance(this)) return
        startActivity(Intent(this, target))
    }

    protected fun requireLogin(): Boolean {
        if (hasSession()) return true
        Toast.makeText(this, "Сначала войдите в аккаунт", Toast.LENGTH_SHORT).show()
        startActivity(Intent(this, AccountActivity::class.java))
        finish()
        return false
    }

    // ---- shared layout helpers ----

    protected fun pageScroll(): ScrollView {
        animateIndex = 0
        val scroll = ScrollView(this).apply { setBackgroundColor(pal.bg) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(28))
            setBackgroundColor(pal.bg)
        }
        scroll.addView(content)
        return scroll
    }

    protected fun contentColumn(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    protected fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    protected fun textView(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    protected fun sectionTitle(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        letterSpacing = 0.08f
        setTextColor(pal.textSecondary)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(8))
    }

    protected fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        isSingleLine = true
        textSize = 15f
        setTextColor(pal.textPrimary)
        setHintTextColor(pal.textSecondary)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(pal.chipBg)
            setStroke(dp(1), pal.cardStroke)
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
    }

    protected fun cardLayout() = LinearLayout(this).apply {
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

    protected fun pill(bg: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(999).toFloat()
        setColor(bg)
    }

    protected fun badge(text: String, bg: Int, fg: Int) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(fg)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = pill(bg)
    }

    protected fun primaryButton(id: Int, label: String, onClick: () -> Unit) = MaterialButton(this).apply {
        this.id = id
        text = label
        isAllCaps = false
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(pal.accent)
        setTextColor(pal.onAccent)
        insetTop = 0
        insetBottom = 0
        minHeight = dp(48)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    protected fun secondaryButton(id: Int, label: String, onClick: () -> Unit) = MaterialButton(this).apply {
        this.id = id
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
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    protected fun smallButton(label: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(12)
            backgroundTintList = ColorStateList.valueOf(pal.chipBg)
            setTextColor(pal.textPrimary)
            strokeColor = ColorStateList.valueOf(pal.cardStroke)
            strokeWidth = dp(1)
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minHeight = dp(34)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { onClick() }
        }

    protected fun actionParams(withMargin: Boolean): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            if (withMargin) marginEnd = dp(6)
        }

    protected fun actionButton(label: String, onClick: () -> Unit): MaterialButton =
        smallButton(label, onClick).apply {
            textSize = 11f
            setPadding(dp(4), 0, dp(4), 0)
            minHeight = dp(32)
        }

    protected fun animateIn(view: View) {
        view.alpha = 0f
        view.translationY = dp(16).toFloat()
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay((animateIndex++ * 55L).coerceAtMost(420L))
            .setDuration(300L)
            .start()
    }

    protected fun headerCard(title: String, subtitle: String, iconRes: Int = R.drawable.ic_account_animated): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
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
        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(14) }
        }
        (icon.drawable as? Animatable)?.start()
        header.addView(icon)

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(textView(title, 21f, pal.onHeader, bold = true))
        column.addView(textView(subtitle, 13f, pal.onHeaderSoft))
        header.addView(column)
        return header
    }

    protected fun progressBar(pct: Int): ProgressBar =
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = pct
            progressTintList = ColorStateList.valueOf(pal.enabledText)
            progressBackgroundTintList = ColorStateList.valueOf(pal.cardStroke)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(8)
            ).apply { topMargin = dp(6) }
        }

    protected fun statTile(tile: Triple<String, String, String?>): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(pal.chipBg)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        box.addView(textView(tile.first, 11f, pal.textSecondary))
        box.addView(textView(tile.second, 20f, pal.textPrimary, bold = true))
        tile.third?.let { box.addView(textView(it, 11f, pal.textSecondary)) }
        return box
    }

    protected fun metricTile(label: String, value: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(pal.card)
                setStroke(dp(1), pal.cardStroke)
            }
        }
        box.addView(textView(label, 10f, pal.textSecondary))
        box.addView(textView(value, 13f, pal.textPrimary, bold = true))
        return box
    }

    protected fun addGridTo(container: LinearLayout, tiles: List<Triple<String, String, String?>>) {
        for (i in tiles.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            row.addView(
                statTile(tiles[i]),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            )
            if (i + 1 < tiles.size) {
                row.addView(statTile(tiles[i + 1]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            } else {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            container.addView(row)
        }
    }

    protected fun renderAdminError(container: LinearLayout, title: String, message: String, retry: () -> Unit) {
        container.removeAllViews()
        container.addView(textView(title, 17f, pal.textPrimary, bold = true))
        container.addView(textView("Не удалось загрузить раздел", 13f, pal.textSecondary))
        container.addView(textView(message, 12f, pal.textSecondary))
        container.addView(secondaryButton(View.generateViewId(), "Повторить") { retry() })
    }

    protected fun runAdminAction(reload: () -> Unit, action: () -> JSONObject) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                reload()
            } catch (e: Throwable) {
                Toast.makeText(this@SiteBaseActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    protected fun parseTime(value: String?): Long {
        if (value.isNullOrEmpty()) return 0L
        val numeric = value.toLongOrNull()
        if (numeric != null) return if (numeric < 1_000_000_000_000L) numeric * 1000L else numeric
        for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US)
                    .apply { timeZone = TimeZone.getTimeZone("UTC") }
                    .parse(value)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return 0L
    }

    protected fun formatDateTime(iso: String?): String {
        val millis = parseTime(iso)
        if (millis <= 0) return "—"
        return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(Date(millis))
    }

    protected fun ageText(millis: Long): String {
        if (millis <= 0) return "—"
        val diff = Math.max(0L, System.currentTimeMillis() - millis)
        val minutes = diff / 60000
        return when {
            minutes < 1 -> "только что"
            minutes < 60 -> "${minutes}м назад"
            minutes < 1440 -> "${minutes / 60}ч назад"
            else -> "${minutes / 1440}д назад"
        }
    }

    protected fun fmtBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val exp = Math.min((Math.log(bytes.toDouble()) / Math.log(1024.0)).toInt(), units.size - 1)
        val value = bytes / Math.pow(1024.0, exp.toDouble())
        val text = if (value >= 10 || exp == 0) Math.round(value * 10) / 10.0 else Math.round(value * 100) / 100.0
        return "$text ${units[exp]}"
    }

    protected fun fmtDuration(seconds: Long): String {
        if (seconds <= 0) return "0м"
        val days = seconds / 86400
        val hours = (seconds % 86400) / 3600
        val minutes = (seconds % 3600) / 60
        return when {
            days > 0 -> "${days}д ${hours}ч"
            hours > 0 -> "${hours}ч ${minutes}м"
            else -> "${minutes}м"
        }
    }

    companion object {
        const val MENU_MAIN = 2001
        const val MENU_DASHBOARD = 2002
        const val MENU_DEVICES = 2003
        const val MENU_USERS = 2004
        const val MENU_BUILDER = 2005
        const val MENU_SETTINGS = 2006
        const val MENU_LOGS = 2007
        const val MENU_VPN = 2008
        const val MENU_VMS = 2009
        const val MENU_PAYMENTS = 2010
        const val MENU_ROUTERS = 2011
    }
}
