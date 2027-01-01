package ir.gooshyar

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

private const val ZWNJ = "\u200C"
private const val FA_LETTERS = "آابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهیئ"
private val knownNames = mapOf("telegram" to "تلگرام", "whatsapp" to "واتساپ", "instagram" to "اینستاگرام",
    "youtube" to "یوتیوب", "google" to "گوگل", "chrome" to "کروم", "gemma" to "جما", "excel" to "اکسل", "wifi" to "وای فای")
private val charMap = mapOf('ي' to "ی", 'ى' to "ی", 'ۍ' to "ی", 'ې' to "ی", 'ك' to "ک", 'ڪ' to "ک",
    'ة' to "ه", 'ۀ' to "ه", 'أ' to "ا", 'إ' to "ا", 'ٱ' to "ا", 'ٲ' to "ا", 'ٳ' to "ا",
    'ؤ' to "و", 'ۂ' to "ه", 'ۃ' to "ه", 'ء' to "", 'ـ' to "")
private val digitMap = mapOf('۰' to '0', '۱' to '1', '۲' to '2', '۳' to '3', '۴' to '4',
    '۵' to '5', '۶' to '6', '۷' to '7', '۸' to '8', '۹' to '9', '٠' to '0', '١' to '1',
    '٢' to '2', '٣' to '3', '٤' to '4', '٥' to '5', '٦' to '6', '٧' to '7', '٨' to '8', '٩' to '9')
private val punctMap = mapOf(',' to '،', '?' to '؟', ';' to '؛', '…' to '.', '»' to ' ', '«' to ' ',
    '“' to ' ', '”' to ' ', '‘' to ' ', '’' to ' ', '"' to ' ', '\'' to ' ', '\u0060' to ' ',
    '(' to ' ', ')' to ' ', '[' to ' ', ']' to ' ', '{' to ' ', '}' to ' ', '–' to ' ',
    '—' to ' ', '−' to ' ', '-' to ' ', '‐' to ' ', '/' to ' ', '\\' to ' ', '*' to ' ',
    '_' to ' ', '|' to ' ', '×' to ' ', '=' to ' ', '+' to ' ')
