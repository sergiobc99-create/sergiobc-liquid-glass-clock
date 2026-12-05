package com.glassclock

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/** Open-Meteo: gratis y sin clave de API. */
object WeatherApi {

    fun fetch(place: Place): Weather {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${place.lat}&longitude=${place.lon}" +
            "&current=temperature_2m,weather_code,is_day" +
            "&daily=temperature_2m_max,temperature_2m_min" +
            "&timezone=auto&forecast_days=1"
        val json = JSONObject(get(url))
        val cur = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")
        return Weather(
            city = place.name,
            temp = cur.getDouble("temperature_2m").roundToInt(),
            hi = daily.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(),
            lo = daily.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(),
            code = cur.getInt("weather_code"),
            isDay = cur.optInt("is_day", 1) == 1,
            time = System.currentTimeMillis()
        )
    }

    fun search(query: String): List<Place> {
        val lang = Locale.getDefault().language.ifEmpty { "en" }
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" +
            URLEncoder.encode(query, "UTF-8") + "&count=8&format=json&language=$lang"
        val json = JSONObject(get(url))
        val arr = json.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val detail = listOf(o.optString("admin1"), o.optString("country"))
                .filter { it.isNotBlank() }.joinToString(", ")
            Place(o.getString("name"), detail, o.getDouble("latitude"), o.getDouble("longitude"))
        }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}

/** Código WMO → icono y texto. */
object WeatherStyle {
    fun icon(code: Int, isDay: Boolean): Int = when (code) {
        0 -> if (isDay) R.drawable.wx_clear_day else R.drawable.wx_clear_night
        1, 2 -> if (isDay) R.drawable.wx_partly_day else R.drawable.wx_partly_night
        3 -> R.drawable.wx_cloudy
        45, 48 -> R.drawable.wx_fog
        in 51..67, in 80..82 -> R.drawable.wx_rain
        in 71..77, 85, 86 -> R.drawable.wx_snow
        in 95..99 -> R.drawable.wx_storm
        else -> R.drawable.wx_cloudy
    }

    fun label(code: Int): Int = when (code) {
        0 -> R.string.wx_clear
        1, 2 -> R.string.wx_partly
        3 -> R.string.wx_cloudy
        45, 48 -> R.string.wx_fog
        in 51..57 -> R.string.wx_drizzle
        in 61..67, in 80..82 -> R.string.wx_rain
        in 71..77, 85, 86 -> R.string.wx_snow
        in 95..99 -> R.string.wx_storm
        else -> R.string.wx_cloudy
    }
}
