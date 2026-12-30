package ir.gooshyar

import android.content.Context
import android.media.*
import com.k2fsa.sherpa.onnx.*
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.sqrt

fun rms(a: FloatArray, from: Int, n: Int): Float {
    var s = 0f
    for (i in from until from + n) s += a[i] * a[i]
    return if (n > 0) sqrt(s / n) else 0f
}

enum class Persona(val title: String, val voice: String, val pitch: Float, val speed: Float) {
    MUSA("موسی", "musa", 1.0f, 1.0f),
    KHADIJAH("خدیجه", "khadijah", 1.0f, 1.0f),
    WIZARD("جادوگر پیر", "musa", 0.78f, 0.88f),
    FAIRY("پری کوچولو", "khadijah", 1.3f, 1.05f),
    GIANT("غول چراغ", "musa", 0.65f, 0.92f),
    PARISA("پریسا ✨", "cilla:parisa", 1.0f, 1.0f),
    CILLA_WOMAN("سیلا زن ✨", "cilla:voice1", 1.0f, 1.0f),
    CILLA_MAN("سیلا مرد ✨", "cilla:voice2", 1.0f, 1.0f)
}

// Ezafe (the short "e" linking two words) is not written in Persian, so the voice skips it.
// These are the phrases of the app's own replies; the text on screen stays unchanged.
private val ezafe = listOf("آلارم ساعت" to "آلارمِ ساعتِ", "ساعت " to "ساعتِ ", "هوای " to "هوایِ ",
    "لیست خرید" to "لیستِ خرید", "چراغ قوه" to "چراغِ قوه", "صفحه‌ی اصلی" to "صفحه‌یِ اصلی",
    "احتمال بارش" to "احتمالِ بارش", "تنظیمات " to "تنظیماتِ ", "حالت پرواز" to "حالتِ پرواز",
    "فرم مخاطب جدید" to "فرمِ مخاطبِ جدید", "متن پیام" to "متنِ پیام", "دوربین فیلم" to "دوربینِ فیلم",
    "شماره‌ی " to "شماره‌یِ ", "برنامه‌ی " to "برنامه‌یِ ", "دستیار صوتی تو" to "دستیارِ صوتیِ تو",
    "دستیار صوتی" to "دستیارِ صوتی", "اسم تو" to "اسمِ تو", "روی ویبره" to "رویِ ویبره",
    "جناب " to "جنابِ ", "مجوز این" to "مجوزِ این", "هوش مصنوعی" to "هوشِ مصنوعی")

fun spoken(text: String) = ezafe.fold(text) { acc, (plain, marked) -> acc.replace(plain, marked) }

/** Offline Persian speech (Matcha voices). */
class Speaker(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    private var tts: OfflineTts? = null
    private var loaded = ""
    @Volatile var lastError: String? = null
    @Volatile var persona = Persona.MUSA
    @Volatile private var turn = 0

    private fun copy(path: String) {
        val out = File(context.filesDir, path)
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) context.assets.open(path).use { i -> out.outputStream().use { i.copyTo(it) } }
        else { out.mkdirs(); children.forEach { copy("$path/$it") } }
    }

    private fun load(voice: String): OfflineTts {
        tts?.let { if (loaded == voice) return it else it.release() }
        tts = null
        val ready = File(context.filesDir, "voice4.ready")
        if (!ready.exists()) { File(context.filesDir, "voice").deleteRecursively(); copy("voice"); ready.createNewFile() }
        val dir = File(context.filesDir, "voice").path
        val matcha = OfflineTtsMatchaModelConfig().apply {
            acousticModel = "$dir/$voice.onnx"; vocoder = "$dir/vocos.onnx"
            tokens = "$dir/$voice.txt"; dataDir = "$dir/espeak-ng-data"
        }
        val config = OfflineTtsConfig().apply { model = OfflineTtsModelConfig().apply { this.matcha = matcha; numThreads = 4 } }
        return OfflineTts(null, config).also { tts = it; loaded = voice }
    }

    val cilla = Cilla(context)
    /** Personas that can speak now: the Cilla ones need their files imported. */
    fun available() = Persona.entries.filter { !it.voice.startsWith("cilla:") || cilla.has(it.voice.substringAfter(':')) }

    fun stop() { turn++ }

    private fun player(rate: Int) = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(rate / 5 * 4).build()

    private fun sayCilla(text: String, voice: String, mine: Int, onStart: () -> Unit, onLevel: (Float) -> Unit) {
        val t = player(24000)
        try {
            var started = false
            cilla.speak(text, voice) { a ->
                if (mine != turn) return@speak false
                if (!started) { started = true; onStart(); t.play() }
                onLevel(rms(a, 0, a.size))
                t.write(a, 0, a.size, AudioTrack.WRITE_BLOCKING)
                true
            }
            if (mine == turn && started) { t.stop(); Thread.sleep(250) }
        } finally { t.release() }
    }

    fun say(text: String, onStart: () -> Unit, onLevel: (Float) -> Unit, onEnd: () -> Unit) {
        val mine = ++turn
        worker.execute {
            var track: AudioTrack? = null
            try {
                var who = persona
                if (who.voice.startsWith("cilla:")) {
                    val voice = who.voice.substringAfter(':')
                    try {
                        if (cilla.has(voice)) { sayCilla(text, voice, mine, onStart, onLevel); return@execute }
                    } catch (e: Throwable) { android.util.Log.e("Gooshyar", "cilla", e); lastError = e.message }
                    who = Persona.KHADIJAH // still answer if Cilla cannot
                }
                val audio = load(who.voice).generate(spoken(text), 0, who.speed)
                if (mine == turn) {
                    val rate = audio.sampleRate
                    val t = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(rate / 5 * 4).build()
                    track = t
                    t.playbackParams = PlaybackParams().setPitch(who.pitch).setSpeed(1f)
                    onStart()
                    t.play()
                    val s = audio.samples
                    var i = 0
                    while (i < s.size && mine == turn) {
                        val n = minOf(rate / 20, s.size - i)
                        onLevel(rms(s, i, n))
                        t.write(s, i, n, AudioTrack.WRITE_BLOCKING)
                        i += n
                    }
                    if (mine == turn) { t.stop(); Thread.sleep(250) }
                }
            } catch (e: Exception) {
                android.util.Log.e("Gooshyar", "tts", e)
            } finally {
                track?.release()
                onEnd()
            }
        }
    }
}
