package com.memelab.editor.ui

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.memelab.editor.BrushStyle

/**
 * Live "wet ink" sample shown at the top of Brush Studio. It is a visual hint only: the real
 * strokes are still rendered by MemeCanvasView / BrushTool.
 */
internal class StrokePreviewView(context: Context) : View(context) {

    var strokeColor: Int = 0xFFFFFFFF.toInt()
    var sizePx: Float = 18f
    var opacityPct: Int = 100
    var hardnessPct: Int = 85
    var style: BrushStyle = BrushStyle.PEN

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        contentDescription = "Brush stroke preview"
    }

    fun refresh() = invalidate()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padX = 22f * density
        val midY = h / 2f
        val amp = h * 0.22f

        path.reset()
        path.moveTo(padX, midY)
        val span = w - padX * 2f
        // Two gentle S-curves: reads as a pen stroke, not a chart line.
        path.cubicTo(padX + span * 0.18f, midY - amp * 1.5f, padX + span * 0.32f, midY - amp * 1.5f, padX + span * 0.5f, midY)
        path.cubicTo(padX + span * 0.68f, midY + amp * 1.5f, padX + span * 0.82f, midY + amp * 1.5f, padX + span, midY)

        val visibleWidth = (sizePx * density * 0.5f).coerceIn(1.5f * density, h * 0.42f)

        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = visibleWidth
        paint.color = strokeColor
        paint.alpha = (opacityPct.coerceIn(0, 100) * 255 / 100)

        val soft = style == BrushStyle.AIRBRUSH || style == BrushStyle.SOFT
        val blur = when {
            soft -> visibleWidth * 0.55f
            hardnessPct < 100 -> visibleWidth * (1f - hardnessPct / 100f) * 0.5f
            else -> 0f
        }
        if (blur > 0.5f) paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)

        when (style) {
            BrushStyle.NEON -> {
                val glow = Paint(paint).apply {
                    strokeWidth = visibleWidth * 2.2f
                    alpha = (paint.alpha * 0.35f).toInt()
                    maskFilter = BlurMaskFilter(visibleWidth * 1.2f + 1f, BlurMaskFilter.Blur.NORMAL)
                }
                canvas.drawPath(path, glow)
            }
            BrushStyle.CHALK -> paint.pathEffect = DashPathEffect(floatArrayOf(visibleWidth * 0.9f, visibleWidth * 0.35f), 0f)
            BrushStyle.PENCIL -> {
                paint.strokeWidth = (visibleWidth * 0.55f).coerceAtLeast(1.5f * density)
                paint.alpha = (paint.alpha * 0.85f).toInt()
            }
            BrushStyle.MARKER -> {
                paint.strokeCap = Paint.Cap.SQUARE
                paint.alpha = (paint.alpha * 0.9f).toInt()
            }
            BrushStyle.CALLIGRAPHY -> paint.strokeCap = Paint.Cap.BUTT
            else -> Unit
        }
        canvas.drawPath(path, paint)
    }
}
