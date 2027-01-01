/*
 * Copyright © 2017-2023 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package org.amnezia.awg.activity

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.addCallback
import androidx.appcompat.app.ActionBar
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentTransaction
import androidx.fragment.app.commit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.fragment.TunnelDetailFragment
import org.amnezia.awg.fragment.TunnelEditorFragment
import org.amnezia.awg.lock.AppLock
import org.amnezia.awg.model.ObservableTunnel
import org.amnezia.awg.util.GoloAiAccount
import org.amnezia.awg.util.GoloAiUpdater
import org.amnezia.awg.util.GoloAiVpnSync
import java.io.File

/**
 * CRUD interface for AmneziaWG tunnels. This activity serves as the main entry point to the
 * AmneziaWG application, and contains several fragments for listing, viewing details of, and
 * editing the configuration and interface state of AmneziaWG tunnels.
 */
class MainActivity : BaseActivity(), FragmentManager.OnBackStackChangedListener {
    private var actionBar: ActionBar? = null
    private var isTwoPaneLayout = false
    private var backPressedCallback: OnBackPressedCallback? = null
    private var pendingUpdateApk: File? = null

    private fun handleBackPressed() {
        val backStackEntries = supportFragmentManager.backStackEntryCount
        // If the two-pane layout does not have an editor open, going back should exit the app.
        if (isTwoPaneLayout && backStackEntries <= 1) {
            finish()
            return
        }

        if (backStackEntries >= 1)
            supportFragmentManager.popBackStack()

        // Deselect the current tunnel on navigating back from the detail pane to the one-pane list.
        if (backStackEntries == 1)
            selectedTunnel = null
    }