private val ones = listOf("", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")
private val teens = listOf("ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
private val tens = listOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
private val hundreds = listOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
private val scales = listOf(1_000_000_000_000L to "تریلیون", 1_000_000_000L to "میلیارد", 1_000_000L to "میلیون", 1000L to "هزار")
private val fractionUnits = mapOf(1 to "دهم", 2 to "صدم", 3 to "هزارم")

private fun underThousand(value: Int): String {
    var n = value
    val out = ArrayList<String>()
    if (n >= 100) { out.add(hundreds[n / 100]); n %= 100 }
    if (n >= 20) { out.add(tens[n / 10]); n %= 10 }
    if (n in 10..19) { out.add(teens[n - 10]); n = 0 }
    if (n > 0) out.add(ones[n])
    return out.joinToString(" و ")
}
fun numberToWords(value: Long): String {
    if (value == 0L) return "صفر"
    var n = value
    val out = ArrayList<String>()
    for ((scale, name) in scales) if (n >= scale) {
        val count = n / scale
        n %= scale
        val prefix = if (count == 1L && scale == 1000L) "" else underThousand(count.toInt()) + " "
        out.add((prefix + name).trim())
    }
    if (n > 0) out.add(underThousand(n.toInt()))
    return out.joinToString(" و ")
}
private fun digitsOneByOne(s: String) = s.map { if (it == '0') "صفر" else ones[it.digitToInt()] }.joinToString(" ")
private fun numberToken(wholeRaw: String, fractionRaw: String?): String {
    if (wholeRaw.length > 12 || (wholeRaw.startsWith("0") && wholeRaw.length > 1))
        return " " + digitsOneByOne(wholeRaw) + (fractionRaw?.let { " " + digitsOneByOne(it) } ?: "") + " "
    val whole = wholeRaw.trimStart('0').ifEmpty { "0" }
    var out = numberToWords(whole.toLong())
    var fraction = fractionRaw
    if (fraction != null) {
        fraction = fraction.trimEnd('0')
        if (fraction.isEmpty()) return " " + out + " "
        val unit = fractionUnits[fraction.length]
        out += if (unit != null) " ممیز " + numberToWords(fraction.toLong()) + " " + unit
            else " ممیز " + digitsOneByOne(fraction)
    }
    return " " + out + " "
}

/** Kotlin port of Cilla Mini's normalize_fa.py / persian.js frontend. */
fun normalizeFa(input: String): String {
    var text = Normalizer.normalize(input, Normalizer.Form.NFC)
    text = text.replace(Regex("[ً-ٰٕۖ-ۭٖ-ٟ]"), "")
        .replace(Regex("[\\u200B\\u200D\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF\\u00AD]"), "")
    val mapped = StringBuilder()
    for (ch in text) when {
        ch in charMap -> mapped.append(charMap[ch])
        ch in digitMap -> mapped.append(digitMap[ch])
        ch == '٬' -> Unit
        ch == '٫' -> mapped.append('.')
        ch == '%' || ch == '٪' -> mapped.append(" درصد ")
        else -> mapped.append(ch)
    }
    text = mapped.toString()
    text = Regex("""(?<=[0-9]),(?=[0-9]{3}(?![\p{L}\p{N}\p{M}_]))""").replace(text, "")
    text = Regex("""([0-9]+)(?:\.([0-9]+))?""").replace(text) { m ->
        numberToken(m.groupValues[1], m.groups[2]?.value)
    }
    text = buildString { for (ch in text) append(punctMap[ch] ?: ch) }
    val allowed = FA_LETTERS.toSet() + setOf(ZWNJ[0], ' ', '.', '،', '؛', '؟', '!', ':')
    text = buildString { for (ch in text) append(if (ch in allowed) ch else ' ') }
    text = text.replace(Regex("$ZWNJ+"), ZWNJ)
    text = Regex("\\s*$ZWNJ\\s*").replace(text) { if (it.value.contains(' ')) " " else ZWNJ }
    text = text.replace(Regex("(?<![$FA_LETTERS])$ZWNJ|$ZWNJ(?![$FA_LETTERS])"), "")
    text = text.replace(Regex("\\s+([،؛؟.!:])"), "$1")
        .replace(Regex("([،؛؟.!:])\\1+"), "$1")
        .replace(Regex("\\s+"), " ").trim()
    var i = 0
    while (i < text.length && (".،؛؟!:".contains(text[i]) || text[i] == ' ')) i++
    return text.substring(i)
}
fun withEnd(text: String): String {
    val s = text.trim()
    return if (s.isEmpty() || s.last() in ".؟!") s else s + "."
}

fun makeTokenCounter(file: File): (String) -> Int {
    val model = JSONObject(file.readText()).getJSONObject("model")
    val vocab = model.getJSONObject("vocab")
    val merges = model.getJSONArray("merges")
    val ranks = HashMap<String, Int>(merges.length())
    for (i in 0 until merges.length()) {
        val item = merges.get(i)
        val pair = if (item is JSONArray) item.getString(0) + "\u0001" + item.getString(1)
        else item.toString().split(' ', limit = 2).let { if (it.size == 2) it[0] + "\u0001" + it[1] else "" }
        if (pair.isNotEmpty()) ranks[pair] = i
    }
    val cache = HashMap<String, Int>()
    fun wordCount(word: String): Int = cache.getOrPut(word) {
        val parts = word.map { it.toString() }.toMutableList()
        while (true) {
            var best = -1
            var bestRank = Int.MAX_VALUE
            for (i in 0 until parts.size - 1) {
                val rank = ranks[parts[i] + "\u0001" + parts[i + 1]] ?: continue
                if (rank < bestRank) { bestRank = rank; best = i }
            }
            if (best < 0) break
            parts[best] = parts[best] + parts[best + 1]
            parts.removeAt(best + 1)
        }
        var n = 0
        var previousUnknown = false
        for (part in parts) {
            val unknown = !vocab.has(part)
            if (!(unknown && previousUnknown)) n++
            previousUnknown = unknown
        }
        n
    }
    return { s -> s.replace(ZWNJ, " ").split(' ').filter { it.isNotEmpty() }.sumOf { wordCount("▁" + it) } }
}

private val hardBreak = Regex("(?<=[.!؟])\\s+")
private val softBreak = Regex("(?<=[،؛:])\\s+")
private fun packWords(words: List<String>, count: (String) -> Int, max: Int, nChunks: Int, target: Int): List<String> {
    val out = ArrayList<String>()
    var current = ""
    for (word in words) {
        val trial = if (current.isEmpty()) word else current + " " + word
        val owed = out.size < nChunks - 1
        if (current.isNotEmpty() && (count(trial) > max || (owed && count(trial) > target))) {
            out.add(current); current = word
        } else current = trial
    }
    if (current.isNotEmpty()) out.add(current)
    return out
}
fun splitText(input: String, count: (String) -> Int, maxTokens: Int = 40, minTokens: Int = 8): List<String> {
    val text = input.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    if (text.isEmpty()) return emptyList()
    fun fits(s: String) = count(s) <= maxTokens
    fun splitBy(regex: Regex, s: String): List<String> =
        regex.split(s).map { it.trim() }.filter { it.isNotEmpty() }.let { if (it.size > 1) it else emptyList() }
    fun recurse(s: String): List<String> {
        if (fits(s)) return listOf(s)
        for (regex in listOf(hardBreak, softBreak)) {
            val pieces = splitBy(regex, s)
            if (pieces.isNotEmpty()) return pieces.flatMap { recurse(it) }
        }
        val ws = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val total = count(s)
        var chunks = maxOf(1, (total + maxTokens - 1) / maxTokens)
        var result = emptyList<String>()
        repeat(4) {
            result = packWords(ws, count, maxTokens, chunks, (total + chunks - 1) / chunks)
            if (result.size <= chunks) return result
            chunks = result.size
        }
        return result
    }
    val merged = ArrayList<String>()
    for (piece in recurse(text)) {
        if (merged.isNotEmpty() && fits(merged.last() + " " + piece)) merged[merged.lastIndex] += " " + piece
        else merged.add(piece)
    }
    for (i in merged.lastIndex downTo 1) {
        if (count(merged[i]) >= minTokens || merged[i - 1].trimEnd().lastOrNull() in listOf('.', '!', '؟')) continue
        while (count(merged[i]) < minTokens) {
            val ws = merged[i - 1].split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (ws.size < 2 || count(ws.dropLast(1).joinToString(" ")) < minTokens) break
            merged[i - 1] = ws.dropLast(1).joinToString(" ")
            merged[i] = ws.last() + " " + merged[i]
        }
    }
    return merged
}
fun splitSentences(input: String, count: (String) -> Int, maxTokens: Int = 80, minTokens: Int = 8): List<String> {
    val expanded = Regex("[A-Za-z]+").replace(input) { knownNames[it.value.lowercase()] ?: it.value }
    val text = withEnd(normalizeFa(expanded)).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    if (text.isEmpty()) return emptyList()
    val out = ArrayList<String>()
    for (sentence in hardBreak.split(text).map { it.trim() }.filter { it.isNotEmpty() }) {
        val short = count(sentence) < minTokens || (out.isNotEmpty() && count(out.last()) < minTokens)
        if (out.isNotEmpty() && short && count(out.last() + " " + sentence) <= maxTokens) out[out.lastIndex] += " " + sentence
        else if (count(sentence) > maxTokens) out.addAll(splitText(sentence, count, 40, minTokens))
        else out.add(sentence)
    }
    return out
}
