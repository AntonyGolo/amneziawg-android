package org.amnezia.awg.lock

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import org.amnezia.awg.activity.LockActivity
import org.amnezia.awg.activity.TunnelToggleActivity

/**
 * Отслеживает уход приложения в фон и возврат: по таймауту блокирует и
 * показывает экран подтверждения личности поверх текущего экрана.
 */
class AppLockCallbacks : Application.ActivityLifecycleCallbacks {
    private var startedCount = 0

    override fun onActivityStarted(activity: Activity) {
        if (activity is TunnelToggleActivity) return
        if (startedCount == 0) AppLock.onForeground(activity)
        startedCount++
        if (AppLock.isLocked() && activity !is LockActivity && !activity.isFinishing) {
            activity.startActivity(Intent(activity, LockActivity::class.java))
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (activity is TunnelToggleActivity) return
        startedCount = (startedCount - 1).coerceAtLeast(0)
        if (startedCount == 0) AppLock.onBackground(activity)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
