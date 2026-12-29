package ir.gooshyar

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*
import kotlin.random.Random

enum class Mode(val label: String, val a: Color, val b: Color) {
    IDLE("گوی را لمس کنید", Color(0xFF5B21B6), Color(0xFF38BDF8)),
    LISTENING("گوش می‌کنم…", Color(0xFF0E7490), Color(0xFF5EEAD4)),
    THINKING("در حال جادو…", Color(0xFF7E22CE), Color(0xFFFBBF24)),
    SPEAKING("پاسخ گوی", Color(0xFFBE185D), Color(0xFFC4B5FD))
}

private const val NEBULA = """
uniform float2 center; uniform float radius; uniform float time; uniform float loud;
uniform float3 colorA; uniform float3 colorB;
float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p) {
  float2 i = floor(p); float2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
             mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}
float fbm(float2 p) {
  float v = 0.0; float a = 0.5;
  for (int i = 0; i < 5; i++) { v += a * noise(p); p = p * 2.03 + float2(1.7, 9.2); a *= 0.5; }
  return v;
}
half4 main(float2 xy) {
  float2 p = (xy - center) / radius;
  float d = length(p);
  if (d > 1.0) return half4(0.0);
  float z = sqrt(1.0 - d * d);
  float2 q = p / (0.55 + 0.45 * z);
  float s = sin(time * 0.35 + (1.0 - d) * 3.5); float c = cos(time * 0.35 + (1.0 - d) * 3.5);
  q = float2(c * q.x - s * q.y, s * q.x + c * q.y);
  float2 w = float2(fbm(q * 2.0 + time * 0.25), fbm(q * 2.0 - time * 0.2 + 5.0));
  float n = fbm(q * 2.5 + w * (2.2 + loud * 2.0));
  float3 col = float3(0.02, 0.01, 0.07);
  col = mix(col, colorA, smoothstep(0.25, 0.75, n));
  col = mix(col, colorB, smoothstep(0.45, 0.95, w.x * n * 1.7));
  col += colorB * pow(max(0.0, 1.0 - d * 1.6), 2.0) * (0.55 + loud);
  col += float3(1.0, 0.93, 0.75) * pow(noise(q * 24.0 + time * 0.6), 18.0) * 2.0;
  col += mix(colorB, float3(1.0), 0.4) * pow(d, 5.0) * 0.9;
  float spec = pow(max(0.0, 1.0 - length(p - float2(-0.38, -0.45)) * 2.3), 2.0);
  col += float3(spec) * 0.85;
  float alpha = smoothstep(1.0, 0.975, d);
  return half4(half3(col * alpha), half(alpha));
}
"""

