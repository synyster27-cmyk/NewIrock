package com.memelab.editor.tools

import android.graphics.BlurMaskFilter
import android.graphics.Color
import android.graphics.Paint
import com.memelab.editor.BrushStyle

object BrushTool {

    data class StrokeAppearance(
        val alpha: Int,
        val blurRadius: Float
    )

    fun configure(
        paint: Paint,
        style: BrushStyle,
        color: Int,
        baseWidth: Float,
        eraser: Boolean,
        eraserOpacity: Int = 100,
        eraserHardness: Int = 100,
        brushOpacity: Int = 100,
        brushHardness: Int = 85
    ): StrokeAppearance {

        paint.reset()
        paint.isAntiAlias = true
        paint.isDither = true
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = baseWidth.coerceAtLeast(1f)
        paint.xfermode = null

        if (eraser) {
            val alpha = (eraserOpacity.coerceIn(0, 100) * 255) / 100
            val softness = 100 - eraserHardness.coerceIn(0, 100)
            val blur = baseWidth * softness / 100f * 0.5f

            paint.color = Color.WHITE
            paint.alpha = alpha

            paint.maskFilter = if (blur > 0.5f) {
                BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            } else {
                null
            }

            return StrokeAppearance(alpha, blur)
        }

        var alpha: Int
        var blur: Float

        when (style) {
            BrushStyle.PEN -> { alpha = 255; blur = 0f }
            BrushStyle.MARKER -> { alpha = 155; blur = baseWidth * 0.12f; paint.strokeWidth = baseWidth * 1.3f }
            BrushStyle.AIRBRUSH, BrushStyle.SOFT -> { alpha = 110; blur = baseWidth * (if (style == BrushStyle.AIRBRUSH) 0.65f else 0.35f); paint.strokeWidth = baseWidth * 1.4f }
            BrushStyle.PENCIL -> { alpha = 185; blur = 0f; paint.strokeWidth = baseWidth * 0.78f }
            BrushStyle.NEON -> { alpha = 230; blur = baseWidth * 0.42f; paint.strokeWidth = baseWidth * 1.15f }
            BrushStyle.CHALK -> { alpha = 175; blur = 0f; paint.strokeWidth = baseWidth * 1.05f }
            BrushStyle.CALLIGRAPHY -> { alpha = 235; blur = 0f; paint.strokeWidth = baseWidth * 1.65f; paint.strokeCap = Paint.Cap.SQUARE }
        }

        paint.color = color
        paint.alpha = (alpha * brushOpacity.coerceIn(0, 100)) / 100
        val softness = (100 - brushHardness.coerceIn(0, 100)) / 100f
        if (style != BrushStyle.AIRBRUSH && style != BrushStyle.SOFT && softness > 0.15f) {
            blur = maxOf(blur, baseWidth * softness * 0.25f)
        }

        paint.maskFilter = if (blur > 0.5f) {
            BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        } else {
            null
        }

        return StrokeAppearance(alpha, blur)
    }
}