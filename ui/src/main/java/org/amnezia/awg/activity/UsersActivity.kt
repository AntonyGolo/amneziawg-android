package org.amnezia.awg.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.util.GoloAiAccount
import org.json.JSONArray
import org.json.JSONObject

class UsersActivity : SiteBaseActivity() {

    private lateinit var usersContainer: LinearLayout
    private var usersData: JSONArray? = null
    private var permissionsSchema: JSONObject? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Users"
        if (!requireLogin()) return
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        setContentView(scroll)
        usersContainer = contentColumn()
        content.addView(usersContainer)
        loadUsers()
    }

    private fun loadUsers() {
        usersContainer.removeAllViews()
        usersContainer.addView(textView("Загрузка пользователей...", 13f, pal.textSecondary))
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val users = GoloAiAccount.fetchUsers(this@UsersActivity)
                    val schema = runCatching { GoloAiAccount.fetchPermissionsSchema(this@UsersActivity) }.getOrNull()
                    users to schema
                }
                usersData = result.first
                permissionsSchema = result.second
                renderUsers()
            } catch (e: Throwable) {
                renderAdminError(usersContainer, "Пользователи", e.message ?: "неизвестная ошибка") { loadUsers() }
            }
        }
    }

    private fun renderUsers() {
        val users = usersData ?: return
        usersContainer.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            textView("Пользователи (${users.length()})", 17f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Создать") { showCreateUserDialog() })
        header.addView(smallButton("Обновить") { loadUsers() })
        usersContainer.addView(header)
        usersContainer.addView(textView("Аккаунты, роли, права и 2FA", 12f, pal.textSecondary))
        for (i in 0 until users.length()) {
            val user = users.optJSONObject(i) ?: continue
            usersContainer.addView(userCard(user))
        }
    }

    private fun userCard(user: JSONObject): View {
        val id = user.optString("id")
        val username = user.optString("username")
        val role = user.optString("role", "user")
        val perms = user.optJSONArray("permissions") ?: JSONArray()
        val banned = user.optBoolean("banned", false)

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
            textView(username, 14f, pal.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        titleRow.addView(
            badge(
                if (role == "admin") "Админ" else "Пользователь",
                if (role == "admin") pal.accent else pal.badgeBg,
                if (role == "admin") pal.onAccent else pal.badgeText
            )
        )
        if (banned) {
            titleRow.addView(
                badge("Заблокирован", pal.disabledBg, pal.disabledText),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
            )
        }
        box.addView(titleRow)
        box.addView(textView(user.optString("email").ifEmpty { "—" }, 11f, pal.textSecondary))
        box.addView(textView("Создан: ${formatDateTime(user.optString("createdAt"))} · Вход: ${formatDateTime(user.optString("lastLogin"))}", 11f, pal.textSecondary))
        box.addView(textView("Права: ${perms.length()}", 11f, pal.textSecondary))
        val sub = user.optJSONObject("subscription")
        if (sub != null) {
            val days = if (sub.isNull("daysRemaining")) null else sub.optInt("daysRemaining")
            val label = sub.optString("statusLabel").ifEmpty { sub.optString("status") }
            box.addView(textView("Подписка: $label${if (days != null) " · осталось $days дн." else ""}", 11f, pal.textSecondary))
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        row1.addView(
            actionButton(if (role == "admin") "Сделать user" else "Сделать админом") {
                runAdminAction({ loadUsers() }) {
                    GoloAiAccount.updateUser(this, id, JSONObject().put("role", if (role == "admin") "user" else "admin"))
                }
            },
            actionParams(true)
        )
        row1.addView(actionButton("Права") { showPermissionsDialog(user) }, actionParams(true))
        row1.addView(actionButton("Пароль") { showResetPasswordDialog(user) }, actionParams(false))

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        row2.addView(actionButton("Секрет") { showUserSecretDialog(user) }, actionParams(true))
        row2.addView(actionButton("Удалить") { confirmDeleteUser(user) }, actionParams(true))
        row2.addView(View(this), actionParams(false))

        box.addView(row1)
        box.addView(row2)
        return box
    }

    private fun showPermissionsDialog(user: JSONObject) {
        val current = HashSet<String>()
        val arr = user.optJSONArray("permissions") ?: JSONArray()
        for (i in 0 until arr.length()) current.add(arr.optString(i))

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val checks = LinkedHashMap<String, CheckBox>()
        fun addPermission(key: String, label: String) {
            val check = CheckBox(this).apply {
                text = label.ifEmpty { key }
                textSize = 13f
                setTextColor(pal.textPrimary)
                isChecked = current.contains(key)
                buttonTintList = ColorStateList.valueOf(pal.accent)
            }
            checks[key] = check
            list.addView(check)
        }
        val groups = permissionsSchema?.optJSONArray("groups")
        if (groups != null) {
            for (gi in 0 until groups.length()) {
                val group = groups.optJSONObject(gi) ?: continue
                list.addView(
                    textView(group.optString("label"), 12f, pal.textSecondary, bold = true).apply {
                        setPadding(0, dp(8), 0, dp(2))
                    }
                )
                val perms = group.optJSONArray("permissions") ?: continue
                for (pi in 0 until perms.length()) {
                    val perm = perms.optJSONObject(pi) ?: continue
                    addPermission(perm.optString("key"), perm.optString("label"))
                }
            }
        } else {
            val all = permissionsSchema?.optJSONArray("permissions") ?: JSONArray()
            for (i in 0 until all.length()) {
                val key = all.optString(i)
                addPermission(key, key)
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        AlertDialog.Builder(this)
            .setTitle("Права: ${user.optString("username")}")
            .setView(scroll)
            .setPositiveButton("Сохранить") { _, _ ->
                val selected = checks.filterValues { it.isChecked }.keys.toList()
                runAdminAction({ loadUsers() }) {
                    GoloAiAccount.updateUserPermissions(this, user.optString("id"), selected)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showResetPasswordDialog(user: JSONObject) {
        val input = EditText(this).apply {
            hint = "Новый пароль (мин. 8 символов)"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Сброс пароля: ${user.optString("username")}")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val password = input.text.toString()
                if (password.length < 8) {
                    Toast.makeText(this, "Пароль должен быть не короче 8 символов", Toast.LENGTH_LONG).show()
                } else {
                    runAdminAction({ loadUsers() }) {
                        GoloAiAccount.resetUserPassword(this, user.optString("id"), password)
                    }
                    Toast.makeText(this, "Пароль обновлён", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showUserSecretDialog(user: JSONObject) {
        val id = user.optString("id")
        lifecycleScope.launch {
            try {
                val secret = withContext(Dispatchers.IO) { GoloAiAccount.getUserSecret(this@UsersActivity, id) }
                showSecretDialog(user, id, secret)
            } catch (e: Throwable) {
                Toast.makeText(this@UsersActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showSecretDialog(user: JSONObject, id: String, secret: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        box.addView(textView(secret.ifEmpty { "—" }, 12f, pal.textPrimary).apply { typeface = Typeface.MONOSPACE })
        AlertDialog.Builder(this)
            .setTitle("Device secret: ${user.optString("username")}")
            .setView(box)
            .setPositiveButton("Копировать") { _, _ ->
                val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                manager.setPrimaryClip(ClipData.newPlainText("device-secret", secret))
                Toast.makeText(this, "Секрет скопирован", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Перегенерировать") { _, _ ->
                lifecycleScope.launch {
                    try {
                        val fresh = withContext(Dispatchers.IO) { GoloAiAccount.regenerateUserSecret(this@UsersActivity, id) }
                        showSecretDialog(user, id, fresh)
                    } catch (e: Throwable) {
                        Toast.makeText(this@UsersActivity, e.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun showCreateUserDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val usernameField = EditText(this).apply {
            hint = "Логин"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val emailField = EditText(this).apply {
            hint = "Email"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val passwordField = EditText(this).apply {
            hint = "Пароль (мин. 8 символов)"
            setSingleLine(true)
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val daysField = EditText(this).apply {
            hint = "Срок действия, дней (необязательно)"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(pal.textPrimary)
            setHintTextColor(pal.textSecondary)
        }
        val adminCheck = CheckBox(this).apply {
            text = "Администратор"
            textSize = 13f
            setTextColor(pal.textPrimary)
            buttonTintList = ColorStateList.valueOf(pal.accent)
        }
        listOf(usernameField, emailField, passwordField, daysField, adminCheck).forEach { box.addView(it) }
        AlertDialog.Builder(this)
            .setTitle("Новый пользователь")
            .setView(box)
            .setPositiveButton("Создать") { _, _ ->
                val username = usernameField.text.toString().trim()
                val email = emailField.text.toString().trim()
                val password = passwordField.text.toString()
                val days = daysField.text.toString().trim().toIntOrNull()
                val role = if (adminCheck.isChecked) "admin" else "user"
                if (username.length < 3 || email.isEmpty() || password.length < 8) {
                    Toast.makeText(this, "Проверьте поля: логин ≥ 3, email, пароль ≥ 8", Toast.LENGTH_LONG).show()
                } else {
                    runAdminAction({ loadUsers() }) {
                        GoloAiAccount.createUser(this, username, email, password, role, null, days)
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmDeleteUser(user: JSONObject) {
        AlertDialog.Builder(this)
            .setTitle("Удалить пользователя?")
            .setMessage("${user.optString("username")} и все его данные будут удалены.")
            .setPositiveButton("Удалить") { _, _ ->
                runAdminAction({ loadUsers() }) {
                    GoloAiAccount.deleteUser(this, user.optString("id"))
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
