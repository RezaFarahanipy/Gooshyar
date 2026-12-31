package ir.gooshyar

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import com.sun.jna.*
import java.io.File

/* Cilla Mini Persian voice (CC BY-NC 4.0, mehdi-hf) on the Phonon runtime. The user imports the model files. */
private interface Ptts : Library {
    fun ptts_new(dir: String, unit: Int, lang: String): Pointer?
    fun ptts_speak(h: Pointer, text: String, cb: Frame, user: Pointer?, out: Result): Byte
    fun ptts_set_voice(h: Pointer, name: String): Byte
    fun ptts_set_temperature(h: Pointer, temperature: Float): Byte
    fun ptts_last_error(h: Pointer?): String?
    fun interface Frame : Callback { fun invoke(pcm: Pointer, n: Long, user: Pointer?): Boolean }
}

@Structure.FieldOrder("frames", "samples", "ttfaMs", "totalMs")
class Result : Structure() {
    @JvmField var frames = 0
    @JvmField var samples = 0L
    @JvmField var ttfaMs = 0.0
    @JvmField var totalMs = 0.0
}

class Cilla(private val context: Context) {
    private val dir = File(context.filesDir, "cilla")
    private val lib by lazy { com.sun.jna.Native.load("ptts_ffi", Ptts::class.java) }
    private var handle: Pointer? = null

    fun has(voice: String) = listOf("config.json", "tokenizer.json", "model.safetensors", "voices/$voice.safetensors")
        .all { File(dir, it).exists() }

    /** Copies the picked files into place; returns a message for the user. Call from a background thread. */
    fun import(uris: List<Uri>): String = try {
        File(dir, "voices").mkdirs()
        for (uri in uris) {
            val name = context.contentResolver.query(uri, null, null, null, null)?.use {
                if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
            }?.lowercase() ?: continue
            // browsers may rename downloads to "model (1).safetensors" or "config.json.txt"
            val target = when {
                name.startsWith("config") -> "config.json"
                name.startsWith("tokenizer") -> "tokenizer.json"
                name.startsWith("model") && "safetensors" in name -> "model.safetensors"
                "safetensors" in name -> "voices/" + name.substringBefore('.').substringBefore(' ') + ".safetensors"
                else -> continue
            }
            context.contentResolver.openInputStream(uri)!!.use { i -> File(dir, target).outputStream().use { i.copyTo(it) } }
        }
        val missing = listOf("config.json", "tokenizer.json", "model.safetensors").filterNot { File(dir, it).exists() }
        val voices = File(dir, "voices").list().orEmpty().map { it.substringBefore('.') }
        when {
            missing.isNotEmpty() -> "این فایل‌ها هنوز لازم‌اند: " + missing.joinToString("، ")
            voices.isEmpty() -> "فایل‌های صدا از پوشه‌ی voices را هم انتخاب کن"
            else -> "صدای سیلا آماده شد"
        }
    } catch (e: Exception) { "افزودن صدا نشد: ${e.message}" }

    /** Speaks sentence by sentence; [play] returns false to stop. Call from one thread only. */
    fun speak(text: String, voice: String, play: (FloatArray) -> Boolean) {
        val h = handle ?: run {
            Os.setenv("RAYON_NUM_THREADS", "2", true)
            lib.ptts_new(dir.path, 0, "none")?.also { handle = it; lib.ptts_set_temperature(it, 0.3f) }
                ?: error(lib.ptts_last_error(null) ?: "مدل صدا بارگذاری نشد")
        }
        check(lib.ptts_set_voice(h, voice) != 0.toByte()) { lib.ptts_last_error(h) ?: voice }
        for (sentence in sentences(text)) {
            var go = true
            var skip = 24000 * 70 / 1000 // some voices start with a click
            val frame = Ptts.Frame { pcm, n, _ ->
                val a = pcm.getFloatArray(0, n.toInt())
                val mute = minOf(skip, a.size)
                a.fill(0f, 0, mute); skip -= mute
                go = play(a); go
            }
            check(lib.ptts_speak(h, sentence, frame, null, Result()) != 0.toByte()) { lib.ptts_last_error(h) ?: "speak" }
            if (!go || !play(FloatArray(3600))) return
        }
    }
}

