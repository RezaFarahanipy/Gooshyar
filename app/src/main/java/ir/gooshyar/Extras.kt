package ir.gooshyar

import android.content.Intent
import android.icu.text.SimpleDateFormat
import android.icu.util.Calendar
import android.icu.util.ULocale
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import org.json.JSONArray
import java.io.File
import java.util.Date
import java.util.Locale

private val big = mapOf("صد" to 100, "یکصد" to 100, "دویست" to 200, "سیصد" to 300, "چهارصد" to 400,
    "پانصد" to 500, "پونصد" to 500, "ششصد" to 600, "هفتصد" to 700, "هشتصد" to 800, "نهصد" to 900)

fun parseNumber(text: String): Long? {
    var total = 0L; var part = 0L; var seen = false
    for (w in text.split(' ')) {
        val n = w.toLongOrNull() ?: big[w]?.toLong() ?: numbersIn(w).firstOrNull()?.takeIf { w != "نیم" && w != "ربع" }?.toLong()
        when {
            n != null -> { part += n; seen = true }
            w == "هزار" -> { total += maxOf(part, 1) * 1000; part = 0; seen = true }
            w == "میلیون" -> { total += maxOf(part, 1) * 1_000_000; part = 0; seen = true }
        }
    }
    return if (seen) total + part else null
}

private val operators = listOf("به علاوه", "بعلاوه", "جمع", "منهای", "منها", "ضربدر", "ضرب در", "تقسیم بر")

fun calculate(t: String): String? {
    val op = operators.firstOrNull { " $it " in t } ?: return null
    val x = parseNumber(t.substringBefore(" $op ")) ?: return null
    val y = parseNumber(t.substringAfter(" $op ")) ?: return null
    val r = when (op) {
        "منهای", "منها" -> (x - y).toDouble()
        "ضربدر", "ضرب در" -> x.toDouble() * y
        "تقسیم بر" -> if (y == 0L) return "تقسیم بر صفر نمی‌شود" else x.toDouble() / y
        else -> (x + y).toDouble()
    }
    return "جواب می‌شود " + if (r == Math.floor(r)) r.toLong().toString() else "%.2f".format(Locale.US, r)
}

private val jokes = listOf(
    "به ساعت گفتم چرا عقب می‌مانی؟ گفت دارم به گذشته فکر می‌کنم",
    "گوشی به شارژر گفت بدون تو هیچ انرژی ندارم",
    "مداد به پاک‌کن گفت تو همیشه اشتباهات من را به رخم می‌کشی",
    "به تقویم گفتم چرا نگرانی؟ گفت روزهایم به شماره افتاده")

private fun date(calendar: String, pattern: String, days: Int) =
    SimpleDateFormat(pattern, ULocale("fa_IR@calendar=$calendar;numbers=latn"))
        .format(Date(System.currentTimeMillis() + days * 86_400_000L))

private fun daysToNowruz(): Int {
    val cal = Calendar.getInstance(ULocale("fa_IR@calendar=persian"))
    return cal.getActualMaximum(Calendar.DAY_OF_YEAR) - cal.get(Calendar.DAY_OF_YEAR) + 1
}

