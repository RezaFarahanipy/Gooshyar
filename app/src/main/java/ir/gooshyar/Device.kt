package ir.gooshyar

import android.icu.text.SimpleDateFormat
import android.icu.util.TimeZone
import android.icu.util.ULocale
import java.util.Date

/** Typed device sub-agent helpers. No free-text command parser lives in this file. */
private val timeZones = mapOf(
    "لندن" to "Europe/London", "پاریس" to "Europe/Paris", "برلین" to "Europe/Berlin",
    "مسکو" to "Europe/Moscow", "استانبول" to "Europe/Istanbul", "دبی" to "Asia/Dubai",
    "مسقط" to "Asia/Muscat", "بغداد" to "Asia/Baghdad", "کابل" to "Asia/Kabul",
    "دهلی" to "Asia/Kolkata", "پکن" to "Asia/Shanghai", "شانگهای" to "Asia/Shanghai",
    "چین" to "Asia/Shanghai", "توکیو" to "Asia/Tokyo", "ژاپن" to "Asia/Tokyo",
    "سئول" to "Asia/Seoul", "سیدنی" to "Australia/Sydney", "نیویورک" to "America/New_York",
    "تورنتو" to "America/Toronto", "لس آنجلس" to "America/Los_Angeles", "تهران" to "Asia/Tehran"
)

internal fun Assistant.worldTimeAgent(city: String): String {
    val zone = timeZones[city.trim()] ?: return "منطقه زمانی «$city» را نمی‌شناسم"
    val format = SimpleDateFormat("H 'و' m 'دقیقه'", ULocale("fa_IR@numbers=latn"))
    format.timeZone = TimeZone.getTimeZone(zone)
    return "الان به وقت $city ساعت ${format.format(Date())} است"
}
