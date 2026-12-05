package com.glassclock

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.AlarmClock
import android.util.TypedValue
import android.widget.RemoteViews
import java.io.File
import java.util.Calendar
import kotlin.math.max
import kotlin.math.roundToInt

object WidgetUpdater {

    const val ACTION_TOGGLE = "com.glassclock.action.TOGGLE"
    const val ACTION_MIDNIGHT = "com.glassclock.action.MIDNIGHT"
    private const val MAX_BITMAP_SIDE = 1100
    private const val PX = TypedValue.COMPLEX_UNIT_PX
    /** Sube este número cuando cambie el render para invalidar la caché de gráficos. */
    private const val GFX_VERSION = 3

    fun ids(c: Context): IntArray = AppWidgetManager.getInstance(c)
        .getAppWidgetIds(ComponentName(c, ClockWidgetProvider::class.java))

    fun updateAll(c: Context) {
        val mgr = AppWidgetManager.getInstance(c)
        ids(c).forEach { fullUpdate(c, mgr, it) }
    }

    // ------------------------------------------------------------------ tamaño

    private class Size(val bw: Int, val bh: Int, val hPx: Float, val density: Float, val scale: Float)

    private fun size(c: Context, mgr: AppWidgetManager, id: Int): Size {
        val density = c.resources.displayMetrics.density
        val o = mgr.getAppWidgetOptions(id)
        var wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
        var hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
        if (wDp <= 0 || hDp <= 0) { wDp = 320f; hDp = 150f }
        val wPx = wDp * density
        val hPx = hDp * density
        val scale = minOf(1f, MAX_BITMAP_SIDE / max(wPx, hPx))
        return Size(
            (wPx * scale).roundToInt().coerceAtLeast(2),
            (hPx * scale).roundToInt().coerceAtLeast(2),
            hPx, density, scale
        )
    }

    // ------------------------------------------------------------------ gráficos con caché

    private class Graphics(val glass: Bitmap, val wide: Bitmap, val compact: Bitmap)

    private val memCache = HashMap<String, Graphics>()

    private fun graphics(c: Context, id: Int, s: Size): Graphics {
        val source = if (Backdrop.isCalibrated(c, id)) "cal" else wallpaperKey(c)
        val key = "g${id}_v${GFX_VERSION}_${s.bw}x${s.bh}_${Prefs.stamp(c)}_$source"
        synchronized(memCache) { memCache[key]?.let { return it } }

        val dir = File(c.cacheDir, "gfx").apply { mkdirs() }
        fun f(name: String) = File(dir, "${key}_$name.png")
        val cached = listOf("glass", "wide", "compact").map { f(it) }
        val g = if (cached.all { it.exists() }) {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val b = cached.map { BitmapFactory.decodeFile(it.path, opts) }
            if (b.all { it != null }) Graphics(b[0]!!, b[1]!!, b[2]!!) else null
        } else null

        val result = g ?: run {
            val radius = 22f * s.density * s.scale
            val back = Backdrop.capture(c, id, s.bw, s.bh)
            val glass = LiquidGlass.render(back, radius)
            back.recycle()
            val wide = DialRenderer.wideDial(c, s.bw, s.bh, radius)
            val compact = DialRenderer.compactDial(c, s.bw, s.bh)
            // Limpia versiones antiguas de este widget y guarda la nueva
            dir.listFiles()?.filter { it.name.startsWith("g${id}_") }?.forEach { it.delete() }
            listOf(glass, wide, compact).zip(cached).forEach { (bmp, file) ->
                try {
                    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } catch (e: Exception) { file.delete() }
            }
            Graphics(glass, wide, compact)
        }
        synchronized(memCache) {
            memCache.keys.filter { it.startsWith("g${id}_") }.forEach { memCache.remove(it) }
            memCache[key] = result
        }
        return result
    }

    private fun wallpaperKey(c: Context): String = try {
        WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            ?.primaryColor?.toArgb()?.toString(16) ?: "none"
    } catch (e: Exception) {
        "none"
    }

    // ------------------------------------------------------------------ actualizaciones

    fun fullUpdate(c: Context, mgr: AppWidgetManager, id: Int) {
        val s = size(c, mgr, id)
        if (Prefs.calibrating(c)) {
            val rv = RemoteViews(c.packageName, R.layout.widget_calib)
            rv.setImageViewBitmap(R.id.calib_frame, Calibration.frameBitmap(s.bw, s.bh, s.density * s.scale))
            rv.setOnClickPendingIntent(R.id.root, openApp(c, id))
            mgr.updateAppWidget(id, rv)
            return
        }
        val g = graphics(c, id, s)
        mgr.updateAppWidget(id, build(c, id, Prefs.mode(c, id), s, g))
        scheduleMidnight(c)
    }

