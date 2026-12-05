package com.glassclock

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt

object WidgetUpdater {

    const val ACTION_TOGGLE = "com.glassclock.action.TOGGLE"
    const val EXTRA_PART = "part"
    /** Qué vista se tocó, para deducir el rectángulo completo del widget a partir de sourceBounds. */
    const val PART_FULL = 0
    const val PART_LEFT = 1
    const val PART_RIGHT = 2

    fun widgetRectFromTouch(b: android.graphics.Rect, part: Int): android.graphics.RectF {
        val l = b.left.toFloat(); val t = b.top.toFloat(); val r = b.right.toFloat(); val bo = b.bottom.toFloat()
        return when (part) {
            PART_LEFT -> android.graphics.RectF(l, t, l + b.width() / DialRenderer.COMPACT_LEFT_FRACTION, bo)
            PART_RIGHT -> android.graphics.RectF(r - b.width() / (1f - DialRenderer.COMPACT_LEFT_FRACTION), t, r, bo)
            else -> android.graphics.RectF(l, t, r, bo)
        }
    }
    private const val MAX_BITMAP_SIDE = 1100

    fun ids(c: Context): IntArray = AppWidgetManager.getInstance(c)
        .getAppWidgetIds(ComponentName(c, ClockWidgetProvider::class.java))

    fun updateAll(c: Context) {
        val mgr = AppWidgetManager.getInstance(c)
        ids(c).forEach { fullUpdate(c, mgr, it) }
    }

    /** Reconstruye todo: cristal, esferas, tamaños de texto, clics y datos. */
    fun fullUpdate(c: Context, mgr: AppWidgetManager, id: Int) {
        val density = c.resources.displayMetrics.density
        val (wDp, hDp) = sizeDp(mgr, id)
        val wPx = wDp * density
        val hPx = hDp * density

        // Limita la resolución de los bitmaps para no pasar el límite de RemoteViews
        val scale = minOf(1f, MAX_BITMAP_SIDE / max(wPx, hPx))
        val bw = (wPx * scale).roundToInt().coerceAtLeast(1)
        val bh = (hPx * scale).roundToInt().coerceAtLeast(1)

        val sysRadius = c.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        val radius = max(sysRadius, hPx * 0.13f) * scale
        Prefs.setLastTint(c, wallpaperTint(c))

        // Cristal líquido: refracta lo que hay detrás del widget
        val margin = (bh * 0.25f).roundToInt()
        val back = Backdrop.capture(c, id, bw, bh, margin, wPx, hPx)
        val glass = LiquidGlass.render(back, bw, bh, radius, margin)
        back.recycle()

        val rv = RemoteViews(c.packageName, R.layout.widget_clock)
        rv.setImageViewBitmap(R.id.glass_bg, glass)
        rv.setImageViewBitmap(R.id.wide_dial, DialRenderer.wideDial(bw, bh, radius))
        rv.setImageViewBitmap(R.id.compact_dial, DialRenderer.compactDial(bw, bh))

        applySizes(rv, hPx)
        applyClicks(c, rv, id)
        applyDynamic(c, rv)
        rv.setDisplayedChild(R.id.flipper, Prefs.mode(c, id))
        mgr.updateAppWidget(id, rv)
    }

    /** Solo alarma y tiempo: actualización parcial, no reinicia animaciones. */
    fun refreshDynamic(c: Context) {
        val mgr = AppWidgetManager.getInstance(c)
        for (id in ids(c)) {
            val rv = RemoteViews(c.packageName, R.layout.widget_clock)
            applyDynamic(c, rv)
            mgr.partiallyUpdateAppWidget(id, rv)
        }
    }

    /** Si el fondo de pantalla cambió de color, se redibuja el cristal. */
    fun refreshTintIfChanged(c: Context) {
        if (wallpaperTint(c) != Prefs.lastTint(c)) updateAll(c)
    }

    fun toggle(c: Context, id: Int, recalibrated: Boolean = false) {
        val mode = 1 - Prefs.mode(c, id)
        Prefs.setMode(c, id, mode)
        if (recalibrated) {
            // La posición cambió: se vuelve a calcular la refracción con el fondo correcto
            fullUpdate(c, AppWidgetManager.getInstance(c), id)
            return
        }
        val rv = RemoteViews(c.packageName, R.layout.widget_clock)
        applyDynamic(c, rv)
        rv.setDisplayedChild(R.id.flipper, mode)
        AppWidgetManager.getInstance(c).partiallyUpdateAppWidget(id, rv)
    }

