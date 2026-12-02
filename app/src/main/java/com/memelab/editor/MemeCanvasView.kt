package com.memelab.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import com.memelab.editor.text.TextRenderer
import com.memelab.editor.tools.BrushTool
import com.memelab.editor.tools.EraserSettings
import com.memelab.editor.tools.EraserStroker
import com.memelab.editor.tools.EraserType
import com.memelab.editor.tools.EraserShape
import com.memelab.editor.tools.EraserShapeMode

class MemeCanvasView(context: Context) : View(context) {

    var onCaptionTap: ((Int, String, Int, Float) -> Unit)? = null
    var onColorSampled: ((Int, Boolean) -> Unit)? = null
    var onLayersChanged: (() -> Unit)? = null
    var onShapeEditRequested: ((Int) -> Unit)? = null
    var onActiveToolChanged: ((EditorTool) -> Unit)? = null

    private val elements = mutableListOf<CanvasElement>()
    private val history = EditorHistory<List<CanvasElement>>(maxStates = 25)

    private var tool = EditorTool.MOVE
    private var brushStyle = BrushStyle.PEN
    private var color = Color.RED
    private var brushSize = 18f
    private var brushOpacity = 100
    private var brushHardness = 85
    private var strokeSmoothing = 0.55f

    private var eraser = EraserSettings()

