package ir.gooshyar

import android.content.*
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.MediaStore

private val numbers = mapOf(
    "یک" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "پنج" to 5, "شش" to 6, "شیش" to 6, "هفت" to 7,
    "هشت" to 8, "نه" to 9, "ده" to 10, "یازده" to 11, "دوازده" to 12, "سیزده" to 13, "چهارده" to 14,
    "پانزده" to 15, "شانزده" to 16, "هفده" to 17, "هجده" to 18, "نوزده" to 19,
    "بیست" to 20, "سی" to 30, "چهل" to 40, "پنجاه" to 50, "نیم" to 30, "ربع" to 15)

fun normalize(s: String): String = s.replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ')
    .map { c -> if (c.isDigit()) Character.digit(c, 10).digitToChar() else c }.joinToString("")
    .replace(Regex("[.,!?؟،؛:«»…]"), " ").replace(Regex("\\s+"), " ").trim()

/** "بیست و پنج دقیقه" -> [25], "هفت و نیم" -> [7, 30] */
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

fun runCommand(c: Context, raw: String): String {
    val t = normalize(raw)
    val words = t.split(' ')
    fun open(i: Intent, ok: String) = try { c.startActivity(i); ok }
        catch (e: Exception) { "برنامه‌ای برای این کار پیدا نشد" }
    return when {
        "چراغ" in t -> torch(c, "خاموش" !in t)
        "تایمر" in words -> {
            val n = numbersIn(t).firstOrNull() ?: return "چند دقیقه؟"
            val seconds = n * when { "ساعت" in t -> 3600; "ثانیه" in t -> 1; else -> 60 }
            open(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "تایمر $n ${when (seconds / n) { 3600 -> "ساعته"; 1 -> "ثانیه‌ای"; else -> "دقیقه‌ای" }} گذاشتم")
        }
        "بیدارم" in t || "آلارم" in t || "زنگ ساعت" in t -> {
            val n = numbersIn(t)
            var h = n.firstOrNull() ?: return "چه ساعتی؟"
            if (("عصر" in words || "شب" in words || "بعدازظهر" in words) && h < 12) h += 12
            val m = n.getOrElse(1) { 0 }
            if (h > 23 || m > 59) return "ساعت را درست متوجه نشدم"
            open(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h)
                .putExtra(AlarmClock.EXTRA_MINUTES, m).putExtra(AlarmClock.EXTRA_SKIP_UI, true),
                if (m == 0) "آلارم ساعت $h را گذاشتم" else "آلارم ساعت $h و $m دقیقه را گذاشتم")
        }
        "زنگ بزن" in t || "تماس بگیر" in t -> call(c, words.filterNot {
            it in setOf("زنگ", "بزن", "تماس", "بگیر", "به", "با", "رو", "لطفا")
        }.joinToString(" "))
        "دوربین" in t -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "دوربین باز شد")
        t.startsWith("جستجو کن") || t.startsWith("سرچ کن") -> open(Intent(Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=" + Uri.encode(words.drop(2).joinToString(" ")))), "در حال جستجو")
        else -> "این فرمان را هنوز بلد نیستم"
    }
}

private fun torch(c: Context, on: Boolean): String = try {
    val cm = c.getSystemService(CameraManager::class.java)
    val id = cm.cameraIdList.first {
        cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    }
    cm.setTorchMode(id, on)
    if (on) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد"
} catch (e: Exception) { "چراغ قوه در دسترس نیست" }

private fun call(c: Context, name: String): String {
    if (name.isBlank()) return "به چه کسی زنگ بزنم؟"
    return try {
        val found = mutableListOf<Pair<String, String>>()
        c.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) {
                val n = normalize(it.getString(0) ?: continue)
                if (" $n ".contains(" $name ")) found.add(n to (it.getString(1) ?: continue))
            }
        }
        val best = found.firstOrNull { it.first == name } ?: found.firstOrNull() ?: return "«$name» در مخاطبین نیست"
        c.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", best.second, null)))
        "شماره‌ی ${best.first} آماده‌ی تماس است"
    } catch (e: SecurityException) { "مجوز مخاطبین داده نشده است" }
}
