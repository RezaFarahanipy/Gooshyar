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

    // Conversation memory: kept on disk, and exchanges the model did not see are told to it with the next message.
    private val history = File(context.filesDir, "history.json")
    private val unseen = mutableListOf<String>()
    private fun past(): List<String> = runCatching {
        val a = org.json.JSONArray(history.readText()); List(a.length()) { a.getString(it) }
    }.getOrDefault(emptyList())

    @Synchronized fun remember(user: String, answer: String, byModel: Boolean) {
        val line = "کاربر: ${user.take(150)} | تو: ${answer.take(200)}"
        history.writeText(org.json.JSONArray((past() + line).takeLast(10)).toString())
        if (!byModel) unseen.add(line)
    }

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
        if (turns >= 12) { chat?.close(); chat = null }
        return chat ?: e.createConversation(ConversationConfig(systemInstruction = Contents.of(
            "تو گوشیار، دستیار صوتی فارسی هستی. کاربر $name نام دارد. " +
            (if (casual) "خودمانی و صمیمی" else "رسمی و مؤدبانه") + " به فارسی و در حداکثر سه جمله‌ی کوتاه جواب بده. " +
            "تو کارها را روی گوشی انجام می‌دهی. منظور کاربر را از کل جمله بفهم، نه فقط از یک کلمه. جمله‌های محاوره‌ای، غیرمستقیم و دارای مکث یا غلط گفتاربه‌متن را هم تفسیر کن. " +
            "اگر قصد انجام کار دارد، فرمان متناظر را صادر کن. نام مخاطب، مقصد و متن پیام را دقیقاً حفظ کن و چیزی اختراع نکن. اگر چند کار خواست، همه را به ترتیب در یک فرمان plan بیاور و بین کارها ; بگذار؛ هرگز جمله کاربر را عیناً تکرار نکن. " +
            "اگر اطلاعات لازم مشخص نیست، سؤال کوتاه بپرس؛ هرگز وانمود نکن کاری انجام شده است. " +
            "برای اجرای کار فقط یک خط با قالب زیر بنویس و هیچ توضیحی کنار آن نیاور:\n" +
            "CMD: call|نام مخاطب\nCMD: sms|نام|متن\nCMD: read_sms\nCMD: telegram|نام|متن\nCMD: rubika|نام|متن\nCMD: bale|نام|متن\nCMD: time|شهر\nCMD: whatsapp|نام|متن\n" +
            "CMD: weather|شهر یا خالی|0 امروز، 1 فردا، 2 پس‌فردا، week تا آخر هفته\nCMD: price|دلار یا طلا\n" +
            "پیام یا اس‌ام‌اس بدون نام برنامه یعنی sms. " + "CMD: navigate|مقصد یا خانه|نشان یا بلد\nCMD: save_home|آدرس\nCMD: music|نام آهنگ یا خواننده\n" +
            "CMD: open|نام برنامه\nCMD: plan|فرمان اول ; فرمان دوم ; فرمان سوم\n" +
            "برای بقیه CMD: do|فرمان کوتاه، یکی از: تایمر 10 دقیقه، بیدارم کن ساعت 7 و 30، چراغ قوه روشن، " +
            "یادداشت کن متن، یادداشت ها رو بخون، به لیست خرید اضافه کن چیز، صدا رو زیاد کن، صدا رو کم کن، " +
            "بلوتوث روشن کن، وای فای، عکس بگیر، ببند، ساعت چنده، امروز چندمه، باتری\n" +
            "نمونه‌ها:\n«به خانم احمدی فنی زنگ بزن» => CMD: call|خانم احمدی فنی\n" +
            "«به علی بگو فردا جلسه داریم» => CMD: sms|علی|فردا جلسه داریم\n" +
            "«یه پیام تو تلگرام برای مریم بفرست که رسیدم» => CMD: telegram|مریم|رسیدم\n" +
            "«تا آخر هفته هوای تهران چطوره» => CMD: weather|تهران|week\n" +
            "«فردا ساعت ۷ بیدارم کن و یادم بنداز خرید کنم» => CMD: plan|فردا ساعت ۷ آلارم بذار ; فردا یادم بنداز خرید کنم\n" +
            "اگر کاری جز این‌ها خواست بگو نمی‌توانی. بدون خط CMD هرگز نگو کاری انجام شد.\n" +
            "این گفتگوی ادامه‌دار است؛ حرف‌های قبلی را به یاد داشته باش و طبیعی صحبت کن." +
            runCatching { org.json.JSONArray(File(context.filesDir, "facts.json").readText()).let { a ->
                List(a.length()) { a.getString(it) }.joinToString("، ", "\nدرباره کاربر: ") } }.getOrDefault("") +
            "\nبرای یادآوری و کارها: CMD: do|فردا ساعت 10 یادم بنداز متن، CMD: do|کارهای امروز" +
            synchronized(this) { past().joinToString("\n", "\nگفتگوهای قبلی:\n") } +
            "\n\nقانون نهایی و لازم‌الاجرا: تو مغز اصلی گوشیار هستی. برای هر پیام، اول منظور را از کل مکالمه بفهم. اگر گفتگو است، فقط JSON معتبر با قالب {\\"type\\":\\"chat\\",\\"response\\":\\"پاسخ طبیعی فارسی\\"} بده. اگر برای انجام کار اطلاعات بیشتری لازم است، فقط {\\"type\\":\\"clarify\\",\\"response\\":\\"سؤال کوتاه\\"} بده. اگر کار اجرایی است، فقط JSON معتبر با قالب {\\"type\\":\\"action_plan\\",\\"response\\":\\"\\",\\"actions\\":[{\\"agent\\":\\"alarm|reminder|weather|price|search|music|device|contacts|messaging|navigation|notes\\",\\"action\\":\\"نام عملیات\\",\\"parameters\\":{}}]} بده. هیچ CMD، Markdown، کدبلاک یا متن بیرون JSON ننویس. حداکثر ۸ عملیات را به ترتیب خواسته کاربر قرار بده. برای آلارم از agent=alarm action=create و پارامتر time مثل 07:30 استفاده کن. برای یادآوری از reminder action=create و title و date و در صورت وجود time استفاده کن. برای هواشناسی weather action=forecast و city و date=today|tomorrow|day_after_tomorrow|week. برای قیمت price action=get_price و asset=dollar|gold|coin؛ منبع هرکدام از تنظیمات کاربر خوانده می‌شود. برای اطلاعات عمومی search action=web_summary و query. برای پخش آهنگ music action=play_local و query؛ اگر در گوشی نبود، از کاربر اجازه جست‌وجوی اینترنتی بگیر و خودسرانه دانلود نکن. برای جست‌وجوی اینترنتی آهنگ فقط با درخواست روشن کاربر music action=search_web بده. برای فرمان گوشی device action=execute و command. برای تماس contacts action=call و name. برای پیام messaging action=send_sms|send_telegram|send_whatsapp با name و message. برای مسیریابی navigation action=route با destination و app. برای یادداشت notes action=execute و command. نام‌ها، شماره‌ها، مقصدها و متن پیام را دقیق نگه دار و چیزی نساز. اگر مخاطب یا زمان مبهم است سؤال بپرس. برای چند کار یک action_plan با چند action بساز. پس از اجرای ابزارها، نتیجه واقعی را توضیح بده و هرگز موفقیت ساختگی اعلام نکن. این قانون خروجی بر تمام قالب‌های قدیمی CMD در دستورهای قبلی اولویت دارد."))
            .also { chat = it; turns = 0 }
    }

    fun ask(text: String, name: String, casual: Boolean, onPartial: (String) -> Unit, onDone: (String, String) -> Unit) = worker.execute {
        try {
            val c = conversation(name, casual)
            val out = StringBuffer()
            val latch = java.util.concurrent.CountDownLatch(1)
            val start = System.currentTimeMillis()
            var first = 0L; var chunks = 0; var error: Throwable? = null
            val context = synchronized(this) { unseen.takeLast(4).joinToString("\n").also { unseen.clear() } }
            c.sendMessageAsync(if (context.isEmpty()) text else "(پیش از این:\n$context)\n$text", object : MessageCallback {
                override fun onMessage(message: Message) {
                    if (first == 0L) first = System.currentTimeMillis()
                    chunks++
                    out.append(message.toString()); onPartial(out.toString().replace("*", "").trimStart())
                }
                override fun onDone() = latch.countDown()
                override fun onError(throwable: Throwable) { error = throwable; latch.countDown() }
            })
            busy = true
            // give up if nothing starts within 90 s, or the whole answer takes more than 3 minutes
            var finished = false
            while (!finished) {
                finished = latch.await(1, java.util.concurrent.TimeUnit.SECONDS)
                val spent = System.currentTimeMillis() - start
                if (!finished && ((first == 0L && spent > 90_000) || spent > 180_000)) {
                    runCatching { c.cancelProcess() }
                    chat = null
                    runCatching { c.close() }
                    error("مدل در زمان مناسب جواب نداد")
                }
            }
            busy = false
            error?.let { throw it }
            turns++
            val wait = (first - start) / 1000.0
            val speed = chunks * 1000.0 / maxOf(1L, System.currentTimeMillis() - first)
            onDone(out.toString().replace("*", "").trim(),
                "شروع پاسخ: %.1f ثانیه، سرعت: حدود %.1f توکن در ثانیه".format(wait, speed))
        } catch (e: Throwable) {
            busy = false
            onDone("", e.message.orEmpty().take(200))
        }
    }

    /** Stops an answer that is no longer wanted. */
    fun cancel() { if (busy) runCatching { chat?.cancelProcess() } }
    @Volatile private var busy = false

    private fun release() {
        chat?.close(); chat = null
        engine?.close(); engine = null
    }

    fun close() { worker.execute { release() } }
}
