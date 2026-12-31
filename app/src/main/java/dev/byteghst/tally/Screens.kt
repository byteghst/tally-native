@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected as semSelected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

// ---------------------------------------------------------------------------
// Sign in / create account
// ---------------------------------------------------------------------------

@Composable
fun AuthScreen() {
    val cs = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    var signUp by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf(Store.authNotice) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Store.authNotice) { if (Store.authNotice != null) msg = Store.authNotice }

    Column(
        Modifier.fillMaxSize().background(cs.surface).verticalScroll(rememberScrollState())
            .statusBarsPadding().navigationBarsPadding().imePadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        TallyLogo(132.dp, animated = true, contentDescription = "Tally")
        Spacer(Modifier.height(Space.m))
        Text("Tally", style = MaterialTheme.typography.displaySmall, color = cs.onSurface)
        Spacer(Modifier.height(2.dp))
        Text("A manual-first exam tracker", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        Panel(corner = Radius.xl, padding = Space.m) {
            ConnectedGroup(listOf("Sign in", "Create account"), if (signUp) 1 else 0, {
                signUp = it == 1; msg = null; Store.authNotice = null
            })
            Spacer(Modifier.height(14.dp))
            TField(email, { email = it; msg = null }, "Email", keyboard = androidx.compose.ui.text.input.KeyboardType.Email)
            Spacer(Modifier.height(10.dp))
            TField(pw, { pw = it; msg = null }, "Password", password = true)
            if (!signUp) {
                TextButton(
                    onClick = {
                        if (!email.contains('@')) msg = "Enter your email address first."
                        else scope.launch {
                            busy = true
                            val r = Store.sendPasswordReset(email)
                            busy = false
                            msg = r.message
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.align(Alignment.End)
                ) { Text("Forgot password?") }
            }
            AnimatedVisibility(visible = msg != null) {
                Text(msg.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                    color = if (msg?.startsWith("If an account") == true || msg?.startsWith("Your password") == true) cs.tertiary else cs.error,
                    modifier = Modifier.padding(top = 8.dp, start = 6.dp))
            }
            Spacer(Modifier.height(12.dp))
            ExpressiveButton(
                text = if (busy) "Please wait" else if (signUp) "Create account" else "Sign in",
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    when {
                        !email.contains('@') -> msg = "Enter a valid email address"
                        pw.length < 6 -> msg = "Password must be at least 6 characters"
                        else -> scope.launch {
                            busy = true; msg = null
                            val r = if (signUp) Store.signUp(email, pw) else Store.signIn(email, pw)
                            busy = false
                            if (!r.ok) msg = r.message
                        }
                    }
                }
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f), color = cs.outlineVariant)
                Text("  OR  ", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                HorizontalDivider(Modifier.weight(1f), color = cs.outlineVariant)
            }
            Spacer(Modifier.height(16.dp))
            GoogleButton(
                text = "Continue with Google",
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true; msg = null
                        val r = Store.signInWithGoogle(context)
                        busy = false
                        if (!r.ok) msg = r.message
                    }
                }
            )
            AnimatedVisibility(visible = busy) {
                Box(Modifier.fillMaxWidth().padding(top = Space.m), contentAlignment = Alignment.Center) { LoadingLogo(32.dp) }
            }
        }
    }
}

/** "Continue with Google" button: official four-colour G, pill shape, springy press, themed for light and dark. */
@Composable
private fun GoogleButton(text: String, onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        spring(dampingRatio = 0.55f, stiffness = 500f), label = "googleScale"
    )
    val alpha by animateFloatAsState(if (enabled) 1f else 0.6f, label = "googleAlpha")
    Surface(
        onClick = {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        interactionSource = source,
        shape = CircleShape,
        color = cs.surfaceContainerHighest,
        contentColor = cs.onSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outline.copy(alpha = 0.5f)),
        shadowElevation = if (pressed) 0.dp else 1.dp,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
            .semantics { contentDescription = text }
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.ic_google_g),
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                maxLines = 1
            )
        }
    }
}

