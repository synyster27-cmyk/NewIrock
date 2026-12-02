package com.memelab.editor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/** In-place object-removal canvas overlay. Brush paths and mask are stored in source-image pixels. */
class ObjectRemoverOverlayView(context: Context, source: Bitmap) : View(context) {
    private val original = source
    private var working = source.copy(Bitmap.Config.ARGB_8888, true)
    private val imageRect = RectF()
    private val strokes = mutableListOf<Stroke>()
    private val redo = mutableListOf<Stroke>()
    private var activeStroke: Stroke? = null
    private var brushScreenPx = dp(34f)
    private var fitScale = 1f
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var showOriginal = false
    private var brushPreview = false
    private var gestureDistance = 0f
    private var gestureZoom = 1f
    private var gesturePanX = 0f
    private var gesturePanY = 0f
    private var gestureCentroidX = 0f
    private var gestureCentroidY = 0f
    private var multiTouch = false

    private data class Stroke(val points: MutableList<PointF>, val width: Float)

    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 128
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xBFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }

    init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }

    private fun dp(value: Float) = value * resources.displayMetrics.density

    fun currentBitmap(): Bitmap = working
    fun originalBitmap(): Bitmap = original
    fun setBrushSizeDp(value: Float) {
        brushScreenPx = dp(value.coerceIn(6f, 120f))
        brushPreview = true
        invalidate()
    }
    fun hideBrushPreview() { brushPreview = false; invalidate() }
    fun setShowOriginal(value: Boolean) { showOriginal = value; invalidate() }
    fun undo() { if (strokes.isNotEmpty()) { redo.add(strokes.removeAt(strokes.lastIndex)); rebuildMaskAndInvalidate() } }
    fun redo() { if (redo.isNotEmpty()) { strokes.add(redo.removeAt(redo.lastIndex)); rebuildMaskAndInvalidate() } }
    fun reset() { strokes.clear(); redo.clear(); activeStroke = null; invalidate() }
    fun hasStrokes() = strokes.isNotEmpty() || activeStroke != null
    fun canUndo() = strokes.isNotEmpty()
    fun canRedo() = redo.isNotEmpty()

    /** Full-resolution, one-channel mask. White = remove, black = keep. */
    fun buildMask(): Bitmap {
        val mask = Bitmap.createBitmap(working.width, working.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(mask)
        c.drawColor(Color.BLACK)
        strokes.forEach { stroke -> drawStroke(c, stroke, maskPaint) }
        activeStroke?.let { drawStroke(c, it, maskPaint) }
        return mask
    }

    fun replaceWorkingBitmap(bitmap: Bitmap) {
        if (working !== original && !working.isRecycled) working.recycle()
        working = bitmap
        strokes.clear(); redo.clear(); activeStroke = null
        zoom = 1f; panX = 0f; panY = 0f
        invalidate()
    }

    private fun rebuildMaskAndInvalidate() { invalidate() }

    private fun drawStroke(canvas: Canvas, stroke: Stroke, paint: Paint) {
        if (stroke.points.isEmpty()) return
        paint.strokeWidth = stroke.width
        val path = Path().apply {
            moveTo(stroke.points.first().x, stroke.points.first().y)
            if (stroke.points.size == 1) lineTo(stroke.points.first().x + .1f, stroke.points.first().y + .1f)
            else stroke.points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        canvas.drawPath(path, paint)
    }

    private fun updateImageRect() {
        if (width <= 0 || height <= 0) return
        fitScale = min(width.toFloat() / working.width, height.toFloat() / working.height).coerceAtLeast(.001f)
        val scale = fitScale * zoom
        val w = working.width * scale
        val h = working.height * scale
        val cx = width / 2f + panX
        val cy = height / 2f + panY
        imageRect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    private fun toImage(x: Float, y: Float): PointF {
        val scale = (fitScale * zoom).coerceAtLeast(.0001f)
        return PointF(
            ((x - width / 2f - panX) / scale + working.width / 2f).coerceIn(0f, (working.width - 1).toFloat()),
            ((y - height / 2f - panY) / scale + working.height / 2f).coerceIn(0f, (working.height - 1).toFloat())
        )
    }

    private fun pointerDistance(e: MotionEvent): Float = if (e.pointerCount < 2) 0f else hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
    private fun centroidX(e: MotionEvent) = if (e.pointerCount < 2) e.x else (e.getX(0) + e.getX(1)) / 2f
    private fun centroidY(e: MotionEvent) = if (e.pointerCount < 2) e.y else (e.getY(0) + e.getY(1)) / 2f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        updateImageRect()
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(if (showOriginal) original else working, null, imageRect, imagePaint)

        val save = canvas.save()
        canvas.translate(width / 2f + panX, height / 2f + panY)
        canvas.scale(fitScale * zoom, fitScale * zoom)
        canvas.translate(-working.width / 2f, -working.height / 2f)
        strokes.forEach { stroke ->
            cloudPaint.strokeWidth = stroke.width
            cloudPaint.maskFilter = BlurMaskFilter((stroke.width * .38f).coerceAtLeast(2f), BlurMaskFilter.Blur.NORMAL)
            drawStroke(canvas, stroke, cloudPaint)
        }
        activeStroke?.let { stroke ->
            cloudPaint.strokeWidth = stroke.width
            cloudPaint.maskFilter = BlurMaskFilter((stroke.width * .38f).coerceAtLeast(2f), BlurMaskFilter.Blur.NORMAL)
            drawStroke(canvas, stroke, cloudPaint)
        }
        canvas.restoreToCount(save)

        if (brushPreview && !showOriginal) {
            ringPaint.strokeWidth = dp(1.2f)
            canvas.drawCircle(width / 2f, height / 2f, brushScreenPx / 2f, ringPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multiTouch = false
                activeStroke = Stroke(mutableListOf(toImage(event.x, event.y)), brushScreenPx / (fitScale * zoom).coerceAtLeast(.0001f))
                invalidate(); return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                activeStroke = null
                multiTouch = true
                gestureDistance = pointerDistance(event).coerceAtLeast(1f)
                gestureZoom = zoom
                gesturePanX = panX; gesturePanY = panY
                gestureCentroidX = centroidX(event); gestureCentroidY = centroidY(event)
                invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2 || multiTouch) {
                    if (event.pointerCount >= 2) {
                        val distance = pointerDistance(event).coerceAtLeast(1f)
                        zoom = (gestureZoom * distance / gestureDistance.coerceAtLeast(1f)).coerceIn(1f, 8f)
                        panX = gesturePanX + centroidX(event) - gestureCentroidX
                        panY = gesturePanY + centroidY(event) - gestureCentroidY
                    }
                } else {
                    activeStroke?.points?.add(toImage(event.x, event.y))
                }
                invalidate(); return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                activeStroke = null
                multiTouch = true
                invalidate(); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeStroke?.let { stroke ->
                    if (stroke.points.isNotEmpty()) { strokes.add(stroke); redo.clear() }
                }
                activeStroke = null
                multiTouch = false
                invalidate(); performClick(); return true
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    fun release() {
        if (working !== original && !working.isRecycled) working.recycle()
    }
}

/** Minimal 2dp hairline slider with a 14dp thumb, matching the floating tool dock. */
class ObjectRemoverBrushSlider(
    context: Context,
    initialValue: Int = 34,
    private val onValueChanged: (Int, Boolean) -> Unit,
    private val onFinished: () -> Unit
) : View(context) {
    var value: Int = initialValue.coerceIn(6, 120)
        private set
    private val density = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF454549.toInt(); strokeWidth = 2f * density; strokeCap = Paint.Cap.ROUND }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 2f * density; strokeCap = Paint.Cap.ROUND }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private var dragging = false

    init { isClickable = true; minimumHeight = (34 * density).toInt() }

    private fun updateFromX(x: Float, fromUser: Boolean) {
        val inset = 9f * density
        val fraction = ((x - inset) / (width - inset * 2f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        value = (6 + fraction * 114).toInt().coerceIn(6, 120)
        onValueChanged(value, fromUser)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 9f * density
        val cy = height / 2f
        val thumbX = inset + (width - inset * 2f) * ((value - 6) / 114f)
        canvas.drawLine(inset, cy, width - inset, cy, trackPaint)
        canvas.drawLine(inset, cy, thumbX, cy, activePaint)
        canvas.drawCircle(thumbX, cy, 7f * density, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); updateFromX(event.x, true); return true }
            MotionEvent.ACTION_MOVE -> { if (dragging) updateFromX(event.x, true); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (dragging) { dragging = false; onFinished(); performClick() }; return true }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
