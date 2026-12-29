package ir.gooshyar

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

/** Forecast from open-meteo.com (no key needed). Call from a background thread. */
object Weather {
    private val cities = mapOf(
        "تهران" to (35.69 to 51.39), "مشهد" to (36.30 to 59.61), "اصفهان" to (32.65 to 51.67),
        "شیراز" to (29.59 to 52.58), "تبریز" to (38.08 to 46.29), "کرج" to (35.84 to 50.94),
        "قم" to (34.64 to 50.88), "اهواز" to (31.32 to 48.67), "کرمانشاه" to (34.31 to 47.07),
        "رشت" to (37.28 to 49.58), "کرمان" to (30.28 to 57.08), "یزد" to (31.90 to 54.37),
        "بندرعباس" to (27.18 to 56.27), "اراک" to (34.09 to 49.69), "همدان" to (34.80 to 48.51))

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try { return JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }

    private fun sky(code: Int) = when (code) {
        0 -> "آفتابی"; 1, 2 -> "کمی ابری"; 3 -> "ابری"; 45, 48 -> "مه‌آلود"
        in 51..67, in 80..82 -> "بارانی"; in 71..77, 85, 86 -> "برفی"; in 95..99 -> "رعد و برق"
        else -> "نامشخص"
    }

    fun report(city: String, day: Int): String = try {
        val place = cities[city] ?: get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=fa&name=" +
            URLEncoder.encode(city, "UTF-8")).optJSONArray("results")?.getJSONObject(0)
            ?.let { it.getDouble("latitude") to it.getDouble("longitude") }
        if (place == null) "شهر $city را پیدا نکردم"
        else {
            val r = get("https://api.open-meteo.com/v1/forecast?latitude=${place.first}&longitude=${place.second}" +
                "&current=temperature_2m,weather_code&timezone=auto&forecast_days=3" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
            val d = r.getJSONObject("daily")
            fun at(key: String) = d.getJSONArray(key).optDouble(day, 0.0).roundToInt()
            val label = listOf("امروز", "فردا", "پس فردا")[day]
            val now = if (day == 0) r.getJSONObject("current").let {
                " الان ${it.getDouble("temperature_2m").roundToInt()} درجه است." } else ""
            "هوای $city $label ${sky(at("weather_code"))} است.$now بیشترین دما ${at("temperature_2m_max")} و کمترین " +
                "${at("temperature_2m_min")} درجه، احتمال بارش ${at("precipitation_probability_max")} درصد."
        }
    } catch (e: Exception) { "نتوانستم هواشناسی را بگیرم. اینترنت را بررسی کن" }
}
