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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.view.WindowManager
import java.io.File
import kotlin.math.max

/**
 * Obtiene lo que hay detrás del widget para refractarlo.
 * Orden de preferencia:
 *  1. Imagen elegida en la app (fondo o captura de la pantalla de inicio vacía).
 *  2. Fondo de pantalla del sistema (necesita permiso de archivos).
 *  3. Degradado con los colores del fondo (sin permisos).
 */
object Backdrop {

    enum class Source { CUSTOM, WALLPAPER, COLORS }

    fun customFile(c: Context) = File(c.filesDir, "backdrop.jpg")

    fun currentSource(c: Context): Source = when {
        customFile(c).exists() -> Source.CUSTOM
        readWallpaper(c) != null -> Source.WALLPAPER
        else -> Source.COLORS
    }

    /**
     * @param bw,bh tamaño del bitmap del widget
     * @param m margen extra alrededor (para muestrear fuera del borde)
     * @param wPx,hPx tamaño real del widget en píxeles de pantalla
     */
    fun capture(c: Context, id: Int, bw: Int, bh: Int, m: Int, wPx: Float, hPx: Float): Bitmap {
        val out = Bitmap.createBitmap(bw + 2 * m, bh + 2 * m, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val src = loadSource(c)
        if (src == null) {
            drawColors(c, canvas, out.width, out.height)
            return out
        }
        val screen = screenBounds(c)
        val rect = Prefs.bounds(c, id) ?: defaultRect(screen, wPx, hPx)

        // Imagen → pantalla (center-crop, como hace el launcher con el fondo)
        val s = max(screen.width().toFloat() / src.width, screen.height().toFloat() / src.height)
        val offX = (screen.width() - src.width * s) / 2f
        val offY = (screen.height() - src.height * s) / 2f
        val kx = bw / rect.width()
        val ky = bh / rect.height()
        val mtx = Matrix().apply {
            setScale(s, s)
            postTranslate(offX, offY)
            postTranslate(-rect.left, -rect.top)
            postScale(kx, ky)
            postTranslate(m.toFloat(), m.toFloat())
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(mtx) }
        }
        canvas.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), paint)
        return out
    }

    fun screenBounds(c: Context): Rect =
        c.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds

    private fun defaultRect(screen: Rect, wPx: Float, hPx: Float): RectF {
        val left = (screen.width() - wPx) / 2f
        val top = screen.height() * 0.17f
        return RectF(left, top, left + wPx, top + hPx)
    }

    private fun loadSource(c: Context): Bitmap? {
        val f = customFile(c)
        if (f.exists()) {
            BitmapFactory.decodeFile(f.path)?.let { return it }
        }
        return readWallpaper(c)
    }

    fun canReadWallpaper(c: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.os.Environment.isExternalStorageManager()
        } else {
            c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }

    private fun readWallpaper(c: Context): Bitmap? = if (!canReadWallpaper(c)) null else try {
        val bmp = (WallpaperManager.getInstance(c).drawable as? BitmapDrawable)?.bitmap
        if (bmp != null && bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp
    } catch (e: Exception) {
        null // SecurityException sin permiso, o fondo animado
    }

    private fun drawColors(c: Context, canvas: Canvas, w: Int, h: Int) {
        val colors = try {
            WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (e: Exception) {
            null
        }
        val p = colors?.primaryColor?.toArgb() ?: Color.rgb(0xC8, 0x6A, 0x45)
        val s = colors?.secondaryColor?.toArgb() ?: darker(p)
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

    private fun darker(c: Int) = Color.rgb(Color.red(c) * 6 / 10, Color.green(c) * 6 / 10, Color.blue(c) * 6 / 10)
}
