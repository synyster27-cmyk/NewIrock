package com.memelab.editor

import android.content.ContentValues
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.io.OutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal class ColorWheelDiamondView(context: android.content.Context) : View(context) {
    var onColorChanged: ((Int) -> Unit)? = null

    private var hue = 0f
    private var sat = 1f
    private var valBrightness = 1f

    private enum class DragZone { NONE, RING, DIAMOND }
    private var dragZone = DragZone.NONE

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val diamondPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var cachedSize = 0
    private var cachedHue = -1f
    private var diamondBitmap: Bitmap? = null

    fun setHsv(h: Float, s: Float, v: Float) {
        hue = ((h % 360f) + 360f) % 360f
        sat = s.coerceIn(0f, 1f)
        valBrightness = v.coerceIn(0f, 1f)
        invalidate()
    }

    private fun buildDiamondBitmap(sidePx: Int, hueDeg: Float): Bitmap {
        val s = sidePx.coerceAtLeast(8)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pureHue = Color.HSVToColor(floatArrayOf(hueDeg, 1f, 1f))

        val satGrad = LinearGradient(
            0f, 0f, s.toFloat(), 0f,
            Color.WHITE, pureHue,
            Shader.TileMode.CLAMP
        )
        diamondPaint.shader = satGrad
        canvas.drawRect(0f, 0f, s.toFloat(), s.toFloat(), diamondPaint)

        val valGrad = LinearGradient(
            0f, 0f, 0f, s.toFloat(),
            Color.TRANSPARENT, Color.BLACK,
            Shader.TileMode.CLAMP
        )
        diamondPaint.shader = valGrad
        canvas.drawRect(0f, 0f, s.toFloat(), s.toFloat(), diamondPaint)
        diamondPaint.shader = null
        return bmp
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val size = min(width, height)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val outerR = size * 0.46f
        val ringThickness = size * 0.11f
        val midRingR = outerR - ringThickness * 0.5f
        val innerR = outerR - ringThickness

        val sweepColors = intArrayOf(
            Color.RED,
            Color.YELLOW,
            Color.GREEN,
            Color.CYAN,
            Color.BLUE,
            Color.MAGENTA,
            Color.RED
        )
        val sweep = SweepGradient(cx, cy, sweepColors, null)
        ringPaint.shader = sweep
        ringPaint.strokeWidth = ringThickness
        canvas.drawCircle(cx, cy, midRingR, ringPaint)
        ringPaint.shader = null

        val diamondHalfDiag = innerR * 0.88f
        val squareSide = (diamondHalfDiag * 1.38f).toInt().coerceAtLeast(16)
        if (squareSide != cachedSize || hue != cachedHue || diamondBitmap == null) {
            diamondBitmap?.recycle()
            diamondBitmap = buildDiamondBitmap(squareSide, hue)
            cachedSize = squareSide
            cachedHue = hue
        }

        val dBmp = diamondBitmap
        if (dBmp != null) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(45f)
            val dest = RectF(-squareSide * 0.5f, -squareSide * 0.5f, squareSide * 0.5f, squareSide * 0.5f)
            canvas.drawBitmap(dBmp, null, dest, null)
            canvas.restore()
        }

        val hueRad = Math.toRadians(hue.toDouble())
        val hCursorX = cx + cos(hueRad).toFloat() * midRingR
        val hCursorY = cy + sin(hueRad).toFloat() * midRingR

        cursorPaint.style = Paint.Style.STROKE
        cursorPaint.strokeWidth = 4f
        cursorPaint.color = Color.WHITE
        canvas.drawCircle(hCursorX, hCursorY, ringThickness * 0.44f, cursorPaint)
        cursorPaint.strokeWidth = 2f
        cursorPaint.color = Color.BLACK
        canvas.drawCircle(hCursorX, hCursorY, ringThickness * 0.44f + 2f, cursorPaint)

        val localX = (sat - 0.5f) * squareSide
        val localY = ((1f - valBrightness) - 0.5f) * squareSide
        val r45 = Math.toRadians(45.0)
        val c45 = cos(r45).toFloat()
        val s45 = sin(r45).toFloat()
        val svCursorX = cx + (localX * c45 - localY * s45)
        val svCursorY = cy + (localX * s45 + localY * c45)

        val currentCol = Color.HSVToColor(floatArrayOf(hue, sat, valBrightness))
        cursorPaint.style = Paint.Style.FILL
        cursorPaint.color = currentCol
        canvas.drawCircle(svCursorX, svCursorY, 9f, cursorPaint)

        cursorPaint.style = Paint.Style.STROKE
        cursorPaint.strokeWidth = 3f
        cursorPaint.color = Color.WHITE
        canvas.drawCircle(svCursorX, svCursorY, 9f, cursorPaint)
        cursorPaint.strokeWidth = 1.5f
        cursorPaint.color = Color.BLACK
        canvas.drawCircle(svCursorX, svCursorY, 10.5f, cursorPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0 || height <= 0) return true
        val size = min(width, height)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val outerR = size * 0.46f
        val ringThickness = size * 0.11f
        val innerR = outerR - ringThickness
        val squareSide = (innerR * 0.88f * 1.38f).coerceAtLeast(16f)

        val dx = event.x - cx
        val dy = event.y - cy
        val dist = hypot(dx, dy)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragZone = if (dist >= innerR * 0.92f) DragZone.RING else DragZone.DIAMOND
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragZone = DragZone.NONE
                return true
            }
        }

        if (dragZone == DragZone.RING) {
            val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            hue = ((deg % 360f) + 360f) % 360f
        } else if (dragZone == DragZone.DIAMOND) {
            val rNeg45 = Math.toRadians(-45.0)
            val c = cos(rNeg45).toFloat()
            val s = sin(rNeg45).toFloat()
            val rotX = dx * c - dy * s
            val rotY = dx * s + dy * c
            val halfSide = squareSide * 0.5f
            sat = ((rotX + halfSide) / squareSide).coerceIn(0f, 1f)
            valBrightness = (1f - ((rotY + halfSide) / squareSide)).coerceIn(0f, 1f)
        }

        invalidate()
        onColorChanged?.invoke(Color.HSVToColor(floatArrayOf(hue, sat, valBrightness)))
        return true
    }
}
