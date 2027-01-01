package ir.gooshyar

/* Durations and clock times as people say them. No Android code here, so it is unit tested. */

private fun value(w: String): Int? = if (w == "یه") 1 else w.toIntOrNull() ?: numbersIn(w).firstOrNull()

/** "یک ساعت و نیم" -> 5400. A number without a unit counts as [unit] seconds. */
fun durationSeconds(text: String, unit: Int = 60): Int? {
    val words = text.split(' ')
    var total = 0.0
    var pending: Double? = null
    var last = 0
    for ((i, w) in words.withIndex()) {
        val prev = words.getOrNull(i - 1)
        val next = words.getOrNull(i + 1)
        val u = when (w) { "ساعت", "ساعته" -> 3600; "دقیقه", "دقیقه‌ای" -> 60; "ثانیه" -> 1; else -> 0 }
        when {
            u != 0 -> pending?.let { total += it * u; last = u; pending = null }
            w == "نیم" -> if (prev == "و" && last != 0 && next != "ساعت") total += last / 2.0 else pending = (pending ?: 0.0) + 0.5
            w == "ربع" -> if (next == "ساعت") pending = 0.25 else { total += 900; pending = null }
            else -> value(w)?.let { v -> pending = if (prev == "و" && pending != null) pending!! + v else v.toDouble() }
        }
    }
    if (total == 0.0) pending?.let { total = it * unit }
    return total.toInt().takeIf { it > 0 }
}

/** "هشت و ربع" -> 8:15, "یک ربع به نه" -> 8:45, "هفت شب" -> 19:00. */
fun clockTime(text: String): Pair<Int, Int>? {
    var h: Int
    var m: Int
    // Numeric 24-hour clocks: 22 and 10 minutes, or 22:10.
    val numericText = text.substringAfter("ساعت", text)
    val numeric = Regex("""(?:^|\s)([0-9]{1,2})(?:(?:\s*(?:و|:)\s*|\s+)([0-9]{1,2})\s*(?:دقیقه)?)?""").find(numericText)
    if (numeric != null) {
        h = numeric.groupValues[1].toIntOrNull() ?: return null
        m = numeric.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        if (listOf("عصر", "شب", "بعد از ظهر", "بعدازظهر").any { it in text } && h < 12) h += 12
        return if (h in 0..23 && m in 0..59) h to m else null
    }
    val before = Regex("(ربع|نیم|\\S+ دقیقه) (مونده |مانده )?به (\\S+)").find(text)
    val target = before?.let { value(it.groupValues[3]) }
    if (before != null && target != null) {
        val part = before.groupValues[1]
        val minutes = when (part) { "ربع" -> 15; "نیم" -> 30; else -> value(part.substringBefore(' ')) ?: return null }
        h = (target + 23) % 24
        m = 60 - minutes
    } else {
        val n = numbersIn(text.replace("یک ربع", "ربع"))
        h = n.firstOrNull() ?: return null
        m = n.getOrElse(1) { 0 }
    }
    if (listOf("عصر", "شب", "بعد از ظهر", "بعدازظهر").any { it in text } && h < 12) h += 12
    return if (h in 0..23 && m in 0..59) h to m else null
}

/** 3600 -> "1 ساعت" */
fun sayDuration(seconds: Int) = listOf(seconds / 3600 to "ساعت", seconds % 3600 / 60 to "دقیقه", seconds % 60 to "ثانیه")
    .filter { it.first > 0 }.joinToString(" و ") { "${it.first} ${it.second}" }

/** Removes scheduling words from a title after the model has already extracted the task. */
fun taskTitle(t: String): String = " $t "
    .replace(Regex("ساعت \\S+( و (نیم|ربع|\\S+ دقیقه))?( (صبح|شب|عصر|ظهر|بعد از ظهر))?"), " ")
    .replace(Regex("(نیم|ربع|\\S+) (دقیقه|ساعت) (دیگه|بعد)"), " ")
    .replace(Regex(" (به من|بهم|برام|واسم|یادم بنداز|یادم بیار|یادآوری کن|یادآوری|کار جدید|به کارهام اضافه کن|به کارها اضافه کن|پس فردا|فردا|امروز|هر روز|هر هفته|که|لطفا)(?= )"), " ")
    .replace(Regex("\\s+"), " ").trim()
