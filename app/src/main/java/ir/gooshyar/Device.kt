package ir.gooshyar

import android.content.ComponentName
import android.content.Intent
import android.icu.text.SimpleDateFormat
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.net.Uri
import android.provider.Settings
import java.util.Date

/* Low-level device helpers. They are called by the typed device agent, never as a parallel command router. */

private val zones = mapOf("لندن" to "Europe/London", "پاریس" to "Europe/Paris", "برلین" to "Europe/Berlin",
    "مسکو" to "Europe/Moscow", "استانبول" to "Europe/Istanbul", "دبی" to "Asia/Dubai", "مسقط" to "Asia/Muscat",
    "بغداد" to "Asia/Baghdad", "کابل" to "Asia/Kabul", "دهلی" to "Asia/Kolkata", "پکن" to "Asia/Shanghai",
    "شانگهای" to "Asia/Shanghai", "چین" to "Asia/Shanghai", "توکیو" to "Asia/Tokyo", "ژاپن" to "Asia/Tokyo",
    "سئول" to "Asia/Seoul", "سیدنی" to "Australia/Sydney", "نیویورک" to "America/New_York",
    "تورنتو" to "America/Toronto", "لس آنجلس" to "America/Los_Angeles", "تهران" to "Asia/Tehran")

private val devicePattern = Regex("بلوتوث|وای ?فای|اسپات|هاتس|هواپیما|روشنایی|نور صفحه|اسکرین|از صفحه|عکس صفحه|ساعت.*(وقت|در |تو )")

fun isDevice(t: String) = devicePattern.containsMatchIn(t) && "پیام" !in t && "یادداشت" !in t

fun Assistant.device(t: String): String? {
    if (!isDevice(t)) return null
    fun has(vararg k: String) = k.any { it in t }
    fun settings(action: String, ok: String) = open(Intent(action), ok)
    return when {
        has("ساعت") -> zones.entries.firstOrNull { it.key in t }?.let { (city, zone) ->
            val format = SimpleDateFormat("H 'و' m 'دقیقه'", ULocale("fa_IR@numbers=latn"))
            format.timeZone = TimeZone.getTimeZone(zone)
            "الان به وقت $city ساعت ${format.format(Date())} است"
        }
        has("اسپات", "هاتس") -> open(Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings")),
            "صفحه‌ی هات‌اسپات را باز کردم. روشن کردنش با خودت است")
        has("هواپیما") -> settings(Settings.ACTION_AIRPLANE_MODE_SETTINGS, "اندروید اجازه نمی‌دهد خودم تغییرش بدهم. کلید حالت پرواز را بزن")
        has("روشنایی", "نور صفحه") -> brightness(t)
        has("اسکرین", "از صفحه", "عکس صفحه") -> "عکس گرفتن از صفحه از من بر نمی‌آید. دکمه‌ی خاموش و کم کردن صدا را با هم بزن"
        else -> null
    }
}

private fun Assistant.brightness(t: String): String {
    if (!Settings.System.canWrite(context)) return open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
        Uri.parse("package:${context.packageName}")), "یک بار اجازه‌ی تغییر تنظیمات را بده و دوباره بگو")
    val resolver = context.contentResolver
    val now = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    val value = when {
        "حداکثر" in t || "کامل" in t || "آخر" in t -> 255
        "کم" in t || "پایین" in t -> now - 60
        else -> now + 60
    }.coerceIn(10, 255)
    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value)
    return "روشنایی صفحه را روی ${value * 100 / 255} درصد گذاشتم"
}

