@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.geometry.CornerRadius

private fun diamondPath(cx: Float, cy: Float, r: Float): Path = Path().apply {
    moveTo(cx, cy - r); lineTo(cx + r, cy); lineTo(cx, cy + r); lineTo(cx - r, cy); close()
}

private fun starPath(cx: Float, cy: Float, r: Float): Path = Path().apply {
    for (k in 0 until 10) {
        val a = (-90.0 + k * 36.0) * PI / 180.0
        val rr = if (k % 2 == 0) r else r * 0.45f
        val x = cx + (rr * cos(a)).toFloat()
        val y = cy + (rr * sin(a)).toFloat()
        if (k == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private fun triDownPath(cx: Float, cy: Float, r: Float): Path = Path().apply {
    moveTo(cx - r, cy - r * 0.8f); lineTo(cx + r, cy - r * 0.8f); lineTo(cx, cy + r); close()
}

private fun shortDate(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("d MMM", Locale.US)) }.getOrDefault(iso)

/** Fade + rise entrance, staggered by index. Uses graphicsLayer so layout never jumps. */
@Composable
private fun Reveal(index: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 70L)
        a.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    Box(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 36.dp.toPx() }) { content() }
}

@Composable
private fun animatedNum(target: Double): Double {
    var t by remember { mutableStateOf(0f) }
    LaunchedEffect(target) { t = target.toFloat() }
    val v by animateFloatAsState(t, tween(900, easing = FastOutSlowInEasing), label = "num")
    return v.toDouble()
}

@Composable
private fun CardTitle(title: String, sub: String? = null) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.padding(bottom = Space.s)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------------------
// Hero
// ---------------------------------------------------------------------------

