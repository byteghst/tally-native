@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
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
    var signUp by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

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
            ConnectedGroup(listOf("Sign in", "Create account"), if (signUp) 1 else 0, { signUp = it == 1; msg = null })
            Spacer(Modifier.height(14.dp))
            TField(email, { email = it }, "Email", keyboard = androidx.compose.ui.text.input.KeyboardType.Email)
            Spacer(Modifier.height(10.dp))
            TField(pw, { pw = it }, "Password", password = true)
            AnimatedVisibility(visible = msg != null) {
                Text(
                    msg.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.error,
                    modifier = Modifier.padding(top = 10.dp, start = 6.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            ExpressiveButton(
                text = if (busy) "Please wait" else if (signUp) "Create account" else "Sign in",
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    when {
                        !email.contains('@') -> msg = "Enter a valid email address"
                        pw.length < 6 -> msg = "Password must be at least 6 characters"
                        else -> scope.launch {
                            busy = true
                            msg = null
                            val r = if (signUp) Store.signUp(email, pw) else Store.signIn(email, pw)
                            busy = false
                            if (!r.ok) msg = r.message
                        }
                    }
                }
            )
            AnimatedVisibility(visible = busy) {
                Box(Modifier.fillMaxWidth().padding(top = Space.m), contentAlignment = Alignment.Center) {
                    LoadingLogo(32.dp)
                }
            }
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
fun Countdown(target: LocalDateTime, color: Color, style: androidx.compose.ui.text.TextStyle) {
    val now by nowTicker()
    val ms = target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - now
    Text(countdownText(ms), style = style, color = color, maxLines = 1)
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
    val due = Store.deadlines.filter { !it.done }.take(3)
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
                    items(due, key = { "d" + it.id }) { d -> DeadlineRow(d, Modifier.animateItem()) }
                    item(key = "allDeadlines") { ExpressiveButton("All deadlines", { nav.push(Route.Deadlines) }, kind = BtnKind.Tonal) }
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
                    if (e.rank != null) DetailLine("Rank", e.rank.toString() + (e.participants?.let { " of $it" } ?: ""))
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

// ---------------------------------------------------------------------------
// Calendar
// ---------------------------------------------------------------------------

@Composable
fun CalendarScreen() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selected by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val month = YearMonth.parse(monthKey)
    val first = month.atDay(1)
    val offset = (first.dayOfWeek.value + 1) % 7 // weeks start on Saturday
    val rows = (offset + month.lengthOfMonth() + 6) / 7
    val today = LocalDate.now()
    val exams = Store.exams
    val deadlines = Store.deadlines

    ScreenFrame(logo = true, title = "Calendar", subtitle = month.month.name.lowercase().replaceFirstChar { it.uppercase() } + " " + month.year) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { monthKey = month.minusMonths(1).toString() }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { monthKey = YearMonth.now().toString(); selected = today.toString() }) { Text("Today") }
                Spacer(Modifier.weight(1f))
                FilledTonalIconButton(onClick = { monthKey = month.plusMonths(1).toString() }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }
            Panel(color = cs.surfaceContainerLow, corner = Radius.l, padding = Space.xs) {
                Row(Modifier.fillMaxWidth()) {
                    for (h in listOf("S", "S", "M", "T", "W", "T", "F")) {
                        Text(h, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(6.dp))
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth()) {
                        for (c in 0 until 7) {
                            val dayNo = r * 7 + c - offset + 1
                            if (dayNo < 1 || dayNo > month.lengthOfMonth()) {
                                Spacer(Modifier.weight(1f).height(48.dp))
                            } else {
                                val date = month.atDay(dayNo)
                                val iso = date.toString()
                                val isSel = iso == selected
                                val bg by animateColorAsState(
                                    when {
                                        isSel -> cs.primary
                                        date == today -> cs.primaryContainer
                                        else -> Color.Transparent
                                    },
                                    Motion.effects(), label = "day"
                                )
                                val fg = when {
                                    isSel -> cs.onPrimary
                                    date == today -> cs.onPrimaryContainer
                                    else -> cs.onSurface
                                }
                                val hasExam = exams.any { it.date == iso }
                                val hasDue = deadlines.any { it.dueDate == iso && !it.done }
                                val spoken = prettyDate(iso) + (if (hasExam) ", exam" else "") + (if (hasDue) ", deadline" else "")
                                Box(
                                    Modifier.weight(1f).height(48.dp).clip(CircleShape).clickable { selected = iso }
                                        .padding(2.dp).clip(CircleShape).background(bg)
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = spoken
                                            this.semSelected = isSel
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(dayNo.toString(), style = MaterialTheme.typography.bodyMedium, color = fg)
                                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.height(6.dp)) {
                                            if (hasExam) Box(Modifier.size(5.dp).background(if (isSel) cs.onPrimary else cs.primary, CircleShape))
                                            if (hasDue) Box(Modifier.size(5.dp).background(if (isSel) cs.onPrimary else cs.tertiary, CircleShape))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            AnimatedContent(
                targetState = selected,
                transitionSpec = { fadeIn(tween(200, delayMillis = 60)) togetherWith fadeOut(tween(100)) },
                label = "dayList"
            ) { sel ->
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    SectionLabel(prettyDate(sel))
                    val dayExams = exams.filter { it.date == sel }
                    val dayDue = deadlines.filter { it.dueDate == sel }
                    if (dayExams.isEmpty() && dayDue.isEmpty()) {
                        Text("Nothing scheduled.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = Space.xs))
                    }
                    dayExams.forEach { e -> ExamRow(e, { nav.push(Route.ExamDetail(e.id)) }) }
                    dayDue.forEach { d -> DeadlineRow(d) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Insights
// ---------------------------------------------------------------------------

@Composable
fun TrendChart(values: List<Double>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val grid = cs.outlineVariant
    val line = cs.primary
    val good = scoreColor(90.0)
    val bad = scoreColor(10.0)
    val p = remember { Animatable(0f) }
    LaunchedEffect(values) {
        p.snapTo(0f)
        p.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    val hiIdx = values.indices.maxByOrNull { values[it] } ?: -1
    val loIdx = values.indices.minByOrNull { values[it] } ?: -1
    Canvas(modifier) {
        val minV = minOf(0.0, values.minOrNull() ?: 0.0)
        val maxV = maxOf(100.0, values.maxOrNull() ?: 100.0)
        val padX = 14.dp.toPx()
        val padY = 14.dp.toPx()
        fun px(i: Int): Float =
            if (values.size <= 1) size.width / 2f else padX + (size.width - 2 * padX) * i / (values.size - 1).toFloat()
        fun py(v: Double): Float = padY + (size.height - 2 * padY) * (1f - ((v - minV) / (maxV - minV)).toFloat())
        for (g in listOf(0.0, 25.0, 50.0, 75.0, 100.0)) {
            drawLine(grid, Offset(padX, py(g)), Offset(size.width - padX, py(g)), 1.dp.toPx())
        }
        val shown = (values.size - 1).coerceAtLeast(0) * p.value
        for (i in 0 until values.size - 1) {
            val f = (shown - i).coerceIn(0f, 1f)
            if (f > 0f) {
                val a = Offset(px(i), py(values[i]))
                val b = Offset(px(i + 1), py(values[i + 1]))
                drawLine(line, a, Offset(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        for (i in values.indices) {
            if (i <= shown + 0.001f) {
                val col = when (i) {
                    hiIdx -> good
                    loIdx -> bad
                    else -> line
                }
                drawCircle(cs.surface, 7.dp.toPx(), Offset(px(i), py(values[i])))
                drawCircle(col, 5.dp.toPx(), Offset(px(i), py(values[i])))
            }
        }
    }
}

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
    val accs = Store.exams.filter { it.hasResult() }.mapNotNull { it.score().accuracy }
    val acc = if (accs.isEmpty()) 0.0 else accs.sum() / accs.size

    ScreenFrame(logo = true, title = "Insights", subtitle = "${Store.exams.size} exams, ${Store.exams.count { it.hasResult() }} with results") {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            ConnectedGroup(listOf("All", "Daily", "Weekly", "Monthly"), f, { f = it })
            if (values.isEmpty()) {
                EmptyState("No results yet", "Record scores on your exams and the trend appears here.")
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    StatTile(avg, "Average", cs.primaryContainer, cs.onPrimaryContainer, Modifier.weight(1f), "%")
                    StatTile(acc, "Accuracy", cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f), "%")
                    StatTile(values.size.toDouble(), "Scored", cs.secondaryContainer, cs.onSecondaryContainer, Modifier.weight(1f))
                }
                Panel(color = cs.surfaceContainerLow, corner = Radius.l) {
                    Text("Score trend", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                    Spacer(Modifier.height(10.dp))
                    TrendChart(values, Modifier.fillMaxWidth().height(190.dp))
                }
                if (hi != null && lo != null) {
                    Panel(color = cs.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Highest", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                                Text(num(hi.second) + "%", style = MaterialTheme.typography.headlineSmall, color = scoreColor(90.0))
                                Text(hi.first.name, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("Lowest", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                                Text(num(lo.second) + "%", style = MaterialTheme.typography.headlineSmall, color = scoreColor(10.0))
                                Text(lo.first.name, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
