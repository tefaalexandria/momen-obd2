package com.tefaalexandria.arabeyti.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tefaalexandria.arabeyti.MainViewModel
import androidx.compose.runtime.collectAsState
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

data class GaugeSpec(
    val pid: Int,
    val title: String,
    val unit: String,
    val min: Float,
    val max: Float,
    val color: Color,
    val decimals: Int,
    val okLo: Float? = null,
    val okHi: Float? = null,
    val okLoMoving: Float? = null,
    val okHiMoving: Float? = null
)

enum class Level { OK, NEAR, BAD }

private val YELLOW = Color(0xFFFFC107)
private val RED = Color(0xFFFF5252)

fun levelOf(spec: GaugeSpec, v: Float, moving: Boolean): Level {
    val lo = if (moving && spec.okLoMoving != null) spec.okLoMoving else spec.okLo
    val hi = if (moving && spec.okHiMoving != null) spec.okHiMoving else spec.okHi
    if (lo == null || hi == null) return Level.OK
    if (v < lo || v > hi) return Level.BAD
    val margin = (hi - lo) * 0.08f
    return if (v < lo + margin || v > hi - margin) Level.NEAR else Level.OK
}

private fun colorOf(level: Level): Color = when (level) {
    Level.OK -> Color(0xFF4CAF50)
    Level.NEAR -> YELLOW
    Level.BAD -> RED
}

val GAUGE_SPECS = listOf(
    GaugeSpec(0x0C, "لفات الموتور", "RPM", 0f, 7000f, Color(0xFFFF5252), 0, 700f, 900f, 700f, 4500f),
    GaugeSpec(0x0D, "السرعة", "كم/س", 0f, 220f, Color(0xFF40C4FF), 0),
    GaugeSpec(0x05, "حرارة المية", "°م", 40f, 120f, Color(0xFFFFB300), 0, 75f, 100f),
    GaugeSpec(0x11, "موضع الخنق", "%", 0f, 100f, Color(0xFF69F0AE), 0, 0f, 100f),
    GaugeSpec(0x0F, "حرارة هوا السحب", "°م", -10f, 80f, Color(0xFFB388FF), 0, 0f, 60f),
    GaugeSpec(0x2F, "البنزين", "%", 0f, 100f, Color(0xFFFFD180), 0, 15f, 100f)
)

@Composable
fun GaugeScreen(vm: MainViewModel) {
    val values by vm.gaugeValues.collectAsState()
    val rate by vm.samplesPerSec.collectAsState()
    val cycle by vm.cycleMs.collectAsState()

    val moving = (values[0x0D] ?: 0f) > 3f
    val bad = GAUGE_SPECS.mapNotNull { spec ->
        val v = values[spec.pid] ?: return@mapNotNull null
        if (levelOf(spec, v, moving) == Level.BAD)
            spec.title + " " + String.format(Locale.US, "%.${spec.decimals}f", v) + " " + spec.unit
        else null
    }

    Dialog(
        onDismissRequest = { vm.openGauges(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0E1A))
                .padding(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        "العدادات",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (rate <= 0f) "بيسخّن…"
                        else String.format(Locale.US, "%.1f قراءة/ثانية — الدورة %.0f مللي", rate, cycle.toFloat()),
                        color = Color(0xFF8FA3BF),
                        fontSize = 11.sp
                    )
                }
                TextButton(onClick = { vm.openGauges(false) }) {
                    Text("قفل", color = Color(0xFF40C4FF), fontWeight = FontWeight.Bold)
                }
            }

            if (bad.isNotEmpty()) {
                Text(
                    "⚠ برّه المدى: " + bad.joinToString(" — "),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(RED, RoundedCornerShape(10.dp))
                        .padding(8.dp)
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(GAUGE_SPECS) { spec ->
                    GaugeCard(spec, values[spec.pid], moving)
                }
            }

            Text(
                "القراءات بتتقرا واحدة ورا التانية من الكنترول. على K-line 10.4k الدورة بتاخد وقت أطول من CAN، فالرقم اللي فوق هو المعدل الحقيقي مش تقدير.",
                color = Color(0xFF6C7A90),
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(4.dp)
            )
        }
    }
}

@Composable
private fun GaugeCard(spec: GaugeSpec, value: Float?, moving: Boolean) {
    val level = if (value == null) Level.OK else levelOf(spec, value, moving)
    val accent = colorOf(level)
    val target = (value ?: spec.min).coerceIn(spec.min, spec.max)
    val needle by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 240, easing = LinearEasing),
        label = spec.title
    )
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF121A2B)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            Modifier.padding(8.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.15f)) {
                Dial(spec, needle, value != null, accent)
            }
            Text(
                if (value == null) "—" else String.format(Locale.US, "%.${spec.decimals}f", value),
                color = if (level == Level.BAD) RED else if (level == Level.NEAR) YELLOW else Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            Text(spec.unit, color = accent, fontSize = 11.sp)
            Text(spec.title, color = Color(0xFF8FA3BF), fontSize = 10.sp, textAlign = TextAlign.Center)
            val lo = if (moving && spec.okLoMoving != null) spec.okLoMoving else spec.okLo
            val hi = if (moving && spec.okHiMoving != null) spec.okHiMoving else spec.okHi
            if (lo != null && hi != null) {
                Text(
                    "الطبيعي " + String.format(Locale.US, "%.0f-%.0f", lo, hi),
                    color = Color(0xFF6C7A90),
                    fontSize = 9.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun Dial(spec: GaugeSpec, animated: Float, hasData: Boolean, accent: Color) {
    Canvas(Modifier.fillMaxSize().padding(4.dp)) {
        val radius = size.minDimension / 2f * 0.92f
        val center = Offset(size.width / 2f, size.height / 2f)
        val stroke = radius * 0.16f
        val start = 140f
        val sweep = 260f
        val topLeft = Offset(center.x - radius, center.y - radius)
        val arcSize = Size(radius * 2f, radius * 2f)

        drawArc(
            color = Color(0xFF1E2940),
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )

        val frac = ((animated - spec.min) / (spec.max - spec.min)).coerceIn(0f, 1f)
        if (hasData && frac > 0.001f) {
            drawArc(
                color = accent,
                startAngle = start,
                sweepAngle = sweep * frac,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        // علامات التدريج
        val tickOuter = radius - stroke * 1.25f
        val tickInner = radius - stroke * 2.0f
        for (i in 0..10) {
            val a = Math.toRadians((start + sweep * (i / 10f)).toDouble())
            val c = cos(a).toFloat()
            val s = sin(a).toFloat()
            drawLine(
                color = Color(0xFF31405C),
                start = Offset(center.x + c * tickInner, center.y + s * tickInner),
                end = Offset(center.x + c * tickOuter, center.y + s * tickOuter),
                strokeWidth = radius * 0.02f,
                cap = StrokeCap.Round
            )
        }

        // الإبرة
        val angle = Math.toRadians((start + sweep * frac).toDouble())
        val len = radius * 0.72f
        drawLine(
            color = if (hasData) Color.White else Color(0xFF3A4761),
            start = Offset(center.x - cos(angle).toFloat() * radius * 0.12f, center.y - sin(angle).toFloat() * radius * 0.12f),
            end = Offset(center.x + cos(angle).toFloat() * len, center.y + sin(angle).toFloat() * len),
            strokeWidth = radius * 0.055f,
            cap = StrokeCap.Round
        )
        drawCircle(color = accent, radius = radius * 0.09f, center = center)
        drawCircle(color = Color(0xFF121A2B), radius = radius * 0.04f, center = center)
    }
}
