package com.memelab.editor

import android.graphics.Bitmap

sealed interface CanvasElement {
    var visible: Boolean
    var opacity: Float
    var locked: Boolean
    fun cloneItem(): CanvasElement
}

internal data class ShapeLayerSpec(
    var shape: String,
    var color: Int,
    var sizePercent: Int,
    var opacityPercent: Int,
    var fill: Boolean,
    var strokeWidthPercent: Int = 1
)

internal data class ImageLayer(
    var bitmap: Bitmap,
    var originalBitmap: Bitmap,
    var xRatio: Float,
    var yRatio: Float,
    var userScale: Float = 1.0f,
    var rotationDeg: Float = 0f,
    override var visible: Boolean = true,
    override var opacity: Float = 1.0f,
    var label: String = "Photo",
    override var locked: Boolean = false,
    var shapeSpec: ShapeLayerSpec? = null
) : CanvasElement {
    override fun cloneItem(): CanvasElement = copy(
        bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true),
        originalBitmap = originalBitmap.copy(Bitmap.Config.ARGB_8888, true),
        shapeSpec = shapeSpec?.copy()
    )
}

internal data class PaintLayer(
    var bitmap: Bitmap,
    override var visible: Boolean = true,
    override var opacity: Float = 1.0f,
    var label: String = "Draw",
    override var locked: Boolean = false
) : CanvasElement {
    override fun cloneItem(): CanvasElement = copy(
        bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
    )
}

data class CaptionItem(
    var text: String,
    var color: Int,
    var xRatio: Float,
    var yRatio: Float,
    var scale: Float = 1.0f,
    override var visible: Boolean = true,
    override var opacity: Float = 1.0f,
    var rotationDeg: Float = 0f,
    var label: String = "Text",
    override var locked: Boolean = false,

    var fontFamily: String = "sans-serif-black",
    var fontSizeSp: Float = 30f,
    var bold: Boolean = true,
    var italic: Boolean = false,

    var outlineEnabled: Boolean = true,
    var outlineColor: Int = android.graphics.Color.BLACK,
    var outlineWidth: Float = 0.14f,
    var fillEnabled: Boolean = true,

    // Transparent areas in this bitmap erase the corresponding caption pixels.
    var eraserMask: Bitmap? = null
) : CanvasElement {

    override fun cloneItem(): CanvasElement = copy(
        eraserMask = eraserMask?.copy(Bitmap.Config.ARGB_8888, true)
    )
}