    // Pixelate / Mosaic Censor tool. Selection is a canvas-space mask and is
    // committed as a transparent overlay layer so the operation is undoable.
    private enum class PixelateSelectionMode { BRUSH, RECTANGLE, CIRCLE }
    private var pixelateMode = PixelateSelectionMode.BRUSH
    private var pixelatePath = Path()
    private var pixelateHasSelection = false
    private var pixelateDownX = 0f
    private var pixelateDownY = 0f
    private var pixelateBrushSize = 72f
    private var pixelateBlockSize = 18
    private var pixelateTintColor = Color.BLACK
    private var pixelateTintOpacity = 0
    private enum class PixelateEditMode { SELECT, INDIVIDUAL, ALL }
    private var pixelateEditMode = PixelateEditMode.SELECT
    private var pixelatePreviewBitmap: Bitmap? = null
    private val pixelateCellColors = linkedMapOf<Int, Int>()
    private data class PixelateSnapshot(val colors: Map<Int, Int>, val tintColor: Int, val tintOpacity: Int, val editMode: PixelateEditMode)
    private val pixelateUndo = mutableListOf<PixelateSnapshot>()
    private val pixelateRedo = mutableListOf<PixelateSnapshot>()
    private var pixelateGridColumns = 1
    private var pixelateGridRows = 1
    private var pixelatePreviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(9f, 6f), 0f)
    }
    private var eraserStroker: EraserStroker? = null
    private var shapeEraserStartX = 0f
    private var shapeEraserStartY = 0f
    // Non-destructive Shape Eraser preview, edited with the same three corner handles as objects.
    private var shapePreviewActive = false
    private var shapePreviewCx = 0f
    private var shapePreviewCy = 0f
    private var shapePreviewW = 0f
    private var shapePreviewH = 0f
    private var shapePreviewRotation = 0f
    private enum class ShapePreviewHandle { NONE, MOVE, ROTATE, RESIZE, CANCEL }
    private var shapePreviewHandle = ShapePreviewHandle.NONE
    private var shapePreviewStartAngle = 0f
    private var shapePreviewStartRotation = 0f
    private var shapePreviewStartDistance = 1f
    private var shapePreviewStartW = 1f
    private var shapePreviewStartH = 1f

    private val eraserAlpha: Int
        get() = eraser.opacity * 255 / 100

    var activeLayerIndex: Int? = null
        private set

    // Smart Layer Locking is enabled by default. Selecting/creating a layer
    // makes it the only automatically unlocked layer; users can still unlock
    // additional layers manually until they select a different layer.
    private var smartLayerLockingEnabled = true

    private fun activateLayer(index: Int) {
        if (index !in elements.indices) return
        activeLayerIndex = index
        if (smartLayerLockingEnabled) {
            elements.forEachIndexed { layerIndex, layer ->
                layer.locked = layerIndex != index
            }
        }
    }

    fun isSmartLayerLockingEnabled(): Boolean = smartLayerLockingEnabled

    fun toggleSmartLayerLocking(): Boolean {
        smartLayerLockingEnabled = !smartLayerLockingEnabled
        if (smartLayerLockingEnabled) {
            activeLayerIndex?.let { activateLayer(it) }
        }
        onLayersChanged?.invoke()
        invalidate()
        return smartLayerLockingEnabled
    }

    private var lastShapeTapTime = 0L
    private var lastShapeTapX = 0f
    private var lastShapeTapY = 0f
    private var draggedCaptionIndex: Int? = null
    private var draggedImageIndex: Int? = null
    private var imageHandle: CaptionHandle = CaptionHandle.MOVE
    private var imageHandleStartDistance = 1f
    private var imageHandleStartAngle = 0f
    private var imageHandleStartScale = 1f
    private var imageHandleStartRotation = 0f
    private var imageHandleStartCenterX = 0f
    private var imageHandleStartCenterY = 0f

    private enum class CaptionHandle { MOVE, SCALE, ROTATE, DELETE }
    private var captionHandle: CaptionHandle = CaptionHandle.MOVE
    private var captionHandleStartDistance = 1f
    private var captionHandleStartAngle = 0f
    private var captionHandleStartScale = 1f
    private var captionHandleStartRotation = 0f
    private var captionHandleStartCenterX = 0f
    private var captionHandleStartCenterY = 0f
    private var captionHandleOffsetX = 0f
    private var captionHandleOffsetY = 0f

    private var activeStrokeTargetIndex: Int? = null
    private var activeStrokeIsImage = false
    private var activeStrokeIsCaption = false

    private var strokeBuffer: Bitmap? = null
    private var strokeBufferCanvas: Canvas? = null
    private var strokeAlpha = 255
    private var strokeBlurRadius = 0f

    private var smoothedX = 0f
    private var smoothedY = 0f
    private var prevMidX = 0f
    private var prevMidY = 0f
    private var strokePath = Path()

    private var pinchInitialDist = 0f
    private var pinchInitialScale = 1.0f
    private var pinchInitialAngle = 0f
    private var pinchInitialRotation = 0f

    private var captionPinchInitialDist = 0f
    private var captionPinchInitialScale = 1f
    private var captionPinchInitialAngle = 0f
    private var captionPinchInitialRotation = 0f

    private var dragOffsetX = 0f
    private var dragOffsetY = 0f

    private var downX = 0f
    private var downY = 0f
    private var movedBeyondTap = false
    private var lastCaptionTapIndex: Int? = null
    private var lastCaptionTapTimeMs: Long = 0L

    private var isSamplingColor = false
    private var loupeX = 0f
    private var loupeY = 0f
    private var sampledColor = Color.RED

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isFilterBitmap = true
    }

    private val imageDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val strokeCommitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }

    private fun createBlankCanvasBitmap(): Bitmap {
        val w = maxOf(width, 720)
        val h = maxOf(height, 720)

        return Bitmap.createBitmap(
            w,
            h,
            Bitmap.Config.ARGB_8888
        ).apply {
            setHasAlpha(true)
        }
    }

    fun addShapeLayer(shape: String, shapeColor: Int, sizePercent: Int, opacityPercent: Int, fill: Boolean, strokeWidthPercent: Int = 1) {
        val targetWidth = width.coerceAtLeast(720)
        val targetHeight = height.coerceAtLeast(720)
        val shapeBitmap = com.memelab.editor.tools.ShapesRenderer.render(targetWidth, targetHeight, shape, shapeColor, sizePercent, opacityPercent, fill, strokeWidthPercent)
        saveState()
        val backup = shapeBitmap.copy(Bitmap.Config.ARGB_8888, true)
        elements.add(ImageLayer(bitmap = shapeBitmap, originalBitmap = backup, xRatio = 0.5f, yRatio = 0.5f, userScale = 0.55f, rotationDeg = 0f, label = "Shape: $shape", shapeSpec = ShapeLayerSpec(shape, shapeColor, sizePercent, opacityPercent, fill, strokeWidthPercent)))
        activateLayer(elements.lastIndex)
        setTool(EditorTool.MOVE)
        onLayersChanged?.invoke()
        invalidate()
    }

    internal fun getShapeSpecAt(index: Int): ShapeLayerSpec? =
        (elements.getOrNull(index) as? ImageLayer)?.shapeSpec?.copy()

    internal fun updateShapeLayer(index: Int, spec: ShapeLayerSpec): Boolean {
        val layer = elements.getOrNull(index) as? ImageLayer ?: return false
        if (layer.shapeSpec == null) return false
        val rendered = com.memelab.editor.tools.ShapesRenderer.render(
            layer.bitmap.width, layer.bitmap.height, spec.shape, spec.color,
            spec.sizePercent, spec.opacityPercent, spec.fill, spec.strokeWidthPercent
        )
        saveState()
        layer.bitmap = rendered
        layer.originalBitmap = rendered.copy(Bitmap.Config.ARGB_8888, true)
        layer.shapeSpec = spec.copy()
        layer.label = "Shape: ${spec.shape}"
        activateLayer(index)
        onLayersChanged?.invoke()
        invalidate()
        return true
    }

    fun addBlankPaintLayer() {
        saveState()

        val paintCount = elements.count { it is PaintLayer } + 1

        elements.add(
            PaintLayer(
                bitmap = createBlankCanvasBitmap(),
                label = "Layer $paintCount"
            )
        )

        activateLayer(elements.lastIndex)
        onLayersChanged?.invoke()
        invalidate()
    }

    fun layerCount(): Int = elements.size

    fun selectLayer(index: Int) {
        if (index in elements.indices) {
            activateLayer(index)
            // Selecting a transformable layer in the Layers panel means the user
            // intends to manipulate that object, not paint on the canvas.
            if (elements[index] is ImageLayer || elements[index] is CaptionItem) {
                setTool(EditorTool.MOVE)
            }
            onLayersChanged?.invoke()
            invalidate()
        }
    }

    fun toggleActiveLayerLock(): Boolean {
        val item = activeLayerIndex?.let { elements.getOrNull(it) } ?: return false
        saveState()
        item.locked = !item.locked
        onLayersChanged?.invoke()
        invalidate()
        return item.locked
    }

    fun setLayerLocked(index: Int, locked: Boolean) {
        val item = elements.getOrNull(index) ?: return
        if (item.locked == locked) return
        saveState()
        item.locked = locked
        onLayersChanged?.invoke()
        invalidate()
    }

    fun renameLayer(index: Int, name: String) {
        val item = elements.getOrNull(index) ?: return
        val clean = name.trim().take(48)
        if (clean.isEmpty() || clean == itemTitle(item)) return
        saveState()
        when (item) {
            is ImageLayer -> item.label = clean
            is PaintLayer -> item.label = clean
            is CaptionItem -> item.label = clean
        }
        onLayersChanged?.invoke()
        invalidate()
    }

    fun duplicateLayer(index: Int): Boolean {
        val item = elements.getOrNull(index) ?: return false
        saveState()
        val copy = item.cloneItem()
        when (copy) {
            is ImageLayer -> { copy.xRatio = (copy.xRatio + 0.04f).coerceIn(0f, 1f); copy.label = "${itemTitle(item)} Copy" }
            is CaptionItem -> { copy.xRatio = (copy.xRatio + 0.04f).coerceIn(0f, 1f); copy.yRatio = (copy.yRatio + 0.04f).coerceIn(0f, 1f); copy.label = "${itemTitle(item)} Copy" }
            is PaintLayer -> copy.label = "${itemTitle(item)} Copy"
        }
        elements.add(index + 1, copy)
        activateLayer(index + 1)
        if (copy is ImageLayer || copy is CaptionItem) setTool(EditorTool.MOVE)
        onLayersChanged?.invoke()
        invalidate()
        return true
    }

    fun moveLayer(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in elements.indices || toIndex !in elements.indices || fromIndex == toIndex) return false
        saveState()
        val item = elements.removeAt(fromIndex)
        elements.add(toIndex, item)
        activateLayer(toIndex)
        onLayersChanged?.invoke()
        invalidate()
        return true
    }

    /**
     * Picsart-style merge: flattens the chosen layers (photos, drawings, shapes and text alike) into a
     * single raster layer placed where the top-most chosen layer was. Only visible, unlocked layers
     * are merged; at least two are required. One undo step restores everything.
     */
    fun mergeLayers(indices: List<Int>): Boolean {
        if (width <= 0 || height <= 0) return false
        val picked = indices.distinct()
            .filter { it in elements.indices }
            .sorted()
            .filter { elements[it].visible && !elements[it].locked }
        if (picked.size < 2) return false

        saveState()

        val merged = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val mergedCanvas = Canvas(merged)
        picked.forEach { idx ->
            when (val item = elements[idx]) {
                is ImageLayer -> drawImageLayer(mergedCanvas, item, null)
                is PaintLayer -> drawPaintLayer(mergedCanvas, item, null)
                is CaptionItem -> drawCaption(mergedCanvas, item, null)
            }
        }

        val insertAt = picked.last() - (picked.size - 1)
        picked.asReversed().forEach { elements.removeAt(it) }
        // A merged result is a movable artwork object, not a canvas-anchored
        // paint layer. Trim transparent margins so hit-testing and handles
        // surround the visible pixels rather than the entire canvas.
        elements.add(insertAt, createMovableImageLayer(merged, "Merged"))
        activateLayer(insertAt)
        clearTransformGestureState()
        setTool(EditorTool.MOVE)

        onLayersChanged?.invoke()
        invalidate()
        return true
    }

    /**
     * Converts a flattened result into a normal transformable image object.
     * Transparent margins are trimmed so taps select the visible artwork,
     * while the original canvas-space center and on-screen pixel size remain
     * unchanged when the object is first created.
     */
    private fun createMovableImageLayer(source: Bitmap, label: String): ImageLayer {
        val sourceWidth = source.width.coerceAtLeast(1)
        val sourceHeight = source.height.coerceAtLeast(1)
        val row = IntArray(sourceWidth)
        var minX = sourceWidth
        var minY = sourceHeight
        var maxX = -1
        var maxY = -1

        for (y in 0 until sourceHeight) {
            source.getPixels(row, 0, sourceWidth, 0, y, sourceWidth, 1)
            for (x in 0 until sourceWidth) {
                if (Color.alpha(row[x]) != 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        // Keep a small transparent safety margin around antialiased edges.
        if (maxX >= minX && maxY >= minY) {
            minX = (minX - 2).coerceAtLeast(0)
            minY = (minY - 2).coerceAtLeast(0)
            maxX = (maxX + 2).coerceAtMost(sourceWidth - 1)
            maxY = (maxY + 2).coerceAtMost(sourceHeight - 1)
        } else {
            minX = 0
            minY = 0
            maxX = sourceWidth - 1
            maxY = sourceHeight - 1
        }

        val trimmed = if (minX == 0 && minY == 0 && maxX == sourceWidth - 1 && maxY == sourceHeight - 1) {
            source
        } else {
            Bitmap.createBitmap(source, minX, minY, maxX - minX + 1, maxY - minY + 1).also {
                if (!source.isRecycled) source.recycle()
            }
        }

        val canvasWidth = width.coerceAtLeast(1).toFloat()
        val canvasHeight = height.coerceAtLeast(1).toFloat()
        val fitScale = min(canvasWidth / trimmed.width, canvasHeight / trimmed.height).coerceAtLeast(0.0001f)
        val centerX = (minX + maxX + 1) * 0.5f
        val centerY = (minY + maxY + 1) * 0.5f

        return ImageLayer(
            bitmap = trimmed,
            originalBitmap = trimmed.copy(Bitmap.Config.ARGB_8888, true),
            xRatio = (centerX / canvasWidth).coerceIn(0f, 1f),
            yRatio = (centerY / canvasHeight).coerceIn(0f, 1f),
            userScale = (1f / fitScale).coerceIn(0.01f, 100f),
            rotationDeg = 0f,
            label = label
        )
    }

    private fun clearTransformGestureState() {
        draggedCaptionIndex = null
        draggedImageIndex = null
        captionPinchInitialDist = 0f
        pinchInitialDist = 0f
        captionHandle = CaptionHandle.MOVE
        imageHandle = CaptionHandle.MOVE
        movedBeyondTap = false
    }

    /** Adds a full-canvas solid color as the bottom-most layer (a background you can hide, recolor or delete). */
    fun addBackgroundLayer(fillColor: Int) {
        if (width <= 0 || height <= 0) return
        saveState()
        val bg = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bg).drawColor(fillColor)
        elements.add(0, PaintLayer(bitmap = bg, label = "Background"))
        activateLayer(0)
        onLayersChanged?.invoke()
        invalidate()
    }

    private val gridTile: Paint by lazy {
        val d = resources.displayMetrics.density
        val cell = (9f * d).toInt().coerceAtLeast(6)
        val tile = Bitmap.createBitmap(cell * 2, cell * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(tile)
        val p = Paint()
        p.color = Color.parseColor("#F4F4F5"); c.drawRect(0f, 0f, cell * 2f, cell * 2f, p)
        p.color = Color.parseColor("#E1E1E6")
        c.drawRect(cell.toFloat(), 0f, cell * 2f, cell.toFloat(), p)
        c.drawRect(0f, cell.toFloat(), cell.toFloat(), cell * 2f, p)
        Paint().apply { shader = android.graphics.BitmapShader(tile, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT) }
    }

    /** Preview-only checkerboard that shows the canvas is transparent; never part of exports. */
    private fun drawTransparencyGrid(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), gridTile)
    }

    /** Merges the layer at [index] into the one directly beneath it. */
    fun mergeLayerDown(index: Int): Boolean = mergeLayers(listOf(index - 1, index))

    private fun itemTitle(item: CanvasElement): String = when (item) {
        is ImageLayer -> item.label
        is PaintLayer -> item.label
        is CaptionItem -> item.label
    }

    fun toggleLayerVisibility(index: Int) {
        val item = elements.getOrNull(index) ?: return

        saveState()
        item.visible = !item.visible

        onLayersChanged?.invoke()
        invalidate()
    }

    fun setActiveLayerOpacity(opacity: Float) {
        val idx = activeLayerIndex ?: return
        val item = elements.getOrNull(idx) ?: return

        item.opacity = opacity.coerceIn(0f, 1f)

        onLayersChanged?.invoke()
        invalidate()
    }

    fun getActiveLayerOpacity(): Float? =
        activeLayerIndex?.let { elements.getOrNull(it)?.opacity }

    fun deleteActiveLayer() {
        val idx = activeLayerIndex ?: return

        if (idx in elements.indices) {
            saveState()
            elements.removeAt(idx)

            activeLayerIndex = elements.indices.lastOrNull()
            if (smartLayerLockingEnabled) activeLayerIndex?.let { activateLayer(it) }

            onLayersChanged?.invoke()
            invalidate()
        }
    }

    fun getLayerStackTopToBottom(): List<LayerCardInfo> {
        var photoCounter = 0
        var paintCounter = 0
        var textCounter = 0

        val baseTitles = elements.map { item ->
            when (item) {
                is ImageLayer -> { photoCounter++; item.label.ifBlank { "Photo $photoCounter" } }
                is PaintLayer -> { paintCounter++; item.label.ifBlank { "Draw $paintCounter" } }
                is CaptionItem -> { textCounter++; item.label.ifBlank { "Text $textCounter" } }
            }
        }

        return elements.indices.reversed().map { idx ->
            val item = elements[idx]

            val thumb = when (item) {
                is ImageLayer -> {
                    Bitmap.createScaledBitmap(
                        item.bitmap,
                        64,
                        64,
                        true
                    )
                }

                is PaintLayer -> {
                    val b = Bitmap.createBitmap(
                        64,
                        64,
                        Bitmap.Config.ARGB_8888
                    )

                    val c = Canvas(b)
                    c.drawColor(Color.WHITE)

                    c.drawBitmap(
                        item.bitmap,
                        Rect(
                            0,
                            0,
                            item.bitmap.width,
                            item.bitmap.height
                        ),
                        RectF(0f, 0f, 64f, 64f),
                        imageDrawPaint
                    )

                    b
                }

                is CaptionItem -> {
                    val b = Bitmap.createBitmap(
                        64,
                        64,
                        Bitmap.Config.ARGB_8888
                    )

                    val c = Canvas(b)
                    c.drawColor(Color.parseColor("#242429"))

                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = item.color
                        textSize = 9f
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.DEFAULT_BOLD
                    }
                    val sample = item.text.take(12).ifBlank { "Text" }
                    c.drawText(sample, 32f, 34f, tp)
                    val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = item.outlineColor
                        textSize = 9f
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.DEFAULT_BOLD
                    }
                    c.drawText("T", 32f, 48f, outline)
                    b
                }
            }

            LayerCardInfo(
                index = idx,
                title = baseTitles[idx],
                visible = item.visible,
                opacity = item.opacity,
                thumbnail = thumb,
                locked = item.locked,
                kind = when (item) { is ImageLayer -> "Image"; is PaintLayer -> "Drawing"; is CaptionItem -> "Text" }
            )
        }
    }

    fun configurePixelate(mode: String, blockSize: Int, brushSize: Float, tintColor: Int, tintOpacity: Int) {
        val oldBlockSize = pixelateBlockSize
        val oldTintColor = pixelateTintColor
        val oldTintOpacity = pixelateTintOpacity
        val nextTintOpacity = tintOpacity.coerceIn(0, 100)
        val tintChanged = oldTintColor != tintColor || oldTintOpacity != nextTintOpacity
        if (pixelateHasSelection && tintChanged && (pixelateEditMode == PixelateEditMode.ALL || (pixelateEditMode == PixelateEditMode.INDIVIDUAL && pixelateCellColors.isNotEmpty() && oldTintOpacity != nextTintOpacity))) pushPixelateUndo()
        pixelateMode = when (mode.lowercase()) {
            "rectangle", "rect" -> PixelateSelectionMode.RECTANGLE
            "circle" -> PixelateSelectionMode.CIRCLE
            else -> PixelateSelectionMode.BRUSH
        }
        pixelateBlockSize = blockSize.coerceIn(3, 100)
        pixelateBrushSize = brushSize.coerceIn(8f, 300f)
        pixelateTintColor = tintColor
        pixelateTintOpacity = tintOpacity.coerceIn(0, 100)
        if (pixelateHasSelection && (oldBlockSize != pixelateBlockSize || pixelateEditMode == PixelateEditMode.ALL || (pixelateEditMode == PixelateEditMode.INDIVIDUAL && oldTintOpacity != pixelateTintOpacity))) rebuildPixelatePreview()
        invalidate()
    }

    fun setPixelateEditMode(mode: String) {
        pixelateEditMode = when (mode.lowercase()) {
            "individual", "edit" -> PixelateEditMode.INDIVIDUAL
            "all", "color all" -> PixelateEditMode.ALL
            else -> PixelateEditMode.SELECT
        }
        if (pixelateHasSelection) rebuildPixelatePreview()
        invalidate()
    }

    private fun pixelateSnapshot() = PixelateSnapshot(pixelateCellColors.toMap(), pixelateTintColor, pixelateTintOpacity, pixelateEditMode)

    private fun restorePixelateSnapshot(snapshot: PixelateSnapshot) {
        pixelateCellColors.clear(); pixelateCellColors.putAll(snapshot.colors)
        pixelateTintColor = snapshot.tintColor
        pixelateTintOpacity = snapshot.tintOpacity
        pixelateEditMode = snapshot.editMode
    }

    private fun pushPixelateUndo() {
        pixelateUndo.add(pixelateSnapshot())
        if (pixelateUndo.size > 30) pixelateUndo.removeAt(0)
        pixelateRedo.clear()
    }

    fun undoPixelateEdit(): Boolean {
        if (pixelateUndo.isEmpty()) return false
        pixelateRedo.add(pixelateSnapshot())
        restorePixelateSnapshot(pixelateUndo.removeAt(pixelateUndo.lastIndex))
        rebuildPixelatePreview(); invalidate(); return true
    }

    fun redoPixelateEdit(): Boolean {
        if (pixelateRedo.isEmpty()) return false
        pixelateUndo.add(pixelateSnapshot())
        restorePixelateSnapshot(pixelateRedo.removeAt(pixelateRedo.lastIndex))
        rebuildPixelatePreview(); invalidate(); return true
    }

    private fun buildPixelateBitmap(): Bitmap? {
        if (!pixelateHasSelection || width <= 0 || height <= 0) return null
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderArtwork(Canvas(source), includeSelectionGuides = false)
        val step = pixelateBlockSize.coerceIn(3, 100)
        pixelateGridColumns = (width + step - 1) / step
        pixelateGridRows = (height + step - 1) / step
        val tiny = Bitmap.createScaledBitmap(source, pixelateGridColumns, pixelateGridRows, false)
        val mosaic = Bitmap.createScaledBitmap(tiny, width, height, false)
        tiny.recycle()
        val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        val maskCanvas = Canvas(mask)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = if (pixelateMode == PixelateSelectionMode.BRUSH) Paint.Style.STROKE else Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            strokeWidth = pixelateBrushSize
        }
        maskCanvas.drawPath(pixelatePath, maskPaint)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(output)
        outCanvas.drawBitmap(mosaic, 0f, 0f, null)
        val dstIn = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        outCanvas.drawBitmap(mask, 0f, 0f, dstIn); dstIn.xfermode = null
        if (pixelateEditMode == PixelateEditMode.ALL && pixelateTintOpacity > 0) {
            val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pixelateTintColor; alpha = pixelateTintOpacity * 255 / 100
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            }
            outCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tint); tint.xfermode = null
        }
        if (pixelateCellColors.isNotEmpty() && pixelateTintOpacity > 0) {
            val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                alpha = pixelateTintOpacity * 255 / 100
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            }
            val cellW = width.toFloat() / pixelateGridColumns
            val cellH = height.toFloat() / pixelateGridRows
            pixelateCellColors.forEach { (index, cellColor) ->
                val col = index % pixelateGridColumns; val row = index / pixelateGridColumns
                if (row < pixelateGridRows) {
                    cellPaint.color = cellColor
                    outCanvas.drawRect(col * cellW, row * cellH, (col + 1) * cellW, (row + 1) * cellH, cellPaint)
                }
            }
            cellPaint.xfermode = null
        }
        source.recycle(); mosaic.recycle(); mask.recycle()
        return output
    }

    private fun rebuildPixelatePreview() {
        val next = buildPixelateBitmap()
        pixelatePreviewBitmap?.recycle()
        pixelatePreviewBitmap = next
    }

    fun clearPixelateSelection() {
        pixelatePath.reset(); pixelateHasSelection = false
        pixelateCellColors.clear(); pixelateUndo.clear(); pixelateRedo.clear()
        pixelatePreviewBitmap?.recycle(); pixelatePreviewBitmap = null
        pixelateEditMode = PixelateEditMode.SELECT
        invalidate()
    }

    fun applyPixelateSelection(): Boolean {
        if (!pixelateHasSelection || width <= 0 || height <= 0) return false
        val output = buildPixelateBitmap() ?: return false
        saveState()
        elements.add(PaintLayer(bitmap = output, label = "Mosaic"))
        activateLayer(elements.lastIndex)
        onLayersChanged?.invoke()
        clearPixelateSelection()
        return true
    }

    fun getPixelateTintColor(): Int = pixelateTintColor
    fun getPixelateTintOpacity(): Int = pixelateTintOpacity

    fun getActiveTool(): EditorTool = tool

    fun setTool(value: EditorTool) {
        val changed = tool != value
        tool = value
        if (value != EditorTool.ERASER) shapePreviewActive = false

        if (value != EditorTool.EYEDROPPER) {
            isSamplingColor = false
        }

        invalidate()
        if (changed) onActiveToolChanged?.invoke(value)
    }

    fun setBrushStyle(style: BrushStyle) {
        brushStyle = style
    }

    fun setColor(value: Int) {
        color = value
    }

    fun setBrushSize(value: Float) {
        brushSize = value.coerceIn(2f, 120f)
    }

    fun setBrushOpacity(value: Int) { brushOpacity = value.coerceIn(0, 100) }
    fun setBrushHardness(value: Int) { brushHardness = value.coerceIn(0, 100) }

    fun setStrokeSmoothing(value: Float) {
        strokeSmoothing = value.coerceIn(0f, 0.9f)
    }

    fun setEraserOpacity(value: Int) {
        eraser = eraser.copy(opacity = value).sanitized()
    }

    fun setEraserHardness(value: Int) {
        eraser = eraser.copy(hardness = value).sanitized()
    }

    fun getEraserOpacity(): Int = eraser.opacity

    fun getEraserHardness(): Int = eraser.hardness

    fun setEraserSize(value: Float) {
        eraser = eraser.copy(size = value).sanitized()
    }

    /** The active eraser preset and all of its parameters. */
    fun getEraserSettings(): EraserSettings = eraser

    fun setEraserSettings(settings: EraserSettings) {
        val wasShape = eraser.type == EraserType.SHAPE
        eraser = settings.sanitized()
        if (tool == EditorTool.ERASER && eraser.type == EraserType.SHAPE && !wasShape) {
            ensureShapePreview()
        } else if (eraser.type != EraserType.SHAPE) {
            shapePreviewActive = false
        }
        invalidate()
    }

    fun hasPendingShapeEraser(): Boolean = shapePreviewActive

    private fun ensureShapePreview() {
        if (width <= 0 || height <= 0) return
        if (!shapePreviewActive) {
            shapePreviewCx = width * 0.5f
            shapePreviewCy = height * 0.5f
            val base = min(width, height) * 0.34f
            shapePreviewW = base
            shapePreviewH = base
            shapePreviewRotation = 0f
            shapePreviewActive = true
        }
    }

    fun cancelShapeEraserPreview() {
        shapePreviewActive = false
        invalidate()
    }

    fun applyShapeEraserPreview(): Boolean {
        if (!shapePreviewActive || tool != EditorTool.ERASER || eraser.type != EraserType.SHAPE) return false
        val cx = shapePreviewCx
        val cy = shapePreviewCy
        val target = activeLayerIndex?.takeIf { it in elements.indices } ?:
            hitTestImageIndex(cx, cy) ?: hitTestCaptionIndex(cx, cy)
                ?: elements.indices.lastOrNull { elements[it] is PaintLayer && elements[it].visible && !elements[it].locked }
                ?: return false
        val item = elements.getOrNull(target) ?: return false
        if (!item.visible || item.locked) return false
        val isCaption = item is CaptionItem
        val isImage = item is ImageLayer
        if (item !is CaptionItem && item !is ImageLayer && item !is PaintLayer) return false

        saveState()
        beginStrokeSession(target, isImage, cx, cy, isCaption)
        val bufCanvas = strokeBufferCanvas ?: run { finishStrokeSession(false); return false }
        bufCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val shapePath = eraser.shape.buildPath(1f, Path())
        val bounds = RectF()
        shapePath.computeBounds(bounds, true)
        val local = Matrix().apply {
            setRectToRect(bounds, RectF(-shapePreviewW / 2f, -shapePreviewH / 2f, shapePreviewW / 2f, shapePreviewH / 2f), Matrix.ScaleToFit.FILL)
            postRotate(shapePreviewRotation)
            postTranslate(cx, cy)
        }
        shapePath.transform(local)

        val center = mapStrokePoint(target, cx, cy) ?: run { finishStrokeSession(false); return false }
        val px = mapStrokePoint(target, cx + 1f, cy) ?: run { finishStrokeSession(false); return false }
        val py = mapStrokePoint(target, cx, cy + 1f) ?: run { finishStrokeSession(false); return false }
        val map = Matrix().apply {
            setValues(floatArrayOf(px[0]-center[0], py[0]-center[0], center[0], px[1]-center[1], py[1]-center[1], center[1], 0f, 0f, 1f))
        }
        shapePath.transform(map)
        val sx = hypot(px[0]-center[0], px[1]-center[1])
        val sy = hypot(py[0]-center[0], py[1]-center[1])
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = if (eraser.shapeMode == EraserShapeMode.FILL) Paint.Style.FILL else Paint.Style.STROKE
            strokeWidth = eraser.size * (sx + sy) * 0.5f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        bufCanvas.drawPath(shapePath, maskPaint)
        finishStrokeSession(true)
        shapePreviewActive = false
        activateLayer(target)
        onLayersChanged?.invoke()
        invalidate()
        return true
    }

    private fun snapshot(): List<CanvasElement> =
        elements.map { it.cloneItem() }

    private fun saveState() {
        history.pushUndo(snapshot())
    }

    private fun syncActiveAfterHistory() {
        if (
            activeLayerIndex == null ||
            activeLayerIndex !in elements.indices
        ) {
            activeLayerIndex = elements.indices.lastOrNull()
        }
        if (smartLayerLockingEnabled) activeLayerIndex?.let { activateLayer(it) }

        onLayersChanged?.invoke()
    }

    fun undo() {
        val previous = history.undo(snapshot()) ?: return

        elements.clear()
        elements.addAll(previous)

        syncActiveAfterHistory()
        invalidate()
    }

    fun redo() {
        val next = history.redo(snapshot()) ?: return

        elements.clear()
        elements.addAll(next)

        syncActiveAfterHistory()
        invalidate()
    }

    fun addImage(bitmap: Bitmap) {
        saveState()

        val maxSide = 1280

        val scale = min(
            1f,
            maxSide.toFloat() / maxOf(bitmap.width, bitmap.height)
        )

        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }

        val mutableMain = scaled.copy(
            Bitmap.Config.ARGB_8888,
            true
        ).apply {
            setHasAlpha(true)
        }

        val mutableBackup = scaled.copy(
            Bitmap.Config.ARGB_8888,
            true
        ).apply {
            setHasAlpha(true)
        }

        val existingImages = elements.count { it is ImageLayer }
        val shift = ((existingImages % 4) - 1.5f) * 0.05f

        elements.add(
            ImageLayer(
                bitmap = mutableMain,
                originalBitmap = mutableBackup,
                xRatio = (0.5f + shift).coerceIn(0.2f, 0.8f),
                yRatio = (0.5f + shift).coerceIn(0.2f, 0.8f),
                userScale = 0.85f,
                rotationDeg = 0f
            )
        )

        activateLayer(elements.lastIndex)
        setTool(EditorTool.MOVE)

        onLayersChanged?.invoke()
        invalidate()
    }

    fun addCaption(
        text: String,
        captionColor: Int = color,
        scale: Float = 1.0f
    ) {
        saveState()

        val existingCount = elements.count { it is CaptionItem }

        val yRatio = when (existingCount) {
            0 -> 0.14f
            1 -> 0.86f
            else -> 0.28f + (existingCount % 4) * 0.14f
        }

        elements.add(
            CaptionItem(
                text.uppercase(),
                captionColor,
                0.5f,
                yRatio,
                scale.coerceIn(0.5f, 2.0f)
            )
        )

        activateLayer(elements.lastIndex)
        setTool(EditorTool.MOVE)

        onLayersChanged?.invoke()
        invalidate()
    }

    fun addCaptionItem(caption: CaptionItem) {
        saveState()

        elements.add(
            caption.copy(
                eraserMask = caption.eraserMask?.copy(
                    Bitmap.Config.ARGB_8888,
                    true
                )
            )
        )

        activateLayer(elements.lastIndex)
        setTool(EditorTool.MOVE)

        onLayersChanged?.invoke()
        invalidate()
    }

    fun getCaptionAt(index: Int): CaptionItem? {
        val caption = elements.getOrNull(index) as? CaptionItem
            ?: return null

        return caption.copy(
            eraserMask = caption.eraserMask?.copy(
                Bitmap.Config.ARGB_8888,
                true
            )
        )
    }

    fun updateCaptionItemAt(index: Int, caption: CaptionItem) {
        if (elements.getOrNull(index) !is CaptionItem) return

        saveState()

        elements[index] = caption.copy(
            eraserMask = caption.eraserMask?.copy(
                Bitmap.Config.ARGB_8888,
                true
            )
        )

        activateLayer(index)

        onLayersChanged?.invoke()
        invalidate()
    }

    fun updateCaptionAt(
        index: Int,
        newText: String,
        newColor: Int,
        newScale: Float
    ) {
        val item = elements.getOrNull(index) as? CaptionItem ?: return

        saveState()

        item.text = newText
        item.color = newColor
        item.scale = newScale.coerceIn(0.5f, 2.0f)

        invalidate()
    }

    fun removeElementAt(index: Int) {
        if (index in elements.indices) {
            saveState()
            elements.removeAt(index)

            syncActiveAfterHistory()
            invalidate()
        }
    }

    fun clearArtwork() {
        saveState()

        elements.clear()
        activeLayerIndex = null

        onLayersChanged?.invoke()
        invalidate()
    }

    private fun imageMetrics(layer: ImageLayer): ImageMetrics {
        val img = layer.bitmap

        val baseScale = min(
            width.toFloat() / img.width,
            height.toFloat() / img.height
        )

        val totalScale = baseScale * layer.userScale
        val cx = width * layer.xRatio
        val cy = height * layer.yRatio

        return ImageMetrics(
            cx,
            cy,
            totalScale,
            img.width * totalScale,
            img.height * totalScale
        )
    }

    private data class ImageMetrics(
        val cx: Float,
        val cy: Float,
        val totalScale: Float,
        val drawnW: Float,
        val drawnH: Float
    )

    private fun viewToBitmapPoint(
        layer: ImageLayer,
        vx: Float,
        vy: Float
    ): FloatArray? {
        if (width <= 0 || height <= 0) return null

        val m = imageMetrics(layer)

        if (m.totalScale <= 0f) return null

        val dx = vx - m.cx
        val dy = vy - m.cy

        val rad = Math.toRadians(
            (-layer.rotationDeg).toDouble()
        )

        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        val unrotX = dx * cosA - dy * sinA
        val unrotY = dx * sinA + dy * cosA

        val bx =
            (unrotX / m.totalScale) +
                (layer.bitmap.width * 0.5f)

        val by =
            (unrotY / m.totalScale) +
                (layer.bitmap.height * 0.5f)

        return floatArrayOf(bx, by)
    }

    private fun isPointInsideImage(
        layer: ImageLayer,
        vx: Float,
        vy: Float
    ): Boolean {
        val pt = viewToBitmapPoint(layer, vx, vy) ?: return false

        return pt[0] in 0f..layer.bitmap.width.toFloat() &&
            pt[1] in 0f..layer.bitmap.height.toFloat()
    }

    private fun isPointInsideShapePixels(layer: ImageLayer, vx: Float, vy: Float): Boolean {
        val pt = viewToBitmapPoint(layer, vx, vy) ?: return false
        val px = pt[0].toInt()
        val py = pt[1].toInt()
        if (px !in 0 until layer.bitmap.width || py !in 0 until layer.bitmap.height) return false
        // Use the rendered alpha so transparent parts of the full-canvas shape layer
        // do not trigger editing when the user taps elsewhere on the canvas.
        return Color.alpha(layer.bitmap.getPixel(px, py)) > 8
    }

    private fun captionStrokePoint(
        caption: CaptionItem,
        x: Float,
        y: Float
    ): FloatArray {
        return TextRenderer.localPoint(
            caption,
            width,
            height,
            x,
            y,
            paint
        )
    }

    private fun beginStrokeSession(
        targetIdx: Int,
        isImage: Boolean,
        startX: Float,
        startY: Float,
        isCaption: Boolean = false
    ) {
        activeStrokeTargetIndex = targetIdx
        activeStrokeIsImage = isImage
        activeStrokeIsCaption = isCaption

        val targetW: Int
        val targetH: Int
        val mappedStartX: Float
        val mappedStartY: Float
        val scaleToTarget: Float
        var maskScaleX: Float
        var maskScaleY: Float

        when {
            isCaption -> {
                val caption =
                    elements.getOrNull(targetIdx) as? CaptionItem
                        ?: return

                targetW = 512
                targetH = 512

                val pt = captionStrokePoint(
                    caption,
                    startX,
                    startY
                )

                mappedStartX = pt[0]
                mappedStartY = pt[1]

                val bounds = captionBounds(caption)

                scaleToTarget = (
                    512f / maxOf(
                        bounds.width(),
                        bounds.height(),
                        1f
                    )
                )

                val ms = TextRenderer.maskScale(
                    caption,
                    width,
                    height,
                    paint
                )

                maskScaleX = ms[0]
                maskScaleY = ms[1]
            }

            isImage -> {
                val imgLayer =
                    elements[targetIdx] as ImageLayer

                targetW = imgLayer.bitmap.width
                targetH = imgLayer.bitmap.height

                val pt = viewToBitmapPoint(
                    imgLayer,
                    startX,
                    startY
                )

                mappedStartX =
                    pt?.get(0) ?: targetW * 0.5f

                mappedStartY =
                    pt?.get(1) ?: targetH * 0.5f

                val m = imageMetrics(imgLayer)

                scaleToTarget =
                    (1f / m.totalScale).coerceAtLeast(0.1f)

                maskScaleX = scaleToTarget
                maskScaleY = scaleToTarget
            }

            else -> {
                val pLayer =
                    elements[targetIdx] as PaintLayer

                targetW = pLayer.bitmap.width
                targetH = pLayer.bitmap.height

                val vw = maxOf(width, 1).toFloat()
                val vh = maxOf(height, 1).toFloat()

                mappedStartX = startX / vw * targetW
                mappedStartY = startY / vh * targetH

                scaleToTarget = (
                    targetW.toFloat() /
                        maxOf(width, 1).toFloat()
                    ).coerceAtLeast(0.1f)

                maskScaleX = scaleToTarget
                maskScaleY = (
                    targetH.toFloat() /
                        maxOf(height, 1).toFloat()
                    ).coerceAtLeast(0.1f)
            }
        }

        val buf = Bitmap.createBitmap(
            targetW.coerceAtLeast(1),
            targetH.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        ).apply {
            setHasAlpha(true)
        }

        strokeBuffer = buf
        strokeBufferCanvas = Canvas(buf)

        if (tool == EditorTool.ERASER) {
            // The eraser engine draws a white "remove" mask into the stroke
            // buffer; opacity is applied when the mask is composited.
            strokeAlpha = eraserAlpha
            strokeBlurRadius = 0f

            smoothedX = mappedStartX
            smoothedY = mappedStartY
            prevMidX = mappedStartX
            prevMidY = mappedStartY

            strokePath.reset()

            val stroker = EraserStroker(
                strokeBufferCanvas!!,
                eraser,
                maskScaleX,
                maskScaleY
            )

            stroker.begin(mappedStartX, mappedStartY)
            shapeEraserStartX = mappedStartX
            shapeEraserStartY = mappedStartY
            eraserStroker = stroker
            return
        }

        val baseStrokeWidth = (
            brushSize * scaleToTarget
            ).coerceAtLeast(1.5f)

        val appearance = BrushTool.configure(
            paint = strokePaint,
            style = brushStyle,
            color = color,
            baseWidth = baseStrokeWidth,
            eraser = false,
            brushOpacity = brushOpacity,
            brushHardness = brushHardness
        )

        strokeAlpha = appearance.alpha
        strokeBlurRadius = appearance.blurRadius

        smoothedX = mappedStartX
        smoothedY = mappedStartY

        prevMidX = mappedStartX
        prevMidY = mappedStartY

        strokePath = Path().apply {
            moveTo(mappedStartX, mappedStartY)
            lineTo(
                mappedStartX + 0.01f,
                mappedStartY + 0.01f
            )
        }

        strokeBufferCanvas?.drawPath(
            strokePath,
            strokePaint
        )

        strokePath.reset()
        strokePath.moveTo(mappedStartX, mappedStartY)
    }

    private fun mapStrokePoint(
        idx: Int,
        rawVx: Float,
        rawVy: Float
    ): FloatArray? {
        return when {
            activeStrokeIsCaption -> {
                val caption =
                    elements.getOrNull(idx) as? CaptionItem
                        ?: return null

                captionStrokePoint(caption, rawVx, rawVy)
            }

            activeStrokeIsImage -> {
                val imgLayer =
                    elements.getOrNull(idx) as? ImageLayer
                        ?: return null

                viewToBitmapPoint(
                    imgLayer,
                    rawVx,
                    rawVy
                )
            }

            else -> {
                val pLayer =
                    elements.getOrNull(idx) as? PaintLayer
                        ?: return null

                val vw = maxOf(width, 1).toFloat()
                val vh = maxOf(height, 1).toFloat()

                floatArrayOf(
                    rawVx / vw * pLayer.bitmap.width,
                    rawVy / vh * pLayer.bitmap.height
                )
            }
        }
    }

    private fun appendStrokePoint(
        rawVx: Float,
        rawVy: Float
    ) {
        val idx = activeStrokeTargetIndex ?: return
        val bufCanvas = strokeBufferCanvas ?: return

        val pt = mapStrokePoint(
            idx,
            rawVx,
            rawVy
        ) ?: return

        val tx = pt[0]
        val ty = pt[1]

        val alphaFollow =
            (1f - strokeSmoothing).coerceIn(0.1f, 1f)

        smoothedX += (tx - smoothedX) * alphaFollow
        smoothedY += (ty - smoothedY) * alphaFollow

        val midX = (prevMidX + smoothedX) * 0.5f
        val midY = (prevMidY + smoothedY) * 0.5f

        val activeEraser = eraserStroker

        if (activeEraser != null) {
            if (tool == EditorTool.ERASER && eraser.type == EraserType.SHAPE) {
                strokeBufferCanvas?.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                activeEraser.drawShapeGesture(shapeEraserStartX, shapeEraserStartY, tx, ty)
            } else {
                activeEraser.lineTo(prevMidX, prevMidY, midX, midY)
            }
            prevMidX = midX
            prevMidY = midY
            return
        }

        strokePath.quadTo(
            prevMidX,
            prevMidY,
            midX,
            midY
        )

        bufCanvas.drawPath(
            strokePath,
            strokePaint
        )

        strokePath.reset()
        strokePath.moveTo(midX, midY)

        prevMidX = midX
        prevMidY = midY
    }

    private fun finishStrokeSession(
        commitToLayer: Boolean
    ) {
        val idx = activeStrokeTargetIndex
        val buf = strokeBuffer

        if (commitToLayer && idx != null && buf != null) {

            when {
                activeStrokeIsCaption -> {
                    val caption =
                        elements.getOrNull(idx) as? CaptionItem

                    if (caption != null) {
                        if (caption.eraserMask == null) {
                            caption.eraserMask =
                                Bitmap.createBitmap(
                                    512,
                                    512,
                                    Bitmap.Config.ARGB_8888
                                ).apply {
                                    setHasAlpha(true)
                                }
                        }

                        val maskCanvas =
                            Canvas(caption.eraserMask!!)

                        strokeCommitPaint.xfermode = null
                        strokeCommitPaint.alpha = eraserAlpha

                        maskCanvas.drawBitmap(
                            buf,
                            0f,
                            0f,
                            strokeCommitPaint
                        )

                        strokeCommitPaint.alpha = 255
                    }
                }

                activeStrokeIsImage -> {
                    val imgLayer =
                        elements.getOrNull(idx) as? ImageLayer

                    if (imgLayer != null) {
                        val targetCanvas =
                            Canvas(imgLayer.bitmap)

                        if (tool == EditorTool.ERASER) {
                            strokeCommitPaint.xfermode =
                                PorterDuffXfermode(
                                    PorterDuff.Mode.DST_OUT
                                )

                            strokeCommitPaint.alpha = eraserAlpha
                        } else {
                            strokeCommitPaint.xfermode = null
                            strokeCommitPaint.alpha = strokeAlpha
                        }

                        targetCanvas.drawBitmap(
                            buf,
                            0f,
                            0f,
                            strokeCommitPaint
                        )

                        strokeCommitPaint.xfermode = null
                        strokeCommitPaint.alpha = 255
                    }
                }

                else -> {
                    val pLayer =
                        elements.getOrNull(idx) as? PaintLayer

                    if (pLayer != null) {
                        val targetCanvas =
                            Canvas(pLayer.bitmap)

                        if (tool == EditorTool.ERASER) {
                            strokeCommitPaint.xfermode =
                                PorterDuffXfermode(
                                    PorterDuff.Mode.DST_OUT
                                )

                            strokeCommitPaint.alpha = eraserAlpha
                        } else {
                            strokeCommitPaint.xfermode = null
                            strokeCommitPaint.alpha = strokeAlpha
                        }

                        targetCanvas.drawBitmap(
                            buf,
                            0f,
                            0f,
                            strokeCommitPaint
                        )

                        strokeCommitPaint.xfermode = null
                        strokeCommitPaint.alpha = 255
                    }
                }
            }
        }

        buf?.recycle()

        strokeBuffer = null
        strokeBufferCanvas = null
        eraserStroker = null

        activeStrokeTargetIndex = null
        activeStrokeIsImage = false
        activeStrokeIsCaption = false

        strokePath.reset()
    }

    private fun renderArtwork(
        canvas: Canvas,
        includeSelectionGuides: Boolean
    ) {
        // The canvas is transparent: backgrounds are ordinary layers (see addBackgroundLayer).
        elements.forEachIndexed { idx, item ->
            if (!item.visible) return@forEachIndexed

            val isLiveStrokeTarget =
                strokeBuffer != null &&
                    idx == activeStrokeTargetIndex

            when (item) {
                is ImageLayer -> {
                    drawImageLayer(
                        canvas,
                        item,
                        if (
                            isLiveStrokeTarget &&
                            activeStrokeIsImage
                        ) strokeBuffer else null
                    )

                    if (
                        includeSelectionGuides &&
                        idx == activeLayerIndex
                    ) {
                        drawImageSelectionOutline(
                            canvas,
                            item
                        )
                    }
                }

                is PaintLayer -> {
                    drawPaintLayer(
                        canvas,
                        item,
                        if (
                            isLiveStrokeTarget &&
                            !activeStrokeIsImage &&
                            !activeStrokeIsCaption
                        ) strokeBuffer else null
                    )
                }

                is CaptionItem -> {
                    drawCaption(
                        canvas,
                        item,
                        if (
                            isLiveStrokeTarget &&
                            activeStrokeIsCaption
                        ) strokeBuffer else null
                    )

                    if (
                        includeSelectionGuides &&
                        idx == activeLayerIndex
                    ) {
                        drawCaptionSelectionOutline(
                            canvas,
                            item
                        )
                    }
                }
            }
        }
    }

    private fun drawPaintLayer(
        canvas: Canvas,
        layer: PaintLayer,
        liveStrokeBitmap: Bitmap?
    ) {
        if (width <= 0 || height <= 0) return

        val alphaInt = (
            layer.opacity.coerceIn(0f, 1f) * 255f
            ).toInt()

        val srcRect = Rect(
            0,
            0,
            layer.bitmap.width,
            layer.bitmap.height
        )

        val dstRect = RectF(
            0f,
            0f,
            width.toFloat(),
            height.toFloat()
        )

        // A live eraser stroke must only cut this layer, not the layers below
        // it, so the layer and the stroke are composited in an offscreen pass.
        val isolateEraser =
            liveStrokeBitmap != null && tool == EditorTool.ERASER

        val isolatedLayer =
            if (isolateEraser) canvas.saveLayer(dstRect, null) else -1

        imageDrawPaint.alpha = alphaInt

        canvas.drawBitmap(
            layer.bitmap,
            srcRect,
            dstRect,
            imageDrawPaint
        )

        if (liveStrokeBitmap != null) {
            if (tool == EditorTool.ERASER) {
                strokeCommitPaint.xfermode =
                    PorterDuffXfermode(
                        PorterDuff.Mode.DST_OUT
                    )

                strokeCommitPaint.alpha = eraserAlpha
            } else {
                strokeCommitPaint.xfermode = null

                strokeCommitPaint.alpha = (
                    strokeAlpha *
                        alphaInt / 255f
                    ).toInt().coerceIn(0, 255)
            }

            canvas.drawBitmap(
                liveStrokeBitmap,
                srcRect,
                dstRect,
                strokeCommitPaint
            )

            strokeCommitPaint.xfermode = null
            strokeCommitPaint.alpha = 255
        }

        if (isolatedLayer >= 0) {
            canvas.restoreToCount(isolatedLayer)
        }

        imageDrawPaint.alpha = 255
    }

    private fun drawImageLayer(
        canvas: Canvas,
        layer: ImageLayer,
        liveStrokeBitmap: Bitmap?
    ) {
        if (width <= 0 || height <= 0) return

        val m = imageMetrics(layer)

        val alphaInt = (
            layer.opacity.coerceIn(0f, 1f) * 255f
            ).toInt()

        val matrix = Matrix().apply {
            postTranslate(
                -layer.bitmap.width * 0.5f,
                -layer.bitmap.height * 0.5f
            )

            postScale(
                m.totalScale,
                m.totalScale
            )

            postRotate(layer.rotationDeg)

            postTranslate(
                m.cx,
                m.cy
            )
        }

        val isolateEraser =
            liveStrokeBitmap != null && tool == EditorTool.ERASER

        val isolatedLayer =
            if (isolateEraser) canvas.saveLayer(null, null) else -1

        imageDrawPaint.alpha = alphaInt

        canvas.drawBitmap(
            layer.bitmap,
            matrix,
            imageDrawPaint
        )

        if (liveStrokeBitmap != null) {
            if (tool == EditorTool.ERASER) {
                strokeCommitPaint.xfermode =
                    PorterDuffXfermode(
                        PorterDuff.Mode.DST_OUT
                    )

                strokeCommitPaint.alpha = eraserAlpha
            } else {
                strokeCommitPaint.xfermode = null

                strokeCommitPaint.alpha = (
                    strokeAlpha *
                        alphaInt / 255f
                    ).toInt().coerceIn(0, 255)
            }

            canvas.drawBitmap(
                liveStrokeBitmap,
                matrix,
                strokeCommitPaint
            )

            strokeCommitPaint.xfermode = null
            strokeCommitPaint.alpha = 255
        }

        if (isolatedLayer >= 0) {
            canvas.restoreToCount(isolatedLayer)
        }

        imageDrawPaint.alpha = 255
    }

    private fun drawImageSelectionOutline(
        canvas: Canvas,
        layer: ImageLayer
    ) {
        val m = imageMetrics(layer)

        canvas.save()
        canvas.translate(m.cx, m.cy)
        canvas.rotate(layer.rotationDeg)

        val halfW = m.drawnW * 0.5f
        val halfH = m.drawnH * 0.5f

        paint.xfermode = null
        paint.alpha = 255
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.parseColor("#FFFFFF")

        canvas.drawRect(
            -halfW,
            -halfH,
            halfW,
            halfH,
            paint
        )

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE

        // Three distinct corner controls: delete (top-left), rotate (top-right), resize (bottom-right).
        val handleRadius = 13f
        val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(28, 28, 30)
            style = Paint.Style.FILL
        }
        val controls = listOf(
            floatArrayOf(-halfW, -halfH),
            floatArrayOf(halfW, -halfH),
            floatArrayOf(halfW, halfH)
        )
        controls.forEach { point ->
            canvas.drawCircle(point[0], point[1], handleRadius, paint)
            canvas.drawCircle(point[0], point[1], handleRadius - 2f, darkPaint)
        }

        val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.3f
            strokeCap = Paint.Cap.ROUND
        }
        // Delete X.
        canvas.drawLine(-halfW - 4.5f, -halfH - 4.5f, -halfW + 4.5f, -halfH + 4.5f, iconPaint)
        canvas.drawLine(-halfW + 4.5f, -halfH - 4.5f, -halfW - 4.5f, -halfH + 4.5f, iconPaint)
        // Rotate arrow.
        canvas.drawArc(RectF(halfW - 6f, -halfH - 6f, halfW + 6f, -halfH + 6f), 35f, 285f, false, iconPaint)
        canvas.drawLine(halfW + 4f, -halfH - 7f, halfW + 8f, -halfH - 2f, iconPaint)
        // Resize diagonal arrow.
        canvas.drawLine(halfW - 6f, halfH + 6f, halfW + 6f, halfH - 6f, iconPaint)
        canvas.drawLine(halfW + 1f, halfH - 6f, halfW + 6f, halfH - 6f, iconPaint)
        canvas.drawLine(halfW + 6f, halfH - 6f, halfW + 6f, halfH - 1f, iconPaint)

        canvas.restore()
    }

    private fun imageHandleAt(layer: ImageLayer, x: Float, y: Float): CaptionHandle? {
        val m = imageMetrics(layer)
        val dx = x - m.cx
        val dy = y - m.cy
        val rad = Math.toRadians((-layer.rotationDeg).toDouble())
        val lx = (dx * cos(rad) - dy * sin(rad)).toFloat()
        val ly = (dx * sin(rad) + dy * cos(rad)).toFloat()
        val halfW = m.drawnW * 0.5f
        val halfH = m.drawnH * 0.5f
        val touchRadius = 30f
        fun near(hx: Float, hy: Float) = hypot(lx - hx, ly - hy) <= touchRadius
        if (near(-halfW, -halfH)) return CaptionHandle.DELETE
        if (near(halfW, -halfH)) return CaptionHandle.ROTATE
        if (near(halfW, halfH)) return CaptionHandle.SCALE
        return null
    }

    private fun captionBounds(
        caption: CaptionItem
    ): RectF =
        TextRenderer.bounds(
            caption,
            width,
            height,
            paint
        )

    private fun drawCaption(
        canvas: Canvas,
        caption: CaptionItem,
        liveStrokeBitmap: Bitmap? = null
    ) {
        if (liveStrokeBitmap == null) {
            TextRenderer.draw(
                canvas,
                caption,
                width,
                height,
                paint
            )
            return
        }

        val previewCaption = caption.copy(
            eraserMask = caption.eraserMask?.copy(
                Bitmap.Config.ARGB_8888,
                true
            )
        )

        if (previewCaption.eraserMask == null) {
            previewCaption.eraserMask =
                Bitmap.createBitmap(
                    512,
                    512,
                    Bitmap.Config.ARGB_8888
                ).apply {
                    setHasAlpha(true)
                }
        }

        Canvas(previewCaption.eraserMask!!).drawBitmap(
            liveStrokeBitmap,
            0f,
            0f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                alpha = eraserAlpha
            }
        )

        TextRenderer.draw(
            canvas,
            previewCaption,
            width,
            height,
            paint
        )

        previewCaption.eraserMask?.recycle()
    }

    private fun captionSelectionFrame(caption: CaptionItem): RectF {
        val size = TextRenderer.textSizePx(caption, width, height)
        paint.typeface = com.memelab.editor.text.FontManager.getTypeface(
            caption.fontFamily, caption.bold, caption.italic
        )
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        val lines = caption.text.split("\n").ifEmpty { listOf("") }
        val halfW = (lines.maxOfOrNull { paint.measureText(it) } ?: size) / 2f + size * 0.65f
        val fm = paint.fontMetrics
        val halfH = (fm.descent - fm.ascent) * lines.size / 2f + size * 0.45f
        return RectF(-halfW, -halfH, halfW, halfH)
    }

    private fun drawCaptionSelectionOutline(canvas: Canvas, caption: CaptionItem) {
        val frame = captionSelectionFrame(caption)
        val cx = width * caption.xRatio
        val cy = height * caption.yRatio
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(caption.rotationDeg)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRect(frame, linePaint)

        // Compact transform handles: delete, rotate, and resize. All are one-finger draggable/tappable.
        val handleRadius = 13f
        val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 28, 30); style = Paint.Style.FILL }
        val deleteX = frame.left
        val deleteY = frame.top
        val rotateX = 0f
        val rotateY = frame.top - 42f
        val scaleX = frame.right
        val scaleY = frame.bottom

        // Connector for rotation handle.
        linePaint.strokeWidth = 1.5f
        canvas.drawLine(rotateX, frame.top, rotateX, rotateY + handleRadius, linePaint)
        listOf(floatArrayOf(deleteX, deleteY), floatArrayOf(rotateX, rotateY), floatArrayOf(scaleX, scaleY)).forEach {
            canvas.drawCircle(it[0], it[1], handleRadius, handlePaint)
            canvas.drawCircle(it[0], it[1], handleRadius - 2f, darkPaint)
        }
        // X delete icon
        linePaint.strokeWidth = 2.4f
        canvas.drawLine(deleteX - 5f, deleteY - 5f, deleteX + 5f, deleteY + 5f, linePaint)
        canvas.drawLine(deleteX + 5f, deleteY - 5f, deleteX - 5f, deleteY + 5f, linePaint)
        // Rotate icon: curved-arrow approximation with arrow head
        canvas.drawArc(RectF(rotateX - 6f, rotateY - 6f, rotateX + 6f, rotateY + 6f), 35f, 285f, false, linePaint)
        canvas.drawLine(rotateX + 4f, rotateY - 7f, rotateX + 8f, rotateY - 2f, linePaint)
        // Resize icon: diagonal arrows
        canvas.drawLine(scaleX - 6f, scaleY + 6f, scaleX + 6f, scaleY - 6f, linePaint)
        canvas.drawLine(scaleX + 1f, scaleY - 6f, scaleX + 6f, scaleY - 6f, linePaint)
        canvas.drawLine(scaleX + 6f, scaleY - 6f, scaleX + 6f, scaleY - 1f, linePaint)
        canvas.drawLine(scaleX - 6f, scaleY + 1f, scaleX - 6f, scaleY + 6f, linePaint)
        canvas.drawLine(scaleX - 6f, scaleY + 6f, scaleX - 1f, scaleY + 6f, linePaint)
        canvas.restore()
    }

    private fun captionHandleAt(caption: CaptionItem, x: Float, y: Float): CaptionHandle? {
        val frame = captionSelectionFrame(caption)
        val dx = x - width * caption.xRatio
        val dy = y - height * caption.yRatio
        val rad = Math.toRadians((-caption.rotationDeg).toDouble())
        val lx = (dx * cos(rad) - dy * sin(rad)).toFloat()
        val ly = (dx * sin(rad) + dy * cos(rad)).toFloat()
        val radius = 28f // forgiving touch target around the visual handle
        fun near(hx: Float, hy: Float) = hypot(lx - hx, ly - hy) <= radius
        if (near(frame.left, frame.top)) return CaptionHandle.DELETE
        if (near(0f, frame.top - 42f)) return CaptionHandle.ROTATE
        if (near(frame.right, frame.bottom)) return CaptionHandle.SCALE
        return null
    }

    private fun sampleColorAt(
        x: Float,
        y: Float
    ): Int {
        if (width <= 0 || height <= 0) return color

        val clampedX =
            x.toInt().coerceIn(0, width - 1)

        val clampedY =
            y.toInt().coerceIn(0, height - 1)

        val temp = Bitmap.createBitmap(
            width,
            height,
            Bitmap.Config.ARGB_8888
        )

        val tempCanvas = Canvas(temp)
        tempCanvas.drawColor(Color.WHITE)

        renderArtwork(
            tempCanvas,
            includeSelectionGuides = false
        )

        val pixel = temp.getPixel(
            clampedX,
            clampedY
        )

        temp.recycle()

        return Color.rgb(
            Color.red(pixel),
            Color.green(pixel),
            Color.blue(pixel)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        canvas.save()
        canvas.concat(viewMatrix)
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())

        drawTransparencyGrid(canvas)

        renderArtwork(
            canvas,
            includeSelectionGuides = true
        )

        if (tool == EditorTool.PIXELATE && pixelateHasSelection) {
            pixelatePreviewBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }
            if (pixelateEditMode == PixelateEditMode.SELECT) canvas.drawPath(pixelatePath, pixelatePreviewPaint)
        }
        drawEraserCursor(canvas)
        drawShapeEraserPreview(canvas)

        canvas.restore()

        // Loupe lives in screen space; loupeX/Y are canvas coordinates.
        val lp = floatArrayOf(loupeX, loupeY)
        viewMatrix.mapPoints(lp)

        if (
            isSamplingColor &&
            width > 0 &&
            height > 0
        ) {
            val radius = (
                min(width, height) * 0.11f
                ).coerceIn(48f, 96f)

            val lensCenterX =
                lp[0].coerceIn(
                    radius + 12f,
                    width - radius - 12f
                )

            val lensCenterY =
                (lp[1] - radius * 1.65f)
                    .coerceIn(
                        radius + 12f,
                        height - radius - 12f
                    )

            paint.xfermode = null
            paint.alpha = 255
            paint.style = Paint.Style.FILL
            paint.color = sampledColor

            canvas.drawCircle(
                lensCenterX,
                lensCenterY,
                radius,
                paint
            )

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 7f
            paint.color = Color.WHITE

            canvas.drawCircle(
                lensCenterX,
                lensCenterY,
                radius,
                paint
            )

            paint.strokeWidth = 3f
            paint.color = Color.BLACK

            canvas.drawCircle(
                lensCenterX,
                lensCenterY,
                radius + 3.5f,
                paint
            )

            paint.strokeWidth = 2.5f

            paint.color =
                if (Color.luminance(sampledColor) > 0.5f) {
                    Color.BLACK
                } else {
                    Color.WHITE
                }

            canvas.drawLine(
                lensCenterX - 12f,
                lensCenterY,
                lensCenterX + 12f,
                lensCenterY,
                paint
            )

            canvas.drawLine(
                lensCenterX,
                lensCenterY - 12f,
                lensCenterX,
                lensCenterY + 12f,
                paint
            )
        }
    }

    private fun hitTestCaptionIndex(
        x: Float,
        y: Float
    ): Int? {
        for (i in elements.indices.reversed()) {
            val item = elements[i]

            if (
                item.visible &&
                !item.locked &&
                item is CaptionItem &&
                (captionBounds(item).contains(x, y) ||
                    (i == activeLayerIndex && captionHandleAt(item, x, y) != null))
            ) {
                return i
            }
        }

        return null
    }

    private fun hitTestImageIndex(
        x: Float,
        y: Float
    ): Int? {
        if (width <= 0 || height <= 0) return null

        for (i in elements.indices.reversed()) {
            val item = elements[i]

            if (
                item.visible &&
                !item.locked &&
                item is ImageLayer &&
                ((if (item.shapeSpec != null) isPointInsideShapePixels(item, x, y) else isPointInsideImage(item, x, y)) ||
                    (i == activeLayerIndex && imageHandleAt(item, x, y) != null))
            ) {
                return i
            }
        }

        return null
    }

    private fun pointerDistance(
        event: MotionEvent
    ): Float {
        if (event.pointerCount < 2) return 0f

        return hypot(
            event.getX(1) - event.getX(0),
            event.getY(1) - event.getY(0)
        )
    }

    private fun pointerAngleDeg(
        event: MotionEvent
    ): Float {
        if (event.pointerCount < 2) return 0f

        return Math.toDegrees(
            atan2(
                (event.getY(1) - event.getY(0)).toDouble(),
                (event.getX(1) - event.getX(0)).toDouble()
            )
        ).toFloat()
    }

    // ── Viewport: zoom & pan ─────────────────────────────────────────────────────────────────
    // The artboard is drawn through viewMatrix; touches are mapped back through viewInverse so every
    // tool keeps working in canvas coordinates at any zoom. Exports never use this transform.

    private val viewMatrix = Matrix()
    private val viewInverse = Matrix()
    private var viewScale = 1f
    private var viewTx = 0f
    private var viewTy = 0f
    private var handMode = false
    private var navActive = false
    private var pendingDown: MotionEvent? = null
    private var navMidX = 0f
    private var navMidY = 0f
    private var navDist = 0f
    private var navCount = 0

    /** Called with the current zoom factor (1f = fit) whenever the viewport changes. */
    var onViewportChanged: ((Float) -> Unit)? = null

    fun getZoom(): Float = viewScale

    fun isHandMode(): Boolean = handMode

    /** Hand mode: one finger pans, two fingers pinch-zoom; editing is paused. */
    fun setHandMode(on: Boolean) {
        if (handMode == on) return
        handMode = on
        pendingDown?.recycle()
        pendingDown = null
        navActive = false
    }

    fun zoomBy(factor: Float) = zoomAround(width / 2f, height / 2f, factor)

    fun resetZoom() {
        viewScale = 1f
        viewTx = 0f
        viewTy = 0f
        applyViewMatrix()
    }

    private fun zoomAround(fx: Float, fy: Float, factor: Float) {
        val next = (viewScale * factor).coerceIn(1f, MAX_ZOOM)
        val ratio = next / viewScale
        viewTx = fx - (fx - viewTx) * ratio
        viewTy = fy - (fy - viewTy) * ratio
        viewScale = next
        clampPan()
        applyViewMatrix()
    }

    private fun panBy(dx: Float, dy: Float) {
        viewTx += dx
        viewTy += dy
        clampPan()
        applyViewMatrix()
    }

    private fun clampPan() {
        viewTx = viewTx.coerceIn(width * (1f - viewScale), 0f)
        viewTy = viewTy.coerceIn(height * (1f - viewScale), 0f)
    }

    private fun applyViewMatrix() {
        viewMatrix.setScale(viewScale, viewScale)
        viewMatrix.postTranslate(viewTx, viewTy)
        viewMatrix.invert(viewInverse)
        onViewportChanged?.invoke(viewScale)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clampPan()
        applyViewMatrix()
    }

    /** Stores midpoint / spread of the active pointers (optionally ignoring the one being lifted). */
    private fun navStore(e: MotionEvent, skip: Int) {
        var n = 0
        var sx = 0f
        var sy = 0f
        val px = FloatArray(2)
        val py = FloatArray(2)
        for (i in 0 until e.pointerCount) {
            if (i == skip) continue
            sx += e.getX(i)
            sy += e.getY(i)
            if (n < 2) { px[n] = e.getX(i); py[n] = e.getY(i) }
            n++
        }
        navCount = n
        if (n > 0) { navMidX = sx / n; navMidY = sy / n }
        navDist = if (n >= 2) hypot(px[1] - px[0], py[1] - py[0]) else 0f
    }

    private fun navStep(e: MotionEvent) {
        val prevMidX = navMidX
        val prevMidY = navMidY
        val prevDist = navDist
        val prevCount = navCount
        navStore(e, -1)
        if (navCount >= 2 && prevCount >= 2 && prevDist > 0f && navDist > 0f) {
            zoomAround(navMidX, navMidY, navDist / prevDist)
        }
        if (navCount >= 1 && prevCount >= 1) panBy(navMidX - prevMidX, navMidY - prevMidY)
    }

    private fun shapePreviewHandlePoints(): Array<FloatArray> {
        val c = cos(Math.toRadians(shapePreviewRotation.toDouble())).toFloat()
        val sn = sin(Math.toRadians(shapePreviewRotation.toDouble())).toFloat()
        fun point(lx: Float, ly: Float): FloatArray = floatArrayOf(shapePreviewCx + lx*c - ly*sn, shapePreviewCy + lx*sn + ly*c)
        return arrayOf(point(-shapePreviewW/2f, -shapePreviewH/2f), point(shapePreviewW/2f, -shapePreviewH/2f), point(shapePreviewW/2f, shapePreviewH/2f))
    }

    private fun isInsideShapePreview(x: Float, y: Float): Boolean {
        val a = Math.toRadians((-shapePreviewRotation).toDouble())
        val dx = x-shapePreviewCx; val dy = y-shapePreviewCy
        val lx = dx*cos(a).toFloat()-dy*sin(a).toFloat()
        val ly = dx*sin(a).toFloat()+dy*cos(a).toFloat()
        return kotlin.math.abs(lx) <= shapePreviewW/2f && kotlin.math.abs(ly) <= shapePreviewH/2f
    }

    private fun drawShapeEraserPreview(canvas: Canvas) {
        if (!shapePreviewActive || tool != EditorTool.ERASER || eraser.type != EraserType.SHAPE) return
        val d = resources.displayMetrics.density
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f*d; color = Color.WHITE }
        val matrix = Matrix().apply { setRotate(shapePreviewRotation, shapePreviewCx, shapePreviewCy) }
        val rect = RectF(shapePreviewCx-shapePreviewW/2f, shapePreviewCy-shapePreviewH/2f, shapePreviewCx+shapePreviewW/2f, shapePreviewCy+shapePreviewH/2f)
        val outline = Path().apply { addRect(rect, Path.Direction.CW) }
        outline.transform(matrix)
        p.setShadowLayer(2f*d, 0f, 1f*d, Color.BLACK)
        canvas.drawPath(outline, p); p.clearShadowLayer()
        val pts = shapePreviewHandlePoints()
        val labels = arrayOf("×", "↻", "↘")
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.rgb(35,38,45) }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 16f*d; typeface = Typeface.DEFAULT_BOLD }
        pts.forEachIndexed { i, pt -> canvas.drawCircle(pt[0], pt[1], 12f*d, fill); canvas.drawCircle(pt[0], pt[1], 12f*d, p.apply { color = Color.WHITE; strokeWidth = 1f*d }); canvas.drawText(labels[i], pt[0], pt[1]+5f*d, text) }
    }

    // Eraser cursor: a thin ring showing exactly how large the eraser is and where it will cut.
    private var eraserCursorX = 0f
    private var eraserCursorY = 0f
    private var eraserCursorVisible = false
    private val eraserRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private fun drawEraserCursor(canvas: Canvas) {
        if (!eraserCursorVisible || tool != EditorTool.ERASER || eraser.type == EraserType.SHAPE) return
        val d = resources.displayMetrics.density
        val r = eraser.size.coerceIn(2f, 400f) / 2f
        // Dark hairline underneath keeps the white ring readable on light artwork.
        eraserRingPaint.color = 0x66000000
        eraserRingPaint.strokeWidth = 3f * d / viewScale
        canvas.drawCircle(eraserCursorX, eraserCursorY, r, eraserRingPaint)
        eraserRingPaint.color = Color.WHITE
        eraserRingPaint.strokeWidth = 1.25f * d / viewScale
        canvas.drawCircle(eraserCursorX, eraserCursorY, r, eraserRingPaint)
    }

    private fun dispatchToEditor(e: MotionEvent): Boolean {
        val mapped = MotionEvent.obtain(e)
        mapped.transform(viewInverse)
        if (tool == EditorTool.ERASER) {
            when (mapped.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    eraserCursorX = mapped.x
                    eraserCursorY = mapped.y
                    eraserCursorVisible = true
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    eraserCursorVisible = false
                    invalidate()
                }
            }
        }
        val handled = handleEditorTouch(mapped)
        mapped.recycle()
        return handled
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) navActive = false

        if (handMode) {
            when (action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> navStore(event, -1)
                MotionEvent.ACTION_POINTER_UP -> navStore(event, event.actionIndex)
                MotionEvent.ACTION_MOVE -> navStep(event)
            }
            return true
        }

        // Drawing tools: a second finger turns the gesture into zoom/pan. A brand-new touch is held
        // back until its first move/up so a pinch never leaves a stray dot behind.
        val drawingTool = tool != EditorTool.MOVE
        if (drawingTool && event.pointerCount >= 2) {
            // In Move Lock, ignore canvas navigation gestures while keeping single-finger
            // Brush/Eraser editing fully available. Use the zoom buttons to change scale.
            if (!handMode) return true
            if (!navActive) {
                navActive = true
                eraserCursorVisible = false
                pendingDown?.recycle()
                pendingDown = null
                navStore(event, -1)
            }
            when (action) {
                MotionEvent.ACTION_POINTER_DOWN -> navStore(event, -1)
                MotionEvent.ACTION_POINTER_UP -> navStore(event, event.actionIndex)
                MotionEvent.ACTION_MOVE -> navStep(event)
            }
            return true
        }

        if (navActive) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) navActive = false
            return true
        }


        if (drawingTool && action == MotionEvent.ACTION_DOWN) {
            pendingDown?.recycle()
            pendingDown = MotionEvent.obtain(event)
            return true
        }

        pendingDown?.let { down ->
            pendingDown = null
            dispatchToEditor(down)
            down.recycle()
        }

        return dispatchToEditor(event)
    }

    private val MAX_ZOOM = 6f

    private fun handleEditorTouch(
        event: MotionEvent
    ): Boolean {
        val x = event.x
        val y = event.y

        if (tool == EditorTool.PIXELATE) {
            if (pixelateHasSelection && pixelateEditMode == PixelateEditMode.INDIVIDUAL) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    val px = x.toInt().coerceIn(0, width - 1); val py = y.toInt().coerceIn(0, height - 1)
                    val preview = pixelatePreviewBitmap
                    if (preview != null && Color.alpha(preview.getPixel(px, py)) > 0) {
                        val col = (px.toFloat() / width * pixelateGridColumns).toInt().coerceIn(0, pixelateGridColumns - 1)
                        val row = (py.toFloat() / height * pixelateGridRows).toInt().coerceIn(0, pixelateGridRows - 1)
                        val key = row * pixelateGridColumns + col
                        pushPixelateUndo(); pixelateCellColors[key] = pixelateTintColor
                        rebuildPixelatePreview(); invalidate()
                    }
                    return true
                }
                return true
            }
            if (pixelateHasSelection && pixelateEditMode == PixelateEditMode.ALL) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pixelatePath.reset(); pixelateCellColors.clear(); pixelateUndo.clear(); pixelateRedo.clear()
                    pixelatePreviewBitmap?.recycle(); pixelatePreviewBitmap = null
                    pixelateDownX = x; pixelateDownY = y; pixelateHasSelection = true
                    when (pixelateMode) {
                        PixelateSelectionMode.BRUSH -> {
                            pixelatePath.moveTo(x, y); pixelatePath.lineTo(x + 0.01f, y + 0.01f)
                            pixelatePreviewPaint.style = Paint.Style.STROKE; pixelatePreviewPaint.strokeWidth = pixelateBrushSize
                        }
                        else -> { pixelatePreviewPaint.style = Paint.Style.STROKE; pixelatePreviewPaint.strokeWidth = 2.2f; pixelatePath.moveTo(x, y) }
                    }
                    invalidate(); return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pixelateHasSelection) {
                        when (pixelateMode) {
                            PixelateSelectionMode.BRUSH -> pixelatePath.lineTo(x, y)
                            PixelateSelectionMode.RECTANGLE -> { pixelatePath.reset(); pixelatePath.addRect(min(pixelateDownX, x), min(pixelateDownY, y), maxOf(pixelateDownX, x), maxOf(pixelateDownY, y), Path.Direction.CW) }
                            PixelateSelectionMode.CIRCLE -> { pixelatePath.reset(); pixelatePath.addCircle(pixelateDownX, pixelateDownY, hypot(x - pixelateDownX, y - pixelateDownY), Path.Direction.CW) }
                        }
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (pixelateHasSelection) rebuildPixelatePreview()
                    invalidate(); return true
                }
                MotionEvent.ACTION_CANCEL -> { invalidate(); return true }
            }
            return true
        }

        if (tool == EditorTool.EYEDROPPER) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE -> {
                    isSamplingColor = true
                    loupeX = x
                    loupeY = y

                    sampledColor = sampleColorAt(x, y)

                    onColorSampled?.invoke(
                        sampledColor,
                        false
                    )

                    invalidate()
                    return true
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    sampledColor = sampleColorAt(x, y)
                    isSamplingColor = false

                    onColorSampled?.invoke(
                        sampledColor,
                        true
                    )

                    invalidate()
                    return true
                }
            }

            return true
        }

        if (tool == EditorTool.ERASER && eraser.type == EraserType.SHAPE) {
            ensureShapePreview()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val pts = shapePreviewHandlePoints()
                    val hit = 26f * resources.displayMetrics.density
                    fun near(a: FloatArray) = hypot(x - a[0], y - a[1]) <= hit
                    shapePreviewHandle = when {
                        near(pts[0]) -> ShapePreviewHandle.CANCEL
                        near(pts[1]) -> ShapePreviewHandle.ROTATE
                        near(pts[2]) -> ShapePreviewHandle.RESIZE
                        isInsideShapePreview(x, y) -> ShapePreviewHandle.MOVE
                        else -> ShapePreviewHandle.MOVE
                    }
                    shapePreviewStartAngle = atan2(y - shapePreviewCy, x - shapePreviewCx)
                    shapePreviewStartRotation = shapePreviewRotation
                    shapePreviewStartDistance = hypot(x - shapePreviewCx, y - shapePreviewCy).coerceAtLeast(1f)
                    shapePreviewStartW = shapePreviewW
                    shapePreviewStartH = shapePreviewH
                    if (shapePreviewHandle == ShapePreviewHandle.CANCEL) {
                        cancelShapeEraserPreview()
                    } else if (shapePreviewHandle == ShapePreviewHandle.MOVE) {
                        dragOffsetX = x - shapePreviewCx
                        dragOffsetY = y - shapePreviewCy
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    when (shapePreviewHandle) {
                        ShapePreviewHandle.MOVE -> { shapePreviewCx = x - dragOffsetX; shapePreviewCy = y - dragOffsetY }
                        ShapePreviewHandle.ROTATE -> shapePreviewRotation = shapePreviewStartRotation + Math.toDegrees((atan2(y-shapePreviewCy,x-shapePreviewCx)-shapePreviewStartAngle).toDouble()).toFloat()
                        ShapePreviewHandle.RESIZE -> {
                            val scale = (hypot(x-shapePreviewCx,y-shapePreviewCy) / shapePreviewStartDistance).coerceIn(0.15f, 4f)
                            shapePreviewW = (shapePreviewStartW * scale).coerceIn(36f, min(width,height)*1.5f)
                            shapePreviewH = (shapePreviewStartH * scale).coerceIn(36f, min(width,height)*1.5f)
                        }
                        else -> Unit
                    }
                    invalidate(); return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { shapePreviewHandle = ShapePreviewHandle.NONE; invalidate(); return true }
            }
            return true
        }

        if (
            tool == EditorTool.BRUSH ||
            tool == EditorTool.ERASER
        ) {
            when (event.actionMasked) {

                MotionEvent.ACTION_DOWN -> {
                    finishStrokeSession(false)

                    val activeElem =
                        activeLayerIndex?.let {
                            elements.getOrNull(it)
                        }

                    if (activeElem != null && (!activeElem.visible || activeElem.locked)) {
                        return true
                    }

                    // If a caption is selected, erase that caption.
                    if (
                        tool == EditorTool.ERASER &&
                        activeElem is CaptionItem
                    ) {
                        saveState()

                        beginStrokeSession(
                            activeLayerIndex!!,
                            isImage = false,
                            startX = x,
                            startY = y,
                            isCaption = true
                        )

                        invalidate()
                        return true
                    }

                    if (activeElem is ImageLayer) {
                        saveState()

                        beginStrokeSession(
                            activeLayerIndex!!,
                            isImage = true,
                            startX = x,
                            startY = y
                        )

                        invalidate()
                        return true
                    }

                    if (activeElem is PaintLayer) {
                        saveState()

                        beginStrokeSession(
                            activeLayerIndex!!,
                            isImage = false,
                            startX = x,
                            startY = y
                        )

                        invalidate()
                        return true
                    }

                    // Find an image under the pointer.
                    val hitImgIdx =
                        hitTestImageIndex(x, y)

                    if (hitImgIdx != null) {
                        saveState()

                        activateLayer(hitImgIdx)
                        onLayersChanged?.invoke()

                        beginStrokeSession(
                            hitImgIdx,
                            isImage = true,
                            startX = x,
                            startY = y
                        )

                        invalidate()
                        return true
                    }

                    // If erasing, check for a caption under the pointer.
                    if (tool == EditorTool.ERASER) {
                        val hitCaptionIdx =
                            hitTestCaptionIndex(x, y)

                        if (hitCaptionIdx != null) {
                            saveState()

                            activateLayer(hitCaptionIdx)
                            onLayersChanged?.invoke()

                            beginStrokeSession(
                                hitCaptionIdx,
                                isImage = false,
                                startX = x,
                                startY = y,
                                isCaption = true
                            )

                            invalidate()
                            return true
                        }
                    }

                    // Nothing to erase here: don't create an empty layer.
                    if (tool == EditorTool.ERASER) {
                        return true
                    }

                    // Otherwise, create a new paint layer.
                    saveState()

                    val paintCount =
                        elements.count {
                            it is PaintLayer
                        } + 1

                    val newPaintLayer = PaintLayer(
                        bitmap = createBlankCanvasBitmap(),
                        label = "Layer $paintCount"
                    )

                    elements.add(newPaintLayer)

                    activateLayer(elements.lastIndex)
                    onLayersChanged?.invoke()

                    beginStrokeSession(
                        elements.lastIndex,
                        isImage = false,
                        startX = x,
                        startY = y
                    )

                    invalidate()
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (activeStrokeTargetIndex != null) {
                        for (h in 0 until event.historySize) {
                            appendStrokePoint(
                                event.getHistoricalX(h),
                                event.getHistoricalY(h)
                            )
                        }

                        appendStrokePoint(x, y)
                        invalidate()
                    }

                    return true
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    if (activeStrokeTargetIndex != null) {
                        appendStrokePoint(x, y)

                        finishStrokeSession(
                            commitToLayer = true
                        )

                        onLayersChanged?.invoke()
                        invalidate()
                    }

                    return true
                }
            }

            return true
        }

        when (event.actionMasked) {

            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                movedBeyondTap = false

                draggedCaptionIndex = null
                draggedImageIndex = null

                pinchInitialDist = 0f
                captionPinchInitialDist = 0f

                val touchedCaption =
                    hitTestCaptionIndex(x, y)

                if (touchedCaption != null) {
                    activateLayer(touchedCaption)
                    val caption = elements[touchedCaption] as CaptionItem
                    val handle = captionHandleAt(caption, x, y)
                    if (handle == CaptionHandle.DELETE) {
                        saveState()
                        elements.removeAt(touchedCaption)
                        activeLayerIndex = elements.indices.lastOrNull()
                        if (smartLayerLockingEnabled) activeLayerIndex?.let { activateLayer(it) }
                        onLayersChanged?.invoke()
                        invalidate()
                        return true
                    }
                    saveState()
                    draggedCaptionIndex = touchedCaption
                    captionHandle = handle ?: CaptionHandle.MOVE
                    captionHandleStartCenterX = width * caption.xRatio
                    captionHandleStartCenterY = height * caption.yRatio
                    captionHandleOffsetX = x - captionHandleStartCenterX
                    captionHandleOffsetY = y - captionHandleStartCenterY
                    captionHandleStartScale = caption.scale
                    captionHandleStartRotation = caption.rotationDeg
                    captionHandleStartDistance = hypot(x - captionHandleStartCenterX, y - captionHandleStartCenterY).coerceAtLeast(1f)
                    captionHandleStartAngle = Math.toDegrees(atan2((y - captionHandleStartCenterY).toDouble(), (x - captionHandleStartCenterX).toDouble())).toFloat()
                    onLayersChanged?.invoke()
                    invalidate()
                    return true
                }

                val touchedImage =
                    hitTestImageIndex(x, y)

                if (touchedImage != null) {
                    val shapeLayer = elements[touchedImage] as? ImageLayer
                    val isEditableShape = shapeLayer?.shapeSpec != null
                    val now = event.eventTime
                    val doubleTap = isEditableShape && now - lastShapeTapTime in 1L..350L &&
                        hypot(x - lastShapeTapX, y - lastShapeTapY) <= 32f * resources.displayMetrics.density
                    lastShapeTapTime = if (isEditableShape) now else 0L
                    lastShapeTapX = x
                    lastShapeTapY = y
                    if (doubleTap) {
                        activateLayer(touchedImage)
                        draggedImageIndex = null
                        onLayersChanged?.invoke()
                        onShapeEditRequested?.invoke(touchedImage)
                        invalidate()
                        return true
                    }
                    activateLayer(touchedImage)
                    val layer = elements[touchedImage] as ImageLayer
                    val handle = imageHandleAt(layer, x, y) ?: CaptionHandle.MOVE
                    if (handle == CaptionHandle.DELETE) {
                        saveState()
                        elements.removeAt(touchedImage)
                        activeLayerIndex = elements.indices.lastOrNull()
                        if (smartLayerLockingEnabled) activeLayerIndex?.let { activateLayer(it) }
                        onLayersChanged?.invoke()
                        invalidate()
                        return true
                    }

                    saveState()
                    draggedImageIndex = touchedImage
                    imageHandle = handle
                    imageHandleStartCenterX = width * layer.xRatio
                    imageHandleStartCenterY = height * layer.yRatio
                    imageHandleStartScale = layer.userScale
                    imageHandleStartRotation = layer.rotationDeg
                    imageHandleStartDistance = hypot(x - imageHandleStartCenterX, y - imageHandleStartCenterY).coerceAtLeast(1f)
                    imageHandleStartAngle = Math.toDegrees(atan2((y - imageHandleStartCenterY).toDouble(), (x - imageHandleStartCenterX).toDouble())).toFloat()
                    dragOffsetX = x - imageHandleStartCenterX
                    dragOffsetY = y - imageHandleStartCenterY
                    onLayersChanged?.invoke()
                    invalidate()
                    return true
                }

                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {

                val capIdx = draggedCaptionIndex

                val caption =
                    capIdx?.let {
                        elements.getOrNull(it) as? CaptionItem
                    }

                if (
                    caption != null &&
                    caption.visible &&
                    event.pointerCount >= 2
                ) {
                    captionPinchInitialDist =
                        pointerDistance(event).coerceAtLeast(1f)

                    captionPinchInitialScale =
                        caption.scale

                    captionPinchInitialAngle =
                        pointerAngleDeg(event)

                    captionPinchInitialRotation =
                        caption.rotationDeg

                    return true
                }

                val imgIdx =
                    draggedImageIndex ?: activeLayerIndex

                val imgLayer =
                    imgIdx?.let {
                        elements.getOrNull(it) as? ImageLayer
                    }

                if (
                    imgLayer != null &&
                    imgLayer.visible &&
                    event.pointerCount >= 2
                ) {
                    if (draggedImageIndex == null) {
                        saveState()
                        draggedImageIndex = imgIdx
                    }

                    pinchInitialDist =
                        pointerDistance(event).coerceAtLeast(1f)

                    pinchInitialScale =
                        imgLayer.userScale

                    pinchInitialAngle =
                        pointerAngleDeg(event)

                    pinchInitialRotation =
                        imgLayer.rotationDeg

                    return true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (
                    hypot(
                        x - downX,
                        y - downY
                    ) > 14f
                ) {
                    movedBeyondTap = true
                }

                val capIdx = draggedCaptionIndex

                val caption =
                    capIdx?.let {
                        elements.getOrNull(it) as? CaptionItem
                    }

                if (
                    caption != null &&
                    caption.visible &&
                    width > 0 &&
                    height > 0
                ) {
                    if (
                        event.pointerCount >= 2 &&
                        captionPinchInitialDist > 0f
                    ) {
                        val dist = pointerDistance(event)
                        val angle = pointerAngleDeg(event)

                        if (dist > 1f) {
                            caption.scale = (
                                captionPinchInitialScale *
                                    (dist / captionPinchInitialDist)
                                ).coerceIn(0.5f, 2f)

                            caption.rotationDeg = (
                                captionPinchInitialRotation +
                                    (angle - captionPinchInitialAngle)
                                ) % 360f
                        }

                        val midX =
                            (event.getX(0) + event.getX(1)) * 0.5f

                        val midY =
                            (event.getY(0) + event.getY(1)) * 0.5f

                        caption.xRatio =
                            (midX / width).coerceIn(0.02f, 0.98f)

                        caption.yRatio =
                            (midY / height).coerceIn(0.02f, 0.98f)
                    } else if (event.pointerCount == 1) {
                        when (captionHandle) {
                            CaptionHandle.MOVE -> {
                                caption.xRatio = ((x - captionHandleOffsetX) / width).coerceIn(0.02f, 0.98f)
                                caption.yRatio = ((y - captionHandleOffsetY) / height).coerceIn(0.02f, 0.98f)
                            }
                            CaptionHandle.SCALE -> {
                                val dist = hypot(x - captionHandleStartCenterX, y - captionHandleStartCenterY)
                                caption.scale = (captionHandleStartScale * (dist / captionHandleStartDistance)).coerceIn(0.25f, 5f)
                            }
                            CaptionHandle.ROTATE -> {
                                val angle = Math.toDegrees(atan2((y - captionHandleStartCenterY).toDouble(), (x - captionHandleStartCenterX).toDouble())).toFloat()
                                caption.rotationDeg = (captionHandleStartRotation + angle - captionHandleStartAngle) % 360f
                            }
                            CaptionHandle.DELETE -> Unit
                        }
                    }

                    invalidate()
                    return true
                }

                val imgIdx = draggedImageIndex

                val imgLayer =
                    imgIdx?.let {
                        elements.getOrNull(it) as? ImageLayer
                    }

                if (
                    imgLayer != null &&
                    imgLayer.visible &&
                    width > 0 &&
                    height > 0
                ) {
                    if (event.pointerCount >= 2) {
                        val dist = pointerDistance(event)
                        val angle = pointerAngleDeg(event)

                        if (pinchInitialDist <= 0f) {
                            pinchInitialDist =
                                dist.coerceAtLeast(1f)

                            pinchInitialScale =
                                imgLayer.userScale

                            pinchInitialAngle = angle

                            pinchInitialRotation =
                                imgLayer.rotationDeg
                        } else if (dist > 1f) {
                            imgLayer.userScale = (
                                pinchInitialScale *
                                    (dist / pinchInitialDist)
                                ).coerceIn(0.15f, 4f)

                            imgLayer.rotationDeg = (
                                pinchInitialRotation +
                                    (angle - pinchInitialAngle)
                                ) % 360f
                        }

                        val midX =
                            (event.getX(0) + event.getX(1)) * 0.5f

                        val midY =
                            (event.getY(0) + event.getY(1)) * 0.5f

                        imgLayer.xRatio =
                            (midX / width).coerceIn(0.02f, 0.98f)

                        imgLayer.yRatio =
                            (midY / height).coerceIn(0.02f, 0.98f)
                    } else {
                        when (imageHandle) {
                            CaptionHandle.SCALE -> {
                                val dist = hypot(x - imageHandleStartCenterX, y - imageHandleStartCenterY)
                                imgLayer.userScale = (imageHandleStartScale * (dist / imageHandleStartDistance)).coerceIn(0.15f, 4f)
                            }
                            CaptionHandle.ROTATE -> {
                                val angle = Math.toDegrees(atan2((y - imageHandleStartCenterY).toDouble(), (x - imageHandleStartCenterX).toDouble())).toFloat()
                                imgLayer.rotationDeg = (imageHandleStartRotation + angle - imageHandleStartAngle) % 360f
                            }
                            CaptionHandle.MOVE -> {
                                imgLayer.xRatio = ((x - dragOffsetX) / width).coerceIn(0.02f, 0.98f)
                                imgLayer.yRatio = ((y - dragOffsetY) / height).coerceIn(0.02f, 0.98f)
                            }
                            CaptionHandle.DELETE -> Unit
                        }
                    }

                    invalidate()
                    return true
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                captionPinchInitialDist = 0f
                pinchInitialDist = 0f

                val imgLayer =
                    draggedImageIndex?.let {
                        elements.getOrNull(it) as? ImageLayer
                    }

                if (
                    imgLayer != null &&
                    event.pointerCount >= 2
                ) {
                    val remainingIdx =
                        if (event.actionIndex == 0) 1 else 0

                    dragOffsetX =
                        event.getX(remainingIdx) -
                            width * imgLayer.xRatio

                    dragOffsetY =
                        event.getY(remainingIdx) -
                            height * imgLayer.yRatio
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val capIdx = draggedCaptionIndex

                if (capIdx != null) {
                    val releasedHandle = captionHandle
                    draggedCaptionIndex = null
                    captionPinchInitialDist = 0f
                    captionHandle = CaptionHandle.MOVE

                    val caption =
                        elements.getOrNull(capIdx) as? CaptionItem

                    if (
                        releasedHandle == CaptionHandle.MOVE &&
                        !movedBeyondTap &&
                        event.actionMasked == MotionEvent.ACTION_UP &&
                        caption != null
                    ) {
                        history.discardLatestUndo()

                        // Single tap selects the text object; double tap opens its editor.
                        val tapTime = event.eventTime
                        val isDoubleTap = lastCaptionTapIndex == capIdx &&
                            tapTime - lastCaptionTapTimeMs in 0L..350L
                        if (isDoubleTap) {
                            lastCaptionTapIndex = null
                            lastCaptionTapTimeMs = 0L
                            onCaptionTap?.invoke(
                                capIdx,
                                caption.text,
                                caption.color,
                                caption.scale
                            )
                        } else {
                            lastCaptionTapIndex = capIdx
                            lastCaptionTapTimeMs = tapTime
                        }
                    }

                    invalidate()
                    return true
                }

                if (draggedImageIndex != null) {
                    if (!movedBeyondTap) {
                        history.discardLatestUndo()
                    }

                    draggedImageIndex = null
                    pinchInitialDist = 0f
                    imageHandle = CaptionHandle.MOVE

                    invalidate()
                    return true
                }
            }
        }

        return true
    }

    /** Applies a crop to the whole composition, keeping the editor's existing canvas dimensions.
     * Layers are flattened for this operation; the action is undoable through editor history. */
    fun cropArtwork(normalizedCrop: RectF, rotationDegrees: Int = 0) {
        if (width <= 0 || height <= 0) return
        val cropRect = RectF(normalizedCrop).apply {
            left = left.coerceIn(0f, 1f); top = top.coerceIn(0f, 1f)
            right = right.coerceIn(left + 0.01f, 1f); bottom = bottom.coerceIn(top + 0.01f, 1f)
        }
        saveState()
        val full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderArtwork(Canvas(full), includeSelectionGuides = false)
        val rotated = if (rotationDegrees % 360 != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(full, 0, 0, full.width, full.height, matrix, true).also { full.recycle() }
        } else full
        val src = Rect(
            (cropRect.left * rotated.width).toInt().coerceIn(0, rotated.width - 1),
            (cropRect.top * rotated.height).toInt().coerceIn(0, rotated.height - 1),
            (cropRect.right * rotated.width).toInt().coerceIn(1, rotated.width),
            (cropRect.bottom * rotated.height).toInt().coerceIn(1, rotated.height)
        )
        val cropped = Bitmap.createBitmap(rotated, src.left, src.top, src.width().coerceAtLeast(1), src.height().coerceAtLeast(1))
        rotated.recycle()
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(output)
        val scale = min(width.toFloat() / cropped.width, height.toFloat() / cropped.height)
        val dw = cropped.width * scale; val dh = cropped.height * scale
        val dst = RectF((width-dw)/2f, (height-dh)/2f, (width+dw)/2f, (height+dh)/2f)
        outCanvas.drawBitmap(cropped, null, dst, imageDrawPaint)
        cropped.recycle()
        // Cropping flattens the current composition, but the result must stay
        // a regular movable/rotatable/resizable object after the crop is applied.
        elements.clear()
        elements.add(createMovableImageLayer(output, "Cropped Artwork"))
        activateLayer(0)
        clearTransformGestureState()
        setTool(EditorTool.MOVE)
        onLayersChanged?.invoke()
        invalidate()
    }

    /** Replaces the current composition with a flattened edited result while keeping it movable. */
    fun replaceArtworkWithBitmap(bitmap: Bitmap, label: String = "Object Removed") {
        if (width <= 0 || height <= 0) return
        saveState()
        val normalized = if (bitmap.width == width && bitmap.height == height) bitmap
        else Bitmap.createScaledBitmap(bitmap, width, height, true)
        elements.clear()
        elements.add(createMovableImageLayer(normalized, label))
        activateLayer(0)
        clearTransformGestureState()
        setTool(EditorTool.MOVE)
        onLayersChanged?.invoke()
        invalidate()
    }

    fun exportBitmap(
        includeSelectionGuides: Boolean = false
    ): Bitmap {
        val out = Bitmap.createBitmap(
            maxOf(width, 1),
            maxOf(height, 1),
            Bitmap.Config.ARGB_8888
        )

        val canvas = Canvas(out)

        renderArtwork(
            canvas,
            includeSelectionGuides
        )

        return out
    }
}