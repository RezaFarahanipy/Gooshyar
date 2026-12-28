package ir.gooshyar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    private fun toggle() {
        if (listening) { engine.stop(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS))
            return
        }
        listening = true
        live = "در حال شنیدن…"
        engine.listen(
            onText = { s -> runOnUiThread { if (s.isNotEmpty()) live = s } },
            onDone = { s -> runOnUiThread {
                listening = false; live = ""
                if (s.isEmpty()) chat.add("چیزی نشنیدم")
                else { chat.add("شما: $s"); chat.add(runCommand(this, s)) }
            } },
            onError = { m -> runOnUiThread { listening = false; live = ""; chat.add(m) } })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF4F46E5), background = Color(0xFFF8FAFC))) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("گوشیار", style = MaterialTheme.typography.headlineMedium)
                            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                                items(chat) { Card(Modifier.padding(4.dp)) { Text(it, Modifier.padding(12.dp)) } }
                            }
                            Text(live, color = Color.Gray)
                            Button(onClick = ::toggle, Modifier.padding(16.dp).height(64.dp).fillMaxWidth()) {
                                Text(if (listening) "توقف" else "🎤 صحبت کنید")
                            }
                        }
                    }
                }
            }
        }
        if (savedInstanceState == null && intent.action == Intent.ACTION_ASSIST) toggle()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_ASSIST && !listening) toggle()
    }

    override fun onStop() { engine.stop(); super.onStop() }
}
