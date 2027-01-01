package ir.gooshyar

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import com.sun.jna.*
import java.io.File
import kotlin.math.sqrt

/* Cilla Mini Persian voice (CC BY-NC 4.0, mehdi-hf) on the Phonon runtime. The user imports the model files. */
private interface Ptts : Library {
    fun ptts_new(dir: String, unit: Int, lang: String): Pointer?
    fun ptts_speak(h: Pointer, text: String, cb: Frame, user: Pointer?, out: Result): Byte
    fun ptts_set_voice(h: Pointer, name: String): Byte
    fun ptts_set_temperature(h: Pointer, temperature: Float): Byte
    fun ptts_last_error(h: Pointer?): String?
    fun interface Frame : Callback { fun invoke(pcm: Pointer, n: Long, user: Pointer?): Byte }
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
    private val countTokens by lazy { makeTokenCounter(File(dir, "tokenizer.json")) }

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
        for (piece in splitSentences(text, countTokens)) {
            val gate = AudioGate(play)
            val frame = Ptts.Frame { pcm, n, _ -> gate.accept(pcm.getFloatArray(0, n.toInt())) }
            val ok = lib.ptts_speak(h, piece, frame, null, Result()) != 0.toByte()
            if (!gate.continueAudio) return
            check(ok) { lib.ptts_last_error(h) ?: "خطا در تولید صدا" }
            if (!gate.finish()) return
            if (!play(FloatArray(3600))) return
        }
    }
}


/** Reference streaming gate: hold 120 ms of lead-in, detect speech, then clean its start. */
private class AudioGate(private val play: (FloatArray) -> Boolean) {
    private val keep = 2880
    private var started = false
    private var sumSquares = 0.0
    private var sampleCount = 0
    private var lead = FloatArray(0)
    private val held = ArrayList<FloatArray>()
    @Volatile var continueAudio = true
        private set
    private fun concat(parts: List<FloatArray>): FloatArray {
        val out = FloatArray(parts.sumOf { it.size })
        var offset = 0
        for (part in parts) { part.copyInto(out, offset); offset += part.size }
        return out
    }
    private fun cleanStart(input: FloatArray): FloatArray {
        val out = input.copyOf()
        val mute = minOf(1680, out.size)
        out.fill(0f, 0, mute)
        val fade = minOf(480, out.size - mute)
        for (i in 0 until fade) out[mute + i] *= if (fade > 1) i.toFloat() / (fade - 1) else 0f
        return out
    }
    fun accept(chunk: FloatArray): Byte {
        if (!continueAudio || chunk.isEmpty()) return if (continueAudio) 1 else 0
        for (v in chunk) sumSquares += v.toDouble() * v
        sampleCount += chunk.size
        val speech = loudestRms(chunk) > maxOf(0.001, 0.04 * sqrt(sumSquares / maxOf(1, sampleCount)))
        if (!started) {
            if (!speech) {
                val joined = lead + chunk
                lead = if (joined.size > keep) joined.copyOfRange(joined.size - keep, joined.size) else joined
                return 1
            }
            started = true
            continueAudio = play(cleanStart(lead + chunk))
            lead = FloatArray(0)
        } else if (speech) {
            for (quiet in held) {
                if (!continueAudio) break
                continueAudio = play(quiet)
            }
            held.clear()
            if (continueAudio) continueAudio = play(chunk)
        } else held.add(chunk)
        return if (continueAudio) 1 else 0
    }
    fun finish(): Boolean {
        if (continueAudio && started && held.isNotEmpty()) {
            val quiet = concat(held)
            continueAudio = play(if (quiet.size > keep) quiet.copyOfRange(0, keep) else quiet)
        }
        held.clear()
        return continueAudio
    }
    private fun loudestRms(a: FloatArray): Double {
        var max = 0.0
        var i = 0
        while (i < a.size) {
            val end = minOf(i + 480, a.size)
            var sum = 0.0
            for (j in i until end) sum += a[j].toDouble() * a[j]
            max = maxOf(max, sqrt(sum / (end - i)))
            i += 480
        }
        return max
    }
}
