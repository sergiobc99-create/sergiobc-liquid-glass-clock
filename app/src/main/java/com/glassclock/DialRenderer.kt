package com.glassclock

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
import kotlin.math.sin

/**
 * Dibuja la tarjeta de cristal y las dos esferas (ancha y compacta).
 * Las marcas salen del centro y terminan en el borde de un rectángulo
 * redondeado, igual que el widget de HyperOS/MIUI China.
 */
object DialRenderer {

    /** Fracción del ancho que ocupa la columna del reloj en modo compacto (debe coincidir con el layout: 48/100). */
    const val COMPACT_LEFT_FRACTION = 0.48f

    /** Esfera que ocupa todo el widget, con 12-3-6-9. */
    fun wideDial(w: Int, h: Int, radius: Float): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val inset = h * 0.055f
        val rect = RectF(inset, inset, w - inset, h - inset)
        val corner = max(radius - inset, h * 0.10f)
        drawDial(c, rect, corner, unit = h.toFloat())
        return bmp
    }

    /** Esfera cuadrada a la izquierda; el lado derecho queda libre para el tiempo. */
    fun compactDial(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val leftW = w * COMPACT_LEFT_FRACTION
        val cx = leftW / 2f
        val cy = h / 2f
        val side = min(leftW, h.toFloat()) - h * 0.13f
        val rect = RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
        drawDial(c, rect, side * 0.22f, unit = side * 1.08f)
        return bmp
    }

    private fun drawDial(c: Canvas, rect: RectF, corner: Float, unit: Float) {
        val cx = rect.centerX()
        val cy = rect.centerY()

        val minute = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0x80, 255, 255, 255)
            strokeWidth = unit * 0.0065f
            strokeCap = Paint.Cap.ROUND
        }
        val hour = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0xD8, 255, 255, 255)
            strokeWidth = unit * 0.011f
            strokeCap = Paint.Cap.ROUND
            setShadowLayer(unit * 0.008f, 0f, unit * 0.003f, Color.argb(0x30, 0, 0, 0))
        }
        val numbers = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0xF0, 255, 255, 255)
            textSize = unit * 0.15f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 600, false)
            setShadowLayer(unit * 0.012f, 0f, unit * 0.004f, Color.argb(0x40, 0, 0, 0))
        }
        val fm = numbers.fontMetrics
        val numberInset = unit * 0.165f

        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0)
            val dx = sin(a).toFloat()
            val dy = -cos(a).toFloat()
            val tOut = rayToRoundRect(cx, cy, dx, dy, rect, corner)
            val isCardinal = i % 15 == 0
            val isHour = i % 5 == 0

            val len = when {
                isCardinal -> unit * 0.055f
                isHour -> tOut * 0.30f
                else -> unit * 0.035f + tOut * 0.025f
            }
            val p = if (isHour) hour else minute
            c.drawLine(
                cx + dx * tOut, cy + dy * tOut,
                cx + dx * (tOut - len), cy + dy * (tOut - len), p
            )

            if (isCardinal) {
                val label = when (i) { 0 -> "12"; 15 -> "3"; 30 -> "6"; else -> "9" }
                val t = tOut - numberInset
                val x = cx + dx * t
                val y = cy + dy * t - (fm.ascent + fm.descent) / 2f
                c.drawText(label, x, y, numbers)
            }
        }
    }

    /** Distancia desde (cx,cy) en dirección (dx,dy) hasta el borde del rectángulo redondeado. */
    private fun rayToRoundRect(cx: Float, cy: Float, dx: Float, dy: Float, r: RectF, corner: Float): Float {
        var lo = 0f
        var hi = hypot(r.width(), r.height())
        repeat(28) {
            val mid = (lo + hi) / 2f
            if (sdRoundRect(cx + dx * mid, cy + dy * mid, r, corner) < 0f) lo = mid else hi = mid
        }
        return lo
    }

    private fun sdRoundRect(px: Float, py: Float, r: RectF, rad: Float): Float {
        val hx = r.width() / 2f - rad
        val hy = r.height() / 2f - rad
        val qx = abs(px - r.centerX()) - hx
        val qy = abs(py - r.centerY()) - hy
        return hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - rad
    }
}
