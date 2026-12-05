package com.glassclock

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Cristal líquido estilo Apple renderizado por píxel:
 *  - refracción en el borde (el fondo se dobla hacia dentro como en una lente),
 *  - aberración cromática ligera en el filo,
 *  - leve desenfoque y velo lechoso,
 *  - brillo especular según una luz fija arriba a la izquierda, y reflejo opuesto,
 *  - sombra interior suave en el lado contrario a la luz.
 *
 * backdrop: lo que hay detrás del widget con un margen m alrededor (w+2m × h+2m).
 */
object LiquidGlass {

    fun render(backdrop: Bitmap, w: Int, h: Int, radius: Float, m: Int): Bitmap {
        val bw = backdrop.width
        val bh = backdrop.height
        val n = bw * bh
        val px = IntArray(n)
        backdrop.getPixels(px, 0, bw, 0, 0, bw, bh)
        val rC = FloatArray(n)
        val gC = FloatArray(n)
        val bC = FloatArray(n)
        for (i in 0 until n) {
            val p = px[i]
            rC[i] = ((p shr 16) and 0xFF).toFloat()
            gC[i] = ((p shr 8) and 0xFF).toFloat()
            bC[i] = (p and 0xFF).toFloat()
        }
        val blurR = max(1, (h * 0.012f).roundToInt())
        boxBlur(rC, bw, bh, blurR)
        boxBlur(gC, bw, bh, blurR)
        boxBlur(bC, bw, bh, blurR)

        val out = IntArray(w * h)
        val cx = w / 2f
        val cy = h / 2f
        val hx = cx - radius
        val hy = cy - radius
        val band = h * 0.20f
        val rimW = h * 0.010f
        val glowW = h * 0.06f
        val shadeW = h * 0.05f
        val lx = -0.55f
        val ly = -0.83f
        val mf = m.toFloat()

        for (y in 0 until h) {
            val pyf = y + 0.5f
            for (x in 0 until w) {
                val pxf = x + 0.5f
                val qx = abs(pxf - cx) - hx
                val qy = abs(pyf - cy) - hy
                val ox = max(qx, 0f)
                val oy = max(qy, 0f)
                val ol = hypot(ox, oy)
                val sd = ol + min(max(qx, qy), 0f) - radius
                val alpha = (0.5f - sd).coerceIn(0f, 1f)
                val idx = y * w + x
                if (alpha <= 0f) {
                    out[idx] = 0
                    continue
                }
                val sx = if (pxf >= cx) 1f else -1f
                val sy = if (pyf >= cy) 1f else -1f
                val nx: Float
                val ny: Float
                if (qx > 0f && qy > 0f && ol > 1e-4f) {
                    nx = sx * ox / ol; ny = sy * oy / ol
                } else if (qx > qy) {
                    nx = sx; ny = 0f
                } else {
                    nx = 0f; ny = sy
                }

                val d = max(-sd, 0f)
                val t = (1f - d / band).coerceIn(0f, 1f)
                val disp = t.pow(2.4f) * band * 1.15f

                val bx = pxf + mf
                val by = pyf + mf
                var r = sample(rC, bw, bh, bx + nx * disp * 1.06f, by + ny * disp * 1.06f)
                var g = sample(gC, bw, bh, bx + nx * disp, by + ny * disp)
                var b = sample(bC, bw, bh, bx + nx * disp * 0.94f, by + ny * disp * 0.94f)

                // Saturación un poco más alta y velo lechoso
                val lum = (r + g + b) / 3f
                r = (lum + (r - lum) * 1.12f) * 0.90f + 19f
                g = (lum + (g - lum) * 1.12f) * 0.90f + 19f
                b = (lum + (b - lum) * 1.12f) * 0.90f + 19f

                // Luz en el filo
                val dot = nx * lx + ny * ly
                val li = max(max(dot, 0f), max(-dot, 0f) * 0.65f)
                val rim = exp(-d / rimW) * (0.30f + 0.70f * li)
                val glow = exp(-d / glowW) * 0.16f * li
                val k = (rim * 0.85f + glow).coerceIn(0f, 1f)
                r += (255f - r) * k
                g += (255f - g) * k
                b += (255f - b) * k

                // Sombra interior suave abajo
                val shade = 1f - exp(-d / shadeW) * 0.10f * max(0f, nx * 0.3f + ny * 0.95f)
                r *= shade; g *= shade; b *= shade

                out[idx] = Color.argb(
                    (alpha * 255f).roundToInt(),
                    r.roundToInt().coerceIn(0, 255),
                    g.roundToInt().coerceIn(0, 255),
                    b.roundToInt().coerceIn(0, 255)
                )
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun sample(ch: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val fx = (x - 0.5f).coerceIn(0f, w - 1.001f)
        val fy = (y - 0.5f).coerceIn(0f, h - 1.001f)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val ax = fx - x0
        val ay = fy - y0
        val i = y0 * w + x0
        val top = ch[i] + (ch[i + 1] - ch[i]) * ax
        val bot = ch[i + w] + (ch[i + w + 1] - ch[i + w]) * ax
        return top + (bot - top) * ay
    }

    /** Desenfoque de caja separable, 3 pasadas (≈ gaussiano). */
    private fun boxBlur(ch: FloatArray, w: Int, h: Int, r: Int) {
        val tmp = FloatArray(ch.size)
        val div = (2 * r + 1).toFloat()
        repeat(3) {
            for (y in 0 until h) {
                val row = y * w
                var sum = 0f
                for (i in -r..r) sum += ch[row + i.coerceIn(0, w - 1)]
                for (x in 0 until w) {
                    tmp[row + x] = sum / div
                    sum += ch[row + (x + r + 1).coerceAtMost(w - 1)] - ch[row + (x - r).coerceAtLeast(0)]
                }
            }
            for (x in 0 until w) {
                var sum = 0f
                for (i in -r..r) sum += tmp[i.coerceIn(0, h - 1) * w + x]
                for (y in 0 until h) {
                    ch[y * w + x] = sum / div
                    sum += tmp[(y + r + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - r).coerceAtLeast(0) * w + x]
                }
            }
        }
    }
}
