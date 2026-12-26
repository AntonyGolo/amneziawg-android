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
            Toast.makeText(context, context.getString(R.string.quick_settings_tile_add_failure, -1), Toast.LENGTH_LONG).show()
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
                    else ->
                        Toast.makeText(context, context.getString(R.string.quick_settings_tile_add_failure, result), Toast.LENGTH_LONG).show()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to request adding quick settings tile", t)
            Toast.makeText(context, context.getString(R.string.quick_settings_tile_add_failure, -1), Toast.LENGTH_LONG).show()
        }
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
