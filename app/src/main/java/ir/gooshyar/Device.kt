package ir.gooshyar

import android.content.ComponentName
import android.content.Intent
import android.icu.text.SimpleDateFormat
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.net.Uri
import android.provider.Settings
import java.util.Date

/* Phone controls and world time. They need no model, so they always behave the same way. */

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


/**
 * Device agent entry point. The model supplies a typed device operation; this function
 * uses Android APIs or the appropriate system panel and never routes through Assistant.command().
 */
internal fun Assistant.executeDeviceAgent(command: String): String {
    val t = normalize(command)
    require(t.isNotBlank()) { "فرمان دستگاه خالی است" }
    fun has(vararg words: String) = words.any { it in t }
    val off = has("خاموش", "قطع", "غیرفعال")
    val on = has("روشن", "وصل", "فعال")
    return when {
        has("وای فای", "وایفای", "wifi", "اینترنت", "داده همراه", "دیتا") -> {
            val intent = if (android.os.Build.VERSION.SDK_INT >= 29)
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_WIFI_SETTINGS)
            open(intent, "پنل اینترنت گوشی را باز کردم؛ تغییر اتصال را از همان‌جا انجام بده")
        }
        has("بلوتوث") -> {
            val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter
                ?: return "این گوشی بلوتوث ندارد"
            if (on && !adapter.isEnabled) {
                if (android.os.Build.VERSION.SDK_INT >= 31) need(android.Manifest.permission.BLUETOOTH_CONNECT)
                open(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), "درخواست روشن کردن بلوتوث را نمایش دادم")
            } else if (off && adapter.isEnabled) {
                open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "تنظیمات بلوتوث را باز کردم؛ خاموش کردن را از آن‌جا انجام بده")
            } else if (adapter.isEnabled) "بلوتوث از قبل روشن است" else "بلوتوث از قبل خاموش است"
        }
        has("چراغ قوه", "چراغ‌قوه", "فلش") -> {
            val manager = context.getSystemService(android.hardware.camera2.CameraManager::class.java)
            val camera = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "این گوشی چراغ‌قوه ندارد"
            manager.setTorchMode(camera, !off)
            if (off) "چراغ‌قوه خاموش شد" else "چراغ‌قوه روشن شد"
        }
        has("روشنایی", "نور صفحه") -> {
            if (!android.provider.Settings.System.canWrite(context)) {
                open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${context.packageName}")),
                    "برای تغییر روشنایی، مجوز تنظیمات را فعال کن و دوباره درخواست بده")
            } else {
                val resolver = context.contentResolver
                val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                val percent = Regex("(\\d{1,3})\\s*(درصد|٪|%)").find(t)?.groupValues?.get(1)?.toIntOrNull()
                val value = when {
                    percent != null -> percent.coerceIn(1, 100) * 255 / 100
                    has("حداکثر", "کامل") -> 255
                    has("کم", "پایین") -> current - 60
                    else -> current + 60
                }.coerceIn(1, 255)
                Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value)
                "روشنایی صفحه روی ${value * 100 / 255} درصد تنظیم شد"
            }
        }
        has("صدا", "ولوم", "حجم") -> {
            val direction = when {
                off || has("کم", "پایین", "آروم") -> android.media.AudioManager.ADJUST_LOWER
                on || has("زیاد", "بالا", "بلند") -> android.media.AudioManager.ADJUST_RAISE
                else -> android.media.AudioManager.ADJUST_SAME
            }
            context.getSystemService(android.media.AudioManager::class.java)
                .adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direction, android.media.AudioManager.FLAG_SHOW_UI)
            "تنظیم صدا انجام شد"
        }
        has("هات اسپات", "هات‌اسپات", "نقطه اتصال", "اشتراک اینترنت") ->
            open(Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings")),
                "تنظیمات هات‌اسپات را باز کردم؛ روشن کردن را از آن‌جا انجام بده")
        has("حالت پرواز", "هواپیما") ->
            open(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), "تنظیمات حالت پرواز را باز کردم")
        else -> error("این عملیات دستگاه هنوز پشتیبانی نمی‌شود: $command")
    }
}