@Composable
fun ResetPasswordScreen() {
    val cs = MaterialTheme.colorScheme
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(Store.authNotice) }
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().background(cs.surface).verticalScroll(rememberScrollState())
            .statusBarsPadding().navigationBarsPadding().imePadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        TallyLogo(104.dp, animated = true, contentDescription = "Tally")
        Spacer(Modifier.height(20.dp))
        Text("Set a new password", style = MaterialTheme.typography.headlineSmall, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        Text("Choose a strong password to secure your Tally account.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Panel(corner = Radius.xl, padding = Space.m) {
            TField(password, { password = it; message = null }, "New password", password = true)
            Spacer(Modifier.height(10.dp))
            TField(confirm, { confirm = it; message = null }, "Confirm new password", password = true)
            if (message != null) Text(message.orEmpty(), color = if (message?.startsWith("Your password") == true) cs.tertiary else cs.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(16.dp))
            ExpressiveButton(
                text = "Update password",
                onClick = {
                    when {
                        password.length < 6 -> message = "Password must be at least 6 characters."
                        password != confirm -> message = "The passwords do not match."
                        else -> scope.launch {
                            busy = true
                            val result = Store.completePasswordReset(password)
                            busy = false
                            message = result.message
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
            if (busy) Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) { LoadingLogo(30.dp) }
        }
    }
}

// ---------------------------------------------------------------------------
// Shared rows
// ---------------------------------------------------------------------------

@Composable
fun ExamRow(e: Exam, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val tone = typeTone(e.type)
    val d = runCatching { LocalDate.parse(e.date) }.getOrNull()
    val pct = if (e.hasResult()) e.score().percentage else null
    PressSurface(onClick, modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.clip(RoundedCornerShape(18.dp)).background(tone.container).sizeIn(minWidth = 56.dp, minHeight = 56.dp).padding(horizontal = Space.xxs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(d?.dayOfMonth?.toString() ?: "-", style = MaterialTheme.typography.titleLarge, color = tone.onContainer)
                Text(d?.month?.name?.take(3) ?: "", style = MaterialTheme.typography.labelSmall, color = tone.onContainer)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    cap(e.type) + (e.startTime?.let { " \u00B7 " + prettyTime(it) } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            if (pct != null) {
                Text(num(pct) + "%", style = MaterialTheme.typography.titleLarge, color = scoreColor(pct))
            } else {
                val t = if (e.status == "upcoming") typeTone("weekly") else Tone(cs.outline, cs.surfaceContainerHighest, cs.onSurfaceVariant)
                Pill(cap(e.status), t.container, t.onContainer)
            }
        }
    }
}

@Composable
fun Countdown(target: LocalDateTime, color: Color, style: androidx.compose.ui.text.TextStyle, zero: String = "Started") {
    val now by nowTicker()
    val ms = target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - now
    Text(countdownText(ms, zero), style = style, color = color, maxLines = 1)
}

@Composable
fun SyncBanner() {
    if (Store.offline || Store.pending > 0) {
        val cs = MaterialTheme.colorScheme
        val text = when {
            Store.pending > 0 && Store.offline -> "Offline \u00B7 ${Store.pending} change(s) waiting"
            Store.pending > 0 -> "Syncing ${Store.pending} change(s)"
            else -> "Offline \u00B7 showing saved data"
        }
        Pill(text, cs.secondaryContainer, cs.onSecondaryContainer)
    }
}

// ---------------------------------------------------------------------------
// Home
// ---------------------------------------------------------------------------

@Composable
fun HomeScreen() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val exams = Store.exams
    val next = remember(exams) {
        val limit = LocalDateTime.now().minusHours(2)
        exams.filter { it.status == "upcoming" }
            .mapNotNull { e -> e.startAt()?.let { e to it } }
            .filter { it.second.isAfter(limit) }
            .minByOrNull { it.second }?.first
    }
    val scored = exams.filter { it.hasResult() }.mapNotNull { it.score().percentage }
    val avg = if (scored.isEmpty()) 0.0 else scored.sum() / scored.size
    val best = scored.maxOrNull() ?: 0.0
    val recent = exams.filter { it.hasResult() }.take(3)
    val deadlines = Store.deadlines
    val nowMin by minuteClock()
    val featured = remember(deadlines, nowMin) { featuredDeadline(deadlines, nowMin) }
    val due = remember(deadlines, featured) { dueSoonList(deadlines, featured?.id, 3) }
    // First load with nothing on the device yet: show placeholders of the final size instead of a blank screen.
    val first = Store.loading && !Store.hydrated

    ScreenFrame(
        title = greeting() + (if (Store.userName.isNotEmpty()) ", ${Store.userName}" else ""),
        subtitle = Store.email,
        logo = true,
        actions = {
            IconButton(onClick = { Store.sync() }, enabled = !Store.loading) {
                Crossfade(targetState = Store.loading, label = "syncIcon") { busy ->
                    if (busy) LoadingLogo(26.dp) else Icon(Icons.Filled.Refresh, contentDescription = "Sync")
                }
            }
        }
    ) {
        TallyRefreshBox(Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Space.m, end = Space.m, top = Space.xxs, bottom = Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.s)
            ) {
                if (Store.offline || Store.pending > 0) item(key = "banner") { SyncBanner() }
                Quotes.list.firstOrNull()?.let { q -> item(key = "quote") { HomeQuoteCard(q) } }
                item(key = "next") {
                    if (first) {
                        SkeletonBlock(Modifier.fillMaxWidth().height(196.dp), Radius.xl)
                    } else if (next != null) {
                        val t = typeTone(next.type)
                        PressSurface(
                            onClick = { nav.push(Route.ExamDetail(next.id)) },
                            modifier = Modifier.fillMaxWidth(),
                            color = cs.primary,
                            restCorner = Radius.xl,
                            pressedCorner = Radius.m
                        ) {
                            Column(Modifier.padding(Space.l)) {
                                Text("NEXT EXAM", style = MaterialTheme.typography.labelMedium, color = cs.onPrimary.copy(alpha = 0.75f))
                                Spacer(Modifier.height(Space.xxs))
                                Text(next.name, style = MaterialTheme.typography.headlineSmall, color = cs.onPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(Space.xs))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Pill(cap(next.type), cs.onPrimary.copy(alpha = 0.16f), cs.onPrimary)
                                    Spacer(Modifier.width(Space.s))
                                    Text(
                                        prettyDate(next.date) + (next.startTime?.let { " \u00B7 " + prettyTime(it) } ?: ""),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(Space.m))
                                next.startAt()?.let { Countdown(it, cs.onPrimary, MaterialTheme.typography.displaySmall) }
                            }
                        }
                    } else {
                        Panel(color = cs.surfaceContainerLow) {
                            Text("No upcoming exam", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                            Spacer(Modifier.height(Space.xxs))
                            Text("Add one and a live countdown appears here.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                            Spacer(Modifier.height(Space.m))
                            ExpressiveButton("Add exam", { nav.push(Route.ExamEdit(null)) })
                        }
                    }
                }
                item(key = "deadline") {
                    if (first) SkeletonBlock(Modifier.fillMaxWidth().height(220.dp), Radius.xl) else HomeDeadlineCard(deadlines, nowMin)
                }
                item(key = "prayer") { PrayerCard() }
                item(key = "stats") {
                    if (first) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            repeat(3) { SkeletonBlock(Modifier.weight(1f).height(84.dp), Radius.m) }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            StatTile(exams.size.toDouble(), "Exams", cs.secondaryContainer, cs.onSecondaryContainer, Modifier.weight(1f))
                            StatTile(avg, "Average", cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f), suffix = "%")
                            StatTile(best, "Best", cs.primaryContainer, cs.onPrimaryContainer, Modifier.weight(1f), suffix = "%")
                        }
                    }
                }
                if (first) {
                    item(key = "skeletons") { SkeletonRows(3) }
                }
                if (recent.isNotEmpty()) {
                    item(key = "recentLabel") { SectionLabel("Recent results") }
                    items(recent, key = { "r" + it.id }) { e -> ExamRow(e, { nav.push(Route.ExamDetail(e.id)) }, Modifier.animateItem()) }
                }
                if (due.isNotEmpty()) {
                    item(key = "dueLabel") { SectionLabel("Due soon") }
                    items(due, key = { "d" + it.id }) { d -> DeadlineRow(d, Modifier.animateItem(), now = nowMin) }
                    item(key = "allDeadlines") { ExpressiveButton("All deadlines", { nav.push(Route.Deadlines()) }, kind = BtnKind.Tonal) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Exams
// ---------------------------------------------------------------------------

@Composable
fun ExamsScreen() {
    val nav = LocalNav.current
    var filter by rememberSaveable { mutableStateOf(0) }
    val all = Store.exams
    val list = if (filter == 0) all else all.filter { it.type == EXAM_TYPES[filter - 1] }
    val first = Store.loading && !Store.hydrated
    ScreenFrame(
        title = "Exams",
        subtitle = "${all.size} recorded",
        logo = true,
        actions = {
            TextButton(onClick = { nav.push(Route.Configs) }) { Text("Templates") }
        }
    ) {
        Box(Modifier.padding(horizontal = Space.m, vertical = 6.dp)) {
            ConnectedGroup(listOf("All", "Daily", "Weekly", "Monthly"), filter, { filter = it })
        }
        TallyRefreshBox(Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Space.m, end = Space.m, top = Space.xs, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(Space.s)
            ) {
                if (first) {
                    item(key = "skeletons") { SkeletonRows(6) }
                } else if (list.isEmpty()) {
                    item(key = "empty") { EmptyState("Nothing here yet", "Tap New exam to record your first one.") }
                }
                items(list, key = { it.id }) { e -> ExamRow(e, { nav.push(Route.ExamDetail(e.id)) }, Modifier.animateItem()) }
            }
        }
    }
}

@Composable
fun ExamDetailScreen(id: String) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val live = Store.exams.firstOrNull { it.id == id }
    val last = remember(id) { arrayOfNulls<Exam>(1) }
    if (live != null) last[0] = live
    val e = live ?: last[0]
    if (e == null) {
        ScreenFrame(title = "Exam", onBack = { nav.pop() }) {
            ErrorState(
                "Exam not found", "It may have been deleted on another device.",
                actionLabel = "Back", onAction = { nav.pop() }
            )
        }
        return
    }
    val sc = e.score()
    val tone = typeTone(e.type)
    var confirm by remember { mutableStateOf(false) }
    val prev = Store.exams
        .filter { it.type == e.type && it.hasResult() && it.date < e.date }
        .maxByOrNull { it.date }
    val prevPct = prev?.score()?.percentage

    ScreenFrame(title = e.name, subtitle = prettyDate(e.date), onBack = { nav.pop() }) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 28.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Pill(cap(e.type), tone.container, tone.onContainer)
                Pill(cap(e.status), cs.secondaryContainer, cs.onSecondaryContainer)
                e.startTime?.let { Pill(prettyTime(it) + (e.endTime?.let { x -> " - " + prettyTime(x) } ?: ""), cs.surfaceContainerHighest, cs.onSurfaceVariant) }
            }
            if (e.hasResult()) {
                Panel(color = cs.surfaceContainerLow, corner = Radius.xl, padding = Space.l) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                            Donut(((sc.percentage ?: 0.0) / 100.0).toFloat(), cs.surfaceContainerHighest, scoreColor(sc.percentage), Modifier.fillMaxSize())
                            Text((sc.percentage?.let { num(it) } ?: "-") + "%", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                        }
                        Spacer(Modifier.width(20.dp))
                        Column {
                            Text("Score", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                            Text(num(sc.finalScore) + " / " + num(sc.total), style = MaterialTheme.typography.headlineMedium, color = cs.onSurface)
                            if (sc.manual) Text("Manual override", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                        }
                    }
                }
                val pp = sc.percentage
                if (pp != null && prevPct != null) {
                    val dlt = Math.round((pp - prevPct) * 10.0) / 10.0
                    val tint = when {
                        dlt > 0 -> scoreColor(90.0)
                        dlt < 0 -> scoreColor(10.0)
                        else -> cs.onSurfaceVariant
                    }
                    Panel(color = cs.surfaceContainerLow) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                if (dlt == 0.0) "No change" else (if (dlt > 0) "\u25B2 +" else "\u25BC ") + num(dlt) + "%",
                                style = MaterialTheme.typography.titleMedium, color = tint
                            )
                            Text(
                                "vs previous " + e.type + " \u00B7 " + num(prevPct) + "% \u2192 " + num(pp) + "%",
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    StatTile((sc.accuracy ?: 0.0), "Accuracy", cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f), "%")
                    StatTile((sc.attemptRate ?: 0.0), "Attempted", cs.secondaryContainer, cs.onSecondaryContainer, Modifier.weight(1f), "%")
                }
                Panel(color = cs.surfaceContainerLow) {
                    DetailLine("MCQ correct", e.mcqCorrect?.toString() ?: "-")
                    DetailLine("MCQ wrong", e.mcqWrong?.toString() ?: "-")
                    DetailLine("Unanswered", e.mcqUnanswered?.toString() ?: "-")
                    DetailLine("MCQ score", num(sc.mcqScore))
                    DetailLine("Written score", num(sc.writtenScore))
                }
            } else if (e.status == "upcoming") {
                e.startAt()?.let { at ->
                    Panel(color = cs.primary, corner = Radius.xl, padding = Space.l) {
                        Text("STARTS IN", style = MaterialTheme.typography.labelMedium, color = cs.onPrimary.copy(alpha = 0.75f))
                        Countdown(at, cs.onPrimary, MaterialTheme.typography.displaySmall)
                    }
                }
            }
            Panel(color = cs.surfaceContainerLow) {
                DetailLine("Total marks", num(sc.total))
                DetailLine("MCQ", "${e.mcqCount} \u00D7 ${num(e.mcqMarks)}")
                DetailLine("Written", "${e.writtenCount} \u00D7 ${num(e.writtenMarks)}")
                DetailLine("Negative marking", num(e.negative) + " per wrong")
            }
            e.notes?.takeIf { it.isNotBlank() }?.let { n ->
                Panel(color = cs.surfaceContainerLow) {
                    Text("Notes", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    Text(n, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                ExpressiveButton("Edit", { nav.push(Route.ExamEdit(e.id)) }, Modifier.weight(1f))
                ExpressiveButton("Duplicate", { Store.duplicateExam(e.id); nav.pop() }, Modifier.weight(1f), kind = BtnKind.Tonal)
            }
            ExpressiveButton("Delete", { confirm = true }, Modifier.fillMaxWidth(), kind = BtnKind.Danger)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete this exam?") },
            text = { Text("This removes the exam and its result.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    Store.deleteExam(e.id)
                    nav.pop()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
    }
}
