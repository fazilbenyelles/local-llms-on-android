package com.example.local_llm

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.min
import kotlin.math.sin

/** Pulse positions for Oria's orbit and its star. */
internal object NodeNetwork {
    fun columnOf(i: Int): Float = if (i == 0) 0.3f else 0.8f
}

/** Draws Oria's orbit and star using the selected theme. */
internal class NodeNetworkPainter(private val context: Context) {
    private val gradientOn = run {
        val tv = TypedValue()
        !context.theme.resolveAttribute(R.attr.pocketLogoGradient, tv, true) || tv.data != 0
    }
    val accent = context.themeColor(R.attr.pocketGradient1)
    val accent2 = context.themeColor(R.attr.pocketGradient3)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    fun draw(
        canvas: Canvas, left: Float, top: Float, size: Float,
        pulse: ((Int) -> Float)? = null
    ) {
        val shader: Shader? = if (gradientOn) {
            LinearGradient(left, top, left + size, top + size, accent, accent2, Shader.TileMode.CLAMP)
        } else null
        val solid = context.themeColor(androidx.appcompat.R.attr.colorPrimary)
        line.shader = shader
        line.color = solid
        line.strokeWidth = size * 0.065f
        line.alpha = if (pulse == null) 255 else (195 + 60 * pulse(0)).toInt().coerceIn(0, 255)
        canvas.drawCircle(left + size * 0.46f, top + size * 0.54f, size * 0.24f, line)
        line.alpha = if (pulse == null) 255 else (195 + 60 * pulse(1)).toInt().coerceIn(0, 255)
        line.strokeWidth = size * 0.045f
        path.reset()
        path.moveTo(left + size * 0.77f, top + size * 0.16f)
        path.lineTo(left + size * 0.77f, top + size * 0.34f)
        path.moveTo(left + size * 0.68f, top + size * 0.25f)
        path.lineTo(left + size * 0.86f, top + size * 0.25f)
        canvas.drawPath(path, line)
    }
}

/** Static brand mark for the header, drawer and About dialog. */
class NodeLogoView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val painter = NodeNetworkPainter(context)

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        painter.draw(canvas, (width - size) / 2f, (height - size) / 2f, size)
    }
}

/**
 * The thinking and loading mark has a soft glow and a pulse that respects system animation settings.
 */
class NodeOrbView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val painter = NodeNetworkPainter(context)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (context.animationsEnabled()) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        val animated = animator.isRunning
        val breathe = if (animated) 0.5f + 0.5f * sin(phase * 2f * Math.PI.toFloat()) else 0.5f
        val haloR = size * (0.46f + 0.04f * breathe)
        glow.shader = RadialGradient(
            left + size / 2f, top + size / 2f, haloR,
            intArrayOf(ColorUtils.setAlphaComponent(painter.accent, 70), ColorUtils.setAlphaComponent(painter.accent2, 0)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(left + size / 2f, top + size / 2f, haloR, glow)
        // The pulse starts and ends off-screen so the animation loops smoothly.
        val front = -0.5f + 1.9f * phase
        fun bump(col: Float): Float {
            val t = (col - front) / 0.38f
            val v = (1f - t * t).coerceAtLeast(0f)
            return v * v
        }
        painter.draw(
            canvas, left, top, size,
            pulse = { i -> if (!animated) 0.5f else bump(NodeNetwork.columnOf(i)) }
        )
    }
}
