package ir.gooshyar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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
    private var persona by mutableStateOf(Persona.AMIR)
    private var resumed = false
    private val brain by lazy { Brain(applicationContext) }
    private var request = 0
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) brain.import(uri) { s -> runOnUiThread { live = s } }
    }
    private var settings by mutableStateOf(false)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    private fun toggle() {
        if (listening) { engine.stop(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS))
            return
        }
        speaker.stop()
        request++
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
                    val answer = assistant.handle(s)
                    if (assistant.unknown && brain.ready) think(s) else reply(answer)
                }
            } },
            onError = { m -> runOnUiThread { listening = false; live = ""; level = 0f; mode = Mode.IDLE; chat.add(0, m) } },
            onLevel = { v -> runOnUiThread { level = v } })
    }

    private fun think(question: String) {
        val mine = ++request
        live = "دارم فکر می‌کنم…"
        brain.ask(question, assistant.name, assistant.casual,
            onPartial = { s -> runOnUiThread { if (mine == request) live = s } },
            onDone = { text, stats -> runOnUiThread {
                if (mine == request) { live = ""; chat.add(0, stats); reply(text) }
            } })
    }

    private fun reply(text: String) {
        chat.add(0, text)
        if (muted) { mode = Mode.IDLE; followUp(); return }
        speaker.say(text,
            onStart = { runOnUiThread { if (!listening) mode = Mode.SPEAKING } },
            onLevel = { v -> runOnUiThread { if (!listening) level = v } },
            onEnd = { runOnUiThread { if (!listening) { mode = Mode.IDLE; level = 0f; followUp() } } })
    }

    /** After a question, listen again without a touch. */
    private fun followUp() {
        if (assistant.expecting && resumed) window.decorView.postDelayed({ if (!listening && resumed && assistant.expecting) toggle() }, 300)
    }

    override fun onResume() { super.onResume(); resumed = true }
    override fun onPause() { resumed = false; super.onPause() }

    private fun buzz() {
        window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        persona = Persona.entries.firstOrNull { it.name == prefs.getString("persona", null) } ?: Persona.AMIR
        speaker.persona = persona
        assistant.name = prefs.getString("name", "رضا") ?: "رضا"
        assistant.casual = prefs.getBoolean("casual", true)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column(Modifier.fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFF0B1026), Color(0xFF1E1148), Color(0xFF05060F))))
                        .safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("گوشیار", Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                            TextButton(onClick = { settings = true }) { Text("⚙️") }
                            TextButton(onClick = { muted = !muted; if (muted) speaker.stop() }) {
                                Text(if (muted) "🔇 بی‌صدا" else "🔊 صدا")
                            }
                        }
                        if (settings) {
                            var name by remember { mutableStateOf(assistant.name) }
                            var casual by remember { mutableStateOf(assistant.casual) }
                            AlertDialog(onDismissRequest = { settings = false }, title = { Text("تنظیمات") },
                                text = { Column {
                                    OutlinedTextField(name, { name = it }, label = { Text("اسم کوچک شما") }, singleLine = true)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(casual, { casual = true }, { Text("خودمونی") })
                                        FilterChip(!casual, { casual = false }, { Text("اداری") })
                                    }
                                    TextButton(onClick = { settings = false; picker.launch(arrayOf("*/*")) }) {
                                        Text(if (brain.ready) "تعویض مدل هوش مصنوعی" else "انتخاب مدل هوش مصنوعی")
                                    }
                                } },
                                confirmButton = { TextButton(onClick = {
                                    assistant.name = name.trim(); assistant.casual = casual
                                    prefs.edit().putString("name", name.trim()).putBoolean("casual", casual).apply()
                                    settings = false
                                    if (!listening) reply(assistant.greeting())
                                }) { Text("ذخیره") } })
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(Persona.entries) { p ->
                                FilterChip(selected = p == persona, label = { Text(p.title) }, onClick = {
                                    persona = p; speaker.persona = p
                                    prefs.edit().putString("persona", p.name).apply()
                                    if (!listening) reply("سلام، من ${p.title} هستم")
                                })
                            }
                        }
                        Orb(mode, level, Modifier.fillMaxWidth().aspectRatio(1f).clickable(
                            interactionSource = null, indication = null, onClickLabel = "صحبت", onClick = ::toggle))
                        Text(mode.label, color = mode.b)
                        AnimatedContent(live, label = "live") {
                            Text(it, Modifier.padding(8.dp), color = Color.White, style = MaterialTheme.typography.titleLarge)
                        }
                        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                            items(chat) { Text(it, Modifier.fillMaxWidth().padding(6.dp),
                                color = Color.White.copy(alpha = if (it.startsWith("شما:")) 0.55f else 0.95f)) }
                        }
                    }
                }
            }
        }
        if (savedInstanceState == null) {
            if (intent.action == Intent.ACTION_ASSIST) toggle() else reply(assistant.greeting())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_ASSIST && !listening) toggle()
    }

    override fun onStop() { engine.stop(); super.onStop() }
    override fun onDestroy() { brain.close(); speaker.stop(); super.onDestroy() }
}
