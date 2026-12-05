package com.glassclock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Tipografía Inter Display incluida en assets. */
object Fonts {
    private val cache = HashMap<String, Typeface>()

    fun get(c: Context, weight: String): Typeface = synchronized(cache) {
        cache.getOrPut(weight) {
            try {
                Typeface.createFromAsset(c.assets, "fonts/InterDisplay-$weight.ttf")
            } catch (e: Exception) {
                Typeface.DEFAULT
            }
        }
    }
}

/**
 * Esferas: marcas que salen del centro y terminan en el borde de un rectángulo redondeado.
 * La ancha ocupa todo el widget; la compacta es un cuadrado en la columna izquierda (48 %).
 */
object DialRenderer {

    const val COMPACT_LEFT_FRACTION = 0.48f

    fun compactColumnWidth(w: Int) = (w * COMPACT_LEFT_FRACTION).roundToInt().coerceAtLeast(1)

    fun wideDial(c: Context, w: Int, h: Int, radius: Float): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val inset = h * 0.06f
        val rect = RectF(inset, inset, w - inset, h - inset)
        drawDial(c, Canvas(bmp), rect, max(radius - inset, h * 0.10f), unit = h.toFloat())
        return bmp
    }

    /** Solo la columna izquierda (ancho = 48 % del widget). */
    fun compactDial(c: Context, w: Int, h: Int): Bitmap {
        val colW = compactColumnWidth(w)
        val bmp = Bitmap.createBitmap(colW, h, Bitmap.Config.ARGB_8888)
        val cx = colW / 2f
        val cy = h / 2f
        val side = min(colW.toFloat(), h.toFloat()) - h * 0.14f
        val rect = RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
        drawDial(c, Canvas(bmp), rect, side * 0.24f, unit = side * 1.06f)
        return bmp
    }

    private fun drawDial(c: Context, canvas: Canvas, rect: RectF, corner: Float, unit: Float) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val shadow = Color.argb(0x38, 0, 0, 0)

        val minute = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0x80, 255, 255, 255)
            strokeWidth = unit * 0.0055f
            strokeCap = Paint.Cap.ROUND
        }
        val hour = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0xEB, 255, 255, 255)
            strokeWidth = unit * 0.0125f
            strokeCap = Paint.Cap.ROUND
            setShadowLayer(unit * 0.01f, 0f, unit * 0.003f, shadow)
        }
        val numbers = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(0xF5, 255, 255, 255)
            textSize = unit * 0.155f
            textAlign = Paint.Align.CENTER
            typeface = Fonts.get(c, "SemiBold")
            letterSpacing = -0.02f
            setShadowLayer(unit * 0.014f, 0f, unit * 0.004f, shadow)
        }
        val fm = numbers.fontMetrics
        val numberInset = unit * 0.17f

        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0)
            val dx = sin(a).toFloat()
            val dy = -cos(a).toFloat()
            val tOut = rayToRoundRect(cx, cy, dx, dy, rect, corner)
            val isCardinal = i % 15 == 0
            val isHour = i % 5 == 0
            val len = when {
                isCardinal -> unit * 0.05f
                isHour -> tOut * 0.27f
                else -> unit * 0.032f + tOut * 0.02f
            }
            canvas.drawLine(
                cx + dx * tOut, cy + dy * tOut,
                cx + dx * (tOut - len), cy + dy * (tOut - len),
                if (isHour) hour else minute
            )
            if (isCardinal) {
                val label = when (i) { 0 -> "12"; 15 -> "3"; 30 -> "6"; else -> "9" }
                val t = tOut - numberInset
                canvas.drawText(label, cx + dx * t, cy + dy * t - (fm.ascent + fm.descent) / 2f, numbers)
            }
        }
    }

    private fun rayToRoundRect(cx: Float, cy: Float, dx: Float, dy: Float, r: RectF, corner: Float): Float {
        var lo = 0f
        var hi = hypot(r.width(), r.height())
        repeat(26) {
            val mid = (lo + hi) / 2f
            if (sdRoundRect(cx + dx * mid, cy + dy * mid, r, corner) < 0f) lo = mid else hi = mid
        }
        return lo
    }

    private fun sdRoundRect(px: Float, py: Float, r: RectF, rad: Float): Float {
        val qx = abs(px - r.centerX()) - (r.width() / 2f - rad)
        val qy = abs(py - r.centerY()) - (r.height() / 2f - rad)
        return hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - rad
    }
}
