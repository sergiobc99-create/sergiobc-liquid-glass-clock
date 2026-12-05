package com.glassclock

import android.app.AlarmManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.format.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Textos del widget dibujados con Inter Display (los TextView de un widget no admiten fuentes propias de forma fiable). */
object TextRenderer {

    private val shadow = Color.argb(0x33, 0, 0, 0)

    fun wideTextHeight(h: Int) = (h * 0.2f).roundToInt().coerceAtLeast(1)

    /** Franja central del modo ancho: alarma a la izquierda, fecha a la derecha. */
    fun wideText(c: Context, w: Int, h: Int): Bitmap {
        val th = wideTextHeight(h)
        val bmp = Bitmap.createBitmap(w, th, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = paint(c, "Medium", h * 0.08f, 0xEB)
        p.letterSpacing = 0.02f
        val baseline = th / 2f - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f

        val alarm = nextAlarm(c)
        if (alarm != null) {
            val icon = c.getDrawable(R.drawable.ic_alarm)
            val iconSize = h * 0.07f
            val gap = h * 0.022f
            val total = iconSize + gap + p.measureText(alarm)
            val x0 = w * 0.305f - total / 2f
            icon?.let {
                it.setBounds(
                    x0.roundToInt(), (th / 2f - iconSize / 2f).roundToInt(),
                    (x0 + iconSize).roundToInt(), (th / 2f + iconSize / 2f).roundToInt()
                )
                it.alpha = 0xE6
                it.draw(canvas)
            }
            p.textAlign = Paint.Align.LEFT
            canvas.drawText(alarm, x0 + iconSize + gap, baseline, p)
        }

        p.textAlign = Paint.Align.CENTER
        canvas.drawText(wideDate(), w * 0.695f, baseline, p)
        return bmp
    }

    /** Panel derecho del modo compacto (52 % del ancho). */
    fun weatherPanel(c: Context, w: Int, h: Int): Bitmap {
        val pw = (w - DialRenderer.compactColumnWidth(w)).coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(pw, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val x = h * 0.02f
        val wx = Prefs.weather(c)

        val city = paint(c, "Medium", h * 0.078f, 0xE0)
        drawLine(canvas, wx?.city ?: c.getString(R.string.no_location), x, h * 0.21f, city, pw - x - h * 0.06f)

        val temp = paint(c, "Light", h * 0.34f, 0xFA)
        temp.letterSpacing = -0.03f
        drawCentered(canvas, if (wx != null) "${wx.temp}°" else "--°", x - h * 0.012f, h * 0.45f, temp)

        val small = paint(c, "Medium", h * 0.07f, 0xE6)
        if (wx != null) {
            var cx = x
            val iconSize = h * 0.085f
            c.getDrawable(WeatherStyle.icon(wx.code, wx.isDay))?.let {
                val top = (h * 0.70f - iconSize / 2f).roundToInt()
                it.setBounds(cx.roundToInt(), top, (cx + iconSize).roundToInt(), top + iconSize.roundToInt())
                it.draw(canvas)
            }
            cx += iconSize + h * 0.03f
            drawLine(canvas, "${c.getString(WeatherStyle.label(wx.code))}   ↑${wx.hi}°  ↓${wx.lo}°", cx, h * 0.70f, small, pw - cx - h * 0.04f)
        }

        val date = paint(c, "Medium", h * 0.07f, 0xC8)
        drawLine(canvas, compactDate(), x, h * 0.845f, date, pw - x)
        return bmp
    }

    private fun paint(c: Context, weight: String, size: Float, alpha: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Fonts.get(c, weight)
            textSize = size
            color = Color.argb(alpha, 255, 255, 255)
            setShadowLayer(size * 0.12f, 0f, size * 0.04f, shadow)
        }

    private fun drawCentered(canvas: Canvas, text: String, x: Float, cy: Float, p: Paint) {
        p.textAlign = Paint.Align.LEFT
        canvas.drawText(text, x, cy - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f, p)
    }

    /** Línea que se reduce si no cabe. */
    private fun drawLine(canvas: Canvas, text: String, x: Float, cy: Float, p: Paint, maxW: Float) {
        val wNeeded = p.measureText(text)
        if (wNeeded > maxW && maxW > 0) p.textSize = p.textSize * (maxW / wNeeded)
        drawCentered(canvas, text, x, cy, p)
    }

    private fun nextAlarm(c: Context): String? {
        val next = c.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return null
        return DateFormat.getTimeFormat(c).format(Date(next.triggerTime))
    }

    private fun wideDate(): String {
        val loc = Locale.getDefault()
        val pattern = DateFormat.getBestDateTimePattern(loc, "EEEd")
        return DateFormat.format(pattern, Date()).toString().replace(".", "").replace(",", "").uppercase(loc)
    }

    private fun compactDate(): String {
        val loc = Locale.getDefault()
        val pattern = DateFormat.getBestDateTimePattern(loc, "EEEdMMM")
        val s = DateFormat.format(pattern, Date()).toString().replace(".", "").replace(",", "")
        return s.replaceFirstChar { if (it.isLowerCase()) it.titlecase(loc) else it.toString() }
    }
}
