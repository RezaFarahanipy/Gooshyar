package ir.gooshyar

import java.util.Calendar

/** When a task is due (0: no time). Pure code, unit tested. */
fun dueTime(t: String, now: Long): Long {
    val words = t.split(' ')
    val at = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    if ("دیگه" in words || "بعد" in words && "بعد از ظهر" !in t)
        durationSeconds(t)?.let { return now + it * 1000L }
    val day = when { "پس فردا" in t -> 2; "فردا" in words -> 1; else -> 0 }
    val clock = if ("ساعت " in t) clockTime(t.substringAfter("ساعت ")) else null
    if (clock == null && day == 0) return 0
    at.add(Calendar.DAY_OF_YEAR, day)
    at.set(Calendar.HOUR_OF_DAY, clock?.first ?: 9); at.set(Calendar.MINUTE, clock?.second ?: 0)
    if (day == 0 && at.timeInMillis <= now) at.add(Calendar.DAY_OF_YEAR, 1)
    return at.timeInMillis
}

fun taskTitle(t: String): String = " $t "
    .replace(Regex("ساعت \\S+( و (نیم|ربع|\\S+ دقیقه))?( (صبح|شب|عصر|ظهر|بعد از ظهر))?"), " ")
    .replace(Regex("(نیم|ربع|\\S+) (دقیقه|ساعت) (دیگه|بعد)"), " ")
    .replace(Regex(" (به من|بهم|برام|واسم|یادم بنداز|یادم بیار|یادآوری کن|یادآوری|کار جدید|به کارهام اضافه کن|به کارها اضافه کن|پس فردا|فردا|امروز|هر روز|هر هفته|که|لطفا)(?= )"), " ")
    .replace(Regex("\\s+"), " ").trim()
