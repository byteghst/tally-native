@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package dev.byteghst.tally

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected as semSelected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// ---------------------------------------------------------------------------
// Month paging helpers. The pager spans 250 years, so month and year ends need no special casing.
// ---------------------------------------------------------------------------

private val CAL_BASE: YearMonth = YearMonth.of(2000, 1)
private const val CAL_PAGES = 12 * 250
private val CELL_H = 54.dp

private fun calPage(ym: YearMonth): Int = ChronoUnit.MONTHS.between(CAL_BASE, ym).toInt().coerceIn(0, CAL_PAGES - 1)

private fun calMonth(page: Int): YearMonth = CAL_BASE.plusMonths(page.toLong())

private fun monthTitle(m: YearMonth): String =
    m.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + m.year

private val SPOKEN_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)

// ---------------------------------------------------------------------------
// Per-day lookup. Built once when the data (or the minute) changes, never per cell.
// ---------------------------------------------------------------------------

/** Order matters: it is also the order markers are shown in, so the most urgent come first. */
private enum class Mark { Overdue, High, Exam, Deadline }

@Immutable
private class DayInfo(
    val exams: List<Exam>,
    val deadlines: List<Deadline>,
    val marks: List<Mark>,
    val total: Int,
    val overdue: Int
)

/** Which legend group a deadline belongs to. Done ones count as plain deadlines. */
private fun markOf(d: Deadline, now: LocalDateTime): Mark = when {
    d.done -> Mark.Deadline
    d.isOverdue(now) -> Mark.Overdue
    d.priority == "high" -> Mark.High
    else -> Mark.Deadline
}

/** [hidden] is a bit mask over [Mark.ordinal]: a set bit means that legend group is switched off. */
private fun buildDayIndex(exams: List<Exam>, deadlines: List<Deadline>, now: LocalDateTime, hidden: Int): Map<String, DayInfo> {
    val ex = if ((hidden and (1 shl Mark.Exam.ordinal)) != 0) emptyMap() else exams.groupBy { it.date }
    val dl = deadlines.filter { (hidden and (1 shl markOf(it, now).ordinal)) == 0 }.groupBy { it.dueDate }
    val out = HashMap<String, DayInfo>()
    for (key in ex.keys + dl.keys) {
        val e = ex[key].orEmpty().sortedBy { it.startTime ?: "" }
        val d = dl[key].orEmpty().sortedWith(compareBy<Deadline>({ it.done }, { it.dueTime ?: "24" }))
        val all = ArrayList<Mark>()
        var overdue = 0
        for (x in d) {
            if (x.done) continue
            if (x.isOverdue(now)) {
                all.add(Mark.Overdue)
                overdue++
            } else if (x.priority == "high") {
                all.add(Mark.High)
            } else {
                all.add(Mark.Deadline)
            }
        }
        repeat(e.size) { all.add(Mark.Exam) }
        all.sortBy { it.ordinal }
        out[key] = DayInfo(e, d, all.take(3), all.size, overdue)
    }
    return out
}

private fun countText(info: DayInfo?): String {
    val e = info?.exams?.size ?: 0
    val d = info?.deadlines?.size ?: 0
    if (e == 0 && d == 0) return "Nothing scheduled"
    val parts = ArrayList<String>()
    if (e > 0) parts.add(if (e == 1) "1 exam" else "$e exams")
    if (d > 0) parts.add(if (d == 1) "1 deadline" else "$d deadlines")
    return parts.joinToString(" · ")
}

@Composable
private fun markColor(mark: Mark): Color {
    val cs = MaterialTheme.colorScheme
    return when (mark) {
        Mark.Overdue -> cs.error
        Mark.Exam -> cs.primary
        Mark.High, Mark.Deadline -> cs.tertiary
    }
}

/** Exam, deadline and overdue are plain dots; a high-priority deadline is a larger ring-and-dot so it stands out. */
@Composable
private fun MarkDot(mark: Mark, tint: Color? = null) {
    val c = tint ?: markColor(mark)
    if (mark == Mark.High) {
        Box(Modifier.size(9.dp).border(1.5.dp, c, CircleShape).padding(2.5.dp).background(c, CircleShape))
    } else {
        Box(Modifier.size(6.dp).background(c, CircleShape))
    }
}

// ---------------------------------------------------------------------------
// Grid
// ---------------------------------------------------------------------------

