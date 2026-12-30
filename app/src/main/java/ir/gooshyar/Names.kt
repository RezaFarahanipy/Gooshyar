package ir.gooshyar

/* Matching a spoken name against the phone book, which may spell it differently or in Latin letters. */

private val sounds = mapOf('ب' to "b", 'پ' to "p", 'ت' to "t", 'ط' to "t", 'ث' to "s", 'س' to "s", 'ص' to "s",
    'ج' to "j", 'چ' to "c", 'ح' to "h", 'ه' to "h", 'ۀ' to "h", 'خ' to "x", 'د' to "d", 'ذ' to "z", 'ز' to "z",
    'ض' to "z", 'ظ' to "z", 'ر' to "r", 'ژ' to "j", 'ش' to "S", 'غ' to "q", 'ق' to "q", 'ف' to "f", 'ک' to "k",
    'گ' to "g", 'ل' to "l", 'م' to "m", 'ن' to "n")

/** Consonant skeleton: "محمدی" and "Mohammadi" both give "mhmd". */
fun skeleton(word: String): String {
    val w = word.lowercase()
    val s = if (w.any { it in 'a'..'z' }) w.replace("sh", "S").replace("ch", "c").replace("kh", "x")
        .replace("gh", "q").replace("zh", "j").filter { it !in "aeiouyvw" && it.isLetter() }
    else w.map { sounds[it] ?: "" }.joinToString("")
    return s.fold("") { acc, c -> if (acc.endsWith(c)) acc else acc + c }
}

private fun plain(s: String) = s.replace('آ', 'ا').replace('أ', 'ا').replace('ئ', 'ی').replace('ؤ', 'و').replace('ۀ', 'ه')

private fun distance(a: String, b: String): Int {
    var row = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val next = IntArray(b.length + 1); next[0] = i
        for (j in 1..b.length) next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        row = next
    }
    return row[b.length]
}

/** Drops emoji and invisible direction marks that phone books often carry. */
fun cleanName(name: String): String = normalize(name).filter { it.isLetterOrDigit() || it == ' ' }
    .replace(Regex("\\s+"), " ").trim()

/** 2 = every spoken word is in the name, 1 = every word sounds like one in the name, 0 = no match. */
fun nameScore(spoken: String, name: String): Int {
    val said = plain(spoken).split(' ').filter { it.isNotBlank() }
    val saved = plain(name).split(' ').filter { it.isNotBlank() }
    if (said.isEmpty()) return 0
    if (said.all { it in saved } || plain(name).replace(" ", "") == plain(spoken).replace(" ", "")) return 2
    return if (said.all { a -> saved.any { b ->
            val x = skeleton(a); val y = skeleton(b)
            a == b || (a.length >= 4 && b.startsWith(a)) || (x.length >= 3 && y.startsWith(x)) || (x.length >= 2 && x == y) || (a.length >= 4 && distance(a, b) <= 1)
        } }) 1 else 0
}
