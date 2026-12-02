package com.memelab.editor.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** Creates transparent raster shape layers, matching the shape chooser's Fill/Stroke controls. */
object ShapesRenderer {
    val shapeNames = listOf(
        "Line", "Arrow", "Square", "Rounded", "Circle", "Triangle", "Diamond", "Star",
        "Pentagon", "Hexagon", "Burst", "Lightning", "Heart", "Flower", "Cloud",
        "Speech", "Chevron", "Ring", "Cross", "Plus"
    )

    fun render(bitmapWidth: Int, bitmapHeight: Int, shape: String, color: Int, sizePercent: Int, opacityPercent: Int, fill: Boolean, strokeWidthPercent: Int = 1): Bitmap {
        val bitmap = Bitmap.createBitmap(bitmapWidth.coerceAtLeast(1), bitmapHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = (sizePercent / 100f).coerceIn(0.12f, 0.92f)
        val w = bitmapWidth * s
        val h = bitmapHeight * s
        val cx = bitmapWidth / 2f
        val cy = bitmapHeight / 2f
        val rect = RectF(cx-w/2, cy-h/2, cx+w/2, cy+h/2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            alpha = (opacityPercent.coerceIn(0,100) * 255 / 100)
            style = if (fill && shape !in listOf("Line", "Arrow", "Cross", "Plus", "Ring")) Paint.Style.FILL else Paint.Style.STROKE
            strokeWidth = (bitmapWidth * 0.009f * strokeWidthPercent.coerceIn(1, 20)).coerceAtLeast(2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (shape == "Line") {
            canvas.drawLine(rect.left, rect.bottom, rect.right, rect.top, paint)
            return bitmap
        }
        val path = Path()
        when (shape) {
            "Arrow" -> { path.moveTo(rect.left, rect.bottom); path.lineTo(rect.right, rect.top); path.moveTo(rect.right-w*.28f, rect.top); path.lineTo(rect.right, rect.top); path.lineTo(rect.right, rect.top+h*.28f) }
            "Square" -> path.addRect(rect, Path.Direction.CW)
            "Rounded" -> path.addRoundRect(rect, w*.12f, h*.12f, Path.Direction.CW)
            "Circle", "Ring" -> path.addOval(rect, Path.Direction.CW)
            "Triangle" -> polygon(path, cx, cy, w*.48f, h*.48f, 3, -90f)
            "Diamond" -> polygon(path, cx, cy, w*.48f, h*.48f, 4, -45f)
            "Pentagon" -> polygon(path, cx, cy, w*.48f, h*.48f, 5, -90f)
            "Hexagon" -> polygon(path, cx, cy, w*.48f, h*.48f, 6, -30f)
            "Star", "Burst" -> star(path, cx, cy, w*.48f, h*.48f, if (shape == "Burst") 12 else 5)
            "Lightning" -> { path.moveTo(cx-w*.08f, rect.top); path.lineTo(cx+w*.23f, cy-h*.06f); path.lineTo(cx-w*.02f, cy-h*.06f); path.lineTo(cx+w*.12f, rect.bottom); path.lineTo(cx-w*.27f, cy+h*.12f); path.lineTo(cx-w*.02f, cy+h*.12f); path.close() }
            "Heart" -> { path.moveTo(cx, cy+h*.42f); path.cubicTo(cx-w*.55f, cy+h*.02f, cx-w*.55f, cy-h*.34f, cx-w*.26f, cy-h*.34f); path.cubicTo(cx-w*.08f, cy-h*.34f, cx, cy-h*.16f, cx, cy-h*.16f); path.cubicTo(cx, cy-h*.16f, cx+w*.08f, cy-h*.34f, cx+w*.26f, cy-h*.34f); path.cubicTo(cx+w*.55f, cy-h*.34f, cx+w*.55f, cy+h*.02f, cx, cy+h*.42f); path.close() }
            "Flower" -> { for (i in 0 until 6) { val a = i * 60f; val px = cx+cos(Math.toRadians(a.toDouble())).toFloat()*w*.24f; val py=cy+sin(Math.toRadians(a.toDouble())).toFloat()*h*.24f; path.addOval(RectF(px-w*.13f,py-h*.13f,px+w*.13f,py+h*.13f),Path.Direction.CW) }; path.addCircle(cx,cy,w*.09f,Path.Direction.CW) }
            "Cloud" -> { path.moveTo(cx-w*.38f,cy+h*.12f); path.cubicTo(cx-w*.55f,cy-h*.08f,cx-w*.36f,cy-h*.3f,cx-w*.16f,cy-h*.25f); path.cubicTo(cx-w*.05f,cy-h*.48f,cx+w*.25f,cy-h*.44f,cx+w*.29f,cy-h*.17f); path.cubicTo(cx+w*.54f,cy-h*.15f,cx+w*.55f,cy+h*.16f,cx+w*.3f,cy+h*.18f); path.lineTo(cx-w*.38f,cy+h*.18f); path.close() }
            "Speech" -> { path.addRoundRect(RectF(cx-w*.38f,cy-h*.28f,cx+w*.38f,cy+h*.18f),w*.13f,h*.13f,Path.Direction.CW); path.moveTo(cx-w*.1f,cy+h*.18f); path.lineTo(cx-w*.22f,cy+h*.35f); path.lineTo(cx+w*.02f,cy+h*.18f) }
            "Chevron" -> { path.moveTo(cx-w*.34f,cy-h*.28f); path.lineTo(cx+w*.18f,cy); path.lineTo(cx-w*.34f,cy+h*.28f); path.lineTo(cx-w*.12f,cy+h*.28f); path.lineTo(cx+w*.4f,cy); path.lineTo(cx-w*.12f,cy-h*.28f); path.close() }
            "Cross", "Plus" -> { path.moveTo(cx-w*.13f,rect.top); path.lineTo(cx+w*.13f,rect.top); path.lineTo(cx+w*.13f,cy-h*.13f); path.lineTo(rect.right,cy-h*.13f); path.lineTo(rect.right,cy+h*.13f); path.lineTo(cx+w*.13f,cy+h*.13f); path.lineTo(cx+w*.13f,rect.bottom); path.lineTo(cx-w*.13f,rect.bottom); path.lineTo(cx-w*.13f,cy+h*.13f); path.lineTo(rect.left,cy+h*.13f); path.lineTo(rect.left,cy-h*.13f); path.lineTo(cx-w*.13f,cy-h*.13f); path.close() }
            else -> path.addRect(rect, Path.Direction.CW)
        }
        canvas.drawPath(path, paint)
        if (shape == "Arrow") { val arrowPaint = Paint(paint).apply { style=Paint.Style.STROKE; strokeWidth=(bitmapWidth*.009f).coerceAtLeast(3f) }; canvas.drawLine(rect.right-w*.28f,rect.top,rect.right,rect.top,arrowPaint); canvas.drawLine(rect.right,rect.top,rect.right,rect.top+h*.28f,arrowPaint) }
        return bitmap
    }

    private fun polygon(path: Path, cx: Float, cy: Float, rx: Float, ry: Float, sides: Int, startDeg: Float) {
        for (i in 0 until sides) { val a=Math.toRadians((startDeg+i*360f/sides).toDouble()); val x=cx+cos(a).toFloat()*rx; val y=cy+sin(a).toFloat()*ry; if(i==0) path.moveTo(x,y) else path.lineTo(x,y) }; path.close()
    }
    private fun star(path: Path, cx: Float, cy: Float, rx: Float, ry: Float, points: Int) { for(i in 0 until points*2){ val a=Math.toRadians((-90+i*180f/points).toDouble()); val scale=if(i%2==0)1f else .43f; val x=cx+cos(a).toFloat()*rx*scale; val y=cy+sin(a).toFloat()*ry*scale; if(i==0)path.moveTo(x,y) else path.lineTo(x,y) }; path.close() }
}