@Composable
private fun HeroCard(avg: Double, values: List<Double>) {
    val cs = MaterialTheme.colorScheme
    val shown = animatedNum(avg)
    val recent = values.takeLast(3)
    val before = if (values.size >= 4) values.dropLast(3).takeLast(3) else emptyList()
    val delta: Double? = if (before.isNotEmpty()) recent.average() - before.average() else null
    val verdict = when {
        avg >= 75 -> "Crushing it"
        avg >= 50 && (delta ?: 0.0) >= 0 -> "Climbing steadily"
        avg >= 50 -> "Holding on"
        else -> "Room to grow"
    }
    val sub = when {
        delta == null -> "Keep recording results to see your momentum."
        delta >= 0 -> "Your last ${recent.size} exams are ahead of the ones before."
        else -> "Your last ${recent.size} dipped a little. Bounce back next one."
    }
    val on = cs.onPrimaryContainer
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(Radius.xl))
            .background(Brush.linearGradient(listOf(cs.primaryContainer, cs.tertiaryContainer)))
            .padding(Space.l)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l)) {
                Box(Modifier.size(118.dp), contentAlignment = Alignment.Center) {
                    Donut((avg / 100.0).toFloat().coerceIn(0f, 1f), on.copy(alpha = 0.14f), cs.primary, Modifier.fillMaxSize(), 13.dp)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(num(shown) + "%", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = on, maxLines = 1)
                        Text("average", style = MaterialTheme.typography.labelSmall, color = on.copy(alpha = 0.75f))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                    Text(verdict, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = on)
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = on.copy(alpha = 0.85f))
                }
            }
            if (delta != null) {
                val up = delta >= 0
                Pill(
                    (if (up) "\u25B2 +" else "\u25BC ") + num(delta) + " pts vs earlier",
                    (if (up) scoreColor(90.0) else scoreColor(10.0)).copy(alpha = 0.25f),
                    on
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Trend chart: smooth curve, zones, scrub to inspect
// ---------------------------------------------------------------------------

@Composable
private fun TrendCard(scored: List<Pair<Exam, Double>>) {
    val cs = MaterialTheme.colorScheme
    val values = scored.map { it.second }
    val n = values.size
    var sel by remember(n) { mutableStateOf(n - 1) }
    val si = sel.coerceIn(0, n - 1)
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(values) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(1200, easing = FastOutSlowInEasing))
    }
    val scroll = rememberScrollState()
    LaunchedEffect(n) {
        delay(150)
        scroll.animateScrollTo(scroll.maxValue, tween(700, easing = FastOutSlowInEasing))
    }
    val measurer = rememberTextMeasurer()
    val lineA = cs.primary
    val lineB = cs.tertiary
    val grid = cs.outlineVariant.copy(alpha = 0.6f)
    val labelColor = cs.onSurfaceVariant
    val surface = cs.surfaceContainerLow
    val good = scoreColor(90.0)
    val mid = scoreColor(60.0)
    val bad = scoreColor(10.0)
    val minV = minOf(0.0, values.minOrNull() ?: 0.0)
    val maxV = maxOf(100.0, values.maxOrNull() ?: 100.0)
    val chartH = 310.dp
    val hiIdx = values.indices.maxByOrNull { values[it] } ?: -1
    val loIdx = values.indices.minByOrNull { values[it] } ?: -1
    val showLow = n >= 2 && loIdx != hiIdx && values[loIdx] < values[hiIdx]

    Panel(color = cs.surfaceContainerLow, corner = Radius.l) {
        CardTitle("Score trend", "Tap a point to inspect, swipe sideways to scroll")
        AnimatedContent(
            targetState = si,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "selected"
        ) { i ->
            val e = scored[i.coerceIn(0, n - 1)]
            val v = e.second
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.first.name, style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(shortDate(e.first.date) + " \u00B7 " + cap(e.first.type), style = MaterialTheme.typography.bodySmall, color = labelColor)
                }
                Text(num(v) + "%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = scoreColor(v))
            }
        }
        Spacer(Modifier.height(Space.s))
        Row(Modifier.fillMaxWidth()) {
            // fixed y-axis labels
            Canvas(Modifier.width(30.dp).height(chartH)) {
                val h = size.height
                val padT = 46.dp.toPx()
                val padB = 30.dp.toPx()
                val labelStyle = TextStyle(color = labelColor, fontSize = 10.sp)
                for (g in listOf(0.0, 25.0, 50.0, 75.0, 100.0)) {
                    val y = padT + (h - padT - padB) * (1f - ((g - minV) / (maxV - minV)).toFloat())
                    val lay = measurer.measure(num(g), labelStyle)
                    drawText(lay, topLeft = Offset(size.width - lay.size.width - 4.dp.toPx(), y - lay.size.height / 2f))
                }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val step = 54.dp
                val chartW = maxOf(maxWidth, step * (n - 1).coerceAtLeast(0) + 44.dp)
                Box(Modifier.horizontalScroll(scroll)) {
                    Canvas(
                        Modifier.width(chartW).height(chartH)
                            .pointerInput(n) {
                                val padX = 22.dp.toPx()
                                detectTapGestures { o ->
                                    val inner = size.width - 2 * padX
                                    sel = if (n <= 1) 0 else (((o.x - padX) / inner) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                                }
                            }
                    ) {
                        val w = size.width
                        val h = size.height
                        val padX = 22.dp.toPx()
                        val padT = 46.dp.toPx()
                        val padB = 30.dp.toPx()
                        val plotW = w - 2 * padX
                        fun yOf(v: Double): Float = padT + (h - padT - padB) * (1f - ((v - minV) / (maxV - minV)).toFloat())
                        val xs = FloatArray(n) { i -> if (n <= 1) w / 2f else padX + plotW * i / (n - 1).toFloat() }
                        val ys = FloatArray(n) { i -> yOf(values[i]) }

                        val top = yOf(maxV)
                        val y75 = yOf(75.0)
                        val y50 = yOf(50.0)
                        val bottom = yOf(minV)
                        drawRect(good.copy(alpha = 0.06f), Offset(0f, top), Size(w, y75 - top))
                        drawRect(mid.copy(alpha = 0.05f), Offset(0f, y75), Size(w, y50 - y75))
                        drawRect(bad.copy(alpha = 0.05f), Offset(0f, y50), Size(w, bottom - y50))

                        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 10f))
                        for (g in listOf(0.0, 25.0, 50.0, 75.0, 100.0)) {
                            val y = yOf(g)
                            drawLine(grid, Offset(0f, y), Offset(w, y), 0.6f.dp.toPx(), pathEffect = dash)
                        }

                        val labelStyle = TextStyle(color = labelColor, fontSize = 10.sp)
                        val selStyle = TextStyle(color = cs.onSurface, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        for (i in 0 until n) {
                            val lay = measurer.measure(shortDate(scored[i].first.date), if (i == si) selStyle else labelStyle)
                            val lx = (xs[i] - lay.size.width / 2f).coerceIn(0f, w - lay.size.width)
                            drawText(lay, topLeft = Offset(lx, h - padB + 10.dp.toPx()))
                        }

                        val brush = Brush.horizontalGradient(listOf(lineA, lineB), startX = padX, endX = (w - padX).coerceAtLeast(padX + 1f))
                        val stroke = Stroke(1.6f.dp.toPx(), cap = StrokeCap.Butt, join = StrokeJoin.Miter, miter = 10f)

                        clipRect(0f, 0f, w * reveal.value, h) {
                            if (n >= 2) {
                                val line = Path()
                                for (i in 0 until n) {
                                    if (i == 0) line.moveTo(xs[0], ys[0]) else line.lineTo(xs[i], ys[i])
                                }
                                val fill = Path()
                                fill.addPath(line)
                                fill.lineTo(xs[n - 1], bottom)
                                fill.lineTo(xs[0], bottom)
                                fill.close()
                                drawPath(fill, Brush.verticalGradient(listOf(lineA.copy(alpha = 0.22f), lineA.copy(alpha = 0f)), startY = padT, endY = bottom))
                                drawPath(line, brush, style = stroke)
                            }
                            for (i in 0 until n) {
                                if (i == hiIdx || (showLow && i == loIdx)) continue
                                val c = if (values[i] >= 75) good else if (values[i] >= 50) mid else bad
                                drawPath(diamondPath(xs[i], ys[i], 6.5f.dp.toPx()), surface)
                                drawPath(diamondPath(xs[i], ys[i], 4.5f.dp.toPx()), c)
                            }
                            // highest: glowing star with a label
                            if (hiIdx >= 0) {
                                val x = xs[hiIdx]
                                val y = ys[hiIdx]
                                drawCircle(good.copy(alpha = 0.18f), 17.dp.toPx(), Offset(x, y))
                                drawPath(starPath(x, y, 11.dp.toPx()), surface)
                                drawPath(starPath(x, y, 9.dp.toPx()), good)
                                val lay = measurer.measure("HIGH " + num(values[hiIdx]) + "%", TextStyle(color = surface, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                                val pw = lay.size.width + 14.dp.toPx()
                                val ph = lay.size.height + 6.dp.toPx()
                                val px = (x - pw / 2f).coerceIn(0f, w - pw)
                                val py = (y - 15.dp.toPx() - ph).coerceAtLeast(0f)
                                drawRoundRect(good, Offset(px, py), Size(pw, ph), CornerRadius(ph / 2f))
                                drawText(lay, topLeft = Offset(px + 7.dp.toPx(), py + 3.dp.toPx()))
                            }
                            // lowest: down marker with a label
                            if (showLow) {
                                val x = xs[loIdx]
                                val y = ys[loIdx]
                                drawCircle(bad.copy(alpha = 0.18f), 15.dp.toPx(), Offset(x, y))
                                drawPath(triDownPath(x, y, 9.dp.toPx()), surface)
                                drawPath(triDownPath(x, y, 7.dp.toPx()), bad)
                                val lay = measurer.measure("LOW " + num(values[loIdx]) + "%", TextStyle(color = surface, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                                val pw = lay.size.width + 14.dp.toPx()
                                val ph = lay.size.height + 6.dp.toPx()
                                val px = (x - pw / 2f).coerceIn(0f, w - pw)
                                val below = y + 14.dp.toPx()
                                val py = if (below + ph <= h - padB + 4.dp.toPx()) below else y - 14.dp.toPx() - ph
                                drawRoundRect(bad, Offset(px, py), Size(pw, ph), CornerRadius(ph / 2f))
                                drawText(lay, topLeft = Offset(px + 7.dp.toPx(), py + 3.dp.toPx()))
                            }
                        }

                        if (reveal.value > 0.95f) {
                            val v = values[si]
                            val c = if (v >= 75) good else if (v >= 50) mid else bad
                            drawLine(c.copy(alpha = 0.45f), Offset(xs[si], ys[si]), Offset(xs[si], bottom), 1.dp.toPx(), pathEffect = dash)
                            if (si == hiIdx || (showLow && si == loIdx)) {
                                drawCircle(c.copy(alpha = 0.25f), 21.dp.toPx(), Offset(xs[si], ys[si]))
                            } else {
                                drawPath(diamondPath(xs[si], ys[si], 15.dp.toPx()), c.copy(alpha = 0.2f))
                                drawPath(diamondPath(xs[si], ys[si], 9.dp.toPx()), surface)
                                drawPath(diamondPath(xs[si], ys[si], 7.dp.toPx()), c)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Recent form bars
// ---------------------------------------------------------------------------

@Composable
private fun FormBar(value: Double, label: String, index: Int) {
    val cs = MaterialTheme.colorScheme
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(value) { go = true }
    val frac by animateFloatAsState(
        if (go) (value / 100.0).toFloat().coerceIn(0.02f, 1f) else 0f,
        tween(700, delayMillis = index * 70, easing = FastOutSlowInEasing), label = "bar"
    )
    val c = scoreColor(value)
    Column(Modifier.width(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(num(value), style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Box(Modifier.height(110.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(frac)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                    .background(Brush.verticalGradient(listOf(c, c.copy(alpha = 0.45f))))
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun FormCard(scored: List<Pair<Exam, Double>>) {
    val cs = MaterialTheme.colorScheme
    val last = scored.takeLast(8)
    Panel(color = cs.surfaceContainerLow, corner = Radius.l) {
        CardTitle("Recent form", "Your last ${last.size} exams, newest on the right")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            last.forEachIndexed { i, p ->
                FormBar(p.second, runCatching { LocalDate.parse(p.first.date).dayOfMonth.toString() }.getOrDefault(""), i)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Bands, meters, rings
// ---------------------------------------------------------------------------

@Composable
private fun BandsCard(values: List<Double>) {
    val cs = MaterialTheme.colorScheme
    val strong = values.count { it >= 75 }
    val okay = values.count { it >= 50 && it < 75 }
    val weak = values.count { it < 50 }
    val cStrong = scoreColor(90.0)
    val cOk = scoreColor(60.0)
    val cWeak = scoreColor(10.0)
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(values) { go = true }
    val grow by animateFloatAsState(if (go) 1f else 0.001f, tween(900, easing = FastOutSlowInEasing), label = "bands")
    Panel(color = cs.surfaceContainerLow, corner = Radius.l) {
        CardTitle("Score bands", "How your results are spread")
        Row(
            Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(50)).background(cs.surfaceContainerHighest),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (strong > 0) Box(Modifier.weight(strong * grow).fillMaxHeight().background(cStrong))
            if (okay > 0) Box(Modifier.weight(okay * grow).fillMaxHeight().background(cOk))
            if (weak > 0) Box(Modifier.weight(weak * grow).fillMaxHeight().background(cWeak))
        }
        Spacer(Modifier.height(Space.s))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BandKey(cStrong, "Strong 75+", strong)
            BandKey(cOk, "Okay 50-75", okay)
            BandKey(cWeak, "Weak <50", weak)
        }
    }
}

@Composable
private fun BandKey(color: Color, label: String, count: Int) {
    val cs = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun MeterRow(label: String, value: Double, index: Int) {
    val cs = MaterialTheme.colorScheme
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(value) { go = true }
    val frac by animateFloatAsState(
        if (go) (value / 100.0).toFloat().coerceIn(0f, 1f) else 0f,
        tween(800, delayMillis = index * 90, easing = FastOutSlowInEasing), label = "meter"
    )
    val c = scoreColor(value)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.width(66.dp), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
        Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(50)).background(cs.surfaceContainerHighest)) {
            Box(
                Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(c.copy(alpha = 0.55f), c)))
            )
        }
        Text(num(value) + "%", Modifier.width(52.dp), style = MaterialTheme.typography.labelLarge, color = c, textAlign = TextAlign.End)
    }
}

@Composable
private fun RingStat(label: String, value: Double, color: Color, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val shown = animatedNum(value)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
            Donut((value / 100.0).toFloat().coerceIn(0f, 1f), cs.surfaceContainerHighest, color, Modifier.fillMaxSize(), 11.dp)
            Text(num(shown) + "%", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun HighLow(title: String, value: Double, name: String, color: Color, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val shown = animatedNum(value)
    Column(
        modifier.clip(RoundedCornerShape(Radius.m))
            .background(Brush.verticalGradient(listOf(color.copy(alpha = 0.24f), cs.surfaceContainerLow)))
            .padding(Space.m)
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        Text(num(shown) + "%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = color)
        Text(name, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------------------
// Screen
// ---------------------------------------------------------------------------

@Composable
fun InsightsScreen() {
    val cs = MaterialTheme.colorScheme
    var f by rememberSaveable { mutableStateOf(0) }
    val scored = Store.exams
        .filter { it.hasResult() && (f == 0 || it.type == EXAM_TYPES[f - 1]) }
        .sortedBy { it.date }
        .mapNotNull { e -> e.score().percentage?.let { e to it } }
    val values = scored.map { it.second }
    val avg = if (values.isEmpty()) 0.0 else values.sum() / values.size
    val hi = scored.maxByOrNull { it.second }
    val lo = scored.minByOrNull { it.second }
    val accs = scored.mapNotNull { it.first.score().accuracy }
    val acc = if (accs.isEmpty()) 0.0 else accs.sum() / accs.size
    val rates = scored.mapNotNull { it.first.score().attemptRate }
    val rate = if (rates.isEmpty()) 0.0 else rates.sum() / rates.size
    val byType = EXAM_TYPES.mapNotNull { t ->
        val v = scored.filter { it.first.type == t }.map { it.second }
        if (v.isEmpty()) null else cap(t) to v.average()
    }
    val bestRank = scored.mapNotNull { it.first.rank }.minOrNull()

    ScreenFrame(
        logo = true,
        title = "Insights",
        subtitle = "${Store.exams.size} exams, ${Store.exams.count { it.hasResult() }} with results",
        actions = {
            ShareCardButton("Share score trend card") {
                ShareCards.trendJob(scored, if (f == 0) "All exams" else cap(EXAM_TYPES[f - 1]) + " exams")
            }
            ReportButton(ReportKind.Exams)
        }
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Space.m)
        ) {
            ConnectedGroup(listOf("All", "Daily", "Weekly", "Monthly"), f, { f = it })
            if (values.isEmpty()) {
                EmptyState("No results yet", "Record scores on your exams and the trend appears here.")
            } else {
                Reveal(0) { HeroCard(avg, values) }
                Reveal(1) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        StatTile(values.size.toDouble(), "Scored", cs.secondaryContainer, cs.onSecondaryContainer, Modifier.weight(1f))
                        StatTile(hi?.second ?: 0.0, "Top score", cs.primaryContainer, cs.onPrimaryContainer, Modifier.weight(1f), "%")
                        if (bestRank != null) {
                            StatTile(bestRank.toDouble(), "Best rank", cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f))
                        } else {
                            StatTile(acc, "Accuracy", cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f), "%")
                        }
                    }
                }
                Reveal(2) { TrendCard(scored) }
                if (values.size >= 2) Reveal(3) { FormCard(scored) }
                Reveal(4) {
                    Panel(color = cs.surfaceContainerLow, corner = Radius.l) {
                        CardTitle("Precision", "How carefully you answer")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            RingStat("Accuracy", acc, cs.tertiary, Modifier.weight(1f))
                            RingStat("Attempted", rate, cs.secondary, Modifier.weight(1f))
                        }
                    }
                }
                Reveal(5) { BandsCard(values) }
                if (f == 0 && byType.size >= 2) {
                    Reveal(6) {
                        Panel(color = cs.surfaceContainerLow, corner = Radius.l) {
                            CardTitle("By exam type", "Average score for each kind")
                            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                                byType.forEachIndexed { i, p -> MeterRow(p.first, p.second, i) }
                            }
                        }
                    }
                }
                if (hi != null && lo != null && scored.size >= 2) {
                    Reveal(7) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            HighLow("Highest", hi.second, hi.first.name, scoreColor(90.0), Modifier.weight(1f))
                            HighLow("Lowest", lo.second, lo.first.name, scoreColor(10.0), Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
