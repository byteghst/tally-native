@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package dev.byteghst.tally

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

// ---------------------------------------------------------------------------
// Shared bits
// ---------------------------------------------------------------------------

/** A clock that ticks once a minute, on the minute. Used for overdue logic and relative due text. */
@Composable
fun minuteClock(): State<LocalDateTime> = produceState(LocalDateTime.now().withSecond(0).withNano(0)) {
    while (true) {
        delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        value = LocalDateTime.now().withSecond(0).withNano(0)
    }
}

@Composable
private fun MiniChip(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(container).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** Title whose strike-through line draws itself across the text when [done] turns true. */
@Composable
private fun StrikeText(text: String, done: Boolean, color: Color, style: TextStyle, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(if (done) 1f else 0f, tween(280, easing = FastOutSlowInEasing), label = "strike")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text,
        style = style,
        color = color,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout = it },
        modifier = modifier.drawWithContent {
            drawContent()
            val l = layout
            if (l != null && progress > 0f) {
                var total = 0f
                for (i in 0 until l.lineCount) total += l.getLineRight(i) - l.getLineLeft(i)
                var remaining = total * progress
                for (i in 0 until l.lineCount) {
                    val w = l.getLineRight(i) - l.getLineLeft(i)
                    val seg = remaining.coerceAtMost(w)
                    if (seg > 0f) {
                        val y = (l.getLineTop(i) + l.getLineBottom(i)) / 2f
                        drawLine(color, Offset(l.getLineLeft(i), y), Offset(l.getLineLeft(i) + seg, y), 2.dp.toPx())
                    }
                    remaining -= w
                    if (remaining <= 0f) break
                }
            }
        }
    )
}

@Composable
private fun CheckCircle(checked: Boolean, accent: Color, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val fill by animateColorAsState(if (checked) accent else Color.Transparent, Motion.effects(), label = "chkFill")
    val ring by animateColorAsState(if (checked) accent else cs.outline, Motion.effects(), label = "chkRing")
    val pop by animateFloatAsState(if (checked) 1f else 0f, Motion.fastSpatial(), label = "chkPop")
    val tick = if (accent.luminance() > 0.5f) Color.Black else Color.White
    // The row carries the accessible "mark as done" action, so this control is hidden from the semantics tree.
    Box(Modifier.size(52.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.size(26.dp).background(fill, CircleShape).border(2.dp, ring, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Check, contentDescription = null, tint = tick,
                    modifier = Modifier.size(16.dp).graphicsLayer {
                        scaleX = pop
                        scaleY = pop
                        alpha = pop.coerceIn(0f, 1f)
                    }
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Row
// ---------------------------------------------------------------------------

/**
 * One deadline. [checked] lets a screen show the tick before the change is committed (so the strike-through can play).
 * [onToggle] defaults to flipping the done flag in the Store; [onDelete] only adds a TalkBack action.
 */
@Composable
fun DeadlineRow(
    d: Deadline,
    modifier: Modifier = Modifier,
    checked: Boolean = d.done,
    now: LocalDateTime = LocalDateTime.now(),
    onToggle: ((Deadline) -> Unit)? = null,
    onDelete: ((Deadline) -> Unit)? = null
) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val tone = priorityTone(d.priority)
    val overdue = !checked && d.isOverdue(now)
    val toggle: (Deadline) -> Unit = onToggle ?: { x -> Store.saveDeadline(x.copy(done = !x.done)) }
    val accent by animateColorAsState(if (checked) cs.outlineVariant else tone.accent, Motion.effects(), label = "accent")
    val dim by animateFloatAsState(if (checked) 0.6f else 1f, Motion.effects(), label = "dim")
    val titleColor by animateColorAsState(if (checked) cs.onSurfaceVariant else cs.onSurface, Motion.effects(), label = "title")
    val dueText = d.dueText(now)
    val cat = d.category?.trim()?.takeIf { it.isNotEmpty() }
    val notes = d.notes?.trim()?.takeIf { it.isNotEmpty() }
    val spoken = buildString {
        append(d.title).append(", ").append(dueText).append(", ").append(d.priority).append(" priority")
        if (cat != null) append(", ").append(cat)
    }

    PressSurface(
        onClick = { nav.push(Route.DeadlineEdit(d.id)) },
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = spoken
            stateDescription = if (checked) "Done" else "Not done"
            customActions = buildList {
                add(CustomAccessibilityAction(if (checked) "Mark as not done" else "Mark as done") { toggle(d); true })
                if (onDelete != null) add(CustomAccessibilityAction("Delete") { onDelete(d); true })
            }
        }
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(accent))
            CheckCircle(checked, accent) { toggle(d) }
            Column(
                Modifier.weight(1f).padding(top = 12.dp, bottom = 12.dp, end = 14.dp).graphicsLayer { alpha = dim },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                StrikeText(d.title, checked, titleColor, MaterialTheme.typography.titleMedium)
                Text(
                    dueText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overdue) cs.error else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (notes != null) {
                    Text(
                        notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (cat != null || (d.priority == "high" && !checked)) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (cat != null) MiniChip(cat, cs.secondaryContainer, cs.onSecondaryContainer, Modifier.weight(1f, fill = false))
                        if (d.priority == "high" && !checked) MiniChip("High", cs.errorContainer, cs.onErrorContainer)
                    }
                }
            }
        }
    }
}

