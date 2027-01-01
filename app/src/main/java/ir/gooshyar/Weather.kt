package ir.gooshyar

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.io.IOException
import kotlin.math.roundToInt

/** Forecast from open-meteo.com (no key needed). Call from a background thread. */
object Weather {
    val cities = mapOf(
        "تهران" to (35.69 to 51.39), "مشهد" to (36.30 to 59.61), "اصفهان" to (32.65 to 51.67),
        "شیراز" to (29.59 to 52.58), "تبریز" to (38.08 to 46.29), "کرج" to (35.84 to 50.94),
        "قم" to (34.64 to 50.88), "اهواز" to (31.32 to 48.67), "کرمانشاه" to (34.31 to 47.07),
        "رشت" to (37.28 to 49.58), "کرمان" to (30.28 to 57.08), "یزد" to (31.90 to 54.37),
        "بندرعباس" to (27.18 to 56.27), "اراک" to (34.09 to 49.69), "همدان" to (34.80 to 48.51))

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 12000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Gooshyar-Android/1.0")
        c.setRequestProperty("Accept", "application/json")
        try {
            c.connect()
            val status = c.responseCode
            val stream = if (status in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IOException("HTTP $status: " + body.take(120))
            return JSONObject(body)
        } finally { c.disconnect() }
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
                "&current=temperature_2m,weather_code&timezone=auto&forecast_days=7" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
            val d = r.getJSONObject("daily")
            fun at(key: String) = d.getJSONArray(key).optDouble(day, 0.0).roundToInt()
            if (day < 0) {
                val dates = d.getJSONArray("time")
                return "هوای $city تا آخر هفته: " + (0 until dates.length()).map { i ->
                    val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(dates.getString(i))!!
                    val name = android.icu.text.SimpleDateFormat("EEEE", android.icu.util.ULocale("fa_IR")).format(date)
                    name to "$name ${sky(d.getJSONArray("weather_code").getInt(i))}، ${d.getJSONArray("temperature_2m_max").getDouble(i).roundToInt()} درجه"
                }.let { list -> list.take(list.indexOfFirst { it.first == "جمعه" } + 1).joinToString(". ") { it.second } }
            }
            val label = listOf("امروز", "فردا", "پس فردا")[day]
            val now = if (day == 0) r.getJSONObject("current").let {
                " الان ${it.getDouble("temperature_2m").roundToInt()} درجه است." } else ""
            "هوای $city $label ${sky(at("weather_code"))} است.$now بیشترین دما ${at("temperature_2m_max")} و کمترین " +
                "${at("temperature_2m_min")} درجه، احتمال بارش ${at("precipitation_probability_max")} درصد."
        }
    } catch (e: UnknownHostException) { "به سرویس هواشناسی وصل نشدم؛ نام دامنه پیدا نشد. اتصال یا محدودیت دسترسی به Open-Meteo را بررسی کن" }
      catch (e: SocketTimeoutException) { "سرویس هواشناسی پاسخ نداد؛ زمان اتصال تمام شد. کمی بعد دوباره امتحان کن" }
      catch (e: Exception) { "خطا در دریافت هواشناسی: " + (e.message?.take(120) ?: e.javaClass.simpleName) }

    private fun channelName(raw: String): String = raw.trim().substringBefore('?').trimEnd('/')
        .substringAfterLast('/').removePrefix("@").removePrefix("s/").trim()

    private fun telegramPosts(html: String): List<String> {
        val out = mutableListOf<String>()
        val marker = "tgme_widget_message_text"
        var from = 0
        val tags = Regex("""(?is)</?div\b[^>]*>""")
        while (true) {
            val found = html.indexOf(marker, from, ignoreCase = true)
            if (found < 0) break
            val open = html.lastIndexOf("<div", found, ignoreCase = true)
            val end = html.indexOf('>', found)
            if (open < 0 || end < 0) { from = found + marker.length; continue }
            var depth = 1
            var cursor = end + 1
            var bodyEnd = -1
            for (tag in tags.findAll(html, cursor)) {
                if (tag.value.startsWith("</")) depth-- else depth++
                if (depth == 0) { bodyEnd = tag.range.first; cursor = tag.range.last + 1; break }
            }
            if (bodyEnd < 0) break
            val raw = html.substring(end + 1, bodyEnd)
            val decoded = android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_LEGACY)
                .toString().replace(Regex("""\s+"""), " ").trim()
            if (decoded.isNotBlank()) out.add(decoded)
            from = cursor
        }
        return out
    }

    fun price(channel: String, query: String): String = try {
        val name = channelName(channel)
        if (name.isBlank()) return "آدرس کانال قیمت در تنظیمات خالی است"
        val c = URL("https://t.me/s/$name").openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 12000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml")
        try {
            c.connect()
            val status = c.responseCode
            val html = (if (status in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) return "تلگرام برای کانال $name پاسخ HTTP $status داد"
            val posts = telegramPosts(html)
            if (posts.isEmpty()) return "از کانال $name پستی نخواندم؛ مطمئن شو کانال عمومی است"
            val key = normalize(query).lowercase()
            val found = posts.lastOrNull { normalize(it).lowercase().contains(key) } ?: posts.last()
            found.take(500)
        } finally { c.disconnect() }
    } catch (e: UnknownHostException) { "دامنه تلگرام پیدا نشد؛ اتصال یا محدودیت دسترسی به t.me را بررسی کن" }
      catch (e: SocketTimeoutException) { "تلگرام دیر پاسخ داد؛ کمی بعد دوباره امتحان کن" }
      catch (e: Exception) { "خطای خواندن کانال قیمت: " + (e.message?.take(120) ?: e.javaClass.simpleName) }
}