@Composable
private fun DayCell(
    dayNo: Int,
    iso: String,
    info: DayInfo?,
    isToday: Boolean,
    isSel: Boolean,
    onSelect: (String) -> Unit,
    onLongPress: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val outer = RoundedCornerShape(16.dp)
    val bg by animateColorAsState(if (isSel) cs.primary else Color.Transparent, Motion.effects(), label = "dayBg")
    // The ring belongs to today only and sits outside the fill, so it stays visible when today is also selected.
    val ring by animateColorAsState(if (isToday) cs.primary else Color.Transparent, Motion.effects(), label = "dayRing")
    val fg = if (isSel) cs.onPrimary else if (isToday) cs.primary else cs.onSurface
    val spoken = remember(iso, isToday, info) {
        val date = runCatching { LocalDate.parse(iso).format(SPOKEN_DATE) }.getOrDefault(iso)
        buildString {
            append(date)
            if (isToday) append(", today")
            if (info != null) {
                if (info.exams.isNotEmpty()) append(", ").append(info.exams.size).append(if (info.exams.size == 1) " exam" else " exams")
                val dc = info.deadlines.size
                if (dc > 0) append(", ").append(dc).append(if (dc == 1) " deadline" else " deadlines")
                if (info.overdue > 0) append(", ").append(info.overdue).append(" overdue")
            }
        }
    }
    Box(
        modifier.height(CELL_H).clip(outer)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Select day",
                onLongClickLabel = "Add deadline on this day",
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress(iso)
                },
                onClick = { onSelect(iso) }
            )
            .border(1.5.dp, ring, outer)
            .padding(2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                this.semSelected = isSel
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                dayNo.toString(),
                style = if (isToday || isSel) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                color = fg
            )
            Row(
                Modifier.height(9.dp).padding(top = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (info != null) {
                    val tint = if (isSel) cs.onPrimary else null
                    for (m in info.marks) MarkDot(m, tint)
                    val extra = info.total - info.marks.size
                    if (extra > 0) {
                        Text(
                            "+$extra",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 8.sp),
                            color = if (isSel) cs.onPrimary else cs.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/** Always six rows, so the pager keeps one height while you swipe between 4, 5 and 6 week months. */
@Composable
private fun MonthGrid(
    month: YearMonth,
    index: Map<String, DayInfo>,
    today: LocalDate,
    selected: String,
    onSelect: (String) -> Unit,
    onLongPress: (String) -> Unit
) {
    val offset = (month.atDay(1).dayOfWeek.value + 1) % 7 // weeks start on Saturday
    val len = month.lengthOfMonth()
    Column(Modifier.fillMaxWidth()) {
        for (r in 0 until 6) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val dayNo = r * 7 + c - offset + 1
                    if (dayNo < 1 || dayNo > len) {
                        Spacer(Modifier.weight(1f).height(CELL_H))
                    } else {
                        val date = month.atDay(dayNo)
                        val iso = date.toString()
                        key(iso) {
                            DayCell(dayNo, iso, index[iso], date == today, iso == selected, onSelect, onLongPress, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** The legend doubles as filters: tap a group to hide or show its marks, the day list and the agenda. */
@Composable
private fun LegendFilters(hidden: Int, onToggle: (Mark) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for ((mark, label) in listOf(Mark.Exam to "Exam", Mark.Deadline to "Deadline", Mark.Overdue to "Overdue", Mark.High to "High priority")) {
                val on = (hidden and (1 shl mark.ordinal)) == 0
                val bg by animateColorAsState(if (on) cs.surfaceContainerHigh else Color.Transparent, Motion.effects(), label = "legendBg")
                Surface(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggle(mark)
                    },
                    shape = CircleShape,
                    color = bg,
                    // Border on the Surface itself and a full 48dp height, so the fill and the outline line up
                    // with the touch target (a modifier border wrapped the target and left a gap around the fill).
                    border = if (on) null else BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                        contentDescription = label
                        stateDescription = if (on) "Shown" else "Hidden"
                    }
                ) {
                    Row(
                        Modifier.heightIn(min = 48.dp).padding(horizontal = Space.m),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MarkDot(mark, if (on) null else cs.outline)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (on) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.6f),
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Text(
            "Tap a group to filter. Long-press a day to add a deadline.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Space.xs)
        )
    }
}

// ---------------------------------------------------------------------------
// Selected day
// ---------------------------------------------------------------------------

@Composable
private fun DayPanel(sel: String, info: DayInfo?, today: LocalDate, now: LocalDateTime, onStep: (Int) -> Unit) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val date = runCatching { LocalDate.parse(sel) }.getOrNull()
    val lead = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.xs).padding(top = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    (lead?.let { "$it · " } ?: "") + prettyDate(sel),
                    style = MaterialTheme.typography.titleLarge, color = cs.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                AnimatedContent(
                    targetState = countText(info),
                    transitionSpec = { fadeIn(tween(180, delayMillis = 40)) togetherWith fadeOut(tween(100)) },
                    label = "dayCount"
                ) { t ->
                    Text(t, style = MaterialTheme.typography.labelLarge, color = cs.primary)
                }
            }
            FilledTonalIconButton(onClick = { onStep(-1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day")
            }
            FilledTonalIconButton(onClick = { onStep(1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day")
            }
        }
        if (info == null || (info.exams.isEmpty() && info.deadlines.isEmpty())) {
            Text(
                "Nothing scheduled. Add a deadline for this day below.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.xs)
            )
        } else {
            for (e in info.exams) key("e" + e.id) { ExamRow(e, { nav.push(Route.ExamDetail(e.id)) }) }
            for (d in info.deadlines) key("d" + d.id) { DeadlineRow(d, now = now) }
        }
        ExpressiveButton(
            "Add deadline on this day", { nav.push(Route.DeadlineEdit(null, sel)) },
            Modifier.fillMaxWidth(), kind = BtnKind.Tonal, icon = Icons.Filled.Add
        )
    }
}

// ---------------------------------------------------------------------------
// Next up (live countdown) and the month / year picker
// ---------------------------------------------------------------------------

private class NextUp(val at: LocalDateTime, val isExam: Boolean, val title: String, val iso: String)

/** The soonest upcoming exam or open deadline that is still ahead of [now]. */
private fun findNextUp(exams: List<Exam>, deadlines: List<Deadline>, now: LocalDateTime): NextUp? {
    var best: NextUp? = null
    for (e in exams) {
        if (e.status != "upcoming") continue
        val at = e.startAt() ?: continue
        if (at.isBefore(now)) continue
        val b = best
        if (b == null || at.isBefore(b.at)) best = NextUp(at, true, e.name, e.date)
    }
    for (d in deadlines) {
        if (d.done) continue
        val at = d.dueAt() ?: continue
        if (at.isBefore(now)) continue
        val b = best
        if (b == null || at.isBefore(b.at)) best = NextUp(at, false, d.title, d.dueDate)
    }
    return best
}

/** A live countdown to whatever is next. Tapping it selects that day in the calendar. */
@Composable
private fun NextUpCard(next: NextUp, onClick: (NextUp) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val container = if (next.isExam) cs.primary else cs.tertiaryContainer
    val content = if (next.isExam) cs.onPrimary else cs.onTertiaryContainer
    PressSurface(
        onClick = { onClick(next) },
        modifier = Modifier.fillMaxWidth(),
        color = container,
        restCorner = Radius.l,
        pressedCorner = Radius.m
    ) {
        Row(Modifier.padding(horizontal = Space.m, vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (next.isExam) "NEXT EXAM" else "NEXT DEADLINE",
                    style = MaterialTheme.typography.labelMedium, color = content.copy(alpha = 0.75f)
                )
                Text(next.title, style = MaterialTheme.typography.titleMedium, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(prettyDate(next.iso), style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.85f), maxLines = 1)
            }
            Spacer(Modifier.width(Space.s))
            Countdown(next.at, content, MaterialTheme.typography.titleLarge, zero = "Now")
        }
    }
}

/** Jump to any month: pick a year with the arrows, then a month. The calendar spans 2000 to 2249. */
@Composable
private fun MonthJumpDialog(current: YearMonth, onPick: (YearMonth) -> Unit, onToday: () -> Unit, onDismiss: () -> Unit) {
    var year by remember { mutableStateOf(current.year) }
    val names = remember {
        (1..12).map { java.time.Month.of(it).getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { year = (year - 1).coerceAtLeast(2000) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous year")
                }
                Text(year.toString(), Modifier.weight(1f), textAlign = TextAlign.Center)
                FilledTonalIconButton(onClick = { year = (year + 1).coerceAtMost(2249) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next year")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                for (r in 0 until 4) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        for (c in 0 until 3) {
                            val m = r * 3 + c + 1
                            val ym = YearMonth.of(year, m)
                            FilterChip(
                                selected = ym == current,
                                onClick = { onPick(ym) },
                                label = { Text(names[m - 1], Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onToday) { Text("Today") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

// ---------------------------------------------------------------------------
// Upcoming agenda
// ---------------------------------------------------------------------------

private class AgendaEntry(val key: String, val mark: Mark, val title: String, val sub: String, val time: String?, val route: Route)

private class AgendaDay(val date: LocalDate, val entries: List<AgendaEntry>)

private fun buildAgenda(index: Map<String, DayInfo>, today: LocalDate, now: LocalDateTime): List<AgendaDay> {
    val out = ArrayList<AgendaDay>()
    for (off in 0..7) {
        val date = today.plusDays(off.toLong())
        val info = index[date.toString()] ?: continue
        val items = ArrayList<Pair<String, AgendaEntry>>()
        for (e in info.exams) {
            if (e.status != "upcoming") continue
            items.add(
                (e.startTime ?: "99") to AgendaEntry(
                    "e" + e.id, Mark.Exam, e.name, cap(e.type) + " exam", e.startTime?.let { prettyTime(it) }, Route.ExamDetail(e.id)
                )
            )
        }
        for (d in info.deadlines) {
            if (d.done) continue
            val m = if (d.isOverdue(now)) Mark.Overdue else if (d.priority == "high") Mark.High else Mark.Deadline
            val cat = d.category?.trim()?.takeIf { it.isNotEmpty() }
            items.add(
                (d.dueTime ?: "99") to AgendaEntry(
                    "d" + d.id, m, d.title, cat ?: (cap(d.priority) + " priority"), d.dueTime?.let { prettyTime(it) }, Route.DeadlineEdit(d.id)
                )
            )
        }
        if (items.isNotEmpty()) out.add(AgendaDay(date, items.sortedBy { it.first }.map { it.second }))
    }
    return out
}

@Composable
private fun UpcomingAgenda(days: List<AgendaDay>, overdueCount: Int, today: LocalDate) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Upcoming · next 7 days")
            Spacer(Modifier.weight(1f))
            if (overdueCount > 0) {
                Surface(
                    onClick = { nav.push(Route.Deadlines()) },
                    shape = CircleShape, color = cs.errorContainer, contentColor = cs.onErrorContainer
                ) {
                    Text(
                        "$overdueCount overdue",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = Space.s, vertical = 6.dp)
                    )
                }
            }
        }
        if (days.isEmpty()) {
            Text(
                "Nothing coming up in the next 7 days.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.xs)
            )
        }
        for (day in days) {
            key(day.date.toString()) {
                val label = when (day.date) {
                    today -> "Today"
                    today.plusDays(1) -> "Tomorrow"
                    else -> shortDate(day.date)
                }
                Text(
                    label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = Space.xs, top = Space.xs)
                )
                for (en in day.entries) {
                    key(en.key) {
                        PressSurface({ nav.push(en.route) }, Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MarkDot(en.mark)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(en.title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(en.sub, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (en.time != null) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        en.time,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (en.mark == Mark.Overdue) cs.error else cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Screen
// ---------------------------------------------------------------------------

@Composable
fun CalendarScreen() {
    val cs = MaterialTheme.colorScheme
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val now by minuteClock()
    val today = now.toLocalDate()
    val exams = Store.exams
    val deadlines = Store.deadlines
    // Legend filters: a bit per Mark that is switched off. Survives rotation.
    val hiddenState = rememberSaveable { mutableStateOf(0) }
    val hidden = hiddenState.value
    val index = remember(exams, deadlines, now, hidden) { buildDayIndex(exams, deadlines, now, hidden) }
    val nextUp = remember(exams, deadlines, now) { findNextUp(exams, deadlines, now) }
    val showJump = remember { mutableStateOf(false) }

    // The selected date and the visible month both survive rotation (the pager state is saveable on its own).
    val selState = rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val pagerState = rememberPagerState(initialPage = calPage(YearMonth.now())) { CAL_PAGES }
    val page = pagerState.currentPage
    val month = calMonth(page)
    val onSelect: (String) -> Unit = remember { { iso -> selState.value = iso } }
    val sel = selState.value
    val away = page != calPage(YearMonth.from(today))

    // After a swipe settles, keep the same day number in the new month (clamped to its length: 31 Jan -> 28 Feb).
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { p ->
            val m = calMonth(p)
            val cur = runCatching { LocalDate.parse(selState.value) }.getOrNull() ?: LocalDate.now()
            if (YearMonth.from(cur) != m) {
                selState.value = m.atDay(minOf(cur.dayOfMonth, m.lengthOfMonth())).toString()
            }
        }
    }

    fun goTo(p: Int) {
        scope.launch { pagerState.animateScrollToPage(p.coerceIn(0, CAL_PAGES - 1)) }
    }

    // When the selected day lies in another month (day arrows, the next-up card), the grid follows it.
    LaunchedEffect(sel) {
        val d = runCatching { LocalDate.parse(sel) }.getOrNull() ?: return@LaunchedEffect
        val p = calPage(YearMonth.from(d))
        if (p != pagerState.currentPage) pagerState.animateScrollToPage(p)
    }
    val onStep: (Int) -> Unit = { n ->
        runCatching { LocalDate.parse(selState.value).plusDays(n.toLong()) }.getOrNull()?.let { selState.value = it.toString() }
    }
    val onLongPress: (String) -> Unit = { iso ->
        selState.value = iso
        nav.push(Route.DeadlineEdit(null, iso))
    }

    val monthSummary = remember(index, month) {
        var e = 0
        var d = 0
        for (n in 1..month.lengthOfMonth()) {
            val i = index[month.atDay(n).toString()]
            if (i != null) {
                e += i.exams.size
                d += i.deadlines.size
            }
        }
        if (e == 0 && d == 0) "Nothing scheduled" else
            (if (e == 1) "1 exam" else "$e exams") + " · " + (if (d == 1) "1 deadline" else "$d deadlines")
    }
    val agenda = remember(index, today, now) { buildAgenda(index, today, now) }
    val overdueCount = remember(deadlines, now) { deadlines.count { it.isOverdue(now) } }

    ScreenFrame(
        logo = true,
        title = "Calendar",
        subtitle = monthSummary,
        actions = {
            AnimatedVisibility(
                visible = away,
                enter = fadeIn(tween(160)) + scaleIn(Motion.fastSpatial(), initialScale = 0.7f),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f)
            ) {
                Surface(
                    onClick = {
                        selState.value = today.toString()
                        goTo(calPage(YearMonth.from(today)))
                    },
                    shape = CircleShape,
                    color = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                    modifier = Modifier.padding(end = Space.xs)
                ) {
                    Text(
                        "Today",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = Space.m, vertical = 10.dp)
                    )
                }
            }
        }
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            if (nextUp != null) NextUpCard(nextUp) { n -> selState.value = n.iso }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { goTo(page - 1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(Radius.m))
                        .clickable(role = Role.Button, onClickLabel = "Pick month and year") { showJump.value = true }
                        .padding(vertical = Space.xs),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    AnimatedContent(
                        targetState = month,
                        transitionSpec = {
                            val fwd = targetState > initialState
                            (slideInVertically(Motion.spatial<IntOffset>()) { if (fwd) it / 2 else -it / 2 } + fadeIn(tween(180)))
                                .togetherWith(slideOutVertically(tween(160, easing = FastOutSlowInEasing)) { if (fwd) -it / 2 else it / 2 } + fadeOut(tween(120)))
                        },
                        label = "monthTitle"
                    ) { m ->
                        Text(monthTitle(m), style = MaterialTheme.typography.titleLarge, color = cs.onSurface, textAlign = TextAlign.Center, maxLines = 1)
                    }
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = cs.onSurfaceVariant)
                    }
                }
                FilledTonalIconButton(onClick = { goTo(page + 1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }
            Panel(color = cs.surfaceContainerLow, corner = Radius.l, padding = Space.xs) {
                Row(Modifier.fillMaxWidth()) {
                    val heads = listOf("S" to "Saturday", "S" to "Sunday", "M" to "Monday", "T" to "Tuesday", "W" to "Wednesday", "T" to "Thursday", "F" to "Friday")
                    for ((h, spoken) in heads) {
                        Text(
                            h, Modifier.weight(1f).semantics { contentDescription = spoken },
                            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth(), key = { it }) { p ->
                    MonthGrid(calMonth(p), index, today, sel, onSelect, onLongPress)
                }
            }
            LegendFilters(hidden) { m -> hiddenState.value = hiddenState.value xor (1 shl m.ordinal) }
            AnimatedContent(
                targetState = sel,
                transitionSpec = {
                    val fwd = targetState > initialState
                    (fadeIn(tween(220, delayMillis = 60)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { if (fwd) 36 else -36 })
                        .togetherWith(fadeOut(tween(100)))
                },
                label = "dayPanel"
            ) { s ->
                DayPanel(s, index[s], today, now, onStep)
            }
            UpcomingAgenda(agenda, overdueCount, today)
        }
    }

    if (showJump.value) {
        MonthJumpDialog(
            current = month,
            onPick = { ym ->
                showJump.value = false
                goTo(calPage(ym))
            },
            onToday = {
                showJump.value = false
                selState.value = today.toString()
                goTo(calPage(YearMonth.from(today)))
            },
            onDismiss = { showJump.value = false }
        )
    }
}