/** Swipe right to complete (or reopen), swipe left to delete. The row springs back; the list animates the change. */
@Composable
private fun SwipeDeadlineRow(
    d: Deadline,
    now: LocalDateTime,
    checked: Boolean,
    onToggle: (Deadline) -> Unit,
    onDelete: (Deadline) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val cur by rememberUpdatedState(d)
    val toggle by rememberUpdatedState(onToggle)
    val delete by rememberUpdatedState(onDelete)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            when (v) {
                SwipeToDismissBoxValue.StartToEnd -> toggle(cur)
                SwipeToDismissBoxValue.EndToStart -> delete(cur)
                else -> {}
            }
            false
        }
    )
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        backgroundContent = {
            val dir = state.dismissDirection
            val bg by animateColorAsState(
                when (dir) {
                    SwipeToDismissBoxValue.StartToEnd -> cs.tertiaryContainer
                    SwipeToDismissBoxValue.EndToStart -> cs.errorContainer
                    else -> Color.Transparent
                },
                Motion.effects(), label = "swipeBg"
            )
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(Radius.m)).background(bg).padding(horizontal = Space.l),
                contentAlignment = if (dir == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (dir == SwipeToDismissBoxValue.StartToEnd) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = cs.onTertiaryContainer)
                } else if (dir == SwipeToDismissBoxValue.EndToStart) {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = cs.onErrorContainer)
                }
            }
        }
    ) {
        DeadlineRow(d, Modifier, checked, now, onToggle, onDelete)
    }
}

// ---------------------------------------------------------------------------
// Summary header
// ---------------------------------------------------------------------------

private class DeadlineStats(
    val overdue: Int,
    val today: Int,
    val soon: Int,
    val done: Int,
    val nextUp: Deadline?,
    val mostOverdue: Deadline?
)

private fun computeStats(list: List<Deadline>, now: LocalDateTime): DeadlineStats {
    var overdue = 0
    var today = 0
    var soon = 0
    var done = 0
    var nextUp: Deadline? = null
    var mostOverdue: Deadline? = null
    for (d in list) {
        when (d.bucket(now)) {
            DueBucket.Overdue -> {
                overdue++
                val at = d.dueAt()
                if (at != null && (mostOverdue?.dueAt()?.isAfter(at) != false)) mostOverdue = d
            }
            DueBucket.Today -> today++
            DueBucket.Tomorrow, DueBucket.Week -> soon++
            DueBucket.Done -> done++
            DueBucket.Later -> {}
        }
        if (!d.done && !d.isOverdue(now)) {
            val at = d.dueAt()
            if (at != null && (nextUp?.dueAt()?.isAfter(at) != false)) nextUp = d
        }
    }
    return DeadlineStats(overdue, today, soon, done, nextUp, mostOverdue)
}

