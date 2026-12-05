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
import kotlin.math.min

/**
 * Calibración por captura de pantalla.
 * 1. El widget se vuelve transparente y solo muestra 4 cuadraditos verdes en las esquinas,
 *    fuera de la zona redondeada del cristal. El resto del borde queda limpio.
 * 2. El usuario hace una captura de la pantalla de inicio.
 * 3. Se localizan las 4 marcas, se recorta el rectángulo completo del widget y se rellenan
 *    las esquinas (que el cristal redondeado no muestra) con píxeles vecinos.
 */
object Calibration {

    private const val MARK_DP = 6f

    /** Bitmap del modo calibración: transparente con 4 marcas verdes en las esquinas. */
    fun frameBitmap(w: Int, h: Int, density: Float): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val s = max(6f, MARK_DP * density)
        val p = Paint().apply { color = 0xFF00FF00.toInt(); isAntiAlias = false }
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, s, s, p)
        c.drawRect(w - s, 0f, w.toFloat(), s, p)
        c.drawRect(0f, h - s, s, h.toFloat(), p)
        c.drawRect(w - s, h - s, w.toFloat(), h.toFloat(), p)
        return bmp
    }

    private fun isGreen(p: Int): Boolean {
        val r = Color.red(p)
        val g = Color.green(p)
        val b = Color.blue(p)
        return g > 160 && g - r > 80 && g - b > 80
    }

    data class Found(val outer: Rect, val mark: Int)

    /** Busca cuadraditos verdes y los agrupa de 4 en 4 formando rectángulos. */
    fun detect(shot: Bitmap): List<Found> {
        val w = shot.width
        val h = shot.height
        val px = IntArray(w * h)
        shot.getPixels(px, 0, w, 0, 0, w, h)
        val mask = BooleanArray(w * h) { isGreen(px[it]) }
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val blobs = ArrayList<Rect>()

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
            val big = max(bw, bh)
            // Marca: pequeña, casi cuadrada y rellena
            if (bw in 5..90 && bh in 5..90 && abs(bw - bh) <= max(4, big * 35 / 100) && count >= bw * bh / 2) {
                blobs.add(Rect(minX, minY, maxX + 1, maxY + 1))
            }
        }

        val used = HashSet<Rect>()
        val found = ArrayList<Found>()
        fun similar(x: Rect, a: Rect): Boolean {
            val sx = max(x.width(), x.height()).toFloat()
            val sa = max(a.width(), a.height()).toFloat()
            return abs(sx - sa) <= max(4f, sa * 0.4f)
        }
        for (a in blobs.sortedWith(compareBy({ it.top }, { it.left }))) {
            if (a in used) continue
            val tol = max(8, a.height() * 2)
            val cands = blobs.filter { it !in used && it != a && similar(it, a) }
            val tr = cands.filter { abs(it.top - a.top) <= tol && it.left > a.right + 80 }
                .minByOrNull { it.left } ?: continue
            val bl = cands.filter { abs(it.left - a.left) <= tol && it.top > a.bottom + 40 }
                .minByOrNull { it.top } ?: continue
            val br = cands.firstOrNull {
                it != tr && it != bl && abs(it.right - tr.right) <= tol && abs(it.bottom - bl.bottom) <= tol
            } ?: continue
            used.addAll(listOf(a, tr, bl, br))
            val mark = listOf(a, tr, bl, br).maxOf { max(it.width(), it.height()) }
            found.add(Found(Rect(a.left, a.top, br.right, br.bottom), mark))
        }
        return found.sortedByDescending { it.outer.width() * it.outer.height() }
    }

    /** Sustituye las esquinas (marcas + margen) reflejando el contenido vecino hacia dentro. */
    private fun fillCorners(crop: Bitmap, mark: Int): Bitmap {
        val w = crop.width
        val h = crop.height
        val p = min(mark + max(4, mark / 2), min(w, h) / 4)
        val px = IntArray(w * h)
        crop.getPixels(px, 0, w, 0, 0, w, h)
        for (y in 0 until p) {
            for (x in 0 until p) {
                val sx = 2 * p - 1 - x
                val sy = 2 * p - 1 - y
                px[y * w + x] = px[sy * w + sx]
                px[y * w + (w - 1 - x)] = px[sy * w + (w - 1 - sx)]
                px[(h - 1 - y) * w + x] = px[(h - 1 - sy) * w + sx]
                px[(h - 1 - y) * w + (w - 1 - x)] = px[(h - 1 - sy) * w + (w - 1 - sx)]
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Aplica la calibración: recorta cada widget encontrado y lo guarda.
     * @return número de widgets calibrados
     */
    fun apply(c: Context, shot: Bitmap): Int {
        val frames = detect(shot).toMutableList()
        if (frames.isEmpty()) return 0
        val mgr = AppWidgetManager.getInstance(c)
        var done = 0
        for (id in WidgetUpdater.ids(c)) {
            if (frames.isEmpty()) break
            // Empareja por proporción con el tamaño que el launcher dice que tiene el widget
            val o = mgr.getAppWidgetOptions(id)
            val aw = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
            val ah = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
            val aspect = if (aw > 0 && ah > 0) aw / ah else 2f
            val f = frames.minByOrNull { abs(it.outer.width().toFloat() / it.outer.height() - aspect) } ?: break
            frames.remove(f)

            val r = f.outer
            if (r.width() < 40 || r.height() < 40) continue
            val raw = Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height())
            val crop = fillCorners(raw, f.mark)
            Backdrop.file(c, id).outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (raw != shot) raw.recycle()
            crop.recycle()
            Prefs.setCalibInner(c, id, RectF(0f, 0f, 1f, 1f))
            done++
        }
        return done
    }
}
