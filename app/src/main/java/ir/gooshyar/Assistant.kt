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

internal data class AssistantLookup(val kind: String, val query: String, val day: Int = 0)

class Assistant(private val c: Context) {
    internal val context get() = c
    internal fun audio() = c.getSystemService(AudioManager::class.java)
    var name = "رضا"
    var casual = true
    /** True when the last sentence matched no rule, so the local model may answer it. */
    var unknown = false
    /** City and day (0 today) when the last sentence asked for the weather. */
    var weather: Pair<String, Int>? = null
    var city = "تهران"
    internal val prefs get() = c.getSharedPreferences("gooshyar", 0)

    /** Short sentences that are unambiguous enough to run without asking the model. */
    fun quick(raw: String) = parseCommand(normalize(raw)) != null || isDevice(normalize(raw)) || isPlanner(normalize(raw)) ||
        c.getSharedPreferences("macros", 0).contains(normalize(raw)) || Regex("(ساعت چند(ه| است)?|امروز چندم(ه| است)?|چراغ( ?قوه)?(و| رو| را)? (روشن|خاموش)( کن)?|" +
        "صبح بخیر|سلام|تایمر .*(دقیقه|ثانیه|ساعت|ربع).*)").matches(normalize(raw))

    /** The one list of things the model can ask for. A new ability is one line here and one in Brain. */
    fun act(line: String, said: String): String {
        unknown = false; weather = null; priceQuery = null; webQuery = null; sequenceLookups.clear(); intro = ""; fromModel = true
        if (line.substringBefore('|').trim().equals("plan", true)) {
            return runSequence(line.substringAfter('|').split(';').map { it.trim() }.filter { it.isNotEmpty() }).also { lastReply = it }
        }

        // Structured model plans are authoritative. Never re-parse the original utterance
        // here: doing so lets the legacy keyword router override the model's selected agent.
        unknown = false; weather = null; intro = ""; fromModel = true

        val p = line.split('|').map { normalize(it) }
        val a = p.getOrElse(1) { "" }; val b = p.getOrElse(2) { "" }
        // the app the user named wins over the model's guess
        var kind = line.substringBefore('|').trim().lowercase()
        if (kind in setOf("sms", "telegram", "whatsapp", "rubika", "bale")) kind = normalize(said).let { t -> when {
            "تلگرام" in t -> "telegram"
            "واتساپ" in t || "واتس اپ" in t -> "whatsapp"
            "روبیکا" in t -> "rubika"
            Regex("(تو|توی|در) بله").containsMatchIn(t) -> "bale"
            else -> "sms"
        } }
        val own = parseCommand(normalize(said))
        val result = try {
            if (own != null) run(own, normalize(said)) else when (kind) {
                "call" -> call(a)
                "sms" -> sms("$a که $b")
                "read_sms" -> readSms()
                "telegram" -> chatWith("telegram", a, b)
                "whatsapp" -> chatWith("whatsapp", a, b)
                "rubika" -> shareTo("ir.resaneh1.iptv", "روبیکا", a, b)
                "bale" -> shareTo("ir.nasim", "بله", a, b)
                "time" -> device("ساعت به وقت $a") ?: "ساعت این شهر را ندارم"
                "weather" -> { weather = (Weather.cities.keys.firstOrNull { it in a } ?: a.ifBlank { city }) to
                    when (b) { "week" -> -1; "1" -> 1; "2" -> 2; else -> 0 }; "" }
                "price" -> { priceQuery = a.ifBlank { "دلار" }; "" }
                "search" -> { webQuery = a; "" }
                "navigate" -> navigate(a, b)
                "save_home" -> { prefs.edit().putString("home", a).apply(); "آدرس خانه را ذخیره کردم" }
                "music" -> music(a)
                "open" -> app(a)
                "do" -> command(a)
                else -> { unknown = true; "این کار را هنوز بلد نیستم" }
            }
        } catch (e: NeedsPermission) { needed = e.permissions; retry = { act(line, said) }; "" }
        catch (e: SecurityException) { "مجوز این کار داده نشده است" }
        catch (e: Exception) { "نتوانستم این کار را انجام بدهم" }
        return style(result).also { lastReply = it }
    }