@Composable
fun Orb(mode: Mode, level: Float, dark: Boolean, modifier: Modifier) {
    val a by animateColorAsState(mode.a, tween(900), label = "a")
    val b by animateColorAsState(mode.b, tween(900), label = "b")
    val loud by animateFloatAsState((level * 7f).coerceIn(0f, 1f), spring(stiffness = 300f), label = "loud")
    val power by animateFloatAsState(if (mode == Mode.IDLE) 0f else 1f, tween(800), label = "power")
    var time by remember { mutableFloatStateOf(0f) }
    var burst by remember { mutableFloatStateOf(9f) }
    val speed by rememberUpdatedState(if (mode == Mode.THINKING) 3.5f else 1f)
    LaunchedEffect(mode) { burst = 0f }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) { val dt = (now - last) / 1e9f; time += dt * speed; burst += dt }
            last = now
        }
    }
    // A shader error must not crash the app; older phones get the gradient.
    val shader = remember {
        if (Build.VERSION.SDK_INT >= 33) runCatching { RuntimeShader(NEBULA) }.getOrNull() else null
    }
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.29f * (1f + 0.025f * sin(time * 1.5f) + 0.1f * loud)
        fun polar(angle: Float, d: Float) = Offset(c.x + d * cos(angle), c.y + d * sin(angle))
        fun glow(p: Offset, radius: Float, color: Color) =
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), p, radius), radius, p)
        glow(c, r * 1.75f, a.copy(alpha = (if (dark) 0.6f else 0.3f) + 0.3f * loud))
        // light colours vanish on a light background
        val ink0 = if (dark) b else a
        val spark = if (dark) Color.White else a
        val add = if (dark) BlendMode.Plus else BlendMode.SrcOver
        // magic circle with runes
        for (k in 0..1) rotate(time * (if (k == 0) 9f else -14f), c) {
            val d = r * (1.3f + k * 0.2f)
            drawCircle(ink0.copy(alpha = 0.25f + 0.35f * power), d, c, style = Stroke(2f))
            val n = 24 + k * 12
            for (i in 0 until n) rotate(360f / n * i, c) {
                val o = Offset(c.x, c.y - d - r * 0.075f)
                val h = r * 0.045f
                val ink = ink0.copy(alpha = 0.3f + 0.5f * max(0f, sin(time * 2f + i)))
                drawLine(ink, o + Offset(0f, -h), o + Offset(0f, h), 3f)
                drawLine(ink, o + Offset(0f, -h), o + Offset(h * (i % 3 - 1), 0f), 3f)
                if (i % 2 == 0) drawLine(ink, o, o + Offset(h * 0.8f, h * 0.7f), 3f)
            }
        }
        // shockwave on every change of state
        if (burst < 1.2f) drawCircle(b.copy(alpha = (1f - burst / 1.2f) * 0.8f),
            r * (1f + burst), c, style = Stroke(14f * (1.2f - burst)))
        if (shader != null && Build.VERSION.SDK_INT >= 33) {
            shader.setFloatUniform("center", c.x, c.y)
            shader.setFloatUniform("radius", r)
            shader.setFloatUniform("time", time)
            shader.setFloatUniform("loud", loud)
            shader.setFloatUniform("colorA", a.red, a.green, a.blue)
            shader.setFloatUniform("colorB", b.red, b.green, b.blue)
            drawCircle(ShaderBrush(shader), r, c)
        } else {
            drawCircle(Brush.radialGradient(listOf(b, a, Color(0xFF05020F)), c, r), r, c)
        }
        // lightning while thinking or hearing a loud voice
        if (mode == Mode.THINKING || loud > 0.45f) {
            val rnd = Random((time * 9).toInt())
            repeat(4) {
                var angle = rnd.nextFloat() * 6.28f
                var last = c
                for (step in 1..8) {
                    angle += (rnd.nextFloat() - 0.5f) * 0.7f
                    val p = polar(angle, r * step / 8.3f)
                    drawLine(b.copy(alpha = 0.5f), last, p, 8f, StrokeCap.Round, blendMode = BlendMode.Plus)
                    drawLine(Color.White, last, p, 2f, StrokeCap.Round)
                    last = p
                }
            }
        }
        // comets on tilted orbits
        for (k in 0..2) rotate(k * 60f + time * 6f, c) {
            for (i in 0..18) {
                val t = time * (1.2f + k * 0.35f) - i * 0.07f
                val p = Offset(c.x + r * 1.18f * cos(t), c.y + r * 0.34f * sin(t))
                drawCircle(ink0.copy(alpha = (1f - i / 19f) * (0.35f + 0.6f * power)), 7f * (1f - i / 22f), p, blendMode = add)
            }
        }
        // rising fairy dust
        for (i in 0 until 60) {
            val life = (time * (0.08f + (i % 7) * 0.012f) + i * 0.137f) % 1f
            val p = Offset(c.x + (i * 73 % 100 - 50) / 50f * r * 1.5f + sin(time + i) * 14f,
                c.y + r * 1.5f - life * r * 3f)
            val alpha = sin(life * 3.14f) * (0.35f + 0.5f * power)
            val len = 3f + i % 4 + 8f * loud
            drawLine(spark.copy(alpha = alpha), p - Offset(len, 0f), p + Offset(len, 0f), 1.5f)
            drawLine(spark.copy(alpha = alpha), p - Offset(0f, len), p + Offset(0f, len), 1.5f)
        }
        // golden stand
        val gold = Brush.horizontalGradient(listOf(Color(0xFF5C3B0A), Color(0xFFFCD34D), Color(0xFF5C3B0A)), c.x - r, c.x + r)
        drawArc(gold, 25f, 130f, false, c - Offset(r * 1.03f, r * 1.03f), Size(r * 2.06f, r * 2.06f), style = Stroke(r * 0.09f, cap = StrokeCap.Round))
        drawOval(gold, c + Offset(-r * 0.62f, r * 1.04f), Size(r * 1.24f, r * 0.2f))
    }
}
