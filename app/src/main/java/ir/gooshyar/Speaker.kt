package ir.gooshyar

import android.content.Context
import android.media.*
import java.util.concurrent.Executors
import kotlin.math.sqrt

fun rms(a: FloatArray, from: Int, n: Int): Float {
    var s = 0f
    for (i in from until from + n) s += a[i] * a[i]
    return if (n > 0) sqrt(s / n) else 0f
}

enum class Persona(val title: String, val voice: String) {
    PARISA("پریسا", "parisa"), SARA("سارا", "voice1"), ARASH("آرش", "voice2")
}

/** Cilla speech. Sentences queued under one turn play in order; a new turn drops the older ones. */
class Speaker(context: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var turn = 0
    @Volatile var lastError: String? = null
    @Volatile var persona = Persona.PARISA
    val cilla = Cilla(context)

    fun available() = Persona.entries.filter { cilla.has(it.voice) }
    fun begin() = ++turn
    fun stop() { turn++ }

    fun speak(mine: Int, text: String, onStart: () -> Unit, onLevel: (Float) -> Unit) = worker.execute {
        val voice = persona.voice
        if (mine != turn || !cilla.has(voice)) return@execute
        var track: AudioTrack? = null
        try {
            cilla.speak(text, voice) { a ->
                if (mine != turn) return@speak false
                val t = track ?: AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(24000).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(24000 / 5 * 4).build().also { track = it; onStart(); it.play() }
                onLevel(rms(a, 0, a.size))
                t.write(a, 0, a.size, AudioTrack.WRITE_BLOCKING)
                true
            }
            if (mine == turn) track?.let { it.stop(); Thread.sleep(150) }
        } catch (e: Throwable) {
            android.util.Log.e("Gooshyar", "cilla", e); lastError = e.message
        } finally { track?.release() }
    }

    /** Runs [onEnd] after everything queued before it. */
    fun finish(onEnd: () -> Unit) = worker.execute { onEnd() }

    fun say(text: String, onStart: () -> Unit, onLevel: (Float) -> Unit, onEnd: () -> Unit) {
        speak(begin(), text, onStart, onLevel)
        finish(onEnd)
    }
}
