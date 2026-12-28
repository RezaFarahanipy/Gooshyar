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

/** Offline Persian speech (Piper voice). */
class Speaker(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    private var tts: OfflineTts? = null
    @Volatile private var turn = 0

    private fun copy(path: String) {
        val out = File(context.filesDir, path)
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) context.assets.open(path).use { i -> out.outputStream().use { i.copyTo(it) } }
        else { out.mkdirs(); children.forEach { copy("$path/$it") } }
    }

    private fun load(): OfflineTts = tts ?: run {
        val ready = File(context.filesDir, "voice.ready")
        if (!ready.exists()) { copy("voice"); ready.createNewFile() }
        val dir = File(context.filesDir, "voice").path
        val vits = OfflineTtsVitsModelConfig().apply {
            model = "$dir/model.onnx"; tokens = "$dir/tokens.txt"; dataDir = "$dir/espeak-ng-data"
        }
        val config = OfflineTtsConfig().apply { model = OfflineTtsModelConfig().apply { this.vits = vits; numThreads = 2 } }
        OfflineTts(null, config).also { tts = it }
    }

    fun stop() { turn++ }

    fun say(text: String, onStart: () -> Unit, onLevel: (Float) -> Unit, onEnd: () -> Unit) {
        val mine = ++turn
        worker.execute {
            var track: AudioTrack? = null
            try {
                val audio = load().generate(text, 0, 1.0f)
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
