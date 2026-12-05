package com.glassclock

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lo que hay detrás de cada widget.
 * Con calibración: el recorte exacto de la captura de pantalla (píxel a píxel, sin estimar posiciones).
 * Las calibraciones antiguas con marco verde en el borde se recortan un poco y se completan por reflejo.
 * Sin calibración: un degradado con los colores del fondo de pantalla.
 */
object Backdrop {

    fun file(c: Context, id: Int) = File(c.filesDir, "backdrop_$id.png")

    fun isCalibrated(c: Context, id: Int) = file(c, id).exists() && Prefs.calibInner(c, id) != null

    fun capture(c: Context, id: Int, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val inner = Prefs.calibInner(c, id)
        val raw = if (inner != null) BitmapFactory.decodeFile(file(c, id).path) else null
        if (raw == null || inner == null) {
            drawColors(c, canvas, w, h)
            return out
        }
        // Calibraciones antiguas (marco verde en el borde): se descarta una franja extra. Las nuevas usan el borde completo.
        val oldStyle = inner.left > 0.0005f || inner.top > 0.0005f
        val trim = if (!oldStyle) 0 else max(4, (raw.height * 0.025f).roundToInt()).coerceAtMost(min(raw.width, raw.height) / 6)
        val src = if (trim == 0) raw else Bitmap.createBitmap(raw, trim, trim, raw.width - 2 * trim, raw.height - 2 * trim)
        val fx = (inner.right - inner.left) / raw.width
        val fy = (inner.bottom - inner.top) / raw.height
        val l = inner.left + trim * fx
        val t = inner.top + trim * fy
        val r = inner.right - trim * fx
        val b = inner.bottom - trim * fy
        // Lo que falta hasta el borde se rellena reflejando el interior (no estirando una fila de píxeles)
        val mtx = Matrix().apply {
            setScale((r - l) * w / src.width, (b - t) * h / src.height)
            postTranslate(l * w, t * h)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(src, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply { setLocalMatrix(mtx) }
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        if (raw != src) raw.recycle()
        src.recycle()
        return out
    }

    private fun drawColors(c: Context, canvas: Canvas, w: Int, h: Int) {
        val colors = try {
            WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (e: Exception) {
            null
        }
        val p = colors?.primaryColor?.toArgb() ?: Color.rgb(0xC8, 0x6A, 0x45)
        val s = colors?.secondaryColor?.toArgb() ?: Color.rgb(Color.red(p) * 6 / 10, Color.green(p) * 6 / 10, Color.blue(p) * 6 / 10)
        val t = colors?.tertiaryColor?.toArgb() ?: p
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), p, s, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = RadialGradient(
            w * 0.25f, h * 0.2f, w * 0.6f,
            Color.argb(0x90, Color.red(t), Color.green(t), Color.blue(t)), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }
}
