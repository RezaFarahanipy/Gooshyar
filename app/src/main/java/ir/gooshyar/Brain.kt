package ir.gooshyar

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.ai.edge.litertlm.*
import java.io.File
import java.util.concurrent.Executors

/** Optional local model (a .litertlm file) for sentences the rules do not understand. */
class Brain(private val context: Context) {
    private val file = File(context.filesDir, "model.litertlm")
    private val worker = Executors.newSingleThreadExecutor()
    private var engine: Engine? = null
    private var chat: Conversation? = null
    private var turns = 0
    val ready get() = file.exists()

    /** Copies the picked file into app storage. [status] is called from the worker thread. */
    fun import(uri: Uri, status: (String) -> Unit) = worker.execute {
        val tmp = File(context.filesDir, "model.tmp")
        try {
            var name = ""; var size = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use {
                if (it.moveToFirst()) {
                    name = it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                    size = it.getLong(it.getColumnIndexOrThrow(OpenableColumns.SIZE))
                }
            }
            require(name.endsWith(".litertlm")) { "فایل باید با .litertlm تمام شود" }
            release()
            file.delete()
            require(context.filesDir.usableSpace > size + 200_000_000) { "فضای خالی کافی نیست" }
            context.contentResolver.openInputStream(uri)!!.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var done = 0L; var shown = -1L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val percent = if (size > 0) done * 100 / size else 0
                        if (percent / 5 != shown) { shown = percent / 5; status("در حال کپی مدل: $percent٪") }
                    }
                }
            }
            check(tmp.renameTo(file))
            status("مدل آماده شد")
        } catch (e: Exception) {
            tmp.delete()
            status("مدل اضافه نشد: ${e.message}")
        }
    }

    private fun conversation(name: String, casual: Boolean): Conversation {
        val e = engine ?: Engine(EngineConfig(modelPath = file.path, backend = Backend.CPU(),
            cacheDir = context.cacheDir.path)).also { it.initialize(); engine = it }
        if (turns >= 8) { chat?.close(); chat = null }
        return chat ?: e.createConversation(ConversationConfig(systemInstruction = Contents.of(
            "تو گوشیار، دستیار صوتی فارسی هستی. کاربر $name نام دارد. " +
            (if (casual) "خودمانی و صمیمی" else "رسمی و مؤدبانه") + " به فارسی و در حداکثر سه جمله‌ی کوتاه جواب بده. " +
            "تو کارها را روی گوشی انجام می‌دهی. اگر کاربر کاری یا اطلاعاتی از این فهرست می‌خواهد، حتی با جمله‌ی غیرمستقیم، " +
            "فقط یک خط بنویس:\n" +
            "CMD: call|نام مخاطب\nCMD: sms|نام|متن\nCMD: read_sms\nCMD: telegram|نام|متن\nCMD: whatsapp|نام|متن\n" +
            "CMD: weather|شهر یا خالی|0 امروز، 1 فردا، 2 پس‌فردا، week تا آخر هفته\nCMD: price|دلار یا طلا\n" +
            "CMD: navigate|مقصد یا خانه|نشان یا بلد\nCMD: save_home|آدرس\nCMD: music|نام آهنگ یا خواننده\n" +
            "CMD: open|نام برنامه\n" +
            "برای بقیه CMD: do|فرمان کوتاه، یکی از: تایمر 10 دقیقه، بیدارم کن ساعت 7 و 30، چراغ قوه روشن، " +
            "یادداشت کن متن، یادداشت ها رو بخون، به لیست خرید اضافه کن چیز، صدا رو زیاد کن، صدا رو کم کن، " +
            "بلوتوث روشن کن، وای فای، عکس بگیر، ببند، ساعت چنده، امروز چندمه، باتری\n" +
            "نمونه: «تا آخر هفته هوای تهران چطوره» => CMD: weather|تهران|week\n" +
            "اگر کاری جز این‌ها خواست بگو نمی‌توانی و ادعا نکن انجام داده‌ای.")))
            .also { chat = it; turns = 0 }
    }

    fun ask(text: String, name: String, casual: Boolean, onPartial: (String) -> Unit, onDone: (String, String) -> Unit) = worker.execute {
        try {
            val c = conversation(name, casual)
            val out = StringBuffer()
            val latch = java.util.concurrent.CountDownLatch(1)
            val start = System.currentTimeMillis()
            var first = 0L; var chunks = 0; var error: Throwable? = null
            c.sendMessageAsync(text, object : MessageCallback {
                override fun onMessage(message: Message) {
                    if (first == 0L) first = System.currentTimeMillis()
                    chunks++
                    out.append(message.toString()); onPartial(out.toString())
                }
                override fun onDone() = latch.countDown()
                override fun onError(throwable: Throwable) { error = throwable; latch.countDown() }
            })
            latch.await()
            error?.let { throw it }
            turns++
            val wait = (first - start) / 1000.0
            val speed = chunks * 1000.0 / maxOf(1L, System.currentTimeMillis() - first)
            onDone(out.toString().replace("*", "").trim(),
                "شروع پاسخ: %.1f ثانیه، سرعت: حدود %.1f توکن در ثانیه".format(wait, speed))
        } catch (e: Throwable) {
            onDone("مدل نتوانست جواب بدهد", e.message.orEmpty().take(200))
        }
    }

    private fun release() {
        chat?.close(); chat = null
        engine?.close(); engine = null
    }

    fun close() { worker.execute { release() } }
}
