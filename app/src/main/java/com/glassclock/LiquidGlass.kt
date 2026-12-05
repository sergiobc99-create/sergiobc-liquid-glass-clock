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
import kotlin.math.sqrt

/**
 * Cristal líquido al estilo de las carpetas de HyperOS:
 *  - interior esmerilado (desenfoque) con un poco más de luz y saturación,
 *  - filo con perfil de lente: el fondo se curva y se aclara cerca del borde,
 *  - aberración cromática sutil en ese filo,
 *  - brillo especular en diagonal (arriba-izquierda fuerte, abajo-derecha suave),
 *  - una línea interior muy tenue que da profundidad.
 *
 * backdrop: exactamente lo que hay detrás del widget (w × h). Fuera del borde se refleja hacia dentro,
 * así nunca se cuelan iconos vecinos.
 */
object LiquidGlass {

    fun render(backdrop: Bitmap, radius: Float): Bitmap {
        val w = backdrop.width
        val h = backdrop.height
        val n = w * h
        val px = IntArray(n)
        backdrop.getPixels(px, 0, w, 0, 0, w, h)
        val rC = FloatArray(n)
        val gC = FloatArray(n)
        val bC = FloatArray(n)
        for (i in 0 until n) {
            val p = px[i]
            rC[i] = ((p shr 16) and 0xFF).toFloat()
            gC[i] = ((p shr 8) and 0xFF).toFloat()
            bC[i] = (p and 0xFF).toFloat()
        }
        val blurR = max(1, (h * 0.045f / 1.7f).roundToInt())
        boxBlur(rC, w, h, blurR)
        boxBlur(gC, w, h, blurR)
        boxBlur(bC, w, h, blurR)

        val out = IntArray(n)
        val cx = w / 2f
        val cy = h / 2f
        val hx = cx - radius
        val hy = cy - radius
        val band = h * 0.12f
        val edgeW = h * 0.0075f
        val glowW = h * 0.05f
        val innerW = h * 0.012f
        val lx = -0.7071f
        val ly = -0.7071f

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
                val prof = 1f - sqrt((1f - t * t).coerceAtLeast(0f))   // perfil circular del bisel
                val disp = prof * band

                var r = sample(rC, w, h, pxf + nx * disp * 1.05f, pyf + ny * disp * 1.05f)
                var g = sample(gC, w, h, pxf + nx * disp, pyf + ny * disp)
                var b = sample(bC, w, h, pxf + nx * disp * 0.95f, pyf + ny * disp * 0.95f)

                val lum = (r + g + b) / 3f
                r = (lum + (r - lum) * 1.18f) * 0.93f + 17.85f
                g = (lum + (g - lum) * 1.18f) * 0.93f + 17.85f
                b = (lum + (b - lum) * 1.18f) * 0.93f + 17.85f

                // El bisel recoge un poco más de luz
                val bevel = 0.10f * prof
                r += (255f - r) * bevel; g += (255f - g) * bevel; b += (255f - b) * bevel

                // Especular en diagonal
                val dot = nx * lx + ny * ly
                val lobe = max(dot, 0f).pow(2.2f) + 0.55f * max(-dot, 0f).pow(2.2f)
                val k = (exp(-d / edgeW) * (0.22f + 0.95f * lobe) + exp(-d / glowW) * 0.12f * lobe).coerceIn(0f, 1f)
                r += (255f - r) * k; g += (255f - g) * k; b += (255f - b) * k

                // Línea interior tenue al final del bisel
                val e = (d - band * 0.55f) / innerW
                val inner = 1f - exp(-e * e) * 0.06f
                r *= inner; g *= inner; b *= inner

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

    private fun reflect(v: Float, n: Int): Float {
        var x = abs(v)
        val maxV = n - 1f
        if (x > maxV) x = 2f * maxV - x
        return x.coerceIn(0f, n - 1.001f)
    }

    private fun sample(ch: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val fx = reflect(x - 0.5f, w)
        val fy = reflect(y - 0.5f, h)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val ax = fx - x0
        val ay = fy - y0
        val top = ch[y0 * w + x0] + (ch[y0 * w + x1] - ch[y0 * w + x0]) * ax
        val bot = ch[y1 * w + x0] + (ch[y1 * w + x1] - ch[y1 * w + x0]) * ax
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
