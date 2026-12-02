package com.memelab.editor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** Full-canvas crop overlay. Crop bounds are returned in normalized coordinates of the rotated preview. */
class CropOverlayView(context: Context, bitmap: Bitmap) : View(context) {
    private var bitmap: Bitmap = bitmap
    private val originalBitmap: Bitmap = bitmap
    private val imageRect = RectF()
    private val crop = RectF()
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB30B0B0D.toInt() }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = dp(1f) }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = dp(3f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; strokeWidth = dp(0.75f) }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private var dragMode = 0 // 0 move, 1 TL, 2 TR, 3 BL, 4 BR, 5 left, 6 right, 7 top, 8 bottom
    private var downX = 0f
    private var downY = 0f
    private var initialCrop = RectF()
    private var fixedRatio: Float? = null
    var rotationDegrees: Int = 0
        private set

    init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }
    private fun dp(v: Float) = v * resources.displayMetrics.density

    fun release() {
        if (bitmap !== originalBitmap && !bitmap.isRecycled) bitmap.recycle()
    }

    fun rotateClockwise() {
        val matrix = Matrix().apply { postRotate(90f) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (bitmap !== originalBitmap && !bitmap.isRecycled) bitmap.recycle()
        bitmap = rotated
        rotationDegrees = (rotationDegrees + 90) % 360
        crop.setEmpty()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        imageRect.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        canvas.drawBitmap(bitmap, null, imageRect, imagePaint)
        // Start with the entire composition visible inside the crop frame.
        // Users can still drag the frame handles or choose a fixed aspect ratio.
        if (crop.isEmpty) crop.set(imageRect)
        canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, crop.top, dimPaint)
        canvas.drawRect(imageRect.left, crop.bottom, imageRect.right, imageRect.bottom, dimPaint)
        canvas.drawRect(imageRect.left, crop.top, crop.left, crop.bottom, dimPaint)
        canvas.drawRect(crop.right, crop.top, imageRect.right, crop.bottom, dimPaint)
        canvas.drawRect(crop, framePaint)
        for (i in 1..2) {
            val x = crop.left + crop.width() * i / 3f
            val y = crop.top + crop.height() * i / 3f
            canvas.drawLine(x, crop.top, x, crop.bottom, gridPaint)
            canvas.drawLine(crop.left, y, crop.right, y, gridPaint)
        }
        val arm = minOf(dp(20f), crop.width() / 3f, crop.height() / 3f)
        val l = crop.left; val t = crop.top; val r = crop.right; val b = crop.bottom
        canvas.drawPath(Path().apply { moveTo(l, t + arm); lineTo(l, t); lineTo(l + arm, t) }, bracketPaint)
        canvas.drawPath(Path().apply { moveTo(r - arm, t); lineTo(r, t); lineTo(r, t + arm) }, bracketPaint)
        canvas.drawPath(Path().apply { moveTo(l, b - arm); lineTo(l, b); lineTo(l + arm, b) }, bracketPaint)
        canvas.drawPath(Path().apply { moveTo(r - arm, b); lineTo(r, b); lineTo(r, b - arm) }, bracketPaint)
        val radius = dp(7f)
        canvas.drawCircle(l, t, radius, handlePaint)
        canvas.drawCircle(r, t, radius, handlePaint)
        canvas.drawCircle(l, b, radius, handlePaint)
        canvas.drawCircle(r, b, radius, handlePaint)
        // Mid-edge handles provide the familiar Gallery-style one-side-at-a-time crop.
        val edgeW = dp(30f)
        val edgeH = dp(6f)
        val midX = crop.centerX()
        val midY = crop.centerY()
        val edgeRadius = dp(4f)
        canvas.drawRoundRect(RectF(midX - edgeW / 2f, t - edgeH / 2f, midX + edgeW / 2f, t + edgeH / 2f), edgeRadius, edgeRadius, handlePaint)
        canvas.drawRoundRect(RectF(midX - edgeW / 2f, b - edgeH / 2f, midX + edgeW / 2f, b + edgeH / 2f), edgeRadius, edgeRadius, handlePaint)
        canvas.drawRoundRect(RectF(l - edgeH / 2f, midY - edgeW / 2f, l + edgeH / 2f, midY + edgeW / 2f), edgeRadius, edgeRadius, handlePaint)
        canvas.drawRoundRect(RectF(r - edgeH / 2f, midY - edgeW / 2f, r + edgeH / 2f, midY + edgeW / 2f), edgeRadius, edgeRadius, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; initialCrop.set(crop)
                dragMode = cornerAt(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (dragMode == 0) {
                    crop.set(initialCrop)
                    crop.offset(dx, dy)
                    crop.offset(
                        if (crop.left < imageRect.left) imageRect.left - crop.left else if (crop.right > imageRect.right) imageRect.right - crop.right else 0f,
                        if (crop.top < imageRect.top) imageRect.top - crop.top else if (crop.bottom > imageRect.bottom) imageRect.bottom - crop.bottom else 0f
                    )
                } else {
                    crop.set(initialCrop)
                    val minSize = dp(64f)
                    when (dragMode) {
                        1 -> { crop.left = (initialCrop.left + dx).coerceAtMost(initialCrop.right - minSize).coerceAtLeast(imageRect.left); crop.top = (initialCrop.top + dy).coerceAtMost(initialCrop.bottom - minSize).coerceAtLeast(imageRect.top) }
                        2 -> { crop.right = (initialCrop.right + dx).coerceAtLeast(initialCrop.left + minSize).coerceAtMost(imageRect.right); crop.top = (initialCrop.top + dy).coerceAtMost(initialCrop.bottom - minSize).coerceAtLeast(imageRect.top) }
                        3 -> { crop.left = (initialCrop.left + dx).coerceAtMost(initialCrop.right - minSize).coerceAtLeast(imageRect.left); crop.bottom = (initialCrop.bottom + dy).coerceAtLeast(initialCrop.top + minSize).coerceAtMost(imageRect.bottom) }
                        4 -> { crop.right = (initialCrop.right + dx).coerceAtLeast(initialCrop.left + minSize).coerceAtMost(imageRect.right); crop.bottom = (initialCrop.bottom + dy).coerceAtLeast(initialCrop.top + minSize).coerceAtMost(imageRect.bottom) }
                        5 -> crop.left = (initialCrop.left + dx).coerceIn(imageRect.left, initialCrop.right - minSize)
                        6 -> crop.right = (initialCrop.right + dx).coerceIn(initialCrop.left + minSize, imageRect.right)
                        7 -> crop.top = (initialCrop.top + dy).coerceIn(imageRect.top, initialCrop.bottom - minSize)
                        8 -> crop.bottom = (initialCrop.bottom + dy).coerceIn(initialCrop.top + minSize, imageRect.bottom)
                    }
                    fixedRatio?.let { ratio ->
                        val anchorX = if (dragMode == 1 || dragMode == 3) crop.right else crop.left
                        val anchorY = if (dragMode == 1 || dragMode == 2) crop.bottom else crop.top
                        var w = crop.width(); var h = crop.height()
                        if (w / h > ratio) h = w / ratio else w = h * ratio
                        if (dragMode == 1) crop.set(anchorX - w, anchorY - h, anchorX, anchorY)
                        if (dragMode == 2) crop.set(anchorX, anchorY - h, anchorX + w, anchorY)
                        if (dragMode == 3) crop.set(anchorX - w, anchorY, anchorX, anchorY + h)
                        if (dragMode == 4) crop.set(anchorX, anchorY, anchorX + w, anchorY + h)
                        // For a single-edge drag with a preset ratio, resize the perpendicular
                        // dimension around the crop center while keeping the opposite edge fixed.
                        if (dragMode == 5 || dragMode == 6) {
                            val h = crop.width() / ratio
                            val cy = initialCrop.centerY()
                            crop.top = cy - h / 2f; crop.bottom = cy + h / 2f
                        }
                        if (dragMode == 7 || dragMode == 8) {
                            val w = crop.height() * ratio
                            val cx = initialCrop.centerX()
                            crop.left = cx - w / 2f; crop.right = cx + w / 2f
                        }
                        crop.left = crop.left.coerceAtLeast(imageRect.left); crop.top = crop.top.coerceAtLeast(imageRect.top)
                        crop.right = crop.right.coerceAtMost(imageRect.right); crop.bottom = crop.bottom.coerceAtMost(imageRect.bottom)
                    }
                }
                invalidate(); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { invalidate(); return true }
        }
        return true
    }

    private fun cornerAt(x: Float, y: Float): Int {
        val hit = dp(34f)
        // Give corners priority so diagonal resizing remains available.
        if (abs(x - crop.left) < hit && abs(y - crop.top) < hit) return 1
        if (abs(x - crop.right) < hit && abs(y - crop.top) < hit) return 2
        if (abs(x - crop.left) < hit && abs(y - crop.bottom) < hit) return 3
        if (abs(x - crop.right) < hit && abs(y - crop.bottom) < hit) return 4
        // Edge hit zones are deliberately broad for easy finger control.
        val edgeHit = dp(24f)
        if (abs(x - crop.left) < edgeHit && y > crop.top + hit && y < crop.bottom - hit) return 5
        if (abs(x - crop.right) < edgeHit && y > crop.top + hit && y < crop.bottom - hit) return 6
        if (abs(y - crop.top) < edgeHit && x > crop.left + hit && x < crop.right - hit) return 7
        if (abs(y - crop.bottom) < edgeHit && x > crop.left + hit && x < crop.right - hit) return 8
        return 0
    }

    fun setRatio(ratio: Float?) {
        fixedRatio = ratio
        if (ratio == null || imageRect.isEmpty) return
        val cx = crop.centerX(); val cy = crop.centerY()
        var w = crop.width(); var h = crop.height()
        if (w / h > ratio) w = h * ratio else h = w / ratio
        if (w > imageRect.width()) { w = imageRect.width(); h = w / ratio }
        if (h > imageRect.height()) { h = imageRect.height(); w = h * ratio }
        crop.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        if (crop.left < imageRect.left) crop.offset(imageRect.left - crop.left, 0f)
        if (crop.right > imageRect.right) crop.offset(imageRect.right - crop.right, 0f)
        if (crop.top < imageRect.top) crop.offset(0f, imageRect.top - crop.top)
        if (crop.bottom > imageRect.bottom) crop.offset(0f, imageRect.bottom - crop.bottom)
        invalidate()
    }

    fun normalizedCrop(): RectF {
        val r = RectF(crop)
        r.offset(-imageRect.left, -imageRect.top)
        r.left = (r.left / imageRect.width()).coerceIn(0f, 1f)
        r.right = (r.right / imageRect.width()).coerceIn(0f, 1f)
        r.top = (r.top / imageRect.height()).coerceIn(0f, 1f)
        r.bottom = (r.bottom / imageRect.height()).coerceIn(0f, 1f)
        return r
    }
}
