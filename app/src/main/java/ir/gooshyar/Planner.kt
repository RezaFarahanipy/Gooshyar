package ir.gooshyar

import android.Manifest
import android.content.ContentUris
import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import android.os.Build
import android.provider.CalendarContract.Instances
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Date

/* Tasks, reminders, the day's report, personal facts and the user's own commands. */

private val plannerPattern = Regex("یادم بنداز|یادم بیار|یادآوری کن|کار جدید|به کار ?ها(م)? اضافه کن|" +
    "کار(هام|هایی|ها)?( ی)? ?(دارم|مونده|مانده|امروز)|کارهای امروز|گزارش امروز|برنامه امروز|جلسه.*دارم|" +
    "انجام (شد|دادم)|حذف کن کار|کار .*(حذف|پاک) کن|ببر(ش)? (به )?فردا|یادت باشه|درباره من|فراموش کن|وقتی گفتم")

fun isPlanner(t: String) = plannerPattern.containsMatchIn(t) && "پیام" !in t && "یادداشت" !in t

private fun time(ms: Long) = SimpleDateFormat("EEEE 'ساعت' H 'و' m 'دقیقه'", ULocale("fa_IR@calendar=persian;numbers=latn")).format(Date(ms))

private fun endOfToday() = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }.timeInMillis

/** Open tasks that are due today, overdue, or have no time. */
private fun Assistant.openToday() = Tasks.all(context).filter { !it.optBoolean("done") && it.optLong("due") <= endOfToday() }

private fun Assistant.events(): List<String> {
    if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED)
        throw NeedsPermission(Manifest.permission.READ_CALENDAR)
    val uri = Instances.CONTENT_URI.buildUpon().also {
        ContentUris.appendId(it, System.currentTimeMillis()); ContentUris.appendId(it, endOfToday())
    }.build()
    val out = mutableListOf<String>()
    context.contentResolver.query(uri, arrayOf(Instances.TITLE), null, null, Instances.BEGIN)?.use {
        while (it.moveToNext()) out.add(it.getString(0) ?: continue)
    }
    return out
}

fun Assistant.dayReport(): String {
    val meetings = events()
    val tasks = openToday().map { it.getString("title") }
    val done = Tasks.all(context).count { it.optLong("doneAt") > endOfToday() - 86_400_000L }
    return (if (meetings.isEmpty()) "امروز جلسه‌ای در تقویم نیست. " else "جلسه‌های امروز: ${meetings.joinToString("، ")}. ") +
        (if (tasks.isEmpty()) "کار بازی نمانده." else "${tasks.size} کار مانده: ${tasks.joinToString("، ")}.") +
        (if (done > 0) " $done کار را امروز انجام دادی." else "")
}

private fun Assistant.facts(): MutableList<String> = runCatching {
    val a = JSONArray(File(context.filesDir, "facts.json").readText()); MutableList(a.length()) { a.getString(it) }
}.getOrDefault(mutableListOf())

private fun Assistant.saveFacts(list: List<String>) = File(context.filesDir, "facts.json").writeText(JSONArray(list).toString())

