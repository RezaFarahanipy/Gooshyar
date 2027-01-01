package ir.gooshyar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemeChoice(val title: String) { SYSTEM("خودکار"), LIGHT("روشن"), DARK("تیره") }

private val darkColors = darkColorScheme(primary = Color(0xFFA78BFA), onPrimary = Color(0xFF1E1148),
    background = Color(0xFF0B0E22), surface = Color(0xFF181B36), onBackground = Color(0xFFF1F0FF),
    onSurface = Color(0xFFF1F0FF), onSurfaceVariant = Color(0xFFA5A3C7), primaryContainer = Color(0xFF4C2FA8),
    onPrimaryContainer = Color.White, surfaceContainerLow = Color(0xFF15183A))
private val lightColors = lightColorScheme(primary = Color(0xFF6D28D9), onPrimary = Color.White,
    background = Color(0xFFF7F5FF), surface = Color.White, onBackground = Color(0xFF1E1B3A),
    onSurface = Color(0xFF1E1B3A), onSurfaceVariant = Color(0xFF6B678C), primaryContainer = Color(0xFF6D28D9),
    onPrimaryContainer = Color.White, surfaceContainerLow = Color.White)

@Composable
fun GooshyarTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) darkColors else lightColors) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}

@Composable
private fun RoundButton(glyph: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surface,
        shadowElevation = 3.dp, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) { Text(glyph, fontSize = 20.sp) }
    }
}

@Composable
private fun Bubble(entry: String) {
    val colors = MaterialTheme.colorScheme
    if (entry.startsWith("⏱")) {
        Text(entry, Modifier.fillMaxWidth().padding(horizontal = 8.dp), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall)
        return
    }
    val mine = entry.startsWith("شما: ")
    // In right-to-left layout Start is the right edge.
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterStart else Alignment.CenterEnd) {
        Surface(
            color = if (mine) colors.primaryContainer else colors.surface,
            contentColor = if (mine) colors.onPrimaryContainer else colors.onSurface,
            shape = RoundedCornerShape(topStart = if (mine) 6.dp else 20.dp, topEnd = if (mine) 20.dp else 6.dp,
                bottomStart = 20.dp, bottomEnd = 20.dp),
            shadowElevation = 2.dp, modifier = Modifier.widthIn(max = 300.dp)
        ) { Text(entry.removePrefix("شما: "), Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.bodySmall) }
    }
}

/** Only the last question and its answer; [chat] is newest first. */
private fun latest(chat: List<String>, live: String): List<String> {
    if (live.isNotEmpty()) return emptyList()
    val lines = chat.filterNot { it.startsWith("⏱") }
    val question = lines.indexOfFirst { it.startsWith("شما: ") }
    return lines.take(if (question in 0..1) question + 1 else 1)
}

@Composable
fun GooshyarScreen(
    chat: List<String>, live: String, mode: Mode, level: Float, muted: Boolean, persona: Persona, dark: Boolean, personas: List<Persona>,
    onOrb: () -> Unit, onMute: () -> Unit, onSettings: () -> Unit, onPersona: (Persona) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(colors.background,
            if (dark) Color(0xFF1C1145) else Color(0xFFE9E0FF), colors.background)))
        .safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("گوشیار", color = colors.onBackground, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.headlineSmall)
                Text("دستیار جادویی شما", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
            RoundButton(if (muted) "🔇" else "🔊", onMute)
            RoundButton("⚙️", onSettings)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(personas) { p ->
                Surface(onClick = { onPersona(p) }, shape = CircleShape,
                    color = if (p == persona) colors.primary else colors.surface,
                    contentColor = if (p == persona) colors.onPrimary else colors.onSurface, shadowElevation = 2.dp) {
                    Text(p.title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        // The orb gets smaller once there is a conversation to read.
        val share by animateFloatAsState(if (chat.size > 1 || live.isNotEmpty()) 0.68f else 0.8f, label = "orb")
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val orbHeight = maxHeight * share
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Orb(mode, level, dark, Modifier.height(orbHeight).fillMaxWidth().clickable(
                    interactionSource = null, indication = null, onClickLabel = "صحبت", onClick = onOrb))
                Surface(shape = CircleShape, color = colors.surface.copy(alpha = 0.8f)) {
                    Text(mode.label, Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                        color = colors.primary, style = MaterialTheme.typography.labelLarge)
                }
                // Plain text on purpose: animating every new token made it flicker.
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true,
                    contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (live.isNotEmpty()) item(key = "live") { Bubble(live) }
                    items(latest(chat, live)) { Bubble(it) }
                }
            }
        }
        if (chat.size <= 1) Text("مثلاً بگویید: «تایمر ده دقیقه» یا «امروز چندمه؟»",
            Modifier.fillMaxWidth().padding(12.dp), textAlign = TextAlign.Center,
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun <T> Choice(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(colors.onSurface.copy(alpha = 0.07f)).padding(4.dp)) {
        for ((value, label) in options) {
            Box(Modifier.weight(1f).clip(CircleShape)
                .background(if (value == selected) colors.primary else Color.Transparent)
                .clickable { onSelect(value) }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (value == selected) colors.onPrimary else colors.onSurface)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    initialName: String, initialCasual: Boolean, theme: ThemeChoice, hasModel: Boolean,
    onTheme: (ThemeChoice) -> Unit, onPickModel: () -> Unit, onSave: (String, Boolean) -> Unit, onClose: () -> Unit,
    floating: Boolean, onFloating: () -> Unit, channel: String, onChannel: (String) -> Unit,
    goldChannel: String, onGoldChannel: (String) -> Unit, coinChannel: String, onCoinChannel: (String) -> Unit,
    onPickVoice: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var casual by remember { mutableStateOf(initialCasual) }
    var priceChannel by remember { mutableStateOf(channel) }
    var goldPriceChannel by remember { mutableStateOf(goldChannel) }
    var coinPriceChannel by remember { mutableStateOf(coinChannel) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("تنظیمات", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(name, { name = it }, label = { Text("اسم کوچک شما") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Text("منابع اختصاصی اطلاعات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(priceChannel, { priceChannel = it; onChannel(it) }, label = { Text("کانال تلگرام قیمت دلار (@... یا t.me/...)") },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(goldPriceChannel, { goldPriceChannel = it; onGoldChannel(it) }, label = { Text("کانال تلگرام قیمت طلا") },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(coinPriceChannel, { coinPriceChannel = it; onCoinChannel(it) }, label = { Text("کانال تلگرام قیمت سکه") },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Text("اگر منبع طلا یا سکه خالی باشد، گوشیار از کانال دلار استفاده نمی‌کند؛ برای جلوگیری از اعلام قیمت اشتباه.", 
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Choice("لحن گفتگو", listOf(true to "خودمونی", false to "اداری"), casual) { casual = it }
            Choice("ظاهر", ThemeChoice.entries.map { it to it.title }, theme, onTheme)
            OutlinedButton(onClick = onPickModel, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (hasModel) "✅ مدل هوش مصنوعی فعال است · تعویض" else "انتخاب مدل هوش مصنوعی")
            }
            OutlinedButton(onClick = onPickVoice, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("افزودن فایل‌های صدا")
            }
            OutlinedButton(onClick = onFloating, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (floating) "خاموش کردن دکمه‌ی شناور" else "روشن کردن دکمه‌ی شناور")
            }
            Button(onClick = { onSave(name.trim(), casual) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("ذخیره")
            }
        }
    }
}
