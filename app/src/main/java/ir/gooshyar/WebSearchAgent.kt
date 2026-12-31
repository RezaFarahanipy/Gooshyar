package ir.gooshyar

import android.text.Html
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object WebSearchAgent {
    fun openSearch(context: android.content.Context, query: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8")))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun summary(query: String): String = runCatching {
        require(query.isNotBlank()) { "موضوع جست‌وجو مشخص نیست" }
        val encoded = URLEncoder.encode(query, "UTF-8")
        val connection = URL("https://www.google.com/search?q=$encoded&hl=fa").openConnection() as HttpURLConnection
        connection.connectTimeout = 10000
        connection.readTimeout = 12000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
        connection.setRequestProperty("Accept-Language", "fa,en-US;q=0.8")
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("جست‌وجو پاسخ HTTP $status داد")
            val html = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val candidates = Regex("""(?is)<div[^>]+class=['"][^'"]*(?:BNeawe|VwiC3b|MjjYud)[^'"]*['"][^>]*>(.*?)</div>""")
                .findAll(html).map { clean(it.groupValues[1]) }
                .filter { it.length > 45 && !it.contains("صفحه اصلی") }
                .distinct().take(4).toList()
            if (candidates.isEmpty()) "نتیجه قابل‌خواندنی از گوگل دریافت نکردم. می‌توانم صفحه جست‌وجو را باز کنم."
            else "خلاصه نتایج جست‌وجوی «$query»: " + candidates.joinToString(" ") { it.take(420) }
        } finally { connection.disconnect() }
    }.getOrElse { "نتوانستم خلاصه جست‌وجو را بخوانم: ${it.message ?: "خطای نامشخص"}" }

    private fun clean(raw: String): String = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY)
        .toString().replace(Regex("\\s+"), " ").trim()
}
