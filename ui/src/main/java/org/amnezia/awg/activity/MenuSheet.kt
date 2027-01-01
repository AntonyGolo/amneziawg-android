package org.amnezia.awg.activity

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.R
import org.amnezia.awg.util.GoloAiAccount
import org.amnezia.awg.util.GoloAiTheme

/**
 * Единственное меню приложения: лист снизу с анимированными иконками разделов.
 * Заменяет прежние дублирующиеся списки (⋮-меню и «Разделы» в аккаунте).
 */
object MenuSheet {
    fun show(activity: AppCompatActivity) {
        // Перед показом меню подтягиваем актуальные права с сервера, чтобы изменения
        // (выданные админом) применялись сразу, а не после перезапуска приложения.
        // Показ не блокируется: если сеть недоступна — меню откроется на закэшированных правах.
        val token = GoloAiAccount.getToken(activity)
        if (!token.isNullOrEmpty()) {
            CoroutineScope(Dispatchers.Main).launch {
                val refreshed = withContext(Dispatchers.IO) {
                    runCatching { GoloAiAccount.isSessionValid(activity) }.getOrDefault(false)
                }
                if (!activity.isFinishing) renderSheet(activity)
            }
            return
        }
        renderSheet(activity)
    }

    private fun renderSheet(activity: AppCompatActivity) {
        val pal = GoloAiTheme.palette(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(pal.headerStart, pal.headerEnd)
            ).apply { cornerRadius = dp(26).toFloat() }
        }

        // ---- заголовок с медленно вращающейся иконкой ----
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(10))
        }
        val headerIconBox = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(52, 255, 255, 255))
            }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
        }
        val headerIcon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_menu_grid)
            imageTintList = ColorStateList.valueOf(pal.onHeader)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        headerIconBox.addView(headerIcon)
        header.addView(headerIconBox)

        val headerColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerColumn.addView(TextView(activity).apply {
            text = "Меню"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(pal.onHeader)
        })
        headerColumn.addView(TextView(activity).apply {
            text = "Все разделы GOLOAi в одном месте"
            textSize = 12f
            setTextColor(pal.onHeaderSoft)
        })
        header.addView(headerColumn)

        val close = TextView(activity).apply {
            text = "✕"
            textSize = 18f
            setTextColor(pal.onHeader)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(close)
        sheet.addView(header)

        // ---- список разделов ----
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
        }
        scroll.addView(list)
        sheet.addView(scroll)

        val rows = ArrayList<View>()
        val icons = ArrayList<ImageView>()

        for (entry in MenuItems.build(activity, includeMain = !(activity is MainActivity))) {
            if (entry.target.isInstance(activity)) continue
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.argb(26, 255, 255, 255))
                }
                foreground = RippleDrawable(
                    ColorStateList.valueOf(Color.argb(64, 255, 255, 255)), null, null
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }

            val iconBox = LinearLayout(activity).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(46, 255, 255, 255))
                }
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
            }
            val icon = ImageView(activity).apply {
                setImageResource(entry.iconRes)
                imageTintList = ColorStateList.valueOf(pal.onHeader)
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
            }
            iconBox.addView(icon)
            row.addView(iconBox)

            val textColumn = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            textColumn.addView(TextView(activity).apply {
                text = entry.title
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(pal.onHeader)
            })
            textColumn.addView(TextView(activity).apply {
                text = entry.subtitle
                textSize = 12f
                setTextColor(pal.onHeaderSoft)
            })
            row.addView(textColumn)

            row.addView(TextView(activity).apply {
                text = "›"
                textSize = 20f
                setTextColor(pal.onHeaderSoft)
                setPadding(dp(8), 0, dp(2), 0)
            })

            row.setOnClickListener {
                icon.animate()
                    .rotationBy(360f)
                    .scaleX(1.2f).scaleY(1.2f)
                    .setDuration(300L)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .withEndAction {
                        icon.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    }
                    .start()
                row.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90L).start()
                row.postDelayed({
                    dialog.dismiss()
                    activity.startActivity(Intent(activity, entry.target))
                }, 170L)
            }

            list.addView(row)
            rows.add(row)
            icons.add(icon)
        }

        dialog.setContentView(sheet)
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0.62f)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            window.attributes = window.attributes.apply { gravity = Gravity.BOTTOM }
        }

        dialog.setOnShowListener {
            sheet.alpha = 0f
            sheet.translationY = dp(72).toFloat()
            sheet.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(260L)
                .setInterpolator(DecelerateInterpolator())
                .start()

            val spin = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 9000L
                interpolator = LinearInterpolator()
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { headerIcon.rotation = it.animatedValue as Float }
                start()
            }
            dialog.setOnDismissListener {
                spin.cancel()
                sheet.animate().cancel()
            }

            rows.forEachIndexed { index, row ->
                row.alpha = 0f
                row.translationX = -dp(28).toFloat()
                row.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setStartDelay(70L + index * 35L)
                    .setDuration(240L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            icons.forEachIndexed { index, icon ->
                icon.scaleX = 0.4f
                icon.scaleY = 0.4f
                icon.animate()
                    .scaleX(1f).scaleY(1f)
                    .setStartDelay(90L + index * 35L)
                    .setDuration(320L)
                    .setInterpolator(OvershootInterpolator(2f))
                    .start()
            }
            // Список не должен перекрывать весь экран — ограничиваем высоту и даём прокрутку.
            val maxListHeight = (activity.resources.displayMetrics.heightPixels * 0.72f).toInt()
            scroll.postDelayed({
                if (scroll.height > maxListHeight) {
                    scroll.layoutParams = scroll.layoutParams.apply { height = maxListHeight }
                    scroll.requestLayout()
                }
            }, 60L)
        }

        dialog.show()
    }
}