fun Assistant.planner(t: String): String? {
    if (!isPlanner(t)) return null
    val c = context
    fun match(list: List<JSONObject>, text: String): JSONObject? {
        val words = text.split(' ').filterNot { it in setOf("کار", "رو", "را", "انجام", "شد", "دادم", "حذف", "پاک", "کن") }
        return list.filter { !it.optBoolean("done") }.maxByOrNull { task -> words.count { it in task.getString("title") } }
            ?.takeIf { task -> words.any { it.length > 1 && it in task.getString("title") } }
    }
    val prefs = c.getSharedPreferences("macros", 0)
    return when {
        "وقتی گفتم" in t -> {
            val name = t.substringAfter("وقتی گفتم").substringBefore(" یعنی ").trim()
            val body = t.substringAfter(" یعنی ", "").trim()
            if (name.isEmpty() || body.isEmpty()) "این‌طور بگو: وقتی گفتم شروع کار یعنی وای فای بعدش کارهای امروز"
            else { prefs.edit().putString(name, body).apply(); "فرمان $name را یاد گرفتم" }
        }
        "یادت باشه" in t -> {
            val fact = t.substringAfter("یادت باشه").removePrefix(" که").trim()
            if (fact.isEmpty()) ask("چی را یادم بماند؟") { planner("یادت باشه $it") ?: "" }
            else { saveFacts((facts() + fact).takeLast(30)); "یادم می‌ماند" }
        }
        "درباره من" in t -> facts().let { if (it.isEmpty()) "چیزی درباره‌ات ذخیره نکرده‌ام" else "این‌ها را می‌دانم: ${it.joinToString("، ")}" }
        "فراموش کن" in t -> {
            val words = t.replace("فراموش کن", "").split(' ').filter { it.length > 2 }
            val list = facts()
            val hit = list.firstOrNull { f -> words.any { it in f } } ?: return "چنین چیزی در حافظه‌ام نیست"
            ask("«$hit» را فراموش کنم؟") { if (yes(it)) { saveFacts(list - hit); "فراموش کردم" } else "نگهش داشتم" }
        }
        "گزارش امروز" in t || "برنامه امروز" in t || "جلسه" in t && "دارم" in t || Regex("کار.*(دارم|مونده|مانده|امروز)").containsMatchIn(t) &&
            "اضافه" !in t && "یادم" !in t && "یادآوری" !in t && "فردا" !in t -> dayReport()
        "فردا" in t && Regex("ببر(ش)? (به )?فردا").containsMatchIn(t) -> {
            val open = openToday()
            if (open.isEmpty()) "کار مانده‌ای نداری"
            else ask("${open.size} کار مانده را به فردا ببرم؟") { answer ->
                if (!yes(answer)) "دست نزدم" else {
                    val all = Tasks.all(c)
                    val ids = open.map { it.getInt("id") }
                    all.filter { it.getInt("id") in ids }.forEach {
                        it.put("due", maxOf(it.optLong("due"), System.currentTimeMillis()) + 86_400_000L); Tasks.schedule(c, it)
                    }
                    Tasks.save(c, all); "بردم به فردا"
                }
            }
        }
        "انجام شد" in t || "انجام دادم" in t -> {
            val all = Tasks.all(c)
            val task = match(all, t) ?: return "چنین کاری در فهرست نیست"
            task.put("done", true).put("doneAt", System.currentTimeMillis()); Tasks.save(c, all); Tasks.schedule(c, task)
            "آفرین، ${task.getString("title")} را بستم"
        }
        "حذف" in t || "پاک" in t -> {
            val all = Tasks.all(c)
            val task = match(all, t) ?: return "چنین کاری در فهرست نیست"
            ask("کار ${task.getString("title")} را حذف کنم؟") {
                if (!yes(it)) "حذف نکردم" else {
                    task.put("done", true); Tasks.schedule(c, task); all.remove(task); Tasks.save(c, all); "حذف شد"
                }
            }
        }
        else -> addTask(t)
    }
}

private fun Assistant.addTask(t: String): String {
    val title = taskTitle(t)
    if (title.isEmpty()) return ask("چه کاری را یادت بیندازم؟") { addTask("$t $it") }
    val due = dueTime(t, System.currentTimeMillis())
    if (due > 0 && Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
        throw NeedsPermission(Manifest.permission.POST_NOTIFICATIONS)
    val all = Tasks.all(context)
    val task = JSONObject().put("id", (all.maxOfOrNull { it.getInt("id") } ?: 100) + 1).put("title", title).put("due", due)
        .put("repeat", when { "هر روز" in t -> 86_400_000L; "هر هفته" in t -> 7 * 86_400_000L; else -> 0L })
    Tasks.save(context, all + task)
    Tasks.schedule(context, task)
    return if (due > 0) "یادآوری $title برای ${time(due)} ثبت شد" else "$title به کارها اضافه شد"
}
