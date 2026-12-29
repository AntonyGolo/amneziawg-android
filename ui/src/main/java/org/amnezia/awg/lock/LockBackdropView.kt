package org.amnezia.awg.lock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Фон экрана блокировки: тёмный градиент, медленно дрейфующие световые пятна,
 * едва заметная сетка точек и виньетка. Анимируется бесконечно, пока View прикреплён к окну.
 */
class LockBackdropView(context: Context) : View(context) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPath = Path()

    private var bg: Int = 0xFF101216.toInt()
    private var accent: Int = 0xFF4C8DFF.toInt()
    private var accent2: Int = 0xFF6D28D9.toInt()
    private var dotColor: Int = 0xFFFFFFFF.toInt()

    private var glow1: Shader? = null
    private var glow2: Shader? = null
    private var centerGlow: Shader? = null
    private var phase = 0f
    private var animator: ValueAnimator? = null

    fun configure(bg: Int, accent: Int, accent2: Int, dotColor: Int) {
        this.bg = bg
        this.accent = accent
        this.accent2 = accent2
        this.dotColor = dotColor
        rebuildShaders()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders()
        dotPath.reset()
        val step = dp(34).toFloat()
        val radius = dp(1).toFloat().coerceAtLeast(1f)
        var y = step
        while (y < h) {
            var x = step
            while (x < w) {
                dotPath.addCircle(x, y, radius, Path.Direction.CW)
                x += step
            }
            y += step
        }
    }

    private fun rebuildShaders() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val minDim = min(w, h)
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(lighten(bg, 0.06f), bg, darken(bg, 0.35f)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        val r = minDim * 0.75f
        glow1 = RadialGradient(
            0f, 0f, r,
            intArrayOf(withAlpha(accent, 0.30f), withAlpha(accent, 0.10f), 0x00000000),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        glow2 = RadialGradient(
            0f, 0f, r * 0.9f,
            intArrayOf(withAlpha(accent2, 0.26f), withAlpha(accent2, 0.08f), 0x00000000),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        centerGlow = RadialGradient(
            w / 2f, h * 0.28f, minDim * 0.6f,
            intArrayOf(withAlpha(accent, 0.16f), 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        vignettePaint.shader = RadialGradient(
            w / 2f, h / 2f, maxOf(w, h) * 0.78f,
            intArrayOf(0x00000000, 0x00000000, 0x66000000),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        dotPaint.color = withAlpha(dotColor, 0.07f)
        dotPaint.style = Paint.Style.FILL
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 16000L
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
        val t = phase * 2f * PI.toFloat()

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        centerGlow?.let {
            glowPaint.shader = it
            canvas.drawRect(0f, 0f, w, h, glowPaint)
        }

        glow1?.let {
            glowPaint.shader = it
            val x = w * (0.22f + 0.14f * sin(t))
            val y = h * (0.22f + 0.08f * cos(t))
            canvas.save()
            canvas.translate(x, y)
            canvas.drawCircle(0f, 0f, min(w, h) * 0.75f, glowPaint)
            canvas.restore()
        }
        glow2?.let {
            glowPaint.shader = it
            val x = w * (0.82f + 0.12f * cos(t + 1.2f))
            val y = h * (0.72f + 0.10f * sin(t + 0.7f))
            canvas.save()
            canvas.translate(x, y)
            canvas.drawCircle(0f, 0f, min(w, h) * 0.68f, glowPaint)
            canvas.restore()
        }

        canvas.drawPath(dotPath, dotPaint)
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun withAlpha(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or (((alpha.coerceIn(0f, 1f)) * 255f).toInt() shl 24)

    private fun lighten(color: Int, amount: Float): Int {
        val r = ((color shr 16 and 0xFF) + (255 - (color shr 16 and 0xFF)) * amount).toInt()
        val g = ((color shr 8 and 0xFF) + (255 - (color shr 8 and 0xFF)) * amount).toInt()
        val b = ((color and 0xFF) + (255 - (color and 0xFF)) * amount).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun darken(color: Int, amount: Float): Int {
        val r = ((color shr 16 and 0xFF) * (1f - amount)).toInt()
        val g = ((color shr 8 and 0xFF) * (1f - amount)).toInt()
        val b = ((color and 0xFF) * (1f - amount)).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