    /** What to look up in the price channel, when the model asked for a price. */
    var priceQuery: String? = null
    var webQuery: String? = null
    private val sequenceLookups = mutableListOf<AssistantLookup>()
    private val sequenceReplies = mutableListOf<String>()
    internal fun takeSequenceLookups(): List<AssistantLookup> = sequenceLookups.toList().also { sequenceLookups.clear() }

    /** Looks up a phone number locally. Contact names are never sent to web search. */
    private fun findContactNumber(spokenName: String): String {
        val queryName = spokenName.trim()
        if (queryName.isBlank()) return "نام مخاطب را مشخص کن"
        need(android.Manifest.permission.READ_CONTACTS)
        val uri = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER)
        val matches = mutableListOf<Pair<String, String>>()
        c.contentResolver.query(uri, projection, null, null, "${Phone.DISPLAY_NAME} COLLATE LOCALIZED ASC")?.use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow(Phone.DISPLAY_NAME)
            val numberIndex = cursor.getColumnIndexOrThrow(Phone.NUMBER)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIndex).orEmpty()
                val number = cursor.getString(numberIndex).orEmpty()
                if (normalize(name).contains(normalize(queryName))) {
                    val item = name to number
                    if (item !in matches) matches.add(item)
                }
            }
        }
        return when (matches.size) {
            0 -> "در مخاطبین گوشی، «$queryName» را پیدا نکردم"
            1 -> "${matches[0].first}: ${matches[0].second}"
            else -> "چند مخاطب با این نام پیدا کردم: " + matches.take(5).joinToString("؛ ") { "${it.first}: ${it.second}" }
        }
    }

    private fun navigate(place: String, app: String): String {
        val target = if (place in setOf("خانه", "خونه", "منزل")) prefs.getString("home", null)
            ?: return "آدرس خانه را نمی‌دانم. بگو: آدرس خانه من فلان است" else place
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(target)))
        val pkg = when { "بلد" in app || "balad" in app -> "ir.balad"
            else -> "org.rajman.neshan.traffic.tehran.navigator" }
        return try { c.startActivity(Intent(i).setPackage(pkg)); "مسیر $place را باز کردم" }
        catch (e: Exception) { open(i, "مسیر $place را باز کردم") }
    }

    private fun music(query: String): String {
        val permission = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
            else android.Manifest.permission.READ_EXTERNAL_STORAGE
        need(permission)
        val local = MusicAgent.playLocal(c, query)
        if (local.found) return local.message
        return ask("${local.message} اگر در فایل‌های گوشی نیست، در اینترنت جست‌وجو کنم؟") {
            if (yes(it)) {
                runCatching { MusicAgent.openWebSearch(c, query) }.fold(
                    { "نتایج جست‌وجوی «$query» را باز کردم. دانلود را فقط از منبع مجاز انجام بده." },
                    { "نتوانستم جست‌وجوی آهنگ را باز کنم: ${it.message}" })
            } else "باشه، فقط فایل‌های گوشی را بررسی کردم و چیزی پخش نکردم."
        }
    }
    /** Said before the weather report (used by the morning briefing). */
    var intro = ""
    private var fromModel = false
    private var lastReply = ""

    /**
     * Executes a validated model plan directly from typed agent calls.
     * No Persian command is generated and no legacy command parser is re-entered.
     */
    fun executeStructuredPlan(actions: List<AgentCall>): String {
        unknown = false; weather = null; priceQuery = null; webQuery = null
        sequenceLookups.clear(); sequenceReplies.clear(); intro = ""; fromModel = true
        return continueStructuredPlan(actions, 0, mutableListOf())
    }

    private fun continueStructuredPlan(actions: List<AgentCall>, start: Int, results: MutableList<String>): String {
        for (index in start until actions.size) {
            val result = try {
                executeStructuredAgent(actions[index])
            } catch (e: NeedsPermission) {
                needed = e.permissions
                retry = { continueStructuredPlan(actions, index, results) }
                return results.filter { it.isNotBlank() }.joinToString("؛ ")
            } catch (e: SecurityException) {
                "مجوز لازم برای «${actions[index].agent}» داده نشده است"
            } catch (e: Exception) {
                "اجرای «${actions[index].agent}» ناموفق بود: ${e.message ?: "خطای نامشخص"}"
            }
            if (result.isNotBlank()) results.add(result)

            // If an agent needs a human clarification/confirmation, suspend the remaining
            // plan and resume it only after that interaction has completed.
            if (expecting && pending != null) {
                val continuation = pending!!
                pending = { answer ->
                    val first = continuation(answer)
                    if (expecting) first
                    else {
                        val rest = continueStructuredPlan(actions, index + 1, results)
                        listOf(first, rest).filter { it.isNotBlank() }.joinToString("؛ ")
                    }
                }
                return results.filter { it.isNotBlank() }.joinToString("؛ ")
            }
            weather?.let { sequenceLookups.add(AssistantLookup("weather", it.first, it.second)) }
            priceQuery?.let { sequenceLookups.add(AssistantLookup("price", it)) }
            webQuery?.let { sequenceLookups.add(AssistantLookup("search", it)) }
            weather = null; priceQuery = null; webQuery = null
        }
        unknown = false
        return results.filter { it.isNotBlank() }.joinToString("؛ ")
    }

    private fun executeStructuredAgent(call: AgentCall): String {
        val p = call.parameters
        fun value(key: String, fallback: String = "") = p.optString(key, fallback).trim()
        return when (call.agent) {
            "conversation" -> when (call.action) {
                "say", "respond" -> value("text", value("response"))
                else -> error("عملیات مکالمه پشتیبانی نمی‌شود")
            }
            "alarm" -> when (call.action) {
                "create", "set" -> {
                    val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(value("time"))
                        ?: error("ساعت آلارم باید با قالب HH:mm باشد")
                    val hour = match.groupValues[1].toInt()
                    val minute = match.groupValues[2].toInt()
                    require(hour in 0..23 && minute in 0..59) { "ساعت آلارم معتبر نیست" }
                    open(Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                        .putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                        .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
                        .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, value("title"))
                        .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true),
                        "آلارم ساعت ${value("time")} را به ساعت گوشی سپردم")
                }
                "timer" -> {
                    val raw = value("duration")
                    val n = Regex("\\d+").find(raw)?.value?.toIntOrNull() ?: error("مدت تایمر مشخص نیست")
                    val seconds = when {
                        raw.contains("hour", true) || raw.contains("ساعت") -> n * 3600
                        raw.contains("second", true) || raw.contains("ثانیه") -> n
                        else -> n * 60
                    }
                    require(seconds in 1..86400) { "مدت تایمر باید بین یک ثانیه تا ۲۴ ساعت باشد" }
                    open(Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                        .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, seconds)
                        .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true),
                        "تایمر ${raw} را تنظیم کردم")
                }
                else -> error("عملیات آلارم ناشناخته است")
            }
            "reminder" -> {
                require(call.action in setOf("create", "add")) { "عملیات یادآور ناشناخته است" }
                createStructuredReminder(value("title"), value("date", "today"), value("time"), value("repeat"))
            }
            "weather" -> {
                require(call.action in setOf("forecast", "get", "weather"))
                weather = value("city", city) to when (value("date", "today")) {
                    "tomorrow" -> 1; "day_after_tomorrow" -> 2; "week" -> -1; else -> 0
                }
                ""
            }
            "price" -> {
                require(call.action in setOf("get_price", "get", "lookup"))
                priceQuery = when (value("asset", "dollar").lowercase()) {
                    "gold", "طلا" -> "طلا"; "coin", "سکه" -> "سکه"; else -> "دلار"
                }
                ""
            }
            "search" -> {
                require(call.action in setOf("web_summary", "search"))
                webQuery = value("query").ifBlank { error("عبارت جست‌وجو خالی است") }
                ""
            }
            "music" -> when (call.action) {
                "play", "play_local" -> {
                    val permission = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
                        else android.Manifest.permission.READ_EXTERNAL_STORAGE
                    need(permission)
                    val query = value("query", value("title"))
                    val found = MusicAgent.playLocal(c, query)
                    if (found.found) found.message else ask("${found.message} جست‌وجوی اینترنتی انجام بدهم؟") { answer ->
                        if (yes(answer)) {
                            runCatching { MusicAgent.openWebSearch(c, query); "نتایج جست‌وجوی آهنگ را باز کردم" }
                                .getOrElse { "نتوانستم جست‌وجوی آهنگ را باز کنم" }
                        } else "جست‌وجوی اینترنتی انجام ندادم"
                    }
                }
                "search_web" -> {
                    val query = value("query", value("title"))
                    require(query.isNotBlank()) { "نام آهنگ مشخص نیست" }
                    MusicAgent.openWebSearch(c, query)
                    "نتایج جست‌وجوی «$query» را باز کردم"
                }
                else -> error("عملیات موسیقی ناشناخته است")
            }
            "device" -> {
                require(call.action in setOf("execute", "set", "toggle"))
                executeDeviceAgent(value("command"))
            }
            "contacts" -> when (call.action) {
                "find", "lookup", "get_number" -> findContactNumber(value("name"))
                "call" -> person(value("name")) { dial(it) }
                "call_last" -> callLastContact()
                else -> error("عملیات مخاطبین ناشناخته است")
            }
            "messaging" -> when (call.action) {
                "read_sms" -> readSms()
                "send_sms", "send_telegram", "send_whatsapp", "send_rubika", "send_bale" -> {
                    val app = when (call.action) {
                        "send_telegram" -> "telegram"; "send_whatsapp" -> "whatsapp"
                        "send_rubika" -> "rubika"; "send_bale" -> "bale"; else -> "sms"
                    }
                    person(value("name")) { send(app, it, value("message")) }
                }
                else -> error("عملیات پیام‌رسانی ناشناخته است")
            }
            "navigation" -> {
                require(call.action in setOf("route", "navigate"))
                navigate(value("destination"), value("app", "نشان"))
            }
            "notes" -> {
                require(call.action in setOf("create", "add"))
                val body = value("text", value("content"))
                require(body.isNotBlank()) { "متن یادداشت خالی است" }
                val file = File(c.filesDir, "notes.json")
                val notes = if (file.exists()) JSONArray(file.readText()) else JSONArray()
                notes.put(body); file.writeText(notes.toString())
                "یادداشت ثبت شد"
            }
            else -> error("Agent ناشناخته است: ${call.agent}")
        }
    }

    private fun createStructuredReminder(title: String, date: String, time: String, repeat: String): String {
        require(title.isNotBlank()) { "عنوان یادآور خالی است" }
        val calendar = java.util.Calendar.getInstance()
        when (date.lowercase()) {
            "today" -> Unit
            "tomorrow" -> calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            "day_after_tomorrow" -> calendar.add(java.util.Calendar.DAY_OF_YEAR, 2)
            else -> {
                val parsed = runCatching {
                    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { isLenient = false }.parse(date)
                }.getOrNull() ?: error("تاریخ باید امروز، فردا یا YYYY-MM-DD باشد")
                calendar.time = parsed
            }
        }
        if (time.isNotBlank()) {
            val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(time)
                ?: error("ساعت یادآور باید با قالب HH:mm باشد")
            val hour = match.groupValues[1].toInt(); val minute = match.groupValues[2].toInt()
            require(hour in 0..23 && minute in 0..59) { "ساعت یادآور معتبر نیست" }
            calendar.set(java.util.Calendar.HOUR_OF_DAY, hour)
            calendar.set(java.util.Calendar.MINUTE, minute)
            calendar.set(java.util.Calendar.SECOND, 0)
            calendar.set(java.util.Calendar.MILLISECOND, 0)
            if (calendar.timeInMillis <= System.currentTimeMillis() && date == "today")
                error("این ساعت برای امروز گذشته است")
        } else calendar.set(java.util.Calendar.HOUR_OF_DAY, 23).set(java.util.Calendar.MINUTE, 59)
        if (time.isNotBlank() && Build.VERSION.SDK_INT >= 33) need(android.Manifest.permission.POST_NOTIFICATIONS)
        val all = Tasks.all(c)
        val task = org.json.JSONObject()
            .put("id", (all.maxOfOrNull { it.getInt("id") } ?: 100) + 1)
            .put("title", title).put("due", if (time.isBlank()) 0L else calendar.timeInMillis)
            .put("repeat", when (repeat.lowercase()) { "daily" -> 86_400_000L; "weekly" -> 604_800_000L; else -> 0L })
        Tasks.save(c, all + task)
        Tasks.schedule(c, task)
        return if (time.isBlank()) "«$title» به فهرست کارها اضافه شد"
            else "یادآور «$title» برای ${date} ساعت $time ثبت شد"
    }

    private fun callLastContact(): String {
        need(android.Manifest.permission.READ_CALL_LOG)
        val cursor = c.contentResolver.query(
            android.provider.CallLog.Calls.CONTENT_URI,
            arrayOf(android.provider.CallLog.Calls.NUMBER, android.provider.CallLog.Calls.CACHED_NAME),
            "${android.provider.CallLog.Calls.TYPE} = ?",
            arrayOf(android.provider.CallLog.Calls.OUTGOING_TYPE.toString()),
            "${android.provider.CallLog.Calls.DATE} DESC"
        )
        val last = cursor?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to it.getString(1).orEmpty() else null }
            ?: return "تماس خروجی قبلی در سابقه تماس‌ها پیدا نشد"
        if (last.first.isBlank()) return "شماره تماس قبلی در دسترس نیست"
        return ask("آخرین تماس با ${last.second.ifBlank { last.first }} بوده. تماس بگیرم؟") { answer ->
            if (!yes(answer)) "تماس نگرفتم"
            else open(Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", last.first, null)), "شماره آخرین تماس را در شماره‌گیر باز کردم")
        }
    }

    fun greeting(): String {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val time = when (hour) { in 5..11 -> "صبح بخیر"; in 12..16 -> "ظهر بخیر"; in 17..20 -> "عصر بخیر"; else -> "شب بخیر" }
        return if (casual) "سلام $name جان، $time! خوبی؟ چه خبر؟" else "سلام جناب $name، $time. در خدمتم."
    }

    /** Turns the formal replies into everyday speech. Only whole verb phrases, so quoted text stays as it is. */
    private fun style(s: String): String {
        if (!casual) return s
        return listOf("را گذاشتم" to "رو گذاشتم", "را باز کردم" to "رو باز کردم", "را فرستادم" to "رو فرستادم",
            "روشن شد" to "روشن شد رفت", "درصد است" to "درصده", "دقیقه است" to "دقیقه‌ست", "میلادی است" to "میلادیه",
            "قمری است" to "قمریه", "مانده است" to "مونده", "خالی است" to "خالیه", "می‌شود" to "می‌شه",
            "نمی‌شود" to "نمی‌شه", "متوجه نشدم" to "نفهمیدم", "داده نشده است" to "ندادی", "چه کسی" to "کی",
            "چیست" to "چیه", "کدام" to "کدوم", "نتوانستم" to "نتونستم", "می‌توانم" to "می‌تونم")
            .fold(s) { acc, (a, b) -> acc.replace(a, b) }
    }
    private var pending: ((String) -> String)? = null
    /** True when the last answer was a question, so the app should listen again. */
    val expecting get() = pending != null
    fun cancel() { pending = null }

    internal fun ask(question: String, next: (String) -> String): String { pending = next; return question }

    private fun yes(answer: String): Boolean = normalize(answer).split(' ').any {
        it in setOf("بله", "آره", "اره", "حتما", "حتماً", "باشه", "بکن", "بزن", "اوکی", "yes")
    }

    internal fun open(i: Intent, ok: String) = try { c.startActivity(i); ok }
        catch (e: Exception) { "برنامه‌ای برای این کار پیدا نشد" }

    fun answerPending(raw: String): String {
        if (pending == null) return "درخواستی برای پاسخ‌دادن در انتظار نیست"
        fromModel = true
        return style(reply(raw)).also { lastReply = it }
    }

    fun handle(raw: String, model: Boolean = false): String { unknown = false; weather = null; priceQuery = null; webQuery = null; sequenceLookups.clear(); intro = ""; fromModel = model; return style(reply(raw)).also { lastReply = it } }

    private fun reply(raw: String): String { val before = pending; val model = fromModel; return try {
        val t = normalize(raw)
        val next = pending
        pending = null
        when {
            next == null -> command(t)
            t.split(' ').any { it in setOf("لغو", "بیخیال", "ولش", "منصرف", "صبر") } -> "باشه، لغو شد"
            else -> next(t)
        }
    } catch (e: NeedsPermission) { pending = before; needed = e.permissions; retry = { handle(raw, model) }; "" }
    catch (e: SecurityException) { "مجوز این کار داده نشده است" }
    catch (e: Exception) { "نتوانستم این کار را انجام بدهم" } }

    private fun runSequence(steps: List<String>, resume: Boolean = false): String {
        if (!resume) { sequenceLookups.clear(); sequenceReplies.clear() }
        for ((index, step) in steps.withIndex()) {
            unknown = false; weather = null; priceQuery = null; webQuery = null
            val answer = try { command(step, splitSequence = false) }
            catch (e: NeedsPermission) {
                needed = e.permissions
                retry = { runSequence(steps.drop(index), resume = true) }
                ""
            } catch (e: SecurityException) { "مجوز این کار داده نشده است" }
              catch (e: Exception) { "اجرای این مرحله ناموفق بود: ${e.message ?: "خطای نامشخص"}" }
            weather?.let { sequenceLookups.add(AssistantLookup("weather", it.first, it.second)) }
            priceQuery?.let { sequenceLookups.add(AssistantLookup("price", it)) }
            webQuery?.let { sequenceLookups.add(AssistantLookup("search", it)) }
            if (answer.isNotBlank()) sequenceReplies.add(answer)
            if (needed != null) break
        }
        unknown = false
        return sequenceReplies.joinToString("؛ ")
    }

    private fun command(t: String, splitSequence: Boolean = true): String {
        if (splitSequence) {
            val steps = splitCommandSequence(t)
            if (steps.size > 1) return runSequence(steps)
        }
        val w = t.split(' ')
        fun has(vararg k: String) = k.any { it in t }
        Regex("^در تلگرام به (.+?) پیام بده که (.+)$").find(t)?.let {
            return chatWith("telegram", it.groupValues[1], it.groupValues[2])
        }
        Regex("^در واتساپ به (.+?) پیام بده که (.+)$").find(t)?.let {
            return chatWith("whatsapp", it.groupValues[1], it.groupValues[2])
        }
        if (t.startsWith("جستجو آهنگ ")) {
            val query = t.removePrefix("جستجو آهنگ ").trim()
            return runCatching { MusicAgent.openWebSearch(c, query); "نتایج جست‌وجوی آهنگ «$query» را باز کردم. دانلود خودکار انجام نمی‌دهم." }
                .getOrElse { "نتوانستم جست‌وجوی آهنگ را باز کنم." }
        }
        if (t.startsWith("جستجو کن ")) { webQuery = t.removePrefix("جستجو کن ").trim(); return "" }
        if (has("آهنگ", "موزیک") && has("پخش", "بذار", "بزار")) {
            val query = t.replace(Regex("^(پخش )?(آهنگ|موزیک)"), "")
                .replace(Regex("(رو )?(پخش کن|پخش|بذار|بزار)$"), "").trim()
            return music(query)
        }
        if (has("قیمت دلار", "نرخ دلار", "دلار چند", "قیمت طلا", "نرخ طلا", "قیمت سکه", "قیمت ارز")) {
            priceQuery = when { "طلا" in t -> "طلا"; "سکه" in t -> "سکه"; else -> "دلار" }
            return ""
        }
        if (has("دوباره بگو", "تکرار کن", "چی گفتی")) return lastReply.ifEmpty { "هنوز چیزی نگفتم" }
        if (t.split(' ').any { it in setOf("هوا", "هوای", "هواشناسی", "هواش", "دما", "دمای", "بارون", "باران", "بارندگی") } &&
            listOf("پیام", "یادداشت").none { it in t }) return askWeather(t)
        if (t.startsWith("شهر من")) {
            val n = t.removePrefix("شهر من").removeSuffix(" است").removeSuffix(" هست").trim()
            if (n.isNotEmpty()) {
                city = n; c.getSharedPreferences("gooshyar", 0).edit().putString("city", n).apply()
                return "شهرت را $n گذاشتم"
            }
        }
        // the user's own command: run its steps one after another
        c.getSharedPreferences("macros", 0).getString(t, null)?.let { steps ->
            return steps.split(" بعدش ", " سپس ").filter { it != t }.joinToString(". ") { command(it.trim()) }
        }
        planner(t)?.let { return it }
        parseCommand(t)?.let { return run(it, t) }
        device(t)?.let { return it }
        extra(t)?.let { return it }
        return when {
            has("یادداشت", "نت بردار", "بنویس که") -> note(t)
            has("پیام", "پیامک", "اس ام اس") -> if (has("بخون", "بخوان", "دارم", "جدید", "آخرین")) readSms() else sms(t)
            has("شماره") && has("پیدا", "بده", "چنده", "بگو") -> {
                val who = t.replace(Regex("^(شماره )"), "")
                    .replace(Regex("( رو| را)? (پیدا کن|پیدا کنه|بده|بگو|چنده)$"), "").trim()
                findContactNumber(who)
            }
            has("زنگ بزن", "تماس بگیر") || (Regex("(^شماره .+| رو| را) بگیر$").containsMatchIn(t) &&
                !has("عکس", "فیلم", "اسکرین")) -> call(t)
            has("ببند", "برو صفحه اصلی", "خارج شو") -> open(Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "برگشتم به صفحه‌ی اصلی")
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
            has("آهنگ", "موزیک") && has("پخش", "بذار", "بزار") -> {
                val query = t.replace(Regex("^(پخش )?(آهنگ|موزیک)"), "")
                    .replace(Regex("(رو )?(پخش کن|پخش|بذار|بزار)$"), "").trim()
                music(query)
            }
            has("مسیر", "ببرم به", "آدرس") -> open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" +
                Uri.encode(w.filterNot { it in setOf("مسیر", "یابی", "مسیریابی", "آدرس", "رو", "به", "تا", "کن", "بده", "نشون", "منو", "ببرم") }.joinToString(" ")))), "نقشه را باز کردم")
            has("وای فای", "وایفای", "اینترنت") -> open(Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                else Settings.ACTION_WIFI_SETTINGS), "اندروید اجازه‌ی تغییر مستقیم نمی‌دهد. کلیدش را بزن")
            has("بلوتوث") -> bluetooth(!has("خاموش"))
            has("اسکرین", "از صفحه", "عکس صفحه") -> "عکس گرفتن از صفحه فعلا از من بر نمی‌آید. دکمه‌ی خاموش و کم کردن صدا را با هم بزن"
            has("دوربین", "عکس بگیر") -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "دوربین باز شد")
            has("جستجو", "سرچ") -> open(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" +
                Uri.encode(w.filterNot { it in setOf("جستجو", "سرچ", "کن") }.joinToString(" ")))), "در حال جستجو")
            has("باز کن", "اجرا کن") -> app(w.filterNot { it in setOf("باز", "اجرا", "کن", "رو", "را", "برنامه", "لطفا", "برام", "واسم", "برای", "من", "میشه") }.joinToString(" "))
            has("اسم من") -> { val n = t.substringAfter("اسم من").removeSuffix(" است").removeSuffix(" هست").trim()
                if (n.isEmpty()) "اسم تو $name است" else { name = n; c.getSharedPreferences("gooshyar", 0).edit().putString("name", n).apply(); "از این به بعد $n صدایت می‌کنم" } }
            has("سلام") -> greeting()
            has("حالت چطور", "خوبی", "چطوری") -> if (casual) "قربونت $name جان، عالی‌ام! تو چطوری؟" else "سپاسگزارم، خوبم. امیدوارم شما هم خوب باشید."
            has("خداحافظ", "شب بخیر") -> if (casual) "فعلا $name جان، مواظب خودت باش" else "خدانگهدار"
            has("اسمت چیه", "تو کی هستی") -> "من گوشیارم، دستیار صوتی تو"
            has("ممنون", "مرسی") -> "خواهش می‌کنم"
            has("چه کار", "چیکار", "کمک") -> "می‌توانم تماس بگیرم، پیام بفرستم، یادداشت بردارم، آلارم و تایمر بگذارم، برنامه باز کنم، موسیقی و صدا را کنترل کنم و مسیر نشان بدهم"
            else -> { unknown = true; "این را هنوز بلد نیستم. بگو چه کارهایی بلدی" }
        }
    }

    private fun briefing(): String {
        val file = File(c.filesDir, "notes.json")
        val notes = if (file.exists()) JSONArray(file.readText()) else JSONArray()
        val last = if (notes.length() == 0) "یادداشتی نداری." else "آخرین یادداشت: ${notes.getString(notes.length() - 1)}."
        intro = (if (casual) "صبح بخیر $name جان! " else "صبح بخیر جناب $name. ") +
            format("'امروز' EEEE d MMMM، 'ساعت' H 'و' m 'دقیقه است. '") + last + " " + dayReport() + " "
        weather = city to 0
        return ""
    }

    private fun askWeather(t: String): String {
        val notCity = setOf("امروز", "فردا", "پس", "الان", "چطوره", "چطور", "چند", "چقدره", "چیه", "ما", "اینجا", "خوبه", "هست")
        val named = Regex("(هوای|دمای|در|تو|توی|شهر) (\\S+)").findAll(t).map { it.groupValues[2] }
            .firstOrNull { it !in notCity && it !in setOf("هوا", "هوای", "شهر") }
        val name = Weather.cities.keys.firstOrNull { " $it " in " $t " } ?: named ?: city
        weather = name to when { "آخر هفته" in t -> -1; "پس فردا" in t -> 2; "فردا" in t -> 1; else -> 0 }
        return ""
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

    private fun format(pattern: String) = SimpleDateFormat(pattern, ULocale("fa_IR@calendar=persian;numbers=latn")).format(Date())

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

    private fun app(name: String): String {
        val known = mapOf("تلگرام" to "telegram", "تلگرام ایکس" to "challegram", "نشان" to "neshan", "روبیکا" to "resaneh1", "بله" to "ir.nasim", "ایکس" to "com.twitter", "توییتر" to "com.twitter", "تویتر" to "com.twitter", "بلد" to "balad", "واتساپ" to "whatsapp", "واتس اپ" to "whatsapp",
            "اینستاگرام" to "instagram", "اینستا" to "instagram", "یوتیوب" to "youtube", "کروم" to "chrome",
            "تنظیمات" to "settings", "گالری" to "gallery", "ماشین حساب" to "calculator", "تقویم" to "calendar")
        if (name.isBlank()) return ask("کدام برنامه؟") { app(it) }
        val key = known[name] ?: name
        val pm = c.packageManager
        val found = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).firstOrNull {
            normalize(it.loadLabel(pm).toString()).contains(name) || it.activityInfo.packageName.contains(key, true) ||
                it.loadLabel(pm).toString().contains(key, true) ||
                (key == "telegram" && it.activityInfo.packageName.contains("challegram"))
        } ?: run { unknown = true; return "برنامه‌ی $name را پیدا نکردم" }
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
            listOf("wifi", "wi-fi", "وای فای", "وایفای", "اینترنت", "داده همراه", "دیتا", "mobile data", "hotspot", "هات اسپات", "اسپات").any { it in target } ->
                open(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
                    "پنل اینترنت باز شد. اندروید اجازه تغییر مستقیم این اتصال را به برنامه نمی‌دهد؛ وضعیت را از همین پنل تغییر بده")
            "بلوتوث" in target || "bluetooth" in target -> bluetooth(on)
            "چراغ" in target || "torch" in target || "flashlight" in target -> runCatching { torch(on) }
                .getOrElse { "کنترل چراغ‌قوه ناموفق بود: ${it.message ?: "خطای دوربین"}" }
            "هواپیما" in target || "airplane" in target ->
                open(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), "تنظیمات حالت پرواز باز شد؛ تغییر آن در اختیار خودت است")
            "روشنایی" in target || "brightness" in target || "نور صفحه" in target ->
                device(if (on) "روشنایی صفحه را زیاد کن" else "روشنایی صفحه را کم کن")
                    ?: "نتوانستم روشنایی را تغییر بدهم"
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
            "تنظیمات" in target || "settings" in target -> open(Intent(Settings.ACTION_SETTINGS), "تنظیمات گوشی باز شد")
            "صفحه اصلی" in target || "home" in target -> open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "به صفحه اصلی برگشتم")
            else -> "این کنترل گوشی را نمی‌شناسم: $targetRaw"
        }
    }

    private fun torch(on: Boolean): String {
        val cm = c.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        cm.setTorchMode(id, on)
        return if (on) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد"
    }
}
