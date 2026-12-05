package com.glassclock

import android.content.Context
import android.content.SharedPreferences
import android.graphics.RectF
import kotlin.math.abs

data class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

data class Weather(
    val city: String,
    val temp: Int,
    val hi: Int,
    val lo: Int,
    val code: Int,
    val isDay: Boolean,
    val time: Long
)

object Prefs {
    private fun p(c: Context): SharedPreferences =
        c.getSharedPreferences("glassclock", Context.MODE_PRIVATE)

    fun mode(c: Context, id: Int): Int = p(c).getInt("mode_$id", 0)
    fun setMode(c: Context, id: Int, mode: Int) = p(c).edit().putInt("mode_$id", mode).apply()
    fun removeWidget(c: Context, id: Int) = p(c).edit().remove("mode_$id").remove("bounds_$id").apply()

    /** Posición del widget en pantalla (px), aprendida de los toques. */
    fun bounds(c: Context, id: Int): RectF? {
        val v = p(c).getString("bounds_$id", null)?.split(",")?.mapNotNull { it.toFloatOrNull() } ?: return null
        return if (v.size == 4) RectF(v[0], v[1], v[2], v[3]) else null
    }

    /** Guarda la posición; devuelve true si ha cambiado de forma apreciable. */
    fun saveBounds(c: Context, id: Int, r: RectF): Boolean {
        val old = bounds(c, id)
        val changed = old == null || abs(old.left - r.left) > 6 || abs(old.top - r.top) > 6 ||
            abs(old.right - r.right) > 6 || abs(old.bottom - r.bottom) > 6
        if (changed) p(c).edit().putString("bounds_$id", "${r.left},${r.top},${r.right},${r.bottom}").apply()
        return changed
    }

    fun lastTint(c: Context): Int = p(c).getInt("tint", 0)
    fun setLastTint(c: Context, tint: Int) = p(c).edit().putInt("tint", tint).apply()

    fun location(c: Context): Place? {
        val sp = p(c)
        if (!sp.contains("lat")) return null
        return Place(
            sp.getString("loc_name", "") ?: "",
            "",
            Double.fromBits(sp.getLong("lat", 0)),
            Double.fromBits(sp.getLong("lon", 0))
        )
    }

    fun saveLocation(c: Context, place: Place) {
        p(c).edit()
            .putString("loc_name", place.name)
            .putLong("lat", place.lat.toRawBits())
            .putLong("lon", place.lon.toRawBits())
            .remove("w_time")
            .apply()
    }

    fun weather(c: Context): Weather? {
        val sp = p(c)
        if (!sp.contains("w_time")) return null
        return Weather(
            sp.getString("w_city", "") ?: "",
            sp.getInt("w_temp", 0),
            sp.getInt("w_hi", 0),
            sp.getInt("w_lo", 0),
            sp.getInt("w_code", 0),
            sp.getBoolean("w_day", true),
            sp.getLong("w_time", 0)
        )
    }

    fun saveWeather(c: Context, w: Weather) {
        p(c).edit()
            .putString("w_city", w.city)
            .putInt("w_temp", w.temp)
            .putInt("w_hi", w.hi)
            .putInt("w_lo", w.lo)
            .putInt("w_code", w.code)
            .putBoolean("w_day", w.isDay)
            .putLong("w_time", w.time)
            .apply()
    }
}
