package ir.gooshyar

import android.Manifest
import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * The only execution boundary for model-produced plans.
 * It consumes typed AgentCall values directly. It never converts them back to
 * Persian command text and never invokes the legacy keyword router.
 */
class AgentExecutor(
    private val context: Context,
    private val assistant: Assistant,
    private val priceChannel: (String) -> String
) {
    fun execute(call: AgentCall): String {
        val p = call.parameters
        fun s(key: String, fallback: String = "") = p.optString(key, fallback).trim()
        return when (call.agent) {
            "conversation" -> when (call.action) {
                "say", "speak", "answer" -> s("text", s("response"))
                else -> unsupported(call)
            }
            "alarm" -> when (call.action) {
                "timer" -> assistant.timer("تایمر ${s("duration")}")
                "create", "set" -> {
                    val time = s("time")
                    require(time.matches(Regex("\\d{1,2}:\\d{2}"))) { "زمان آلارم باید به شکل HH:mm باشد" }
                    val date = s("date", "today")
                    if (date == "today") {
                        val parts = time.split(":")
                        val requested = parts[0].toInt() * 60 + parts[1].toInt()
                        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
                        if (requested <= now) "این ساعت امروز گذشته است؛ زمان آینده مشخص کن"
                        else assistant.alarm("آلارم ساعت $time")
                    } else createScheduledAlert(s("title", "بیدارباش"), date, time, true)
                }
                else -> unsupported(call)
            }
            "reminder" -> when (call.action) {
                "create", "add" -> {
                    require(s("title").isNotBlank()) { "عنوان یادآوری مشخص نیست" }
                    createScheduledAlert(s("title"), s("date", "today"), s("time"), false)
                }
                else -> unsupported(call)
            }
            "weather" -> {
                require(call.action in setOf("forecast", "get", "report")) { "عملیات هواشناسی پشتیبانی نمی‌شود" }
                val day = when (s("date", "today")) {
                    "tomorrow" -> 1
                    "day_after_tomorrow" -> 2
                    "week" -> -1
                    else -> 0
                }
                Weather.report(s("city", assistant.city), day)
            }
            "price" -> {
                require(call.action in setOf("get_price", "get", "lookup")) { "عملیات قیمت پشتیبانی نمی‌شود" }
                val asset = s("asset", "dollar")
                val channel = priceChannel(asset)
                if (channel.isBlank()) "منبع قیمت $asset در تنظیمات ثبت نشده است"
                else Weather.price(channel, asset)
            }
            "search" -> {
                require(call.action in setOf("web_summary", "search", "lookup")) { "عملیات جست‌وجو پشتیبانی نمی‌شود" }
                val query = s("query")
                require(query.isNotBlank()) { "موضوع جست‌وجو مشخص نیست" }
                // A failed summary is reported. Opening a browser is a separate explicit action.
                WebSearchAgent.summary(query)
            }
            "music" -> when (call.action) {
                "play", "play_local" -> {
                    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                        else Manifest.permission.READ_EXTERNAL_STORAGE
                    assistant.need(permission)
                    val query = s("query", s("title"))
                    val result = MusicAgent.playLocal(context, query)
                    if (result.found) result.message else assistant.ask(
                        "${result.message} اجازه می‌دهی در اینترنت جست‌وجو کنم؟"
                    ) { answer ->
                        if (assistant.yes(answer)) runCatching {
                            MusicAgent.openWebSearch(context, query)
                            "نتایج جست‌وجوی آهنگ را باز کردم"
                        }.getOrElse { "باز کردن جست‌وجو ناموفق بود: ${it.message}" }
                        else "جست‌وجوی اینترنتی انجام ندادم"
                    }
                }
                "search_web" -> {
                    val query = s("query", s("title"))
                    require(query.isNotBlank()) { "نام آهنگ مشخص نیست" }
                    MusicAgent.openWebSearch(context, query)
                    "نتایج جست‌وجوی آهنگ را باز کردم"
                }
                else -> unsupported(call)
            }
            "device" -> assistant.executeDeviceAction(
                s("target", s("command")), s("state", s("mode")), p
            )
            "contacts" -> when (call.action) {
                "call" -> {
                    assistant.need(Manifest.permission.CALL_PHONE)
                    assistant.person(s("name")) { assistant.dial(it) }
                }
                "call_last" -> assistant.callLastContact()
                "find", "lookup", "get_number" -> {
                    val query = normalizeContactQuery(s("name"))
                    require(query.isNotBlank()) { "نام مخاطب مشخص نیست" }
                    val matches = assistant.contacts().filter {
                        nameScore(query, expandContactAbbreviations(it.name)) > 0
                    }.distinctBy { it.contactId to normalize(it.number) }
                    when {
                        matches.isEmpty() -> "مخاطبی با نام «${s("name")}» در دفترچه تلفن پیدا نکردم"
                        else -> matches.take(6).joinToString("\n") { "${it.name}: ${it.number}" }
                    }
                }
                else -> unsupported(call)
            }
            "messaging" -> when (call.action) {
                "send_sms", "send_telegram", "send_whatsapp", "send_rubika", "send_bale" -> {
                    val service = when (call.action) {
                        "send_telegram" -> "telegram"
                        "send_whatsapp" -> "whatsapp"
                        "send_rubika" -> "rubika"
                        "send_bale" -> "bale"
                        else -> "sms"
                    }
                    if (service == "sms") assistant.need(Manifest.permission.SEND_SMS)
                    assistant.person(s("name")) { assistant.send(service, it, s("message")) }
                }
                "read_sms" -> assistant.readSms()
                else -> unsupported(call)
            }
            "navigation" -> {
                require(call.action in setOf("route", "navigate")) { "عملیات مسیریابی پشتیبانی نمی‌شود" }
                assistant.navigateAgent(s("destination"), s("app", "نشان"))
            }
            "notes" -> when (call.action) {
                "create", "add", "save" -> assistant.saveNoteAgent(s("text", s("content")))
                "list", "read" -> assistant.saveNoteAgent("یادداشت‌ها را بخوان")
                else -> unsupported(call)
            }
            else -> unsupported(call)
        }
    }

    private fun unsupported(call: AgentCall): String =
        "عملیات ${call.agent}.${call.action} هنوز پیاده‌سازی نشده است"

    private fun createScheduledAlert(titleRaw: String, date: String, time: String, alarm: Boolean): String {
        val title = titleRaw.ifBlank { if (alarm) "بیدارباش" else "یادآوری" }
        if (time.isBlank() && date != "today") {
            if (Build.VERSION.SDK_INT >= 33) assistant.need(Manifest.permission.POST_NOTIFICATIONS)
            return assistant.ask("برای $date ساعت چند یادآوری کنم؟") {
                createScheduledAlert(title, date, it.trim(), alarm)
            }
        }
        val due = if (time.isBlank()) 0L else {
            val calendar = Calendar.getInstance()
            when (date.lowercase()) {
                "tomorrow" -> calendar.add(Calendar.DAY_OF_YEAR, 1)
                "day_after_tomorrow" -> calendar.add(Calendar.DAY_OF_YEAR, 2)
                "today" -> Unit
                else -> {
                    val parsed = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date) }.getOrNull()
                        ?: throw IllegalArgumentException("تاریخ باید today، tomorrow یا YYYY-MM-DD باشد")
                    calendar.time = parsed
                }
            }
            val parts = time.split(":")
            require(parts.size == 2) { "زمان باید HH:mm باشد" }
            val hour = parts[0].toIntOrNull() ?: -1
            val minute = parts[1].toIntOrNull() ?: -1
            require(hour in 0..23 && minute in 0..59) { "زمان معتبر نیست" }
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, minute)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            require(calendar.timeInMillis > System.currentTimeMillis()) { "این زمان گذشته است؛ زمان دیگری مشخص کن" }
            calendar.timeInMillis
        }
        if (due > 0 && Build.VERSION.SDK_INT >= 33) assistant.need(Manifest.permission.POST_NOTIFICATIONS)
        val all = Tasks.all(context)
        val id = (all.maxOfOrNull { it.optInt("id") } ?: 100) + 1
        val task = JSONObject().put("id", id).put("title", title).put("due", due)
            .put("repeat", 0L).put("kind", if (alarm) "alarm" else "reminder")
        Tasks.save(context, all + task)
        Tasks.schedule(context, task)
        return if (due == 0L) "یادآوری «$title» بدون زمان ثبت شد"
        else if (alarm) "بیدارباش گوشیار برای $date ساعت $time ثبت شد"
        else "یادآوری «$title» برای $date ساعت $time ثبت شد"
    }
}
