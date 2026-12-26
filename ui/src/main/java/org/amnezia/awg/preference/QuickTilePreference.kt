/*
 * Copyright © 2017-2023 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package org.amnezia.awg.preference

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.util.AttributeSet
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.preference.Preference
import org.amnezia.awg.QuickTileService
import org.amnezia.awg.R

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class QuickTilePreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    override fun getSummary() = context.getString(R.string.quick_settings_tile_add_summary)

    override fun getTitle() = context.getString(R.string.quick_settings_tile_add_title)

    override fun onClick() {
        val statusBarManager = context.getSystemService(StatusBarManager::class.java)
        if (statusBarManager == null) {
            showError(StatusBarManager.TILE_ADD_REQUEST_ERROR_NO_STATUS_BAR_SERVICE)
            return
        }
        try {
            statusBarManager.requestAddTileService(
                ComponentName(context, QuickTileService::class.java),
                context.getString(R.string.quick_settings_tile_action),
                Icon.createWithResource(context, R.drawable.ic_tile),
                context.mainExecutor
            ) { result ->
                when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> {
                        Toast.makeText(context, R.string.quick_settings_tile_added, Toast.LENGTH_SHORT).show()
                        removePreference()
                    }
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                        Toast.makeText(context, R.string.quick_settings_tile_already_added, Toast.LENGTH_LONG).show()
                        removePreference()
                    }
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                        showManualAddDialog()
                    else -> showError(result)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to request adding quick settings tile", t)
            showError(-1)
        }
    }

    private fun showError(result: Int) {
        val message = when (result) {
            StatusBarManager.TILE_ADD_REQUEST_ERROR_MISMATCHED_PACKAGE ->
                context.getString(R.string.quick_settings_tile_error_mismatched_package)
            StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS ->
                context.getString(R.string.quick_settings_tile_error_request_in_progress)
            StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT ->
                context.getString(R.string.quick_settings_tile_error_bad_component)
            StatusBarManager.TILE_ADD_REQUEST_ERROR_NOT_CURRENT_USER ->
                context.getString(R.string.quick_settings_tile_error_not_current_user)
            StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND ->
                context.getString(R.string.quick_settings_tile_error_not_in_foreground)
            StatusBarManager.TILE_ADD_REQUEST_ERROR_NO_STATUS_BAR_SERVICE ->
                context.getString(R.string.quick_settings_tile_error_no_status_bar)
            else -> context.getString(R.string.quick_settings_tile_add_failure, result)
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    private fun showManualAddDialog() {
        AlertDialog.Builder(context)
            .setTitle(R.string.quick_settings_tile_add_manual_title)
            .setMessage(R.string.quick_settings_tile_add_manual_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun removePreference() {
        parent?.removePreference(this)
        preferenceManager?.preferenceScreen?.let {
            it.initialExpandedChildrenCount = (it.initialExpandedChildrenCount - 1).coerceAtLeast(0)
        }
    }

    companion object {
        private const val TAG = "GOLOAi/QuickTilePreference"
    }
}