    private fun sizeDp(mgr: AppWidgetManager, id: Int): Pair<Float, Float> {
        val o = mgr.getAppWidgetOptions(id)
        val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        return if (w > 0 && h > 0) w.toFloat() to h.toFloat() else 320f to 150f
    }

    private fun wallpaperTint(c: Context): Int {
        val colors = try {
            WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (e: Exception) {
            null
        }
        return colors?.primaryColor?.toArgb() ?: Color.rgb(0x8A, 0x8A, 0x8A)
    }

    private fun applySizes(rv: RemoteViews, h: Float) {
        val px = TypedValue.COMPLEX_UNIT_PX
        rv.setTextViewTextSize(R.id.alarm_text, px, h * 0.082f)
        rv.setTextViewTextSize(R.id.wide_date, px, h * 0.082f)
        rv.setViewLayoutWidth(R.id.alarm_icon, h * 0.078f, px)
        rv.setViewLayoutHeight(R.id.alarm_icon, h * 0.078f, px)

        rv.setTextViewTextSize(R.id.city, px, h * 0.075f)
        rv.setTextViewTextSize(R.id.temp, px, h * 0.29f)
        rv.setTextViewTextSize(R.id.wx_hilo, px, h * 0.082f)
        rv.setTextViewTextSize(R.id.wx_cond, px, h * 0.055f)
        rv.setTextViewTextSize(R.id.compact_date, px, h * 0.075f)
        rv.setViewLayoutWidth(R.id.wx_icon, h * 0.10f, px)
        rv.setViewLayoutHeight(R.id.wx_icon, h * 0.10f, px)
    }

    private fun applyClicks(c: Context, rv: RemoteViews, id: Int) {
        fun toggle(part: Int): PendingIntent {
            val i = Intent(c, ClockWidgetProvider::class.java)
                .setAction(ACTION_TOGGLE)
                .setData(Uri.parse("glassclock://toggle/$id/$part"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(EXTRA_PART, part)
            return PendingIntent.getBroadcast(
                c, id * 4 + part, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        rv.setOnClickPendingIntent(R.id.wide, toggle(PART_FULL))
        rv.setOnClickPendingIntent(R.id.compact_left, toggle(PART_LEFT))

        val alarms = PendingIntent.getActivity(
            c, 1,
            Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        rv.setOnClickPendingIntent(R.id.alarm_box, alarms)

        val app = PendingIntent.getActivity(
            c, 100_000 + id,
            Intent(c, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(EXTRA_PART, PART_RIGHT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        rv.setOnClickPendingIntent(R.id.weather_box, app)
    }

    private fun applyDynamic(c: Context, rv: RemoteViews) {
        // Próxima alarma
        val next = c.getSystemService(AlarmManager::class.java)?.nextAlarmClock
        if (next != null) {
            rv.setTextViewText(R.id.alarm_text, DateFormat.getTimeFormat(c).format(Date(next.triggerTime)))
            rv.setViewVisibility(R.id.alarm_box, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.alarm_box, View.INVISIBLE)
        }

        // Tiempo
        val w = Prefs.weather(c)
        if (w != null) {
            rv.setTextViewText(R.id.city, w.city)
            rv.setTextViewText(R.id.temp, "${w.temp}°")
            rv.setTextViewText(R.id.wx_hilo, "↑${w.hi}°  ↓${w.lo}°")
            rv.setTextViewText(R.id.wx_cond, c.getString(WeatherStyle.label(w.code)))
            rv.setImageViewResource(R.id.wx_icon, WeatherStyle.icon(w.code, w.isDay))
            rv.setViewVisibility(R.id.wx_icon, View.VISIBLE)
        } else {
            rv.setTextViewText(R.id.city, c.getString(R.string.no_location))
            rv.setTextViewText(R.id.temp, "--°")
            rv.setTextViewText(R.id.wx_hilo, "")
            rv.setTextViewText(R.id.wx_cond, "")
            rv.setViewVisibility(R.id.wx_icon, View.GONE)
        }
    }
}