private data class Hero(val kind: Int, val d: Deadline?)

/** Filter keys behind the four summary tiles, with the label shown on the active filter chip. */
private val BUCKET_FILTERS = mapOf("b:overdue" to "Overdue", "b:today" to "Today", "b:soon" to "Next 7 days", "b:done" to "Done")

/** One day later; an overdue deadline moves to tomorrow so it is not overdue again the moment it moves. */
fun Deadline.movedOneDay(now: LocalDateTime): Deadline? {
    val day = dueDay() ?: return null
    val target = if (isOverdue(now)) now.toLocalDate().plusDays(1) else day.plusDays(1)
    return copy(dueDate = target.toString())
}

/** The deadline Home and the Deadlines screen feature: the next one still ahead, else the most overdue one. */
fun featuredDeadline(list: List<Deadline>, now: LocalDateTime): Deadline? {
    val s = computeStats(list, now)
    return s.nextUp ?: s.mostOverdue
}

/** Open deadlines in due order, for the short "Due soon" list under the featured one. */
fun dueSoonList(list: List<Deadline>, skipId: String?, limit: Int): List<Deadline> =
    list.filter { !it.done && it.id != skipId }.sortedWith(DUE_ORDER).take(limit)

/** A summary tile that is also a filter: tap to show only that group, tap again to clear. */
@Composable
private fun CountTile(
    value: Int,
    label: String,
    container: Color,
    content: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    desc: String = label
) {
    var target by remember { mutableStateOf(0) }
    LaunchedEffect(value) { target = value }
    val v by animateIntAsState(target, tween(650, easing = FastOutSlowInEasing), label = "count")
    val shape = RoundedCornerShape(Radius.m)
    val edge by animateColorAsState(if (selected) content else Color.Transparent, Motion.effects(), label = "tileEdge")
    val haptic = LocalHapticFeedback.current
    Column(
        modifier.clip(shape).background(container).border(2.dp, edge, shape)
            .clickable(role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(vertical = Space.s, horizontal = Space.xxs)
            .semantics(mergeDescendants = true) {
                contentDescription = "$value $desc"
                stateDescription = if (selected) "Filter on" else "Filter off"
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(v.toString(), style = MaterialTheme.typography.headlineSmall, color = content, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = content.copy(alpha = 0.85f), maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
    }
}

/** A quick action on a hero card, drawn as a translucent pill in the card's own text colour. */
@Composable
private fun HeroAction(text: String, description: String, content: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = modifier.heightIn(min = 48.dp).semantics { contentDescription = description },
        shape = CircleShape,
        color = content.copy(alpha = 0.16f),
        contentColor = content
    ) {
        Box(Modifier.padding(horizontal = Space.m), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** A tappable count (or link) pill, used under the Home deadline card. */
@Composable
private fun QuickChip(text: String, container: Color, content: Color, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = Modifier.heightIn(min = 40.dp),
        shape = CircleShape,
        color = container,
        contentColor = content
    ) {
        Box(Modifier.padding(horizontal = Space.m), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/**
 * The featured deadline with a live countdown (when it is still ahead) and two quick actions.
 * Tapping the card opens the editor. Used by the Deadlines screen and by Home.
 */
@Composable
fun DeadlineHero(
    label: String,
    d: Deadline,
    container: Color,
    content: Color,
    countdown: Boolean,
    now: LocalDateTime,
    onDone: (Deadline) -> Unit,
    onMove: (Deadline) -> Unit,
    modifier: Modifier = Modifier
) {
    val nav = LocalNav.current
    val overdue = d.isOverdue(now)
    var sharing by remember { mutableStateOf<ShareJob?>(null) }
    sharing?.let { ShareCardDialog(it) { sharing = null } }
    PressSurface(
        onClick = { nav.push(Route.DeadlineEdit(d.id)) },
        modifier = modifier.fillMaxWidth(),
        color = container,
        restCorner = Radius.l,
        pressedCorner = Radius.m
    ) {
        Column(Modifier.padding(Space.m)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = content.copy(alpha = 0.75f))
            Spacer(Modifier.height(Space.xxs))
            Text(d.title, style = MaterialTheme.typography.titleLarge, color = content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(d.dueText(now), style = MaterialTheme.typography.bodyMedium, color = content)
            if (countdown) {
                d.dueAt()?.let {
                    Spacer(Modifier.height(Space.xs))
                    Countdown(it, content, MaterialTheme.typography.headlineMedium, zero = "Due now")
                }
            }
            Spacer(Modifier.height(Space.s))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                HeroAction("Done", "Mark ${d.title} as done", content, { onDone(d) }, Modifier.weight(1f))
                HeroAction(
                    if (overdue) "Tomorrow" else "+1 day",
                    if (overdue) "Move ${d.title} to tomorrow" else "Move ${d.title} one day later",
                    content, { onMove(d) }, Modifier.weight(1f)
                )
                HeroAction("Share", "Share ${d.title} as a card", content, { sharing = ShareCards.deadlineJob(d) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DeadlineSummary(
    stats: DeadlineStats,
    now: LocalDateTime,
    total: Int,
    active: String,
    onTile: (String) -> Unit,
    onDone: (Deadline) -> Unit,
    onMove: (Deadline) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val hero = when {
        stats.nextUp != null -> Hero(0, stats.nextUp)
        stats.mostOverdue != null -> Hero(1, stats.mostOverdue)
        else -> Hero(2, null)
    }
    Panel(color = cs.surfaceContainerLow, corner = Radius.xl, padding = Space.s) {
        AnimatedContent(
            targetState = hero,
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "hero"
        ) { h ->
            when {
                h.kind == 0 && h.d != null -> DeadlineHero("NEXT DUE", h.d, cs.primary, cs.onPrimary, true, now, onDone, onMove)
                h.kind == 1 && h.d != null -> DeadlineHero("OVERDUE", h.d, cs.errorContainer, cs.onErrorContainer, false, now, onDone, onMove)
                else -> Surface(shape = RoundedCornerShape(Radius.l), color = cs.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.m)) {
                        Text(
                            if (total == 0) "NO DEADLINES" else "ALL CLEAR",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSecondaryContainer.copy(alpha = 0.75f)
                        )
                        Spacer(Modifier.height(Space.xxs))
                        Text("Nothing due", style = MaterialTheme.typography.titleLarge, color = cs.onSecondaryContainer)
                        Text(
                            if (total == 0) "Add a deadline to see a live countdown here." else "Every open deadline is done. Nice.",
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSecondaryContainer
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.s))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            CountTile(stats.overdue, "Overdue", cs.errorContainer, cs.onErrorContainer, active == "b:overdue", { onTile("b:overdue") }, Modifier.weight(1f))
            CountTile(stats.today, "Today", cs.primaryContainer, cs.onPrimaryContainer, active == "b:today", { onTile("b:today") }, Modifier.weight(1f))
            CountTile(stats.soon, "Next 7", cs.tertiaryContainer, cs.onTertiaryContainer, active == "b:soon", { onTile("b:soon") }, Modifier.weight(1f), desc = "Next 7 days")
            CountTile(stats.done, "Done", cs.secondaryContainer, cs.onSecondaryContainer, active == "b:done", { onTile("b:done") }, Modifier.weight(1f))
        }
    }
}

/**
 * The deadline card on Home: the next deadline with a live countdown, Done and +1 day in one tap, and tappable counts
 * that open the Deadlines screen already filtered. [now] is the app's once-a-minute clock.
 */
@Composable
fun HomeDeadlineCard(list: List<Deadline>, now: LocalDateTime) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val stats = remember(list, now) { computeStats(list, now) }
    val hero = when {
        stats.nextUp != null -> Hero(0, stats.nextUp)
        stats.mostOverdue != null -> Hero(1, stats.mostOverdue)
        else -> Hero(2, null)
    }
    val onDone: (Deadline) -> Unit = { d ->
        Store.saveDeadline(d.copy(done = true))
        Store.toast.show("Marked done")
    }
    val onMove: (Deadline) -> Unit = { d ->
        d.movedOneDay(now)?.let { m ->
            Store.saveDeadline(m)
            Store.toast.show("Moved to " + (m.dueDay()?.let { shortDate(it) } ?: "tomorrow"))
        }
    }
    Panel(color = cs.surfaceContainerLow, corner = Radius.xl, padding = Space.s) {
        AnimatedContent(
            targetState = hero,
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "homeDeadline"
        ) { h ->
            when {
                h.kind == 0 && h.d != null -> DeadlineHero("NEXT DEADLINE", h.d, cs.primaryContainer, cs.onPrimaryContainer, true, now, onDone, onMove)
                h.kind == 1 && h.d != null -> DeadlineHero("OVERDUE", h.d, cs.errorContainer, cs.onErrorContainer, false, now, onDone, onMove)
                else -> Surface(shape = RoundedCornerShape(Radius.l), color = cs.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.m)) {
                        Text(
                            if (list.isEmpty()) "NO DEADLINES" else "ALL CLEAR",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSecondaryContainer.copy(alpha = 0.75f)
                        )
                        Spacer(Modifier.height(Space.xxs))
                        Text("Nothing due", style = MaterialTheme.typography.titleLarge, color = cs.onSecondaryContainer)
                        Text(
                            if (list.isEmpty()) "Add a deadline and its live countdown appears here." else "Every open deadline is done. Nice.",
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSecondaryContainer
                        )
                        if (list.isEmpty()) {
                            Spacer(Modifier.height(Space.m))
                            ExpressiveButton("Add deadline", { nav.push(Route.DeadlineEdit(null)) })
                        }
                    }
                }
            }
        }
        if (list.isNotEmpty()) {
            Spacer(Modifier.height(Space.s))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.xs)
            ) {
                if (stats.overdue > 0) {
                    QuickChip("${stats.overdue} overdue", cs.errorContainer, cs.onErrorContainer) { nav.push(Route.Deadlines("overdue")) }
                }
                if (stats.today > 0) {
                    QuickChip("${stats.today} today", cs.primaryContainer, cs.onPrimaryContainer) { nav.push(Route.Deadlines("today")) }
                }
                if (stats.soon > 0) {
                    QuickChip("${stats.soon} next 7 days", cs.tertiaryContainer, cs.onTertiaryContainer) { nav.push(Route.Deadlines("soon")) }
                }
                QuickChip("All deadlines", cs.secondaryContainer, cs.onSecondaryContainer) { nav.push(Route.Deadlines()) }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------

@Composable
private fun SectionHeader(title: String, count: Int, tint: Color, expanded: Boolean?, onClick: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    val rot by animateFloatAsState(if (expanded == true) 180f else 0f, Motion.spatial(), label = "chev")
    Row(
        Modifier.fillMaxWidth().background(cs.surface)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = Space.xs, vertical = Space.xs)
            .semantics(mergeDescendants = true) {
                contentDescription = "$title, $count"
                if (expanded != null) stateDescription = if (expanded) "Expanded" else "Collapsed"
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(tint, CircleShape))
        Spacer(Modifier.width(Space.xs))
        Text(title, style = MaterialTheme.typography.titleSmall, color = tint)
        Spacer(Modifier.width(Space.xs))
        Pill(count.toString(), tint.copy(alpha = 0.14f), tint)
        if (expanded != null) {
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = cs.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = rot }
            )
        }
    }
}

private val DUE_ORDER: Comparator<Deadline> =
    compareBy<Deadline>({ it.dueDate }, { it.dueTime ?: "24" }, { prioRank(it.priority) })

// ---------------------------------------------------------------------------
// Screen
// ---------------------------------------------------------------------------

@Composable
fun DeadlinesScreen(focus: String? = null) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val list = Store.deadlines
    val now by minuteClock()
    val motion = rememberAnimationsEnabled()
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val completing = remember { mutableStateOf(setOf<String>()) }
    var filter by rememberSaveable { mutableStateOf(if (focus != null && "b:$focus" in BUCKET_FILTERS) "b:$focus" else "all") }
    var doneOpen by rememberSaveable { mutableStateOf(focus == "done") }
    val first = Store.loading && !Store.hydrated

    val categories = remember(list) {
        list.mapNotNull { it.category?.trim()?.takeIf { c -> c.isNotEmpty() } }
            .distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
    }
    val active = when {
        filter.startsWith("cat:") && categories.none { "cat:$it" == filter } -> "all"
        filter.startsWith("b:") && filter !in BUCKET_FILTERS -> "all"
        else -> filter
    }
    val filtered = remember(list, active, now) {
        when {
            active == "b:overdue" -> list.filter { it.bucket(now) == DueBucket.Overdue }
            active == "b:today" -> list.filter { it.bucket(now) == DueBucket.Today }
            active == "b:soon" -> list.filter { val b = it.bucket(now); b == DueBucket.Tomorrow || b == DueBucket.Week }
            active == "b:done" -> list.filter { it.done }
            active == "open" -> list.filter { !it.done }
            active == "high" -> list.filter { it.priority == "high" }
            active.startsWith("cat:") -> list.filter { it.category?.trim().equals(active.removePrefix("cat:"), ignoreCase = true) }
            else -> list
        }
    }
    val stats = remember(list, now) { computeStats(list, now) }
    val grouped = remember(filtered, now) {
        val g = filtered.groupBy { it.bucket(now) }
        DueBucket.entries.associateWith { b ->
            val l = g[b].orEmpty().sortedWith(DUE_ORDER)
            if (b == DueBucket.Done) l.reversed() else l
        }
    }

    fun undoable(message: String, undo: () -> Unit) {
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            val r = snack.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) undo()
        }
    }

    val onToggle: (Deadline) -> Unit = { d ->
        if (d.done) {
            Store.saveDeadline(d.copy(done = false))
        } else if (d.id !in completing.value) {
            // Show the tick and the strike-through first, then commit so the row moves into Done.
            completing.value = completing.value + d.id
            scope.launch {
                if (motion) delay(480)
                val latest = Store.deadlines.firstOrNull { it.id == d.id }
                completing.value = completing.value - d.id
                if (latest != null && !latest.done) {
                    Store.saveDeadline(latest.copy(done = true))
                    undoable("Marked done") { Store.deadlines.firstOrNull { it.id == d.id }?.let { Store.saveDeadline(it.copy(done = false)) } }
                }
            }
        }
    }
    val onDelete: (Deadline) -> Unit = { d ->
        Store.deleteDeadline(d.id)
        undoable("Deleted “${d.title}”") { Store.saveDeadline(d) }
    }
    val onMove: (Deadline) -> Unit = { d ->
        d.movedOneDay(now)?.let { m ->
            Store.saveDeadline(m)
            undoable("Moved to " + (m.dueDay()?.let { shortDate(it) } ?: "tomorrow")) { Store.saveDeadline(d) }
        }
    }
    val doneShown = doneOpen || active == "b:done"

    ScreenFrame(
        title = "Deadlines",
        subtitle = "${list.count { !it.done }} open",
        onBack = { nav.pop() },
        overlay = {
            SnackbarHost(
                snack,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = Space.m, end = Space.m, bottom = 88.dp)
            )
            ExtendedFloatingActionButton(
                text = { Text("New deadline") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                onClick = { nav.push(Route.DeadlineEdit(null)) },
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                containerColor = cs.primary,
                contentColor = cs.onPrimary
            )
        }
    ) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.m, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(Space.xs)
        ) {
            val chips = buildList {
                if (active.startsWith("b:")) add(active to (BUCKET_FILTERS[active] ?: "Filter"))
                add("all" to "All")
                add("open" to "Open")
                add("high" to "High priority")
                categories.forEach { add("cat:$it" to it) }
            }
            for ((key, label) in chips) {
                if (key.startsWith("b:")) {
                    // The group picked with a summary tile: tap the chip (or the tile) again to clear it.
                    FilterChip(
                        selected = true,
                        onClick = { filter = "all" },
                        label = { Text(label) },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Clear filter", modifier = Modifier.size(18.dp)) }
                    )
                } else {
                    FilterChip(selected = active == key, onClick = { filter = key }, label = { Text(label) })
                }
            }
        }
        TallyRefreshBox(Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Space.m, end = Space.m, top = Space.xxs, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(Space.s)
            ) {
                if (first) {
                    item(key = "skeleton") { SkeletonRows(4) }
                } else {
                    item(key = "summary") {
                        DeadlineSummary(
                            stats, now, list.size, active,
                            { key -> filter = if (active == key) "all" else key },
                            onToggle, onMove
                        )
                    }
                    if (filtered.isEmpty()) {
                        item(key = "empty") {
                            val (title, body) = when {
                                list.isEmpty() -> "No deadlines" to "Add one and it shows up on Home and the calendar."
                                active == "open" -> "All caught up" to "Nothing left to do. New deadlines show up here."
                                active == "high" -> "No high-priority deadlines" to "Mark a deadline as high priority and it lands here."
                                active.startsWith("b:") -> "Nothing in ${BUCKET_FILTERS[active]}" to "No deadlines in this group right now."
                                else -> "Nothing in ${active.removePrefix("cat:")}" to "No deadlines use this category yet."
                            }
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                EmptyState(title, body)
                                if (active != "all") ExpressiveButton("Show all", { filter = "all" }, kind = BtnKind.Tonal)
                            }
                        }
                    }
                    for (b in DueBucket.entries) {
                        val rows = grouped[b].orEmpty()
                        if (rows.isEmpty()) continue
                        stickyHeader(key = "h-" + b.name) {
                            val tint = when (b) {
                                DueBucket.Overdue -> cs.error
                                DueBucket.Today -> cs.primary
                                DueBucket.Done -> cs.outline
                                else -> cs.onSurfaceVariant
                            }
                            if (b == DueBucket.Done) {
                                SectionHeader(b.label, rows.size, tint, doneShown) { doneOpen = !doneOpen }
                            } else {
                                SectionHeader(b.label, rows.size, tint, null, null)
                            }
                        }
                        if (b != DueBucket.Done || doneShown) {
                            items(rows, key = { it.id }) { d ->
                                SwipeDeadlineRow(
                                    d, now, d.done || d.id in completing.value, onToggle, onDelete,
                                    Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Editor
// ---------------------------------------------------------------------------

@Composable
fun DeadlineEditScreen(id: String?, prefillDate: String? = null) {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val existing = remember(id) { Store.deadlines.firstOrNull { it.id == id } }
    val today = remember { LocalDate.now() }
    val startDate = remember(id, prefillDate) {
        existing?.dueDate
            ?: prefillDate?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess }
            ?: today.toString()
    }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var date by remember { mutableStateOf(startDate) }
    var time by remember { mutableStateOf(existing?.dueTime) }
    var priority by remember { mutableStateOf(existing?.priority ?: "medium") }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val prios = listOf("low", "medium", "high")
    val knownCategories = remember {
        Store.deadlines.mapNotNull { it.category?.trim()?.takeIf { c -> c.isNotEmpty() } }
            .distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
    }
    val quickDates = listOf("Today" to today, "Tomorrow" to today.plusDays(1), "In a week" to today.plusDays(7))
    val quickTimes: List<Pair<String, String?>> = listOf(
        "No time" to null, "9:00 AM" to "09:00:00", "12:00 PM" to "12:00:00", "6:00 PM" to "18:00:00", "9:00 PM" to "21:00:00"
    )

    ScreenFrame(
        title = if (existing == null) "New deadline" else "Edit deadline",
        onBack = { nav.pop() },
        actions = {
            if (existing != null) {
                ShareCardButton("Share deadline card") {
                    Store.deadlines.firstOrNull { it.id == existing.id }?.let { ShareCards.deadlineJob(it) }
                }
            }
        }
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            TField(title, { title = it }, "Title")
            SectionLabel("Due date")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                for ((label, d) in quickDates) {
                    FilterChip(selected = date == d.toString(), onClick = { date = d.toString() }, label = { Text(label) })
                }
            }
            DateField("Date", date, { it?.let { d -> date = d } })
            SectionLabel("Due time")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                for ((label, t) in quickTimes) {
                    FilterChip(
                        selected = time?.take(5) == t?.take(5),
                        onClick = { time = t },
                        label = { Text(label) }
                    )
                }
            }
            TimeField("Custom time", time, { time = it })
            Text(
                if (time == null) "No time set: it counts as due at the end of the day (11:59 PM)."
                else "Due at " + prettyTime(time.orEmpty()) + ". Clear it with the x to go back to end of day.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.xs)
            )
            SectionLabel("Priority")
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                for (p in prios) {
                    val sel = p == priority
                    val tone = priorityTone(p)
                    val shape = RoundedCornerShape(Radius.m)
                    val bg by animateColorAsState(if (sel) tone.container else cs.surfaceContainerHigh, Motion.effects(), label = "prioBg")
                    val edge by animateColorAsState(if (sel) tone.accent else Color.Transparent, Motion.effects(), label = "prioEdge")
                    Row(
                        Modifier.weight(1f).heightIn(min = 52.dp).clip(shape).background(bg).border(2.dp, edge, shape)
                            .selectable(selected = sel, role = Role.RadioButton, onClick = { priority = p })
                            .padding(horizontal = Space.s),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(10.dp).background(tone.accent, CircleShape))
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            cap(p), style = MaterialTheme.typography.titleMedium,
                            color = if (sel) tone.onContainer else cs.onSurface
                        )
                    }
                }
            }
            TField(category, { category = it }, "Category (optional)")
            if (knownCategories.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    for (c in knownCategories) {
                        val on = category.trim().equals(c, ignoreCase = true)
                        FilterChip(selected = on, onClick = { category = if (on) "" else c }, label = { Text(c) })
                    }
                }
            }
            TField(notes, { notes = it }, "Notes (optional)", singleLine = false)
            error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodyMedium) }
            ExpressiveButton("Save deadline", modifier = Modifier.fillMaxWidth(), onClick = {
                if (title.isBlank()) {
                    error = "Give the deadline a title"
                } else {
                    Store.saveDeadline(
                        Deadline(
                            id = existing?.id ?: newId(), title = title.trim(), dueDate = date, dueTime = time,
                            priority = priority, category = category.trim().ifEmpty { null },
                            notes = notes.trim().ifEmpty { null }, done = existing?.done ?: false
                        )
                    )
                    nav.pop()
                }
            })
            if (existing != null) {
                ExpressiveButton("Delete deadline", { confirm = true }, Modifier.fillMaxWidth(), kind = BtnKind.Danger)
            }
        }
    }
    if (confirm && existing != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete this deadline?") },
            text = { Text("It is removed from Home, the list and the calendar, and its reminders are cancelled.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; Store.deleteDeadline(existing.id); nav.pop() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}
