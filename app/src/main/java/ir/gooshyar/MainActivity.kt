package ir.gooshyar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val engine by lazy { AsrEngine(applicationContext) }
    private val chat = mutableStateListOf<String>()
    private var live by mutableStateOf("")
    private var listening by mutableStateOf(false)
    private var mode by mutableStateOf(Mode.IDLE)
    private var level by mutableFloatStateOf(0f)
    private var muted by mutableStateOf(false)
    private val speaker by lazy { Speaker(applicationContext) }
    private val assistant by lazy { Assistant(this) }
    private val agentExecutor by lazy { AgentExecutor(applicationContext, assistant, ::priceChannel) }
    private var pendingPlan: List<AgentCall>? = null
    private var pendingPlanIndex = 0
    private var pendingPlanResults = mutableListOf<String>()
    private val prefs by lazy { getSharedPreferences("gooshyar", MODE_PRIVATE) }
    private var persona by mutableStateOf(Persona.PARISA)
    private var resumed = false
    private val brain by lazy { Brain(applicationContext) }
    private var request = 0
    private var said = ""
    private var personas by mutableStateOf(listOf<Persona>())
    private val voicePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            live = "در حال کپی صدای سیلا…"
            kotlin.concurrent.thread {
                val message = speaker.cilla.import(uris)
                runOnUiThread { live = ""; chat.add(0, message); personas = speaker.available() }
            }
        }
    }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) brain.import(uri) { s -> runOnUiThread { live = s } }
    }
    private var settings by mutableStateOf(false)
    private var modelClarificationPending = false
    private var theme by mutableStateOf(ThemeChoice.SYSTEM)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val again = assistant.retry
        assistant.retry = null
        when {
            again != null && granted.values.all { it } -> {
                val result = again()
                if (result.isNotBlank()) dispatch(result, "", false)
            }
            again != null -> { assistant.cancel(); reply("بدون این مجوز نمی‌توانم. از تنظیمات گوشی هم می‌شود آن را داد") }
            granted[Manifest.permission.RECORD_AUDIO] == true -> toggle()
        }
    }

    private fun toggle() {
        if (listening) { engine.stop(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        speaker.stop()
        request++
        // Starting microphone capture must not cancel an in-flight model generation.
        listening = true
        live = ""
        mode = Mode.LISTENING
        buzz()
        engine.listen(
            onText = { s -> runOnUiThread { live = s } },
            onDone = { s -> runOnUiThread {
                listening = false; live = ""; level = 0f; mode = Mode.THINKING
                if (s.isEmpty()) { assistant.cancel(); mode = Mode.IDLE }
                else {
                    chat.add(0, "شما: $s")
                    said = s
                    if (assistant.expecting) {
                        val answer = assistant.answerPending(s)
                        val plan = pendingPlan
                        if (plan != null) {
                            val next = pendingPlanIndex
                            val results = pendingPlanResults.toMutableList().apply { if (answer.isNotBlank()) add(answer) }
                            pendingPlan = null
                            pendingPlanResults.clear()
                            runAgentPlan(plan, next, results)
                        } else dispatch(answer, s, false)
                    } else if (brain.ready) {
                        modelClarificationPending = false
                        think(s)
                    } else {
                        reply("برای فهم و اجرای فرمان‌ها، ابتدا مدل محلی را از تنظیمات وارد کن.")
                    }
                }
            } },
            onError = { m -> runOnUiThread { listening = false; live = ""; level = 0f; mode = Mode.IDLE; chat.add(0, m) } },
            onLevel = { v -> runOnUiThread { level = v } })
    }

    private val contactPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val name = picking
        val uri = result.data?.data
        if (name != null && uri != null) reply(assistant.learn(name, uri))
        picking = null
    }
    private var picking: String? = null

    private fun priceChannel(asset: String): String {
        val key = when {
            asset.contains("طلا", true) || asset.equals("gold", true) -> "channel_gold"
            asset.contains("سکه", true) || asset.equals("coin", true) -> "channel_coin"
            else -> "channel_dollar"
        }
        return if (key == "channel_dollar") prefs.getString(key, null)?.takeIf { it.isNotBlank() } ?: prefs.getString("channel", "").orEmpty()
            else prefs.getString(key, "").orEmpty()
    }

    private fun dispatch(answer: String, said: String, useModel: Boolean) {
        assistant.pickFor?.let {
            assistant.pickFor = null
            picking = it
            contactPicker.launch(Intent(Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
            return
        }
        assistant.needed?.let {
            assistant.needed = null
            mode = Mode.IDLE
            permissions.launch(arrayOf(*it))
            return
        }
        val queuedLookups = assistant.takeSequenceLookups()
        if (queuedLookups.isNotEmpty()) {
            val mine = ++request
            live = "دارم اطلاعات را می‌گیرم…"
            kotlin.concurrent.thread {
                val reports = mutableListOf<String>()
                if (answer.isNotBlank()) reports.add(answer)
                for (lookup in queuedLookups) {
                    reports.add(when (lookup.kind) {
                        "weather" -> Weather.report(lookup.query, lookup.day)
                        "price" -> {
                            val channel = priceChannel(lookup.query)
                            if (channel.isBlank()) "برای این مورد، منبع تلگرام را در تنظیمات وارد کن"
                            else Weather.price(channel, lookup.query)
                        }
                        "search" -> WebSearchAgent.summary(lookup.query).also { report ->
                            if (report.startsWith("نتیجه قابل‌خواندنی") || report.startsWith("نتوانستم خلاصه")) {
                                runCatching { WebSearchAgent.openSearch(this@MainActivity, lookup.query) }
                            }
                        }
                        else -> "این بخش را اجرا نکردم"
                    })
                }
                runOnUiThread { if (mine == request) { live = ""; reply(reports.joinToString("\n")) } }
            }
            return
        }
        val price = assistant.priceQuery
        if (price != null) {
            assistant.priceQuery = null
            val channel = priceChannel(price)
            if (channel.isEmpty()) { reply("اول آدرس کانال مربوط به این قیمت را در تنظیمات بنویس"); return }
            val mine = ++request
            live = "دارم قیمت را می‌خوانم…"
            kotlin.concurrent.thread {
                val report = Weather.price(channel, price)
                runOnUiThread { if (mine == request) { live = ""; reply(report) } }
            }
            return
        }
        val search = assistant.webQuery
        if (search != null) {
            assistant.webQuery = null
            val mine = ++request
            live = "دارم نتیجه‌های جست‌وجو را می‌خوانم…"
            kotlin.concurrent.thread {
                val report = WebSearchAgent.summary(search)
                if (report.startsWith("نتیجه قابل‌خواندنی") || report.startsWith("نتوانستم خلاصه")) {
                    runCatching { WebSearchAgent.openSearch(this@MainActivity, search) }
                }
                runOnUiThread { if (mine == request) { live = ""; reply(report) } }
            }
            return
        }
        val weather = assistant.weather
        if (weather != null) {
            val mine = ++request
            live = "دارم هوا را می‌پرسم…"
            val intro = assistant.intro
            kotlin.concurrent.thread {
                val report = Weather.report(weather.first, weather.second)
                runOnUiThread { if (mine == request) { live = ""; reply(intro + report) } }
            }
        } else if (assistant.unknown && useModel && brain.ready) think(said)
        else reply(answer)
    }


    /**
     * Executes typed model actions in order. No Persian-command conversion
     * and no call to the legacy Assistant text router occurs here.
     */
    private fun runAgentPlan(
        actions: List<AgentCall>,
        startIndex: Int = 0,
        previous: MutableList<String> = mutableListOf()
    ) {
        val mine = ++request
        live = "ایجنت‌ها در حال اجرای درخواست هستند…"
        kotlin.concurrent.thread {
            val results = previous.toMutableList()
            var index = startIndex
            var permission: NeedsPermission? = null
            while (index < actions.size) {
                try {
                    val result = agentExecutor.execute(actions[index])
                    if (result.isNotBlank()) results.add(result)
                } catch (e: NeedsPermission) {
                    permission = e
                    break
                } catch (e: Exception) {
                    results.add("اجرای ${actions[index].agent} ناموفق بود: ${e.message ?: "خطای نامشخص"}")
                }
                index++
                if (assistant.expecting || assistant.pickFor != null) break
            }
            runOnUiThread {
                if (mine != request) return@runOnUiThread
                live = ""
                if (permission != null) {
                    pendingPlan = actions
                    pendingPlanIndex = index
                    pendingPlanResults = results
                    assistant.needed = permission!!.permissions
                    assistant.retry = {
                        runAgentPlan(actions, index, results)
                        ""
                    }
                    dispatch("", "", false)
                } else if (assistant.expecting || assistant.pickFor != null) {
                    pendingPlan = actions
                    pendingPlanIndex = index
                    pendingPlanResults = results
                    reply(results.joinToString("\n").ifBlank { "برای ادامه، یک پاسخ کوتاه لازم دارم." })
                } else {
                    pendingPlan = null
                    pendingPlanResults.clear()
                    reply(results.joinToString("\n").ifBlank { "درخواست اجرا شد." })
                }
            }
        }
    }

    private fun think(question: String) {
        val mine = ++request
        live = "دارم درخواستت رو با مدل بررسی می‌کنم…"
        brain.ask(question, assistant.name, assistant.casual,
            onPartial = { _ -> runOnUiThread {
                if (mine == request) live = "دارم درخواستت رو با مدل بررسی می‌کنم…"
            } },
            onDone = { text, stats -> runOnUiThread {
                if (mine != request) return@runOnUiThread
                live = ""
                if (text.isBlank()) {
                    said = question
                    reply("مدل نتونست درخواست رو تحلیل کنه: $stats")
                    return@runOnUiThread
                }

                val plan = AgentHarness.parse(text)
                if (plan != null) {
                    when (plan.type) {
                        "chat" -> {
                            said = question
                            reply(plan.response.ifBlank { "متوجه شدم." })
                        }
                        "clarify" -> {
                            modelClarificationPending = true
                            said = question
                            reply(plan.response.ifBlank { "برای انجامش یک توضیح کوتاه‌تر لازم دارم." })
                        }
                        "action_plan" -> {
                            said = question
                            runAgentPlan(plan.actions)
                        }
                    }
                } else if (text.trimStart().startsWith("CMD:")) {
                    // Backward compatibility for older installed model prompts.
                    val command = text.trim().removePrefix("CMD:").trim().lineSequence().first()
                    dispatch(assistant.act(command, question), question, false)
                } else if (text.trimStart().startsWith("{") || text.trimStart().startsWith("```")) {
                    // Some Gemma builds use alternate chat field names or wrap JSON in Markdown.
                    val naturalAnswer = AgentHarness.extractText(text)
                    said = question
                    reply(naturalAnswer ?: "خروجی مدل با قالب مورد انتظار سازگار نبود. لطفاً دوباره تلاش کن.")
                } else {
                    // Natural language is a valid conversational answer, not a failed command.
                    said = question
                    reply(text.trim())
                }
            } })
    }

    private fun reply(text: String) {
        if (said.isNotEmpty()) { brain.remember(said, text, false); said = "" }
        if (personas.isEmpty()) chat.add(0, "برای شنیدن صدا، فایل‌های سیلا را از تنظیمات اضافه کن")
        chat.add(0, text)
        if (muted) { mode = Mode.IDLE; followUp(); return }
        speaker.say(text,
            onStart = { runOnUiThread { if (!listening) mode = Mode.SPEAKING } },
            onLevel = { v -> runOnUiThread { if (!listening) level = v } },
            onEnd = { runOnUiThread {
                speaker.lastError?.let { chat.add(0, "صدای سیلا خطا داد: $it"); speaker.lastError = null }
                if (!listening) { mode = Mode.IDLE; level = 0f; followUp() }
            } })
    }

    /** After a question, listen again without a touch. */
    private fun followUp() {
        if ((assistant.expecting || modelClarificationPending) && resumed) window.decorView.postDelayed({ if (!listening && resumed && (assistant.expecting || modelClarificationPending)) toggle() }, 300)
    }

    override fun onResume() {
        super.onResume(); resumed = true; FloatingService.appOpen = true
        // Also restores the bubble, and starts it after the overlay permission was just granted.
        if (prefs.getBoolean("floating", false) && Settings.canDrawOverlays(this))
            startForegroundService(Intent(this, FloatingService::class.java))
    }

    private fun toggleFloating() {
        val on = !(prefs.getBoolean("floating", false) && Settings.canDrawOverlays(this))
        prefs.edit().putBoolean("floating", on).apply()
        val service = Intent(this, FloatingService::class.java)
        when {
            !on -> stopService(service)
            Settings.canDrawOverlays(this) -> startForegroundService(service)
            else -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }
    override fun onPause() { resumed = false; FloatingService.appOpen = false; super.onPause() }

    private fun buzz() {
        window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        persona = Persona.entries.firstOrNull { it.name == prefs.getString("persona", null) } ?: Persona.PARISA
        speaker.persona = persona
        personas = speaker.available()
        java.io.File(filesDir, "voice").deleteRecursively() // voices of older versions
        assistant.name = prefs.getString("name", "رضا") ?: "رضا"
        assistant.casual = prefs.getBoolean("casual", true)
        assistant.city = prefs.getString("city", "تهران") ?: "تهران"
        theme = ThemeChoice.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeChoice.SYSTEM
        setContent {
            val dark = when (theme) { ThemeChoice.SYSTEM -> isSystemInDarkTheme(); ThemeChoice.DARK -> true; else -> false }
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
            }
            GooshyarTheme(dark) {
                GooshyarScreen(chat, live, mode, level, muted, persona, dark, personas,
                    onOrb = ::toggle,
                    onMute = { muted = !muted; if (muted) speaker.stop() },
                    onSettings = { settings = true },
                    onPersona = { p ->
                        persona = p; speaker.persona = p
                        prefs.edit().putString("persona", p.name).apply()
                        if (!listening) reply("سلام، من ${p.title} هستم")
                    })
                if (settings) SettingsSheet(assistant.name, assistant.casual, theme, brain.ready,
                    onTheme = { theme = it; prefs.edit().putString("theme", it.name).apply() },
                    onPickModel = { settings = false; picker.launch(arrayOf("*/*")) },
                    onSave = { name, casual ->
                        assistant.name = name; assistant.casual = casual
                        prefs.edit().putString("name", name).putBoolean("casual", casual).apply()
                        settings = false
                        if (!listening) reply(assistant.greeting())
                    },
                    onClose = { settings = false },
                    onPickVoice = { settings = false; voicePicker.launch(arrayOf("*/*")) },
                    floating = prefs.getBoolean("floating", false),
                    onFloating = { settings = false; toggleFloating() },
                    channel = prefs.getString("channel", "").orEmpty(),
                    onChannel = { prefs.edit().putString("channel", it.trim()).putString("channel_dollar", it.trim()).apply() },
                    goldChannel = prefs.getString("channel_gold", "").orEmpty(),
                    onGoldChannel = { prefs.edit().putString("channel_gold", it.trim()).apply() },
                    coinChannel = prefs.getString("channel_coin", "").orEmpty(),
                    onCoinChannel = { prefs.edit().putString("channel_coin", it.trim()).apply() })
            }
        }
        if (savedInstanceState == null) {
            if (intent.action == Intent.ACTION_ASSIST) toggle() else reply(assistant.greeting())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // wait until we are in front, or the microphone gives silence
        if (intent.action == Intent.ACTION_ASSIST) window.decorView.postDelayed({ if (!listening) toggle() }, 350)
    }

    override fun onStop() { engine.stop(); super.onStop() }
    override fun onDestroy() { brain.cancel(); brain.close(); speaker.stop(); super.onDestroy() }
}
