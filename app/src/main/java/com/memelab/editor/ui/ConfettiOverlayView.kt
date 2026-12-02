package com.memelab.editor.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Lightweight, touch-transparent celebration overlay for the editor's app-bar sparkle. */
class ConfettiOverlayView(context: Context) : View(context) {
    private data class Particle(
        val angle: Float,
        val speed: Float,
        val size: Float,
        val color: Int,
        val rotation: Float,
        val spin: Float,
        val shape: Int
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val random = Random.Default
    private val colors = intArrayOf(
        0xFFFFD166.toInt(), 0xFFFF6B8A.toInt(), 0xFF8B7CFF.toInt(),
        0xFF55D6BE.toInt(), 0xFF69B7FF.toInt(), 0xFFFF9F5A.toInt(), 0xFFFFFFFF.toInt()
    )
    private var particles = emptyList<Particle>()
    private var originX = 0f
    private var originY = 0f
    private var progress = 1f
    private var animator: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    fun burst(x: Float, y: Float) {
        visibility = View.VISIBLE
        originX = x
        originY = y
        particles = List(115) {
            Particle(
                angle = random.nextFloat() * 2f * Math.PI.toFloat() - Math.PI.toFloat(),
                speed = 260f + random.nextFloat() * 780f,
                size = 3.2f + random.nextFloat() * 5.5f,
                color = colors[random.nextInt(colors.size)],
                rotation = random.nextFloat() * 360f,
                spin = (random.nextFloat() - .5f) * 900f,
                shape = random.nextInt(3)
            )
        }
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2500L
            interpolator = DecelerateInterpolator(0.72f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    particles = emptyList()
                    visibility = View.GONE
                    invalidate()
                }
            })
            start()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (progress >= 1f || particles.isEmpty()) return
        val density = resources.displayMetrics.density
        val gravity = 980f * density
        val elapsed = progress * 2.5f
        val fade = ((1f - progress) / .22f).coerceIn(0f, 1f)
        particles.forEach { p ->
            val vx = cos(p.angle) * p.speed * density
            val vy = sin(p.angle) * p.speed * density - 190f * density
            val x = originX + vx * elapsed
            val y = originY + vy * elapsed + .5f * gravity * elapsed * elapsed
            // Keep the effect concentrated around the app bar / upper canvas.
            if (x < -30f || x > width + 30f || y < -30f || y > height * .68f) return@forEach
            paint.color = p.color
            paint.alpha = (255f * fade).toInt().coerceIn(0, 255)
            val s = p.size * density
            val rotation = p.rotation + p.spin * elapsed
            val save = canvas.save()
            canvas.rotate(rotation, x, y)
            when (p.shape) {
                0 -> canvas.drawRoundRect(RectF(x - s * .55f, y - s * .9f, x + s * .55f, y + s * .9f), s * .25f, s * .25f, paint)
                1 -> canvas.drawCircle(x, y, s * .55f, paint)
                else -> {
                    val path = android.graphics.Path().apply {
                        moveTo(x, y - s)
                        lineTo(x + s * .65f, y + s * .7f)
                        lineTo(x - s * .65f, y + s * .7f)
                        close()
                    }
                    canvas.drawPath(path, paint)
                }
            }
            canvas.restoreToCount(save)
        }
        paint.alpha = 255
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }
}
