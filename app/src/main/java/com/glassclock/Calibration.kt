package com.glassclock

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max

/**
 * Calibración por captura de pantalla.
 * 1. El widget se vuelve transparente con un marco verde puro.
 * 2. El usuario hace una captura de la pantalla de inicio.
 * 3. Aquí se busca el marco verde y se recorta lo que hay dentro: el fondo real, en la posición real.
 */
object Calibration {

    const val FRAME_COLOR = 0xFF00FF00.toInt()

    /** Bitmap del modo calibración: transparente con un marco verde en el borde. */
    fun frameBitmap(w: Int, h: Int, density: Float): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val t = max(4f, 2.5f * density)
        val p = Paint().apply {
            color = FRAME_COLOR
            style = Paint.Style.STROKE
            strokeWidth = t
            isAntiAlias = false
        }
        Canvas(bmp).drawRect(t / 2f, t / 2f, w - t / 2f, h - t / 2f, p)
        return bmp
    }

    data class Found(val outer: Rect, val thickness: Int)

    private fun isGreen(p: Int): Boolean {
        val r = Color.red(p)
        val g = Color.green(p)
        val b = Color.blue(p)
        return g > 170 && r < 120 && b < 120 && g - r > 90 && g - b > 90
    }

    /** Busca marcos verdes (componentes conexos con forma de anillo) en la captura. */
    fun detect(shot: Bitmap): List<Found> {
        val w = shot.width
        val h = shot.height
        val px = IntArray(w * h)
        shot.getPixels(px, 0, w, 0, 0, w, h)
        val mask = BooleanArray(w * h) { isGreen(px[it]) }
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val found = ArrayList<Found>()

        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var minX = w; var minY = h; var maxX = 0; var maxY = 0; var count = 0
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                count++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val j = ny * w + nx
                        if (mask[j] && !seen[j]) {
                            seen[j] = true
                            queue[tail++] = j
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            // Un marco es un anillo: grande, pero con pocos píxeles respecto a su área
            if (bw >= 120 && bh >= 60 && count >= bw + bh && count < bw * bh / 3) {
                val outer = Rect(minX, minY, maxX + 1, maxY + 1)
                found.add(Found(outer, thickness(mask, w, outer)))
            }
        }
        return found.sortedByDescending { it.outer.width() * it.outer.height() }
    }

    private fun thickness(mask: BooleanArray, w: Int, r: Rect): Int {
        val x = r.centerX()
        var t = 0
        while (t < 40 && r.top + t < r.bottom && mask[(r.top + t) * w + x]) t++
        return t.coerceAtLeast(2)
    }

    /**
     * Aplica la calibración: recorta el interior de cada marco y lo guarda para su widget.
     * @return número de widgets calibrados
     */
    fun apply(c: Context, shot: Bitmap): Int {
        val frames = detect(shot).toMutableList()
        if (frames.isEmpty()) return 0
        val mgr = AppWidgetManager.getInstance(c)
        val ids = WidgetUpdater.ids(c)
        var done = 0
        for (id in ids) {
            if (frames.isEmpty()) break
            // Empareja por proporción con el tamaño que el launcher dice que tiene el widget
            val o = mgr.getAppWidgetOptions(id)
            val aw = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
            val ah = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
            val aspect = if (aw > 0 && ah > 0) aw / ah else 2f
            val f = frames.minByOrNull { abs(it.outer.width().toFloat() / it.outer.height() - aspect) } ?: break
            frames.remove(f)

            val ins = f.thickness + 2
            val inner = Rect(f.outer.left + ins, f.outer.top + ins, f.outer.right - ins, f.outer.bottom - ins)
            if (inner.width() < 10 || inner.height() < 10) continue
            val crop = Bitmap.createBitmap(shot, inner.left, inner.top, inner.width(), inner.height())
            Backdrop.file(c, id).outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (crop != shot) crop.recycle()
            val ow = f.outer.width().toFloat()
            val oh = f.outer.height().toFloat()
            Prefs.setCalibInner(
                c, id,
                RectF(
                    (inner.left - f.outer.left) / ow, (inner.top - f.outer.top) / oh,
                    (inner.right - f.outer.left) / ow, (inner.bottom - f.outer.top) / oh
                )
            )
            done++
        }
        return done
    }
}
