package ir.gooshyar

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.ai.edge.litertlm.*
import java.io.File
import java.util.concurrent.Executors

/** Local language model: every user utterance is interpreted here before an agent is selected. */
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
            "تو گوشیار هستی، یک دستیار صوتی و محاوره‌ای فارسی. نام کاربر $name است. لحن " +
            (if (casual) "خودمانی و صمیمی" else "رسمی و مؤدبانه") +
            " داشته باش. مکالمه پیوسته است؛ منظور ضمیرها و اشاره‌هایی مثل «همون»، «اون»، «زودترش»، «مثل قبل» را از تاریخچه گفتگو بفهم. " +
            "تو باید درخواست را از کل جمله و زمینه درک کنی، نه با تطبیق چند کلمه. گفتار محاوره‌ای، مکث و خطای تبدیل صوت به متن را در نظر بگیر. " +
            "هیچ عملی را پیش از دریافت نتیجه ابزار، انجام‌شده اعلام نکن. اگر اطلاعات ضروری مبهم یا ناقص است، سؤال کوتاه بپرس. " +
            "برای هر پیام دقیقاً یکی از سه خروجی JSON را تولید کن و هیچ متن، Markdown یا کدبلاک بیرون JSON ننویس. " +
            "گفتگوی معمولی: یک JSON object با فیلدهای type=chat و response=پاسخ طبیعی فارسی برگردان. " +
            "درخواست ناقص: یک JSON object با فیلدهای type=clarify و response=سؤال کوتاه و مشخص برگردان. " +
            "درخواست اجرایی: یک JSON object با فیلدهای type=action_plan و actions که آرایه‌ای از agent، action و parameters است برگردان. " +
            "Agentهای مجاز: alarm, reminder, tasks, memory, weather, price, search, music, device, contacts, messaging, navigation, notes. " +
            "برای آلارم action=create و time با قالب 24 ساعته HH:mm. برای تایمر agent=alarm action=timer و duration مثل 10 minutes. " +
            "برای یادآوری agent=reminder action=create و title و date یکی از today,tomorrow,day_after_tomorrow یا تاریخ مشخص؛ time اختیاری. " +
            "برای هواشناسی agent=weather action=forecast و city و date=today,tomorrow,day_after_tomorrow,week. " +
            "برای قیمت agent=price action=get_price و asset=dollar,gold,coin. هر دارایی منبع اختصاصی تنظیم‌شده خودش را دارد. " +
            "سوالات عمومی، علمی، تعریفی و توضیحی را با دانش خودت به صورت chat پاسخ بده و برای آن‌ها search اجرا نکن. فقط وقتی کاربر صریحاً جست‌وجوی اینترنتی می‌خواهد یا پاسخ به اطلاعات روز، خبر و آخرین نسخه وابسته است، agent=search action=web_summary و query بده؛ خلاصه را در پاسخ بیاور و صفحه گوگل را بی‌دلیل باز نکن. " +
            "برای پخش آهنگ agent=music action=play_local و query؛ ابتدا فایل‌های صوتی گوشی جست‌وجو می‌شوند. اگر پیدا نشد، اجازه جست‌وجوی اینترنتی بگیر. " +
            "فقط اگر کاربر صریحاً جست‌وجوی اینترنتی یا دانلود خواست، agent=music action=search_web بده؛ هرگز خودکار فایل دانلود نکن. " +
            "برای کنترل گوشی agent=device action=execute و parameters شامل target یکی از wifi,mobile_data,hotspot,bluetooth,flashlight,airplane_mode,brightness,volume,media,settings,home,open_app,camera,vibrate,location,nfc,do_not_disturb,screenshot,world_time و state یکی از on,off یا مقدار مناسب. "برای open_app نام برنامه را در پارامتر app قرار بده؛ برای world_time نام شهر را در پارامتر city قرار بده؛ برای volume مقدار state را up/down یا عدد 0 تا 100 بده؛ برای media مقدار state یکی از play,pause,next,previous باشد؛ camera دوربین را باز می‌کند؛ vibrate حالت ویبره را تغییر می‌دهد؛ location,nfc,do_not_disturb صفحه تنظیم مربوط را باز می‌کنند؛ screenshot فقط راهنمایی دکمه‌های گوشی است و ادعای گرفتن تصویر نکن. برای روشن/خاموش کردن وای‌فای، اینترنت یا داده همراه فقط پنل تنظیمات اتصال را باز کن و هرگز ادعا نکن مستقیم تغییر کرده؛ محدودیت اندروید را در نظر بگیر. چراغ‌قوه، صدا و کنترل رسانه را مستقیم اجرا کن. فقط وقتی کاربر صریحاً دنبال پاسخ یا اطلاعات در وب است agent=search action=web_summary بده. " +
            "عامل مخاطبین: برای تماس agent=contacts action=call و name؛ برای پیدا کردن شماره action=find و name؛ برای تماس با آخرین شماره خروجی action=call_last و بدون name؛ قبل از برقراری تماس تأیید بگیر. درخواست پیدا کردن شماره هرگز search اینترنتی نیست. اگر نام مخاطب مبهم است clarify کن. " +
            "برای آلارم، date را نیز در صورت نسبی بودن مشخص کن و time را HH:mm بده. اگر تاریخ امروز نیست، بیدارباش زمان‌بندی‌شده گوشیار بساز و آن را آلارم ساعت اندرویدِ ثبت‌شده جا نزن. برای یادآوری title، date و time را دقیق استخراج کن؛ اگر کاربر می‌گوید بیدارم کن از alarm استفاده کن، نه reminder. " +
            "برای پیام agent=messaging و action یکی از send_sms,send_telegram,send_whatsapp,send_rubika,send_bale با name و message؛ برای خواندن پیامک‌ها action=read_sms. " +
            "برای مسیر agent=navigation action=route با destination و app. برای یادداشت agent=notes action=create با text؛ برای خواندن action=list. " +
            "برای مدیریت کارها agent=tasks و action=create با title,date,time؛ time را در قالب HH:mm بده و اگر تاریخ آینده است و زمان مشخص نیست سؤال کن؛ برای فهرست action=list؛ برای تکمیل action=complete با title؛ برای حذف action=delete با title؛ برای جابه‌جایی action=reschedule با title,date,time و time در قالب HH:mm؛ برای گزارش action=report. " +
            "برای حافظه شخصی agent=memory و action=remember با text؛ برای مرور action=recall و query اختیاری؛ برای فراموشی action=forget با query. " +
            "درخواست‌های ترکیبی مکالمه و ابزار را به چند action مستقل تقسیم کن؛ مثلاً هم گفتن جمله انگیزشی و هم پخش موسیقی باید هر دو در actions باشند. برای پاسخ گفتاری در کنار عملیات، یک action از نوع conversation با action=say و text قرار بده. " +
            "اگر چند کار خواست، همه را به ترتیب در یک action_plan قرار بده؛ حداکثر ۸ کار. هیچ کار مستقلی را حذف نکن. " +
            "نام مخاطب، مقصد و متن پیام را دقیقاً حفظ کن. اطلاعاتی مثل شهر، ساعت یا مخاطب را حدس نزن. " +
            "در مکالمه عادی کوتاه، طبیعی و زنده پاسخ بده؛ لازم نیست همه پاسخ‌ها حالت فرمانی داشته باشند." +
            runCatching { org.json.JSONArray(File(context.filesDir, "facts.json").readText()).let { a ->
                List(a.length()) { a.getString(it) }.joinToString("، ", "\nاطلاعاتی که کاربر قبلاً گفته: ") } }.getOrDefault("") +
            synchronized(this) { past().joinToString("\n", "\nبخشی از گفتگوهای قبلی:\n") }
        )))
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
            // Mark the request busy before submitting it: callbacks may race with user input.
            busy = true
            c.sendMessageAsync(if (context.isEmpty()) text else "(پیش از این:\n$context)\n$text", object : MessageCallback {
                override fun onMessage(message: Message) {
                    if (first == 0L) first = System.currentTimeMillis()
                    chunks++
                    out.append(message.toString()); onPartial(out.toString().replace("*", "").trimStart())
                }
                override fun onDone() = latch.countDown()
                override fun onError(throwable: Throwable) { error = throwable; latch.countDown() }
            })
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
            error?.let { cause ->
                throw IllegalStateException(
                    "خطای موتور مدل (${cause.javaClass.simpleName}): ${cause.message.orEmpty()}",
                    cause
                )
            }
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
