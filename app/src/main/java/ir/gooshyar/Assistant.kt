package ir.gooshyar

import android.content.*
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import org.json.JSONArray
import java.io.File
import java.util.Date

private val numbers = mapOf(
    "یک" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "پنج" to 5, "شش" to 6, "شیش" to 6, "هفت" to 7,
    "هشت" to 8, "نه" to 9, "ده" to 10, "یازده" to 11, "دوازده" to 12, "سیزده" to 13, "چهارده" to 14,
    "پانزده" to 15, "شانزده" to 16, "هفده" to 17, "هجده" to 18, "نوزده" to 19,
    "بیست" to 20, "سی" to 30, "چهل" to 40, "پنجاه" to 50, "نیم" to 30, "ربع" to 15)

fun normalize(s: String): String = s.replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ')
    .map { c -> if (c.isDigit()) Character.digit(c, 10).digitToChar() else c }.joinToString("")
    .replace(Regex("[.,!?؟،؛:«»…]"), " ").replace(Regex("\\s+"), " ").trim()

fun numbersIn(text: String): List<Int> {
    val out = mutableListOf<Int>()
    var joined = false
    for (t in text.split(' ')) {
        val v = t.toIntOrNull() ?: numbers[t]
        if (v != null) {
            val last = out.lastOrNull()
            if (joined && last != null && last >= 20 && last % 10 == 0 && v < 10) out[out.lastIndex] = last + v
            else out.add(v)
        }
        joined = t == "و" && out.isNotEmpty()
    }
    return out
}

private data class Contact(val name: String, val number: String)

class Assistant(private val c: Context) {
    private var pending: ((String) -> String)? = null
    /** True when the last answer was a question, so the app should listen again. */
    val expecting get() = pending != null
    fun cancel() { pending = null }

    private fun ask(question: String, next: (String) -> String): String { pending = next; return question }

    private fun open(i: Intent, ok: String) = try { c.startActivity(i); ok }
        catch (e: Exception) { "برنامه‌ای برای این کار پیدا نشد" }

    fun handle(raw: String): String = try {
        val t = normalize(raw)
        val next = pending
        pending = null
        when {
            next == null -> command(t)
            t.split(' ').any { it in setOf("لغو", "بیخیال", "ولش", "منصرف") } -> "باشه، لغو شد"
            else -> next(t)
        }
    } catch (e: SecurityException) { "مجوز این کار داده نشده است" }
    catch (e: Exception) { "نتوانستم این کار را انجام بدهم" }

