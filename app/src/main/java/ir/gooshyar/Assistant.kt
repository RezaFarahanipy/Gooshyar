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

internal data class Contact(
    val name: String,
    val number: String,
    val contactId: Long = -1L,
    val phoneType: Int = 0,
    val phoneLabel: String = "",
    val organization: String = "",
    val department: String = "",
    val title: String = ""
)

class Assistant(private val c: Context) {
    internal val context get() = c
    var name = "رضا"
    var casual = true
    var city = "تهران"
    internal val prefs get() = c.getSharedPreferences("gooshyar", 0)

    private fun navigate(place: String, app: String): String {
        val target = if (place in setOf("خانه", "خونه", "منزل")) prefs.getString("home", null)
            ?: return "آدرس خانه را نمی‌دانم. بگو: آدرس خانه من فلان است" else place
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(target)))
        val pkg = when { "بلد" in app || "balad" in app -> "ir.balad"
            else -> "org.rajman.neshan.traffic.tehran.navigator" }
        return try { c.startActivity(Intent(i).setPackage(pkg)); "مسیر $place را باز کردم" }
        catch (e: Exception) { open(i, "مسیر $place را باز کردم") }
    }

    fun greeting(): String {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val time = when (hour) { in 5..11 -> "صبح بخیر"; in 12..16 -> "ظهر بخیر"; in 17..20 -> "عصر بخیر"; else -> "شب بخیر" }
        return if (casual) "سلام $name جان، $time! خوبی؟ چه خبر؟" else "سلام جناب $name، $time. در خدمتم."
    }

    private var pending: ((String) -> String)? = null
    /** True when the last answer was a question, so the app should listen again. */
    val expecting get() = pending != null
    fun cancel() { pending = null }

    internal fun ask(question: String, next: (String) -> String): String { pending = next; return question }

    internal fun yes(answer: String): Boolean = normalize(answer).split(' ').any {
        it in setOf("بله", "آره", "اره", "حتما", "حتماً", "باشه", "بکن", "بزن", "اوکی", "yes")
    }

    internal fun open(i: Intent, ok: String) = try { c.startActivity(i); ok }
        catch (e: Exception) { "برنامه‌ای برای این کار پیدا نشد" }

    /** Answers only an outstanding agent question. It never routes a new command. */
    fun answerPending(raw: String): String {
        val before = pending ?: return "در حال حاضر پرسش بازی وجود ندارد"
        val answer = normalize(raw)
        pending = null
        return try {
            if (answer.split(' ').any { it in setOf("لغو", "بیخیال", "ولش", "منصرف", "صبر") }) "باشه، لغو شد"
            else before(answer)
        } catch (e: NeedsPermission) {
            pending = before
            needed = e.permissions
            retry = { answerPending(raw) }
            ""
        } catch (e: SecurityException) {
            "مجوز لازم برای این کار داده نشده است"
        } catch (e: Exception) {
            "ادامه عملیات ناموفق بود: ${e.message ?: "خطای نامشخص"}"
        }
    }

    private fun bluetooth(on: Boolean): String {
        val adapter = c.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter
            ?: return "این گوشی بلوتوث ندارد"
        if (on && Build.VERSION.SDK_INT >= 31) need(android.Manifest.permission.BLUETOOTH_CONNECT)
        if (adapter.isEnabled == on) return if (on) "بلوتوث روشن است" else "بلوتوث خاموش است"
        // Android only lets an app ask to switch it on; switching off is left to the user.
        return if (on) open(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), "برای روشن شدن، اجازه را تایید کن")
        else open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "خاموش کردن را اندروید به من اجازه نمی‌دهد. کلیدش را بزن")
    }

    internal fun timer(t: String): String {
        val seconds = durationSeconds(t) ?: return ask("چند دقیقه؟") { timer("تایمر $it") }
        return open(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "تایمر ${sayDuration(seconds)} گذاشتم")
    }

    internal fun alarm(t: String): String {
        val (h, m) = clockTime(t) ?: return ask("چه ساعتی؟") { alarm("آلارم $it") }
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

    /** Set when the last action stopped for a permission; [retry] runs it again. */
    var needed: Array<out String>? = null
    var retry: (() -> String)? = null

    internal fun need(vararg permissions: String) {
        val missing = permissions.filter { c.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) throw NeedsPermission(*missing.toTypedArray())
    }

    /** A spoken name that matched nobody; the screen then opens the contact picker. */
    var pickFor: String? = null

    fun learn(spoken: String, uri: Uri): String = c.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
        if (!it.moveToFirst()) null else {
            val who = cleanName(it.getString(0).orEmpty())
            prefs.edit().putString("alias_$spoken", "$who|${it.getString(1)}").apply()
            "از این به بعد «$spoken» یعنی $who. دوباره بگو تا انجامش بدهم"
        }
    } ?: "مخاطبی انتخاب نشد"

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

    internal fun navigateAgent(destination: String, appName: String): String = navigate(destination, appName)

    internal fun saveNoteAgent(text: String): String = note("یادداشت $text")

    internal fun callLastContact(): String {
        need(android.Manifest.permission.READ_CALL_LOG)
        val uri = android.provider.CallLog.Calls.CONTENT_URI
        val projection = arrayOf(android.provider.CallLog.Calls.NUMBER, android.provider.CallLog.Calls.CACHED_NAME)
        var number = ""
        var contact = ""
        c.contentResolver.query(uri, projection,
            "${android.provider.CallLog.Calls.TYPE} = ?",
            arrayOf(android.provider.CallLog.Calls.OUTGOING_TYPE.toString()),
            android.provider.CallLog.Calls.DATE + " DESC")?.use { cursor ->
            if (cursor.moveToFirst()) {
                number = cursor.getString(0).orEmpty()
                contact = cursor.getString(1).orEmpty()
            }
        }
        if (number.isBlank()) return "تماس خروجی قبلی در گزارش تماس‌ها پیدا نشد"
        val label = contact.ifBlank { number }
        return ask("آخرین تماس خروجی با $label بوده. تماس بگیرم؟") { answer ->
            if (!yes(answer)) "تماس نگرفتم"
            else {
                need(android.Manifest.permission.CALL_PHONE)
                c.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)))
                "در حال تماس با $label"
            }
        }
    }

    internal fun executeDeviceAction(targetRaw: String, stateRaw: String, parameters: org.json.JSONObject): String {
        val target = normalize(targetRaw).lowercase()
        val state = normalize(stateRaw).lowercase()
        val on = when {
            state in setOf("on", "enable", "enabled", "روشن", "فعال") -> true
            state in setOf("off", "disable", "disabled", "خاموش", "غیرفعال") -> false
            "خاموش" in target -> false
            else -> true
        }
        return when {
            listOf("wifi", "wi-fi", "وای فای", "وایفای", "اینترنت", "داده همراه", "دیتا", "mobile data", "mobile_data", "hotspot", "هات اسپات", "هات‌اسپات", "اسپات").any { it in target } -> {
                val panel = if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS
                open(Intent(panel),
                    "پنل اینترنت باز شد. اندروید اجازه تغییر مستقیم این اتصال را به برنامه نمی‌دهد؛ وضعیت را از همین پنل تغییر بده")
            }
            "world_time" == target || "ساعت جهانی" in target -> worldTimeAgent(parameters.optString("city"))
            "بلوتوث" in target || "bluetooth" in target -> bluetooth(on)
            "چراغ" in target || "torch" in target || "flashlight" in target -> runCatching { torch(on) }
                .getOrElse { "کنترل چراغ‌قوه ناموفق بود: ${it.message ?: "خطای دوربین"}" }
            "هواپیما" in target || "airplane" in target ->
                open(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), "تنظیمات حالت پرواز باز شد؛ تغییر آن در اختیار خودت است")
            "روشنایی" in target || "brightness" in target || "نور صفحه" in target -> {
                if (!Settings.System.canWrite(c)) {
                    open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${c.packageName}")),
                        "برای تغییر روشنایی، مجوز تنظیمات را فعال کن و دوباره درخواست بده")
                } else {
                    val resolver = c.contentResolver
                    val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                    val requested = state.toIntOrNull()?.takeIf { it in 1..100 }
                        ?: parameters.optInt("percent", parameters.optInt("level", -1)).takeIf { it in 1..100 }
                    val value = when {
                        requested != null -> requested * 255 / 100
                        !on -> current - 60
                        "حداکثر" in target || "کامل" in target -> 255
                        else -> current + 60
                    }.coerceIn(10, 255)
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value)
                    "روشنایی صفحه روی ${value * 100 / 255} درصد تنظیم شد"
                }
            }
            "صدا" in target || "volume" in target -> {
                val direction = if (!on || "کم" in target || "پایین" in target) AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE
                volume(direction)
            }
            "موسیقی" in target || "آهنگ" in target || "media" in target -> when {
                "توقف" in target || !on -> media(KeyEvent.KEYCODE_MEDIA_PAUSE, "پخش متوقف شد")
                "بعدی" in target -> media(KeyEvent.KEYCODE_MEDIA_NEXT, "آهنگ بعدی")
                "قبلی" in target -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "آهنگ قبلی")
                else -> media(KeyEvent.KEYCODE_MEDIA_PLAY, "پخش را اجرا کردم")
            }
            target == "open_app" || "برنامه" in target || "اپلیکیشن" in target ->
                openInstalledApp(parameters.optString("app", parameters.optString("name")))
            "camera" == target || "دوربین" in target ->
                open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "دوربین باز شد")
            "vibrate" == target || "ویبره" in target || "لرزش" in target -> {
                c.getSystemService(AudioManager::class.java).ringerMode = if (on) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
                if (on) "گوشی روی ویبره رفت" else "حالت ویبره خاموش شد"
            }
            "location" == target || "مکان" in target || "gps" in target ->
                open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), "تنظیمات موقعیت مکانی باز شد")
            "nfc" == target ->
                open(Intent(Settings.ACTION_NFC_SETTINGS), "تنظیمات NFC باز شد")
            "do_not_disturb" == target || "مزاحم نشو" in target ->
                open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), "تنظیمات مزاحم نشو باز شد")
            "screenshot" == target || "اسکرین شات" in target ->
                "برای عکس از صفحه، دکمه پاور و کم‌کردن صدا را هم‌زمان فشار بده؛ اندروید گرفتن مستقیم اسکرین‌شات را به این برنامه نمی‌دهد"
            "تنظیمات" in target || "settings" in target -> open(Intent(Settings.ACTION_SETTINGS), "تنظیمات گوشی باز شد")
            "صفحه اصلی" in target || "home" in target -> open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "به صفحه اصلی برگشتم")
            else -> "این کنترل گوشی را نمی‌شناسم: $targetRaw"
        }
    }

    private fun openInstalledApp(rawName: String): String {
        val name = rawName.trim()
        if (name.isBlank()) return "نام برنامه مشخص نیست"
        val aliases = mapOf(
            "تلگرام" to "telegram", "تلگرام ایکس" to "challegram", "واتساپ" to "whatsapp",
            "واتس اپ" to "whatsapp", "روبیکا" to "resaneh1", "بله" to "ir.nasim",
            "نشان" to "neshan", "بلد" to "balad", "اینستاگرام" to "instagram",
            "یوتیوب" to "youtube", "کروم" to "chrome", "تنظیمات" to "settings",
            "گالری" to "gallery", "ماشین حساب" to "calculator", "تقویم" to "calendar"
        )
        val key = aliases[name] ?: name
        val pm = c.packageManager
        val activity = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .firstOrNull {
                normalize(it.loadLabel(pm).toString()).contains(normalize(name)) ||
                    it.activityInfo.packageName.contains(key, true) ||
                    (key == "telegram" && it.activityInfo.packageName.contains("challegram"))
            } ?: return "برنامه «$name» روی گوشی پیدا نشد"
        val launch = pm.getLaunchIntentForPackage(activity.activityInfo.packageName) ?: return "نتوانستم برنامه را باز کنم"
        return open(launch, "برنامه $name باز شد")
    }

    private fun torch(on: Boolean): String {
        val cm = c.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        cm.setTorchMode(id, on)
        return if (on) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد"
    }
}