    private fun build(c: Context, id: Int, mode: Int, s: Size, g: Graphics): RemoteViews {
        val rv = RemoteViews(c.packageName, if (mode == 0) R.layout.widget_wide else R.layout.widget_compact)
        rv.setImageViewBitmap(R.id.glass_bg, g.glass)
        if (mode == 0) {
            rv.setImageViewBitmap(R.id.wide_dial, g.wide)
            rv.setImageViewBitmap(R.id.ghost_compact_dial, g.compact)
            rv.setViewLayoutHeight(R.id.wide_text, s.hPx * 0.2f, PX)
            rv.setOnClickPendingIntent(R.id.root, toggleIntent(c, id))
            rv.setOnClickPendingIntent(R.id.alarm_hit, alarmsIntent(c))
        } else {
            rv.setImageViewBitmap(R.id.compact_dial, g.compact)
            rv.setImageViewBitmap(R.id.ghost_wide_dial, g.wide)
            rv.setViewLayoutHeight(R.id.ghost_wide_text, s.hPx * 0.2f, PX)
            rv.setOnClickPendingIntent(R.id.compact_left, toggleIntent(c, id))
            rv.setOnClickPendingIntent(R.id.weather_box, openApp(c, id))
        }
        applyDynamic(c, rv, mode, s)
        return rv
    }

    /** Textos (alarma, fecha, tiempo). Actualización parcial: no reinicia la animación. */
    private fun applyDynamic(c: Context, rv: RemoteViews, mode: Int, s: Size) {
        val wideText = TextRenderer.wideText(c, s.bw, s.bh)
        val weather = TextRenderer.weatherPanel(c, s.bw, s.bh)
        if (mode == 0) {
            rv.setImageViewBitmap(R.id.wide_text, wideText)
            rv.setImageViewBitmap(R.id.ghost_weather, weather)
        } else {
            rv.setImageViewBitmap(R.id.ghost_wide_text, wideText)
            rv.setImageViewBitmap(R.id.weather_img, weather)
        }
    }

    fun refreshDynamic(c: Context) {
        if (Prefs.calibrating(c)) return
        val mgr = AppWidgetManager.getInstance(c)
        for (id in ids(c)) {
            val mode = Prefs.mode(c, id)
            val rv = RemoteViews(c.packageName, if (mode == 0) R.layout.widget_wide else R.layout.widget_compact)
            applyDynamic(c, rv, mode, size(c, mgr, id))
            mgr.partiallyUpdateAppWidget(id, rv)
        }
    }

    /** Si el fondo cambió de color y el widget no está calibrado, se regenera el cristal. */
    fun refreshIfWallpaperChanged(c: Context) {
        val mgr = AppWidgetManager.getInstance(c)
        for (id in ids(c)) {
            if (Backdrop.isCalibrated(c, id)) continue
            val s = size(c, mgr, id)
            val key = "g${id}_v${GFX_VERSION}_${s.bw}x${s.bh}_${Prefs.stamp(c)}_${wallpaperKey(c)}"
            if (!File(File(c.cacheDir, "gfx"), "${key}_glass.png").exists()) fullUpdate(c, mgr, id)
        }
    }

    fun toggle(c: Context, id: Int) {
        if (Prefs.calibrating(c)) return
        if (!Prefs.tryToggleLock(c, id)) return
        Prefs.setMode(c, id, 1 - Prefs.mode(c, id))
        // Nuevo layout: el launcher lo infla y arrancan sus animaciones de entrada
        fullUpdate(c, AppWidgetManager.getInstance(c), id)
    }

    fun clearCache(c: Context) {
        synchronized(memCache) { memCache.clear() }
        File(c.cacheDir, "gfx").listFiles()?.forEach { it.delete() }
        Prefs.bumpStamp(c)
    }

    // ------------------------------------------------------------------ intents

    private fun toggleIntent(c: Context, id: Int): PendingIntent {
        val i = Intent(c, ClockWidgetProvider::class.java)
            .setAction(ACTION_TOGGLE)
            .setData(Uri.parse("glassclock://toggle/$id"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        return PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun alarmsIntent(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 1,
        Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun openApp(c: Context, id: Int): PendingIntent = PendingIntent.getActivity(
        c, 100_000 + id,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Refresco de la fecha a medianoche (sin permiso de alarmas exactas). */
    fun scheduleMidnight(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 5)
            set(Calendar.MILLISECOND, 0)
        }
        val pi = PendingIntent.getBroadcast(
            c, 77,
            Intent(c, ClockWidgetProvider::class.java).setAction(ACTION_MIDNIGHT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.setWindow(AlarmManager.RTC, cal.timeInMillis, 5 * 60_000L, pi)
    }
}