    private fun command(t: String): String {
        val w = t.split(' ')
        fun has(vararg k: String) = k.any { it in t }
        return when {
            has("یادداشت", "نت بردار", "بنویس که") -> note(t)
            has("پیام", "پیامک", "اس ام اس") -> if (has("بخون", "بخوان", "دارم", "جدید", "آخرین")) readSms() else sms(t)
            has("زنگ بزن", "تماس بگیر") -> call(t)
            "تایمر" in w -> timer(t)
            has("بیدارم", "آلارم", "زنگ ساعت") -> alarm(t)
            has("چراغ") -> torch(!has("خاموش"))
            has("ساعت چند", "ساعت چنده") -> format("'ساعت' H 'و' m 'دقیقه است'")
            has("چندمه", "چندم است", "تاریخ", "امروز چه روزی") -> format("'امروز' EEEE d MMMM y")
            has("باتری", "شارژ") -> "باتری ${c.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} درصد است"
            has("صدا رو زیاد", "صدا را زیاد", "صداشو زیاد", "بلندتر") -> volume(AudioManager.ADJUST_RAISE)
            has("صدا رو کم", "صدا را کم", "صداشو کم", "آروم تر") -> volume(AudioManager.ADJUST_LOWER)
            has("آهنگ بعدی", "بعدی رو پخش") -> media(KeyEvent.KEYCODE_MEDIA_NEXT, "رفتم بعدی")
            has("آهنگ قبلی") -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "رفتم قبلی")
            has("آهنگ رو قطع", "موزیک رو قطع", "متوقف کن", "نگه دار") -> media(KeyEvent.KEYCODE_MEDIA_PAUSE, "متوقف شد")
            has("آهنگ", "موزیک") && has("پخش", "بذار", "بزار") -> media(KeyEvent.KEYCODE_MEDIA_PLAY, "پخش می‌کنم")
            has("مسیر", "ببرم به", "آدرس") -> open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" +
                Uri.encode(w.filterNot { it in setOf("مسیر", "یابی", "مسیریابی", "آدرس", "رو", "به", "تا", "کن", "بده", "نشون", "منو", "ببرم") }.joinToString(" ")))), "نقشه را باز کردم")
            has("وای فای", "وایفای", "اینترنت") -> open(Intent(Settings.ACTION_WIFI_SETTINGS), "تنظیمات وای‌فای را باز کردم")
            has("بلوتوث") -> open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "تنظیمات بلوتوث را باز کردم")
            has("دوربین", "عکس بگیر") -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "دوربین باز شد")
            has("جستجو", "سرچ") -> open(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" +
                Uri.encode(w.filterNot { it in setOf("جستجو", "سرچ", "کن") }.joinToString(" ")))), "در حال جستجو")
            has("باز کن", "اجرا کن") -> app(w.filterNot { it in setOf("باز", "اجرا", "کن", "رو", "را", "برنامه", "لطفا") }.joinToString(" "))
            has("سلام") -> "سلام! چه کاری برایت انجام بدهم؟"
            has("ممنون", "مرسی") -> "خواهش می‌کنم"
            has("چه کار", "چیکار", "کمک") -> "می‌توانم تماس بگیرم، پیام بفرستم و بخوانم، یادداشت بردارم، آلارم و تایمر بگذارم، برنامه باز کنم، موسیقی و صدا را کنترل کنم و مسیر نشان بدهم"
            else -> "این را هنوز بلد نیستم. بگو چه کارهایی بلدی"
        }
    }

    private fun format(pattern: String) = SimpleDateFormat(pattern, ULocale("fa_IR@calendar=persian;numbers=latn")).format(Date())

    private fun timer(t: String): String {
        val n = numbersIn(t).firstOrNull() ?: return ask("چند دقیقه؟") { timer("تایمر $it") }
        val (unit, name) = when { "ساعت" in t -> 3600 to "ساعته"; "ثانیه" in t -> 1 to "ثانیه‌ای"; else -> 60 to "دقیقه‌ای" }
        return open(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, n * unit)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "تایمر $n $name گذاشتم")
    }

    private fun alarm(t: String): String {
        val n = numbersIn(t)
        var h = n.firstOrNull() ?: return ask("چه ساعتی؟") { alarm("آلارم $it") }
        if (listOf("عصر", "شب", "بعد از ظهر", "بعدازظهر").any { it in t } && h < 12) h += 12
        val m = n.getOrElse(1) { 0 }
        if (h > 23 || m > 59) return "ساعت را درست متوجه نشدم"
        return open(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m).putExtra(AlarmClock.EXTRA_SKIP_UI, true),
            "آلارم ساعت $h و $m دقیقه را گذاشتم")
    }

    private fun note(t: String): String {
        val file = File(c.filesDir, "notes.json")
        val notes = if (file.exists()) JSONArray(file.readText()) else JSONArray()
        if (listOf("بخون", "بخوان", "یادداشتهام", "یادداشت هام", "یادداشت ها").any { it in t }) {
            if (notes.length() == 0) return "یادداشتی نداری"
            return (notes.length() - 1 downTo maxOf(0, notes.length() - 5)).joinToString("\n") { notes.getString(it) }
        }
        if ("پاک" in t || "حذف" in t) {
            if (notes.length() == 0) return "یادداشتی نداری"
            return ask("آخرین یادداشت را پاک کنم؟") {
                if (yes(it)) { notes.remove(notes.length() - 1); file.writeText(notes.toString()); "پاک شد" } else "پاک نکردم"
            }
        }
        val body = t.replace(Regex("^.*?(یادداشت (کن|بردار)|نت بردار|بنویس که|یادداشت)( که)?"), "").trim()
        fun save(text: String): String { notes.put(text); file.writeText(notes.toString()); return "یادداشت کردم" }
        return if (body.isEmpty()) ask("چی یادداشت کنم؟") { save(it) } else save(body)
    }

    private fun yes(t: String) = t.split(' ').let { w ->
        w.none { it in setOf("نه", "نخیر", "نفرست", "نکن") } &&
        w.any { it in setOf("بله", "آره", "اره", "بفرست", "حتما", "باشه", "بزن", "بگیر", "کن") }
    }

    private fun contacts(): List<Contact> {
        val out = mutableListOf<Contact>()
        c.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) out.add(Contact(normalize(it.getString(0) ?: continue), it.getString(1) ?: continue))
        }
        return out.distinctBy { it.name }
    }

    /** Finds one person for the spoken name, asking when several match. */
    private fun person(name: String, then: (Contact) -> String): String {
        if (name.isBlank()) return ask("به چه کسی؟") { person(it, then) }
        val all = contacts()
        val exact = all.filter { it.name == name }
        val found = exact.ifEmpty { all.filter { " ${it.name} ".contains(" $name ") } }
        return when (found.size) {
            0 -> "«$name» در مخاطبین نیست"
            1 -> then(found[0])
            else -> ask("کدام؟ " + found.take(4).joinToString("، ") { it.name }) { person(it, then) }
        }
    }

    private fun call(t: String): String {
        val name = t.split(' ').filterNot { it in setOf("زنگ", "بزن", "تماس", "بگیر", "به", "با", "رو", "لطفا", "یه") }.joinToString(" ")
        return person(name) {
            c.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", it.number, null)))
            "در حال تماس با ${it.name}"
        }
    }

    private fun sms(t: String): String {
        var rest = t.split(' ').filterNot { it in setOf("پیام", "پیامک", "اس", "ام", "بده", "بفرست", "بزن", "به", "برای", "لطفا", "یه") }.joinToString(" ")
        var body = ""
        if (" که " in rest) { body = rest.substringAfter(" که "); rest = rest.substringBefore(" که ") }
        else contacts().map { it.name }.filter { rest.startsWith("$it ") }.maxByOrNull { it.length }
            ?.let { body = rest.removePrefix(it).trim(); rest = it }
        return person(rest) { who ->
            fun confirm(text: String) = ask("برای ${who.name} بنویسم: $text. بفرستم؟") {
                if (yes(it)) {
                    val sm = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java)
                        else @Suppress("DEPRECATION") SmsManager.getDefault()
                    sm.sendMultipartTextMessage(who.number, null, sm.divideMessage(text), null, null)
                    "پیام را فرستادم"
                } else "نفرستادم"
            }
            if (body.isBlank()) ask("متن پیام چیست؟") { confirm(it) } else confirm(body)
        }
    }

    private fun readSms(): String {
        val out = mutableListOf<String>()
        c.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body"), null, null, "date DESC")?.use {
            while (out.size < 3 && it.moveToNext()) {
                val from = it.getString(0) ?: "ناشناس"
                val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(from))
                val name = c.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)
                    ?.use { p -> if (p.moveToFirst()) p.getString(0) else null }
                out.add("از ${name ?: from}: ${it.getString(1).orEmpty().take(200)}")
            }
        }
        return if (out.isEmpty()) "پیامی نداری" else out.joinToString("\n")
    }

    private fun app(name: String): String {
        val known = mapOf("تلگرام" to "telegram", "واتساپ" to "whatsapp", "واتس اپ" to "whatsapp",
            "اینستاگرام" to "instagram", "اینستا" to "instagram", "یوتیوب" to "youtube", "کروم" to "chrome",
            "تنظیمات" to "settings", "گالری" to "gallery", "ماشین حساب" to "calculator", "تقویم" to "calendar")
        if (name.isBlank()) return ask("کدام برنامه؟") { app(it) }
        val key = known[name] ?: name
        val pm = c.packageManager
        val found = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).firstOrNull {
            normalize(it.loadLabel(pm).toString()).contains(name) || it.activityInfo.packageName.contains(key, true)
        } ?: return "برنامه‌ی $name را پیدا نکردم"
        val i = pm.getLaunchIntentForPackage(found.activityInfo.packageName) ?: return "نتوانستم بازش کنم"
        return open(i, "$name را باز کردم")
    }

    private fun volume(direction: Int): String {
        c.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        return "باشه"
    }

    private fun media(key: Int, ok: String): String {
        val am = c.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return ok
    }

    private fun torch(on: Boolean): String {
        val cm = c.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        cm.setTorchMode(id, on)
        return if (on) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد"
    }
}
