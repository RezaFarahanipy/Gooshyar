package ir.gooshyar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.*

enum class Mode(val label: String, val a: Color, val b: Color) {
    IDLE("روی گوی بزنید", Color(0xFF6366F1), Color(0xFF22D3EE)),
    LISTENING("گوش می‌کنم…", Color(0xFF06B6D4), Color(0xFF34D399)),
    THINKING("یک لحظه…", Color(0xFFA855F7), Color(0xFFF59E0B)),
    SPEAKING("در حال جواب دادن", Color(0xFFEC4899), Color(0xFF8B5CF6))
}

@Composable
fun Orb(mode: Mode, level: Float, modifier: Modifier) {
    val a by animateColorAsState(mode.a, tween(700), label = "a")
    val b by animateColorAsState(mode.b, tween(700), label = "b")
    val loud by animateFloatAsState((level * 7f).coerceIn(0f, 1f), spring(stiffness = 300f), label = "loud")
    // Time in seconds; advances faster while thinking, without jumping between modes.
    var time by remember { mutableFloatStateOf(0f) }
    val speed by rememberUpdatedState(if (mode == Mode.THINKING) 3f else 1f)
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) time += (now - last) / 1e9f * speed
            last = now
        }
    }
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.27f * (1f + 0.04f * sin(time * 1.6f) + 0.22f * loud)
        drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.55f), Color.Transparent), c, r * 1.85f), r * 1.85f, c)
        // three wobbling layers
        for (k in 0..2) {
            val path = Path()
            val wobble = 0.035f + 0.02f * k + 0.12f * loud
            for (i in 0..90) {
                val t = i / 90f * 2f * PI.toFloat()
                val d = r * (1f + wobble * sin(t * (3 + k) + time * (1.4f + k * 0.5f)) * cos(t * 2 - time))
                val p = Offset(c.x + d * cos(t), c.y + d * sin(t))
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close()
            drawPath(path, Brush.linearGradient(listOf(a.copy(alpha = 0.55f), b.copy(alpha = 0.55f)),
                Offset(c.x + r * cos(time + k * 2), c.y + r * sin(time + k * 2)),
                Offset(c.x - r * cos(time + k * 2), c.y - r * sin(time + k * 2))), blendMode = BlendMode.Screen)
        }
        // glass highlight
        val h = Offset(c.x - r * 0.35f, c.y - r * 0.4f)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), Color.Transparent), h, r * 0.6f), r * 0.6f, h)
        drawCircle(Color.White.copy(alpha = 0.18f), r * 1.12f, c, style = Stroke(2f))
        // orbiting sparks
        for (i in 0 until 40) {
            val t = i * 2.4f + time * (0.15f + (i % 5) * 0.06f)
            val d = r * (1.2f + (i % 7) * 0.09f + 0.25f * loud)
            val p = Offset(c.x + d * cos(t), c.y + d * sin(t) * (0.75f + (i % 3) * 0.12f))
            drawCircle(b.copy(alpha = 0.35f + 0.35f * sin(time * 2 + i)  .coerceAtLeast(0f)), 2f + i % 4, p)
        }
    }
}