/** Returns null when the sentence is not one of these commands. */
fun Assistant.extra(t: String): String? {
    val w = t.split(' ')
    fun has(vararg k: String) = k.any { it in t }
    fun without(vararg k: String) = w.filterNot { it in k || it in setOf("رو", "را", "کن", "تو", "توی", "در", "لطفا") }.joinToString(" ")
    fun view(url: String, ok: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse(url)), ok)
    fun share(pkg: String, text: String) = open(Intent(Intent.ACTION_SEND).setType("text/plain")
        .setPackage(pkg).putExtra(Intent.EXTRA_TEXT, text), "متن آماده است، مخاطب را انتخاب کن")
    if (has("یادداشت", "نت بردار")) return null
    if (has("تلگرام") && has("بنویس", "پیام", "بفرست")) return share("org.telegram.messenger", without("تلگرام", "بنویس", "پیام", "بفرست"))
    if (has("واتساپ", "واتس اپ") && has("بنویس", "پیام", "بفرست")) return share("com.whatsapp", without("واتساپ", "واتس", "اپ", "بنویس", "پیام", "بفرست"))
    if (has("پیام", "اس ام اس")) return null
    if (has("لیست خرید")) return shopping(t)
    if (has("یادم بنداز", "یادم بیار", "یادآوری")) {
        // "in ten minutes" is a timer; "tomorrow at ten" belongs in the calendar
        val relative = "دیگه" in w || "بعد" in w || !Regex("ساعت \\S+").containsMatchIn(t)
        val seconds = durationSeconds(t)
        if (relative && seconds != null && has("دقیقه", "ساعت", "ربع")) return open(Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_MESSAGE, t)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "یادآوری برای ${sayDuration(seconds)} دیگر گذاشتم")
        val event = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, t)
        clockTime(t.substringAfter("ساعت ", ""))?.let { (h, m) ->
            val at = Calendar.getInstance()
            at.add(Calendar.DAY_OF_YEAR, when { has("پس فردا") -> 2; has("فردا") -> 1; else -> 0 })
            at.set(Calendar.HOUR_OF_DAY, h); at.set(Calendar.MINUTE, m); at.set(Calendar.SECOND, 0)
            event.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.timeInMillis)
        }
        return open(event, "یادآوری را در تقویم آماده کردم. ذخیره‌اش کن")
    }
    if (has("قرار ", "جلسه", "رویداد")) return open(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, t), "رویداد را در تقویم آماده کردم")
    calculate(t)?.let { return it }
    val day = when { has("پس فردا") -> 2; has("فردا") -> 1; has("دیروز") -> -1; else -> 0 }
    val label = when (day) { 2 -> "پس فردا"; 1 -> "فردا"; -1 -> "دیروز"; else -> "امروز" }
    return when {
        has("میلادی") -> "$label ${date("gregorian", "EEEE d MMMM y", day)} میلادی است"
        has("قمری") -> "$label ${date("islamic-umalqura", "d MMMM y", day)} قمری است"
        has("چندمه", "چندم", "تاریخ", "چند شنبه", "چندشنبه", "چه روزی") -> "$label ${date("persian", "EEEE d MMMM y", day)} است"
        has("عید", "نوروز") -> "${daysToNowruz()} روز تا نوروز مانده است"
        has("شیر یا خط") -> listOf("شیر آمد", "خط آمد").random()
        has("تاس") -> "تاس ${(1..6).random()} آمد"
        has("عدد تصادفی", "یه عدد بگو", "یک عدد بگو") -> "عدد ${(1..100).random()}"
        has("جوک", "لطیفه", "بخندون") -> jokes.random()
        has("یوتیوب") && has("جستجو", "سرچ", "پخش", "بیار") -> view("https://www.youtube.com/results?search_query=" +
            Uri.encode(without("یوتیوب", "جستجو", "سرچ", "پخش", "بیار")), "در یوتیوب جستجو کردم")
        has("ایمیل") -> open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), "ایمیل را باز کردم")
        has("مخاطب جدید", "مخاطب اضافه") -> open(Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI), "فرم مخاطب جدید را باز کردم")
        has("آلارم ها", "آلارم هام") -> open(Intent(AlarmClock.ACTION_SHOW_ALARMS), "آلارم‌ها را باز کردم")
        has("ویبره") -> { audio().ringerMode = AudioManager.RINGER_MODE_VIBRATE; "گوشی روی ویبره رفت" }
        has("روشنایی", "نور صفحه") -> open(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS), "تنظیمات صفحه را باز کردم")
        has("هواپیما") -> open(Intent(android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS), "تنظیمات حالت پرواز را باز کردم")
        has("فیلم بگیر", "ضبط فیلم") -> open(Intent(android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA), "دوربین فیلم‌برداری باز شد")
        has("قیمت دلار", "قیمت طلا", "اخبار") -> view("https://www.google.com/search?q=" + Uri.encode(t), "در اینترنت جستجو کردم")
        else -> null
    }
}

private fun Assistant.shopping(t: String): String {
    val file = File(context.filesDir, "shopping.json")
    val list = if (file.exists()) JSONArray(file.readText()) else JSONArray()
    if ("پاک" in t || "خالی" in t) return ask("لیست خرید را پاک کنم؟") {
        if (yes(it)) { file.delete(); "لیست خرید خالی شد" } else "پاک نکردم"
    }
    val item = t.replace(Regex("به لیست خرید|لیست خرید|اضافه کن|بنویس|بخون|بخوان| رو | را "), " ").trim()
    if ("بخون" in t || "بخوان" in t || "چی" in t.split(' ') || item.isEmpty())
        return if (list.length() == 0) "لیست خرید خالی است"
        else "لیست خرید: " + (0 until list.length()).joinToString("، ") { list.getString(it) }
    list.put(item); file.writeText(list.toString())
    return "$item به لیست خرید اضافه شد"
}
