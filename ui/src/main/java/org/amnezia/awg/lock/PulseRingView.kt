package org.amnezia.awg.lock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min

/** Расходящиеся кольца вокруг кнопки отпечатка: мягкая пульсация, пока экран ждёт подтверждения. */
class PulseRingView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private var color: Int = 0xFF4C8DFF.toInt()
    private var phase = 0f
    private var animator: ValueAnimator? = null

    fun configure(color: Int) {
        this.color = color
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val maxR = min(w, h) / 2f
        paint.strokeWidth = dp(1.5f)
        for (i in 0..1) {
            val p = (phase + i * 0.5f) % 1f
            val radius = maxR * (0.42f + 0.56f * p)
            val alpha = ((1f - p) * (1f - p) * 0.55f * 255f).toInt().coerceIn(0, 255)
            paint.color = (color and 0x00FFFFFF) or (alpha shl 24)
            canvas.drawCircle(cx, cy, radius, paint)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
