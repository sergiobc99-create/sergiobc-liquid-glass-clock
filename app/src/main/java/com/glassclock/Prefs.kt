package com.glassclock

import android.content.Context
import android.content.SharedPreferences
import android.graphics.RectF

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

    // ---- Modo de cada widget (0 = ancho, 1 = compacto) ----
    fun mode(c: Context, id: Int): Int = p(c).getInt("mode_$id", 0)
    fun setMode(c: Context, id: Int, mode: Int) = p(c).edit().putInt("mode_$id", mode).apply()

    /** Evita dobles toques mientras dura la animación. */
    fun tryToggleLock(c: Context, id: Int, windowMs: Long = 550): Boolean {
        val now = System.currentTimeMillis()
        val last = p(c).getLong("toggle_$id", 0)
        if (now - last in 0 until windowMs) return false
        p(c).edit().putLong("toggle_$id", now).apply()
        return true
    }

    fun removeWidget(c: Context, id: Int) {
        p(c).edit().remove("mode_$id").remove("toggle_$id").remove("calib_$id").apply()
        Backdrop.file(c, id).delete()
    }

    // ---- Calibración ----
    fun calibrating(c: Context) = p(c).getBoolean("calibrating", false)
    fun setCalibrating(c: Context, on: Boolean) = p(c).edit().putBoolean("calibrating", on).apply()

    /** Rectángulo interior del recorte, en fracciones del widget (0..1). */
    fun calibInner(c: Context, id: Int): RectF? {
        val v = p(c).getString("calib_$id", null)?.split(",")?.mapNotNull { it.toFloatOrNull() } ?: return null
        return if (v.size == 4) RectF(v[0], v[1], v[2], v[3]) else null
    }

    fun setCalibInner(c: Context, id: Int, r: RectF) {
        p(c).edit()
            .putString("calib_$id", "${r.left},${r.top},${r.right},${r.bottom}")
            .putLong("stamp", System.currentTimeMillis())
            .apply()
    }

    /** Cambia cuando cambia algo que invalida los gráficos en caché. */
    fun stamp(c: Context): Long = p(c).getLong("stamp", 0)
    fun bumpStamp(c: Context) = p(c).edit().putLong("stamp", System.currentTimeMillis()).apply()

    // ---- Ubicación y tiempo ----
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
