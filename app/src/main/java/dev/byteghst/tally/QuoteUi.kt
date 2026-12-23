@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

/** The torn-off calendar page on Home. */
@Composable
fun HomeQuoteCard(q: Quote) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val fresh = q.date == LocalDate.now() && Quotes.seenId != q.id
    val hole = cs.surface
    PressSurface(
        onClick = {
            Quotes.origin = bounds
            nav.push(Route.Quote(q.id))
        },
        modifier = Modifier.fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .drawWithContent {
                drawContent()
                // Perforation: half circles punched out of the top edge.
                val r = 5.dp.toPx()
                val count = (size.width / (r * 3.2f)).toInt().coerceAtLeast(1)
                val step = size.width / count
                for (i in 0 until count) drawCircle(hole, r, Offset(step * (i + 0.5f), 0f))
            },
        color = cs.surfaceContainerHigh,
        restCorner = Radius.s,
        pressedCorner = Radius.s
    ) {
        Row(Modifier.padding(start = Space.m, end = Space.m, top = Space.m, bottom = Space.s)) {
            Text("\u201C", fontSize = 56.sp, lineHeight = 56.sp, fontWeight = FontWeight.Black, color = cs.primary)
            Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(q.date.format(QUOTE_DATE), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    if (fresh) {
                        Spacer(Modifier.width(Space.xs))
                        Box(Modifier.size(8.dp).clip(CircleShape).background(cs.primary))
                        Spacer(Modifier.width(4.dp))
                        Text("new", style = MaterialTheme.typography.labelSmall, color = cs.primary)
                    }
                }
                Spacer(Modifier.height(Space.xxs))
                Text(q.text, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = QuoteFont), color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun customAccent(): Int? = if (Store.palette == 2) Store.accent else null

@Composable
fun QuoteScreen(id: String?) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val motion = rememberAnimationsEnabled()

    // The push can arrive a moment before the row is marked sent, so look again once.
    LaunchedEffect(id) {
        Quotes.refresh()
        if (id != null && Quotes.list.none { it.id == id }) {
            delay(5000)
            Quotes.refresh()
        }
    }

    val q = Quotes.list.firstOrNull { it.id == id } ?: Quotes.list.firstOrNull()
    LaunchedEffect(q?.id) { if (q != null) Quotes.markSeen(q.id) }

    val from = remember { Quotes.origin.also { Quotes.origin = null } }
    val open = remember { Animatable(if (motion && from != null) 0f else 1f) }
    LaunchedEffect(Unit) { open.animateTo(1f, Motion.spatial()) }

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val t = open.value
            if (from != null && size.width > 0f && size.height > 0f) {
                transformOrigin = TransformOrigin(0f, 0f)
                val sx = from.width / size.width
                val sy = from.height / size.height
                scaleX = sx + (1f - sx) * t
                scaleY = sy + (1f - sy) * t
                translationX = from.left * (1f - t)
                translationY = from.top * (1f - t)
                alpha = (0.4f + t).coerceIn(0f, 1f)
            }
        }
    ) {
        ScreenFrame(
            title = "Daily page",
            onBack = { nav.pop() },
            actions = { TextButton(onClick = { nav.push(Route.QuoteArchive) }) { Text("Past quotes") } }
        ) {
            if (q == null) {
                EmptyState("No quote yet", "The first daily quote will appear here.")
                return@ScreenFrame
            }
            val style = Quotes.style
            val accent = customAccent()
            val card by produceState<Bitmap?>(null, q.id, q.text, style, accent) {
                value = null
                value = withContext(Dispatchers.Default) { runCatching { QuoteCard.job(q, style, accent).render(ctx) }.getOrNull() }
            }
            var busy by remember { mutableStateOf(false) }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.m).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(Space.s)
            ) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(Radius.m)).background(cs.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    val b = card
                    if (b == null) LoadingLogo(40.dp) else Image(
                        b.asImageBitmap(),
                        contentDescription = "${q.text}. ${q.author}, ${q.source}. ${q.date.format(QUOTE_DATE)}",
                        modifier = Modifier.fillMaxSize()
                    )
                }
                ConnectedGroup(listOf("Ink", "Paper", "Dawn"), style, { Quotes.applyStyle(it) })
                ExpressiveButton(
                    text = "Download",
                    enabled = card != null && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val b = card
                        if (b != null) scope.launch {
                            busy = true
                            val uri = withContext(Dispatchers.IO) { ShareCards.saveToPictures(ctx, b, "Quote") }
                            busy = false
                            Store.toast.show(if (uri == null) "Could not save the image" else "Saved to Pictures/Tally")
                        }
                    }
                )
                ExpressiveButton(
                    text = "Share",
                    enabled = card != null && !busy,
                    kind = BtnKind.Tonal,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val b = card
                        if (b != null) scope.launch {
                            busy = true
                            val uri = withContext(Dispatchers.IO) { ShareCards.cacheUri(ctx, b, "Quote") }
                            busy = false
                            if (uri == null) Store.toast.show("Could not prepare the image") else shareImage(ctx, uri)
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun QuoteArchiveScreen() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val months = remember(Quotes.list) { Quotes.list.groupBy { it.date.format(MONTH) } }
    ScreenFrame(title = "Past quotes", onBack = { nav.pop() }) {
        if (months.isEmpty()) EmptyState("No quotes yet", "Sent quotes are kept here.")
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.m, end = Space.m, bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            months.forEach { (month, quotes) ->
                stickyHeader(key = month) { SectionLabel(month, Modifier.fillMaxWidth().background(cs.surface)) }
                items(quotes, key = { it.id }) { q ->
                    Panel(color = cs.surfaceContainerLow) {
                        Text(q.text, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = QuoteFont), color = cs.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(Space.xxs))
                        Text(q.author + " \u00B7 " + q.date.format(QUOTE_DATE), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        Row {
                            TextButton(onClick = { nav.push(Route.Quote(q.id)) }) { Text("Open") }
                            TextButton(onClick = {
                                val style = Quotes.style
                                val accent = customAccent()
                                scope.launch {
                                    val ok = withContext(Dispatchers.Default) {
                                        runCatching {
                                            ShareCards.saveToPictures(ctx, QuoteCard.job(q, style, accent).render(ctx), "Quote")
                                        }.getOrNull() != null
                                    }
                                    Store.toast.show(if (ok) "Saved to Pictures/Tally" else "Could not save the image")
                                }
                            }) { Text("Download") }
                        }
                    }
                }
            }
        }
    }
}
