package ir.gooshyar

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object Native {
    init { System.loadLibrary("gooshyar") }
    external fun load(asr: String, vad: String): Long
    external fun start(model: Long): Long
    external fun push(session: Long, pcm: FloatArray, n: Int): String
    external fun finish(session: Long): String
}

class AsrEngine(private val context: Context) {
    private var model = 0L
    private var current = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor()

    private fun asset(name: String): String {
        val out = File(context.filesDir, name)
        if (!out.exists()) {
            val tmp = File(context.filesDir, "$name.tmp")
            context.assets.open(name).use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(out)
        }
        return out.path
    }

    fun stop() { current.set(false) }

    /** Callbacks come from the recording thread. */
    @SuppressLint("MissingPermission")
    fun listen(onText: (String) -> Unit, onDone: (String) -> Unit, onError: (String) -> Unit, onLevel: (Float) -> Unit) {
        current.set(false)
        val running = AtomicBoolean(true)
        current = running
        worker.execute {
            var recorder: AudioRecord? = null
            try {
                if (model == 0L) model = Native.load(asset("asr.tzf").also { File(context.filesDir, "fa.tzf").delete() }, asset("silero_vad.onnx"))
                check(model != 0L) { "مدل بارگذاری نشد" }
                val session = Native.start(model)
                check(session != 0L) { "شروع تشخیص ممکن نشد" }
                val done = StringBuilder()
                var partial = ""
                var ended = false
                var eou = false
                var heard = ""
                fun words(a: JSONArray, into: StringBuilder) {
                    for (i in 0 until a.length()) {
                        val w = a.getJSONObject(i)
                        if (into.isNotEmpty() && !w.optBoolean("join")) into.append(' ')
                        into.append(w.getString("text"))
                    }
                }
                fun handle(json: String) {
                    val events = JSONArray(json)
                    for (i in 0 until events.length()) {
                        val e = events.getJSONObject(i)
                        when (e.getString("type")) {
                            "commit" -> { words(e.getJSONArray("words"), done); partial = "" }
                            "partial" -> partial = StringBuilder().also {
                                words(e.getJSONArray("open"), it); words(e.getJSONArray("tail"), it)
                            }.toString()
                            "eou" -> if (e.getDouble("p") > 0.5) eou = true
                        }
                    }
                    heard = "$done $partial".trim()
                    onText(heard)
                }
                try {
                    val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                    val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, 64000))
                    recorder = r
                    check(r.state == AudioRecord.STATE_INITIALIZED) { "میکروفون در دسترس نیست" }
                    r.startRecording()
                    check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "میکروفون دست برنامه‌ی دیگری است" }
                    val buf = FloatArray(1600)
                    var total = 0
                    var last = ""
                    var changedAt = 0
                    while (running.get() && !ended && total < 16000 * 30) {
                        val n = r.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                        check(n >= 0) { "خطای میکروفون" }
                        total += n
                        onLevel(rms(buf, 0, n))
                        handle(Native.push(session, buf, n))
                        if (heard != last) { if (total - changedAt > 14400) eou = false; last = heard; changedAt = total }
                        // 1.4 s without new words ends the sentence; 7 s of nothing gives up.
                        val quiet = total - changedAt
                        ended = heard.isNotEmpty() && (quiet > 30400 || (eou && quiet > 14400))
                        if (heard.isEmpty() && total > 16000 * 7) ended = true
                    }
                    r.stop()
                    handle(Native.push(session, FloatArray(8000), 8000)) // flush the last word
                } finally {
                    handle(Native.finish(session))
                }
                onDone(heard)
            } catch (e: Exception) {
                onError(e.message ?: "خطا")
            } finally {
                recorder?.release()
                running.set(false)
            }
        }
    }
}
