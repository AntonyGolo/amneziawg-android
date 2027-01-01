package org.amnezia.awg.activity

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.ContactsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Контакты как в Telegram: список из телефонной книги с разрешением.
 * Тап по контакту открывает поддержку GOLOAi с предзаполненным сообщением про этот контакт.
 */
class ContactsActivity : SiteBaseActivity() {

    private lateinit var listColumn: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Контакты"
        if (!requireLogin()) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(headerCard("Контакты", "Список из телефонной книги · тап — написать в поддержку"))

        val scroll = ScrollView(this)
        listColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        scroll.addView(listColumn)
        root.addView(scroll, LinearLayout.LayoutParams(0, 0, 1f).apply {
            weight = 1f
        })

        setContentView(root)

        if (hasContactsPermission()) {
            loadContacts()
        } else {
            requestContactsPermission()
        }
    }

    private fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun requestContactsPermission() {
        listColumn.removeAllViews()
        listColumn.addView(
            emptyHint("Нужен доступ к контактам, чтобы показать список.\nНажмите «Разрешить».")
        )
        val button = primaryButton(0, "Разрешить доступ к контактам") {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_CONTACTS),
                REQ_CONTACTS
            )
        }
        listColumn.addView(button)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CONTACTS) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                loadContacts()
            } else {
                Toast.makeText(this, "Доступ к контактам не получен", Toast.LENGTH_LONG).show()
                listColumn.removeAllViews()
                listColumn.addView(emptyHint("Без доступа к контактам список недоступен."))
            }
        }
    }

    private fun loadContacts() {
        listColumn.removeAllViews()
        listColumn.addView(emptyHint("Загрузка…"))
        lifecycleScope.launch {
            val contacts = withContext(Dispatchers.IO) { readContacts() }
            listColumn.removeAllViews()
            if (contacts.isEmpty()) {
                listColumn.addView(emptyHint("В телефонной книге нет контактов."))
                return@launch
            }
            for (contact in contacts) {
                val row = contactRow(contact)
                listColumn.addView(row)
                animateIn(row)
            }
        }
    }

    private data class Contact(val name: String, val phone: String)

    private fun readContacts(): List<Contact> {
        val result = mutableListOf<Contact>()
        val cursor = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null, null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
        )
        cursor?.use {
            val nameIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val phoneIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val seen = HashSet<String>()
            while (it.moveToNext()) {
                val name = it.getString(nameIdx).orEmpty().ifEmpty { "Без имени" }
                val phone = it.getString(phoneIdx).orEmpty()
                val key = "$name|$phone"
                if (seen.add(key)) result.add(Contact(name, phone))
            }
        }
        return result
    }

    private fun contactRow(contact: Contact): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            background = cardLayout().background
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val avatar = TextView(this).apply {
            text = contact.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AVATAR_COLORS[(contact.name.hashCode() and 0x7fffffff) % AVATAR_COLORS.size])
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        row.addView(avatar)
        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12) }
        }
        meta.addView(textView(contact.name, 15f, pal.textPrimary, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (contact.phone.isNotEmpty()) {
            meta.addView(textView(contact.phone, 13f, pal.textSecondary).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        row.addView(meta)
        row.setOnClickListener { openSupportFor(contact) }
        return row
    }

    private fun openSupportFor(contact: Contact) {
        val message = if (contact.phone.isNotEmpty()) {
            "Помогите с настройкой для контакта ${contact.name} (${contact.phone})"
        } else {
            "Помогите с настройкой для контакта ${contact.name}"
        }
        val intent = Intent(this, AiChatActivity::class.java).apply {
            putExtra(AiChatActivity.EXTRA_PREFILL_MESSAGE, message)
        }
        startActivity(intent)
    }

    private fun emptyHint(text: String) = textView(text, 13f, pal.textSecondary).apply {
        setPadding(0, dp(20), 0, dp(8))
        gravity = Gravity.CENTER
    }

    companion object {
        const val EXTRA_PREFILL_MESSAGE = "prefill_message"
        private const val REQ_CONTACTS = 101
        private val AVATAR_COLORS = intArrayOf(
            0xFF3E8EDE.toInt(), 0xFF9C27B0.toInt(), 0xFF00897B.toInt(), 0xFFE53935.toInt(),
            0xFFF4511E.toInt(), 0xFF3949AB.toInt(), 0xFF43A047.toInt(), 0xFFFB8C00.toInt(),
        )
    }
}