    override fun onBackStackChanged() {
        val backStackEntries = supportFragmentManager.backStackEntryCount
        backPressedCallback?.isEnabled = backStackEntries >= 1
        if (actionBar == null) return
        // Do not show the home menu when the two-pane layout is at the detail view (see above).
        val minBackStackEntries = if (isTwoPaneLayout) 2 else 1
        actionBar!!.setDisplayHomeAsUpEnabled(backStackEntries >= minBackStackEntries)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppLock.isLocked()) {
            startActivity(Intent(this, LockActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.main_activity)
        actionBar = supportActionBar
        isTwoPaneLayout = findViewById<View?>(R.id.master_detail_wrapper) != null
        supportFragmentManager.addOnBackStackChangedListener(this)
        backPressedCallback = onBackPressedDispatcher.addCallback(this) { handleBackPressed() }
        onBackStackChanged()
        checkForAppUpdate()
        validateAccountSession()
        syncVpnKey()
    }

    /** Тихо применяет актуальный ключ из аккаунта (например, после перевода на защиту 3.1). */
    private fun syncVpnKey() {
        if (GoloAiAccount.getToken(this).isNullOrEmpty()) return
        lifecycleScope.launch {
            val updated = withContext(Dispatchers.IO) {
                runCatching { GoloAiVpnSync.sync(this@MainActivity) }.getOrDefault(false)
            }
            if (updated && !isFinishing && !isDestroyed) {
                Toast.makeText(this@MainActivity, "VPN-ключ обновлён", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Если сохранённый токен больше не принимается сервером — очищаем его и предлагаем войти заново. */
    private fun validateAccountSession() {
        if (GoloAiAccount.getToken(this).isNullOrEmpty()) return
        lifecycleScope.launch {
            val valid = try {
                withContext(Dispatchers.IO) { GoloAiAccount.isSessionValid(this@MainActivity) }
            } catch (e: Throwable) {
                true
            }
            if (!valid && !isFinishing && !isDestroyed) {
                GoloAiAccount.clearToken(this@MainActivity)
                Toast.makeText(this@MainActivity, "Сессия истекла. Войдите снова.", Toast.LENGTH_LONG).show()
                startActivity(Intent(this@MainActivity, AccountActivity::class.java))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (pendingUpdateApk != null && GoloAiUpdater.canInstall(this)) {
            installPendingUpdate()
        }
    }

    private fun checkForAppUpdate() {
        lifecycleScope.launch {
            val info = runCatching { GoloAiUpdater.checkForUpdate(this@MainActivity) }.getOrNull() ?: return@launch
            if (isFinishing || isDestroyed) return@launch
            val builder = AlertDialog.Builder(this@MainActivity)
                .setTitle(if (info.forced) "Требуется обновление ${info.versionName}" else "Доступно обновление ${info.versionName}")
                .setMessage(buildString {
                    append(
                        if (info.forced) "Эта версия больше не поддерживается. Установите новую сборку ${info.versionCode}."
                        else "Новая сборка ${info.versionCode} готова к установке."
                    )
                    if (info.notes.isNotBlank()) append("\n\n").append(info.notes)
                })
                .setPositiveButton("Обновить") { _, _ -> downloadAndInstallUpdate(info) }
            if (!info.forced) builder.setNegativeButton("Позже", null) else builder.setCancelable(false)
            builder.show()
        }
    }

    private fun downloadAndInstallUpdate(info: GoloAiUpdater.UpdateInfo) {
        val progress = AlertDialog.Builder(this@MainActivity)
            .setTitle("Загрузка обновления")
            .setMessage("Скачиваем ${info.versionName}…")
            .setCancelable(false)
            .show()
        lifecycleScope.launch {
            val result = runCatching { GoloAiUpdater.downloadUpdate(this@MainActivity, info) }
            progress.dismiss()
            result.onSuccess { apk ->
                pendingUpdateApk = apk
                if (GoloAiUpdater.canInstall(this@MainActivity)) {
                    installPendingUpdate()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Разрешите установку приложений из этого источника и вернитесь в приложение",
                        Toast.LENGTH_LONG
                    ).show()
                    GoloAiUpdater.openInstallPermissionSettings(this@MainActivity)
                }
            }.onFailure { e ->
                val message = e.message ?: "ошибка"
                Toast.makeText(
                    this@MainActivity,
                    "Не удалось скачать обновление: $message",
                    Toast.LENGTH_LONG
                ).show()
                lifecycleScope.launch { GoloAiUpdater.report(this@MainActivity, "error", "download: $message") }
            }
        }
    }

    private fun installPendingUpdate() {
        val apk = pendingUpdateApk ?: return
        pendingUpdateApk = null
        if (!apk.exists()) return
        runCatching { GoloAiUpdater.installApk(this, apk) }
            .onSuccess {
                lifecycleScope.launch { GoloAiUpdater.report(this@MainActivity, "install", "installer launched: ${apk.name}") }
            }
            .onFailure {
                val message = it.message ?: "ошибка"
                Toast.makeText(
                    this,
                    "Не удалось запустить установку: $message",
                    Toast.LENGTH_LONG
                ).show()
                lifecycleScope.launch { GoloAiUpdater.report(this@MainActivity, "error", "install: $message") }
            }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_activity, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                // The back arrow in the action bar should act the same as the back button.
                onBackPressedDispatcher.onBackPressed()
                true
            }

            R.id.menu_action_edit -> {
                supportFragmentManager.commit {
                    replace(R.id.detail_container, TunnelEditorFragment())
                    setTransition(FragmentTransaction.TRANSIT_FRAGMENT_FADE)
                    addToBackStack(null)
                }
                true
            }
            // This menu item is handled by the editor fragment.
            R.id.menu_action_save -> false
            R.id.menu_sheet -> {
                MenuSheet.show(this)
                true
            }

            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onSelectedTunnelChanged(
        oldTunnel: ObservableTunnel?,
        newTunnel: ObservableTunnel?
    ): Boolean {
        val fragmentManager = supportFragmentManager
        if (fragmentManager.isStateSaved) {
            return false
        }

        val backStackEntries = fragmentManager.backStackEntryCount
        if (newTunnel == null) {
            // Clear everything off the back stack (all editors and detail fragments).
            fragmentManager.popBackStackImmediate(0, FragmentManager.POP_BACK_STACK_INCLUSIVE)
            return true
        }
        if (backStackEntries == 2) {
            // Pop the editor off the back stack to reveal the detail fragment. Use the immediate
            // method to avoid the editor picking up the new tunnel while it is still visible.
            fragmentManager.popBackStackImmediate()
        } else if (backStackEntries == 0) {
            // Create and show a new detail fragment.
            fragmentManager.commit {
                add(R.id.detail_container, TunnelDetailFragment())
                setTransition(FragmentTransaction.TRANSIT_FRAGMENT_FADE)
                addToBackStack(null)
            }
        }
        return true
    }
}
