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
    private var theme by mutableStateOf(ThemeChoice.SYSTEM)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val again = assistant.retry
        assistant.retry = null
        when {
            again != null && granted.values.all { it } -> dispatch(again(), "", false)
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
        brain.cancel()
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
                    if (brain.ready && !assistant.expecting && !assistant.quick(s)) think(s)
                    else dispatch(assistant.handle(s), s, true)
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

    private fun dispatch(answer: String, said: String, useModel: Boolean) {
        assistant.pickFor?.let {
            assistant.pickFor = null
            picking = it
            contactPicker.launch(Intent(Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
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
                            val channel = prefs.getString("channel", "").orEmpty()
                            if (channel.isBlank()) "برای قیمت، کانال تلگرام را در تنظیمات وارد کن"
                            else Weather.price(channel, lookup.query)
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
            val channel = prefs.getString("channel", "").orEmpty()
            if (channel.isEmpty()) { reply("اول آدرس کانال قیمت را در تنظیمات بنویس"); return }
            val mine = ++request
            live = "دارم قیمت را می‌خوانم…"
            kotlin.concurrent.thread {
                val report = Weather.price(channel, price)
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

    private fun think(question: String) {
        val mine = ++request
        live = "دارم فکر می‌کنم…"
        val voice = if (muted) null else speaker.begin()
        var upTo = 0
        val started: () -> Unit = { runOnUiThread { if (!listening && mine == request) mode = Mode.SPEAKING } }
        val loud: (Float) -> Unit = { v -> runOnUiThread { if (!listening) level = v } }
        brain.ask(question, assistant.name, assistant.casual,
            onPartial = { s -> runOnUiThread {
                if (mine == request && !"CMD:".startsWith(s.take(4))) {
                    live = s
                    // read each sentence as soon as it is written
                    val end = s.indexOfLast { it in ".!؟?\n" } + 1
                    if (voice != null && end > upTo) { speaker.speak(voice, s.substring(upTo, end), started, loud); upTo = end }
                }
            } },
            onDone = { text, stats -> runOnUiThread {
                if (mine == request) {
                    live = ""
                    if (text.isEmpty()) {
                        chat.add(0, "مدل جواب نداد: $stats")
                        dispatch(assistant.handle(question), question, false)
                    } else
                    if (text.startsWith("CMD:")) {
                        val command = text.removePrefix("CMD:").trim().lineSequence().first()
                        dispatch(assistant.act(command, question), command, false)
                    } else {
                        // If the model replies in prose instead of a command, retry deterministic parsing.
                        val fallback = assistant.handle(question)
                        if (!assistant.unknown) {
                            said = question
                            dispatch(fallback, question, false)
                        } else {
                            brain.remember(question, text, true); said = ""
                        chat.add(0, text)
                        if (voice == null) { mode = Mode.IDLE; followUp() } else {
                            if (text.length > upTo) speaker.speak(voice, text.substring(upTo), started, loud)
                            speaker.finish { runOnUiThread { if (!listening && mine == request) { mode = Mode.IDLE; level = 0f; followUp() } } }
                        }
                        }
                    }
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
        if (assistant.expecting && resumed) window.decorView.postDelayed({ if (!listening && resumed && assistant.expecting) toggle() }, 300)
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
                    onChannel = { prefs.edit().putString("channel", it.trim().substringAfterLast('/').removePrefix("@")).apply() })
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