private val latin = mapOf("telegram" to "تلگرام", "whatsapp" to "واتساپ", "instagram" to "اینستاگرام",
    "youtube" to "یوتیوب", "google" to "گوگل", "chrome" to "کروم", "gemma" to "جما", "excel" to "اکسل", "wifi" to "وای فای")
// Latin contact names used to be dropped from speech; spell them in Persian letters instead.
private fun transliterate(word: String): String {
    var w = word.lowercase()
    val start = if (w.first() in "aeo") "ا" else ""
    if (start.isNotEmpty()) w = w.drop(1)
    for ((a, b) in listOf("sh" to "ش", "ch" to "چ", "kh" to "خ", "gh" to "ق", "zh" to "ژ", "ee" to "ی", "oo" to "و", "ou" to "و",
        "a" to "ا", "b" to "ب", "c" to "ک", "d" to "د", "e" to "", "f" to "ف", "g" to "گ", "h" to "ه", "i" to "ی", "j" to "ج",
        "k" to "ک", "l" to "ل", "m" to "م", "n" to "ن", "o" to "", "p" to "پ", "q" to "ق", "r" to "ر", "s" to "س", "t" to "ت",
        "u" to "و", "v" to "و", "w" to "و", "x" to "کس", "y" to "ی", "z" to "ز")) w = w.replace(a, b)
    return start + w
}

private val ones = listOf("", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نُه", "ده", "یازده", "دوازده",
    "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
private val tens = listOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
private val hundreds = listOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")

fun persianNumber(n: Long): String {
    if (n == 0L) return "صفر"
    for ((size, name) in listOf(1_000_000_000L to "میلیارد", 1_000_000L to "میلیون", 1000L to "هزار")) {
        if (n >= size) {
            val head = if (n / size == 1L && size == 1000L) name else "${persianNumber(n / size)} $name"
            return if (n % size == 0L) head else "$head و ${persianNumber(n % size)}"
        }
    }
    val parts = mutableListOf<String>()
    var r = n.toInt()
    if (r >= 100) { parts.add(hundreds[r / 100]); r %= 100 }
    if (r >= 20) { parts.add(tens[r / 10]); r %= 10 }
    if (r > 0) parts.add(ones[r])
    return parts.joinToString(" و ")
}

/** The model reads Persian script only: spell out numbers, transliterate known names, drop the rest. */
fun sentences(text: String): List<String> {
    var t = text.replace('ي', 'ی').replace('ك', 'ک')
        .map { if (it.isDigit()) Character.digit(it, 10).digitToChar() else it }.joinToString("")
    // Keep Arabic/Persian diacritics: Phonon can use them to disambiguate pronunciation.
    t = t.replace(Regex("[A-Za-z]+")) { latin[it.value.lowercase()] ?: transliterate(it.value) }
    t = t.replace(Regex("(\\d+)[.٫](\\d+)")) { "${it.groupValues[1]} ممیز ${it.groupValues[2]}" }
    t = t.replace(Regex("\\d+")) { m -> m.value.toLongOrNull()?.takeIf { m.value.length < 13 }?.let(::persianNumber)
        ?: m.value.map { persianNumber(it.digitToInt().toLong()) }.joinToString(" ") }
    t = t.replace("%", " درصد ").replace("٪", " درصد ").replace('\n', '.').replace('?', '؟')
    t = t.replace(Regex("[^\\u0621-\\u064A\\u064B-\\u065F\\u0670\\u067E\\u0686\\u0698\\u06A9\\u06AF\\u06CC\\u06C0\\u200C .!؟،؛:]"), " ")
    t = t.replace(Regex("\\s+"), " ").replace(Regex(" ([.!؟،؛:])"), "$1")
    return t.split(Regex("(?<=[.!؟])")).flatMap { s -> if (s.length > 140) s.split(Regex("(?<=[،؛:])")) else listOf(s) }
        .map { it.trim() }.filter { s -> s.any { it.isLetter() } }
        .map { if (it.last() in ".!؟") it else "$it." }
}
