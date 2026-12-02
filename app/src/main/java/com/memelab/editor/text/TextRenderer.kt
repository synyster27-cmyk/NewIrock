package com.memelab.editor.text

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.memelab.editor.CaptionItem
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object TextRenderer {

    private const val MASK_SIZE = 512

    fun textSizePx(
        caption: CaptionItem,
        viewWidth: Int,
        viewHeight: Int
    ): Float {
        val base = minOf(viewWidth, viewHeight) *
            (caption.fontSizeSp / 420f)

        return base.coerceIn(12f, 150f) * caption.scale
    }

    private fun configurePaint(
        caption: CaptionItem,
        paint: Paint,
        size: Float
    ) {
        paint.typeface = FontManager.getTypeface(
            caption.fontFamily,
            caption.bold,
            caption.italic
        )

        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        paint.isAntiAlias = true
    }

    private fun getLines(text: String): List<String> =
        text.split("\n").ifEmpty { listOf("") }

    private data class TextMetrics(
        val halfWidth: Float,
        val halfHeight: Float
    )

    private fun metrics(
        caption: CaptionItem,
        viewWidth: Int,
        viewHeight: Int,
        paint: Paint
    ): TextMetrics {
        val size = textSizePx(caption, viewWidth, viewHeight)
        configurePaint(caption, paint, size)

        val lines = getLines(caption.text)
        val maxWidth = lines.maxOfOrNull {
            paint.measureText(it)
        } ?: size

        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent

        return TextMetrics(
            maxWidth / 2f + size * 0.65f,
            lineHeight * lines.size / 2f + size * 0.45f
        )
    }

    fun bounds(
        caption: CaptionItem,
        viewWidth: Int,
        viewHeight: Int,
        paint: Paint
    ): RectF {
        val m = metrics(caption, viewWidth, viewHeight, paint)

        val radians = Math.toRadians(caption.rotationDeg.toDouble())
        val cosA = abs(cos(radians)).toFloat()
        val sinA = abs(sin(radians)).toFloat()

        val rw = m.halfWidth * cosA + m.halfHeight * sinA
        val rh = m.halfWidth * sinA + m.halfHeight * cosA

        val cx = viewWidth * caption.xRatio
        val cy = viewHeight * caption.yRatio

        return RectF(cx - rw, cy - rh, cx + rw, cy + rh)
    }

    /**
     * Mask pixels per view pixel along the caption's own (unrotated) x and y
     * axes. The 512x512 eraser mask is stretched over the text box, so the two
     * axes differ; erasers use this to keep their brush round on captions.
     */
    fun maskScale(
        caption: CaptionItem,
        viewWidth: Int,
        viewHeight: Int,
        paint: Paint
    ): FloatArray {
        val m = metrics(caption, viewWidth, viewHeight, paint)

        return floatArrayOf(
            MASK_SIZE / (m.halfWidth * 2f).coerceAtLeast(1f),
            MASK_SIZE / (m.halfHeight * 2f).coerceAtLeast(1f)
        )
    }

    fun localPoint(
        caption: CaptionItem,
        viewWidth: Int,
        viewHeight: Int,
        x: Float,
        y: Float,
        paint: Paint
    ): FloatArray {
        val m = metrics(caption, viewWidth, viewHeight, paint)

        val cx = viewWidth * caption.xRatio
        val cy = viewHeight * caption.yRatio

        val radians = Math.toRadians(caption.rotationDeg.toDouble())
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()

        val dx = x - cx
        val dy = y - cy

        val localX = dx * c + dy * s
        val localY = -dx * s + dy * c

        return floatArrayOf(
            ((localX + m.halfWidth) / (m.halfWidth * 2f) * MASK_SIZE)
                .coerceIn(0f, MASK_SIZE.toFloat()),
            ((localY + m.halfHeight) / (m.halfHeight * 2f) * MASK_SIZE)
                .coerceIn(0f, MASK_SIZE.toFloat())
        )
    }

    fun draw(
        canvas: Canvas,
        caption: CaptionItem,
        viewWidth: Int,
        viewHeight: Int,
        paint: Paint
    ) {
        if (viewWidth <= 0 || viewHeight <= 0) return

        val cx = viewWidth * caption.xRatio
        val cy = viewHeight * caption.yRatio

        val size = textSizePx(caption, viewWidth, viewHeight)
        val lines = getLines(caption.text)

        configurePaint(caption, paint, size)

        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent

        val firstBaseline =
            cy -
                ((lines.size - 1) * lineHeight / 2f) -
                ((fm.ascent + fm.descent) / 2f)

        val m = metrics(caption, viewWidth, viewHeight, paint)

        canvas.save()
        canvas.rotate(caption.rotationDeg, cx, cy)

        val layerBounds = RectF(
            cx - m.halfWidth,
            cy - m.halfHeight,
            cx + m.halfWidth,
            cy + m.halfHeight
        )

        val saveLayer = canvas.saveLayer(layerBounds, null)

        val alpha = (caption.opacity.coerceIn(0f, 1f) * 255f).toInt()

        paint.alpha = alpha
        paint.xfermode = null

        if (caption.outlineEnabled) {
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth =
                (size * caption.outlineWidth).coerceIn(0f, size * 0.5f)
            paint.color = caption.outlineColor
            paint.alpha = (alpha * android.graphics.Color.alpha(caption.outlineColor) / 255f).toInt()

            lines.forEachIndexed { index, line ->
                canvas.drawText(
                    line,
                    cx,
                    firstBaseline + index * lineHeight,
                    paint
                )
            }
        }

        paint.style = Paint.Style.FILL
        paint.color = caption.color
        paint.alpha = if (caption.fillEnabled) {
            (alpha * android.graphics.Color.alpha(caption.color) / 255f).toInt()
        } else {
            0
        }
        paint.xfermode = null

        lines.forEachIndexed { index, line ->
            canvas.drawText(
                line,
                cx,
                firstBaseline + index * lineHeight,
                paint
            )
        }

        caption.eraserMask?.let { mask ->
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                isFilterBitmap = true
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }

            canvas.drawBitmap(
                mask,
                null,
                layerBounds,
                maskPaint
            )

            maskPaint.xfermode = null
        }

        canvas.restoreToCount(saveLayer)
        canvas.restore()

        paint.textAlign = Paint.Align.LEFT
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.xfermode = null
        paint.maskFilter = null
    }
}