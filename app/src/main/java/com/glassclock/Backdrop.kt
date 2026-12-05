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

/**
 * Lo que hay detrás de cada widget.
 * Con calibración: el recorte exacto de la captura de pantalla (píxel a píxel, sin estimar posiciones).
 * Sin calibración: un degradado con los colores del fondo de pantalla.
 */
object Backdrop {

    fun file(c: Context, id: Int) = File(c.filesDir, "backdrop_$id.png")

    fun isCalibrated(c: Context, id: Int) = file(c, id).exists() && Prefs.calibInner(c, id) != null

    fun capture(c: Context, id: Int, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val inner = Prefs.calibInner(c, id)
        val src = if (inner != null) BitmapFactory.decodeFile(file(c, id).path)?.let { Calibration.sanitizeEdges(it) } else null
        if (src == null || inner == null) {
            drawColors(c, canvas, w, h)
            return out
        }
        // El recorte cubre el interior del marco verde; el borde fino que falta se rellena estirando el píxel del filo.
        val mtx = Matrix().apply {
            setScale((inner.right - inner.left) * w / src.width, (inner.bottom - inner.top) * h / src.height)
            postTranslate(inner.left * w, inner.top * h)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(mtx) }
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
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
