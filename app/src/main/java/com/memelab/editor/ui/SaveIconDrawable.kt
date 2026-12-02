package com.memelab.editor.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.min

/** Vector save icon used by the editor header. */
internal class SaveIconDrawable(iconColor: Int, private val strokePx: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = iconColor; style = Paint.Style.STROKE
        strokeWidth = (strokePx * 0.11f).coerceAtLeast(2f)
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    override fun draw(canvas: Canvas) {
        val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = min(w, h) * 0.16f
        val left = b.left + pad; val top = b.top + pad
        val right = b.right - pad; val bottom = b.bottom - pad
        val fold = min(right - left, bottom - top) * 0.24f
        val body = Path().apply { moveTo(left, top); lineTo(right - fold, top); lineTo(right, top + fold); lineTo(right, bottom); lineTo(left, bottom); close() }
        canvas.drawPath(body, paint)
        val midX = (left + right) * 0.5f; val slotW = (right - left) * 0.44f
        canvas.drawRect(midX - slotW * 0.5f, top + 1f, midX + slotW * 0.5f, top + (bottom - top) * 0.34f, paint)
        canvas.drawRect(left + (right - left) * 0.22f, top + (bottom - top) * 0.54f, right - (right - left) * 0.22f, bottom - 1f, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
