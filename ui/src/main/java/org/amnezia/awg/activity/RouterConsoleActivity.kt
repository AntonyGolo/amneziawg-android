package org.amnezia.awg.activity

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.router.RouterProfileStore
import org.amnezia.awg.router.SshTransport
import org.amnezia.awg.router.core.SecretMask

/** Простая SSH-консоль к роутеру (удобно, когда роутер доступен только по туннелю). */
class RouterConsoleActivity : SiteBaseActivity() {

    private var profileId: String = ""
    private lateinit var commandField: EditText
    private lateinit var outputText: TextView
    private lateinit var runButton: View
    private val history = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profileId = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        val profile = RouterProfileStore.find(this, profileId)
        if (profile == null) {
            Toast.makeText(this, "Профиль роутера не найден", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        title = "SSH: ${profile.name.ifEmpty { profile.host }}"
        setContentView(buildContent(profile.host, profile.port, profile.username))
    }

    private fun buildContent(host: String, port: Int, user: String): View {
        val scroll = pageScroll()
        val content = scroll.getChildAt(0) as LinearLayout
        content.addView(headerCard("SSH-консоль", "$user@$host:$port"))
        content.addView(textView(
            "Команды выполняются на роутере от вашего имени. Будьте осторожны: изменения конфигурации " +
                "могут отключить доступ. Пароль вводится один раз на сеанс.",
            12f,
            pal.textSecondary
        ))
        commandField = field("Команда (например, uname -a)", InputType.TYPE_CLASS_TEXT).apply {
            isSingleLine = false
        }
        content.addView(commandField)
        runButton = primaryButton(View.generateViewId(), "Выполнить") {
            val command = commandField.text.toString().trim()
            if (command.isNotEmpty()) runCommand(command)
        }
        content.addView(runButton)
        val outputCard = cardLayout()
        outputCard.addView(textView("ВЫВОД", 12f, pal.textSecondary, bold = true))
        outputText = TextView(this).apply {
            text = "—"
            textSize = 11f
            setTextColor(pal.textPrimary)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        outputCard.addView(outputText)
        content.addView(outputCard)
        return scroll
    }

    private fun runCommand(command: String) {
        val profile = RouterProfileStore.find(this, profileId) ?: return
        runButton.isEnabled = false
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val transport = SshTransport(
                        host = profile.tunnelIp.ifEmpty { profile.host },
                        port = profile.port,
                        username = profile.username,
                        password = profile.password,
                        expectedHostKey = profile.hostKey.ifEmpty { null },
                        commandTimeoutMs = 20_000,
                    )
                    try {
                        transport.connect()
                        transport.run(command)
                    } finally {
                        transport.close()
                    }
                }
            }
            runButton.isEnabled = true
            result.onSuccess { output ->
                history.append("$ ").append(command).append('\n')
                if (output.stdout.isNotBlank()) history.append(SecretMask.mask(output.stdout.trim())).append('\n')
                if (output.stderr.isNotBlank()) history.append("stderr: ").append(SecretMask.mask(output.stderr.trim())).append('\n')
                history.append("(код возврата ${output.exitCode})\n\n")
                outputText.text = history.toString()
                commandField.setText("")
            }.onFailure { error ->
                Toast.makeText(
                    this@RouterConsoleActivity,
                    "Ошибка SSH: ${error.message ?: "нет соединения"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "profileId"
    }
}
