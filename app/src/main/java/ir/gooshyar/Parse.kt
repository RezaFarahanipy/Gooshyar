package ir.gooshyar

/* The everyday commands, read from the user's own words. No model and no Android, so every case is unit tested. */

data class Command(val kind: String, val app: String = "sms", val words: List<String> = emptyList())

private val callVerb = Regex("(زنگ(ی)? (بزن(ی|ید|یم)?|به)|زنگ .*بزن(ی|ید|یم)?|تماس (بگیر(ی|ید|یم)?|برقرار کن(ی|ید|یم)?)|تماس با .+|با .+ صحبت کن(م|ی)?|(^شماره .+| رو| را) بگیر(ی|ید|یم)?$)")
private val messageNoun = Regex("پیام|پیامک|اس ام اس|مسیج|بنویس|(تو|توی|در) (تلگرام|واتساپ|واتس اپ|روبیکا|بله) ")
private val messageVerb = Regex("بده|بفرست|بزن|بنویس|بگو")
private val callWords = setOf("زنگ", "زنگی", "بزن", "بزنم", "تماس", "برقرار", "کن", "کنم", "بگیر", "بگیری", "بگیرم", "بزنی", "بزنید", "بزنیم", "بگیری", "بگیرید", "بگیریم", "کنید", "کنی", "به", "با", "صحبت", "رو", "را", "شماره", "لطفا", "یه", "یک", "برام", "میخوام", "میخواهم", "می", "خوام", "خواهم", "میشه", "میتونی", "میتوانی")
private val messageWords = setOf("پیام", "پیامک", "اس", "ام", "مسیج", "بده", "بفرست", "بزن", "بنویس", "بگو", "به", "برای",
    "لطفا", "یه", "یک", "تو", "توی", "در", "تلگرام", "واتساپ", "واتس", "اپ", "روبیکا", "بله", "رو", "را", "که", "برام")

fun parseCommand(t: String): Command? {
    val w = t.split(' ')
    fun has(vararg k: String) = k.any { it in t }
    if (has("یادداشت", "یادم", "یادآوری", "یادت", "وقتی گفتم")) return null
    val timed = has("دقیقه", "ثانیه", "ربع", "ساعت")
    val relative = "دیگه" in w || "بعد" in w && !has("بعد از ظهر")
    val wake = has("آلارم", "بیدارم", "بیدار کن", "زنگ ساعت", "کوک")
    // An explicit clock time belongs to an alarm, not a relative-duration timer.
    if (wake && has("ساعت") && !has("تایمر")) return Command("alarm")
    if ("پیام" !in t && ("تایمر" in w || timed && relative && (wake || has("زنگ", "خبرم"))))
        return Command("timer")
    if (wake && "پیام" !in t && !has("آلارم ها", "آلارم هام")) return Command("alarm")
    if (messageNoun.containsMatchIn(t) && messageVerb.containsMatchIn(t) && !has("بخون", "بخوان")) {
        val app = when {
            has("تلگرام") -> "telegram"
            has("واتساپ", "واتس اپ") -> "whatsapp"
            has("روبیکا") -> "rubika"
            Regex("(تو|توی|در) بله").containsMatchIn(t) -> "bale"
            else -> "sms"
        }
        return Command("message", app, w)
    }
    if (callVerb.containsMatchIn(t) && !has("عکس", "فیلم", "اسکرین")) return Command("call", words = w.filterNot { it in callWords })
    return null
}

/** Split independent actions, but keep number phrases such as "بیست و پنج" intact. */
fun splitCommandSequence(input: String): List<String> {
    val text = normalize(input)
    val boundary = Regex("""\s+(?:بعدش|سپس|بعد از اون|و بعد|همچنین)\s+|(?<!آب)\s+و\s+(?=(?:فردا|پس فردا|امروز|الان|همین الان|ساعت|آلارم|بیدار|یادم|یادآوری|به |با |قیمت|نرخ|دلار|طلا|سکه|هوا|هوای|آب و هوا|پیام|زنگ|تماس|یادداشت|تایمر|چراغ|تلگرام|واتساپ|روبیکا|بلوتوث|وای ?فای))""")
    return boundary.split(text).map { it.trim() }.filter { it.length > 1 }
}

/** Finds the person inside a message command: the longest run of words that [known] accepts, and the text after it. */
fun splitMessage(words: List<String>, known: (String) -> Boolean): Pair<String, String> {
    for (size in 4 downTo 1) for (start in 0..words.size - size) {
        val part = words.subList(start, start + size)
        if (part.any { it in messageWords } || !known(part.joinToString(" "))) continue
        // everything after "که" is the message, word for word
        val after = words.drop(start + size)
        val lead = after.takeWhile { it in messageWords }
        val body = if ("که" in lead) after.drop(lead.indexOf("که") + 1) else after.drop(lead.size)
        return part.joinToString(" ") to body.joinToString(" ")
    }
    // nobody known: take what follows "به" as the name, so it can be picked by hand
    val rest = words.drop(words.indexOf("به") + 1).filterNot { it in messageWords }
    return rest.take(1).joinToString(" ") to rest.drop(1).joinToString(" ")
}
