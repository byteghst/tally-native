@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.Locale

// ---------------------------------------------------------------------------
// Prayer: settings kept on this device, the reminder plan, tracker helpers and the screens.
// Times come from PrayerCalc (same rules as the web app). The tracker is stored in Supabase `prayer_log`
// through Store (offline first, outbox), and reminders go through Reminders / Notifier in Notif.kt.
// ---------------------------------------------------------------------------

/** Which district the times are worked out for and which prayer reminders are on. Saved on this device only. */
object PrayerPrefs {
    private lateinit var p: SharedPreferences

    var city by mutableStateOf(DEFAULT_CITY)
        private set
    var remindStart by mutableStateOf(true)
        private set
    var remindEnding by mutableStateOf(true)
        private set
    var remindProhibited by mutableStateOf(true)
        private set
    /** The full-screen popup at each prayer time (PrayerAlert.kt). */
    var popup by mutableStateOf(true)
        private set

    /** The switches as one number, so a change is easy to watch for. */
    val flags: Int
        get() = (if (remindStart) 1 else 0) or (if (remindEnding) 2 else 0) or (if (remindProhibited) 4 else 0) or (if (popup) 8 else 0)

    fun init(ctx: Context) {
        p = ctx.getSharedPreferences("tally_prayer", Context.MODE_PRIVATE)
        city = findCity(p.getString("city", DEFAULT_CITY).orEmpty()).name
        remindStart = p.getBoolean("remind_start", true)
        remindEnding = p.getBoolean("remind_ending", true)
        remindProhibited = p.getBoolean("remind_prohibited", true)
        popup = p.getBoolean("popup", true)
    }

    fun updateCity(name: String) {
        city = findCity(name).name
        p.edit().putString("city", city).apply()
    }

    fun updateStart(on: Boolean) {
        remindStart = on
        p.edit().putBoolean("remind_start", on).apply()
    }

    fun updateEnding(on: Boolean) {
        remindEnding = on
        p.edit().putBoolean("remind_ending", on).apply()
    }

    fun updatePopup(on: Boolean) {
        popup = on
        p.edit().putBoolean("popup", on).apply()
    }

    fun updateProhibited(on: Boolean) {
        remindProhibited = on
        p.edit().putBoolean("remind_prohibited", on).apply()
    }
}

/** One prayer notification to schedule. [ref] is "yyyy-mm-dd:prayer" (or "yyyy-mm-dd:sunrise" and so on). */
class PlannedPrayer(val kind: String, val ref: String, val title: String, val body: String, val startMs: Long, val fireMs: Long)

object PrayerPlan {
    private const val DAYS_AHEAD = 7
    const val ENDING_WARNING_MIN = 10
    /** A prayer shorter than this gets no warning: it would fire right after the start. */
    private const val MIN_GAP_MS = 5 * 60_000L

    private fun prohibitedBody(key: String, endsAt: String): String = when (key) {
        "sunrise" -> "Sunrise. Do not pray until $endsAt."
        "zenith" -> "The sun is at its highest. Do not pray until Dhuhr begins at $endsAt."
        else -> "The sun is setting. No prayer until $endsAt. If you have not prayed Asr yet, pray it now."
    }

    /**
     * What to schedule for the next week (same plan as the web app):
     *  - "prayer": when each prayer's time begins;
     *  - "prayer-end": ten minutes before it runs out (skipped for a prayer already ticked);
     *  - "prohibited": when each of the three prohibited times begins.
     */
    fun plan(
        nowMs: Long,
        cityName: String,
        start: Boolean,
        ending: Boolean,
        prohibited: Boolean,
        prayed: Map<String, Set<String>>
    ): List<PlannedPrayer> {
        if (!start && !ending && !prohibited) return emptyList()
        val city = findCity(cityName)
        val today = PrayerCalc.today(nowMs)
        val out = ArrayList<PlannedPrayer>()
        for (i in 0 until DAYS_AHEAD) {
            val date = today.plusDays(i.toLong())
            val iso = date.toString()
            val day = PrayerCalc.computeDay(date, city.lat, city.lng)
            for (w in day.windows) {
                val id = w.prayer.id
                if (start && w.start > nowMs) {
                    out.add(PlannedPrayer("prayer", "$iso:$id", "${w.prayer.label} has begun", "Time ends at ${PrayerCalc.formatClock(w.end)}", w.start, w.start))
                }
                if (ending && prayed[iso]?.contains(id) != true) {
                    val warnAt = w.end - ENDING_WARNING_MIN * 60_000L
                    if (warnAt > nowMs && warnAt - w.start >= MIN_GAP_MS) {
                        out.add(
                            PlannedPrayer(
                                "prayer-end", "$iso:$id", "${w.prayer.label}: $ENDING_WARNING_MIN minutes left",
                                "Time runs out at ${PrayerCalc.formatClock(w.end)}. Pray now.", w.end, warnAt
                            )
                        )
                    }
                }
            }
            if (prohibited) {
                for (pw in day.prohibited) {
                    if (pw.start <= nowMs) continue
                    out.add(
                        PlannedPrayer(
                            "prohibited", "$iso:${pw.key}", "\u26D4 Prohibited time \u2014 do not pray",
                            prohibitedBody(pw.key, PrayerCalc.formatClock(pw.end)), pw.end, pw.start
                        )
                    )
                }
            }
        }
        return out.sortedBy { it.fireMs }
    }
}

// ---------------------------------------------------------------------------
// What is happening right now
// ---------------------------------------------------------------------------

class PrayerView(
    /** The prayer whose time is running now (between midnight and Fajr it is still last night's Isha). */
    val active: PrayerWindow?,
    /** Set only when no prayer is running (between sunrise and Dhuhr, and the minutes before Maghrib). */
    val next: PrayerWindow?,
    val progress: Float,
    val prohibitedNow: ProhibitedWindow?,
    val beforeFajr: Boolean
)

fun prayerView(day: DayPrayers, now: Long): PrayerView {
    val beforeFajr = now < day.windows[0].start
    val active: PrayerWindow? = if (beforeFajr) {
        PrayerWindow(Prayer.Isha, day.prevIshaStart, day.windows[0].start)
    } else {
        day.windows.firstOrNull { now >= it.start && now < it.end }
    }
    val next = if (active != null) null else day.windows.firstOrNull { it.start > now }
    val progress = if (active == null) 0f else ((now - active.start).toFloat() / (active.end - active.start).toFloat()).coerceIn(0f, 1f)
    val prohibitedNow = day.prohibited.firstOrNull { now >= it.start && now < it.end }
    return PrayerView(active, next, progress, prohibitedNow, beforeFajr)
}

/** One line of today's list: the prayer, the day it is saved against, and where it stands. */
class PrayerRow(val window: PrayerWindow, val date: String, val done: Boolean, val status: Int, val missed: Boolean) {
    /** 0 upcoming, 1 running, 2 over */
    val started: Boolean get() = status != 0
}

fun prayerRows(day: DayPrayers, view: PrayerView, now: Long, today: LocalDate, days: Map<String, Set<String>>, loaded: Boolean): List<PrayerRow> =
    day.windows.map { w ->
        // between midnight and Fajr the running Isha is last night's, so it is saved against yesterday
        val date = if (w.prayer == Prayer.Isha && view.beforeFajr) today.minusDays(1).toString() else today.toString()
        val done = days[date]?.contains(w.prayer.id) == true
        val status = when {
            view.active?.prayer == w.prayer -> 1
            w.end <= now -> 2
            else -> 0
        }
        PrayerRow(w, date, done, status, loaded && status == 2 && !done)
    }

/** Days in a row on which all five prayers were ticked; an unfinished today does not break the streak. */
fun fullDayStreak(days: Map<String, Set<String>>, today: LocalDate): Int {
    fun complete(d: LocalDate) = (days[d.toString()]?.size ?: 0) >= Prayer.entries.size
    var cursor = if (complete(today)) today else today.minusDays(1)
    var streak = 0
    while (complete(cursor) && streak <= PRAYER_HISTORY_DAYS) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}

private fun hms(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%02d:%02d", m, sec)
}

/** The Dhaka calendar date; changes only at midnight, so reading it recomposes at most once a day. */
@Composable
private fun todayState(): State<LocalDate> = produceState(PrayerCalc.today()) {
    while (true) {
        delay(15_000)
        value = PrayerCalc.today()
    }
}

@Composable
private fun rememberDay(date: LocalDate, cityName: String): DayPrayers = remember(date, cityName) {
    val c = findCity(cityName)
    PrayerCalc.computeDay(date, c.lat, c.lng)
}

// ---------------------------------------------------------------------------
// Pieces
// ---------------------------------------------------------------------------

/** The tick circle. [state] is 0 empty, 1 prayed, 2 missed. The tick and the cross are drawn on a Canvas. */
@Composable
fun PrayerCheck(state: Int, enabled: Boolean, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, diameter: Dp = 36.dp) {
    // The circle is `diameter`; the touch target around it is always at least 48dp.
    val target = if (diameter < 48.dp) 48.dp else diameter
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val fill by animateColorAsState(
        when (state) {
            1 -> cs.tertiary
            2 -> cs.errorContainer
            else -> cs.surfaceContainerHighest
        },
        Motion.effects<Color>(), label = "checkFill"
    )
    val mark by animateFloatAsState(if (state == 0) 0f else 1f, Motion.fastSpatial(), label = "checkMark")
    val ink = if (state == 2) cs.onErrorContainer else cs.onTertiary
    // A springy pop whenever the tick is added or removed (not on first draw).
    val pop = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(state) {
        if (first[0]) {
            first[0] = false
        } else {
            pop.snapTo(0.82f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 420f))
        }
    }
    Box(
        modifier.requiredSize(target).clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = description) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
      Box(
        Modifier.size(diameter).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .clip(CircleShape).background(fill).alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center
      ) {
        Canvas(Modifier.size(diameter * 0.5f)) {
            val w = size.width
            val h = size.height
            val sw = w * 0.16f
            if (state == 2) {
                val d = 0.7f * mark
                drawLine(ink, Offset(w * 0.15f, h * 0.15f), Offset(w * (0.15f + d), h * (0.15f + d)), sw, StrokeCap.Round)
                drawLine(ink, Offset(w * 0.85f, h * 0.15f), Offset(w * (0.85f - d), h * (0.15f + d)), sw, StrokeCap.Round)
            } else {
                val a = Offset(w * 0.12f, h * 0.54f)
                val b = Offset(w * 0.38f, h * 0.8f)
                val c = Offset(w * 0.88f, h * 0.22f)
                val first = (mark / 0.4f).coerceIn(0f, 1f)
                val second = ((mark - 0.4f) / 0.6f).coerceIn(0f, 1f)
                if (first > 0f) drawLine(ink, a, a + (b - a) * first, sw, StrokeCap.Round)
                if (second > 0f) drawLine(ink, b, b + (c - b) * second, sw, StrokeCap.Round)
            }
        }
      }
    }
}

private fun checkState(r: PrayerRow) = if (r.done) 1 else if (r.missed) 2 else 0

@Composable
private fun Bar(fraction: Float, track: Color, color: Color) {
    val f by animateFloatAsState(fraction, Motion.spatial(), label = "prayerProgress")
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(track)) {
        Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(color))
    }
}

/** "Now" or "Next prayer", the name, a live countdown and, while a prayer runs, how far through its time we are. */
@Composable
private fun PrayerHero(view: PrayerView, now: Long, city: String, ink: Color, barTrack: Color, barColor: Color) {
    val cs = MaterialTheme.colorScheme
    val w = view.active ?: view.next
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            (if (view.active != null) "NOW" else "NEXT PRAYER") + " \u00B7 " + city.uppercase(Locale.ROOT),
            style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = 0.7f),
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (view.prohibitedNow != null) Pill("No prayer now", cs.error, cs.onError)
    }
    Spacer(Modifier.height(4.dp))
    if (w == null) {
        Text("All five prayers are done for today", style = MaterialTheme.typography.titleLarge, color = ink)
        return
    }
    Text(w.prayer.label, style = MaterialTheme.typography.headlineMedium, color = ink)
    val target = if (view.active != null) w.end else w.start
    Text(hms(target - now), style = MaterialTheme.typography.displaySmall, color = ink, maxLines = 1)
    Text(
        if (view.active != null) "left \u00B7 ends ${PrayerCalc.formatClock(w.end)}" else "until ${w.prayer.label} \u00B7 starts ${PrayerCalc.formatClock(w.start)}",
        style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.8f)
    )
    if (view.active != null) {
        Spacer(Modifier.height(12.dp))
        Bar(view.progress, barTrack, barColor)
    }
}

// ---------------------------------------------------------------------------
// Home card
// ---------------------------------------------------------------------------

@Composable
fun PrayerCard() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val date by todayState()
    val city = PrayerPrefs.city
    val day = rememberDay(date, city)
    val now by nowTicker()
    val view = prayerView(day, now)
    val rows = prayerRows(day, view, now, date, Store.prayerDays, Store.prayerLoaded)
    val danger = view.prohibitedNow != null
    val container = if (danger) cs.errorContainer else cs.secondaryContainer
    val ink = if (danger) cs.onErrorContainer else cs.onSecondaryContainer

    Panel(color = container, corner = Radius.xl, padding = Space.l) {
        PrayerHero(view, now, city, ink, ink.copy(alpha = 0.15f), ink)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            rows.forEach { r ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PrayerCheck(
                        state = checkState(r), enabled = r.started,
                        description = "Mark ${r.window.prayer.label} as ${if (r.done) "not prayed" else "prayed"}",
                        onClick = { Store.togglePrayer(r.date, r.window.prayer) }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(r.window.prayer.label, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        ExpressiveButton("Prayer times & history", { nav.push(Route.PrayerTimes) }, Modifier.fillMaxWidth(), kind = BtnKind.Tonal)
    }
}

// ---------------------------------------------------------------------------
// Prayer screen
// ---------------------------------------------------------------------------

@Composable
fun PrayerScreen() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val date by todayState()
    val city = PrayerPrefs.city
    val day = rememberDay(date, city)
    val now by nowTicker()
    val view = prayerView(day, now)
    val days = Store.prayerDays
    val rows = prayerRows(day, view, now, date, days, Store.prayerLoaded)
    val doneToday = Prayer.entries.count { days[date.toString()]?.contains(it.id) == true }
    val streak = fullDayStreak(days, date)
    var pickCity by remember { mutableStateOf(false) }
    val danger = view.prohibitedNow

    ScreenFrame(
        title = "Prayer",
        subtitle = "$city \u00B7 Asia/Dhaka",
        onBack = { nav.pop() },
        actions = { ReportButton(ReportKind.Prayers) }
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            SyncBanner()
            PopupPermissionPanel()
            if (danger != null) {
                Panel(Modifier.entrance(0), color = cs.errorContainer) {
                    Text("PROHIBITED TIME NOW", style = MaterialTheme.typography.labelMedium, color = cs.onErrorContainer.copy(alpha = 0.8f))
                    Spacer(Modifier.height(4.dp))
                    Text(danger.detail, style = MaterialTheme.typography.bodyMedium, color = cs.onErrorContainer)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Until ${PrayerCalc.formatClock(danger.end)} \u00B7 ${PrayerCalc.formatDuration(danger.end - now)} left",
                        style = MaterialTheme.typography.titleSmall, color = cs.onErrorContainer
                    )
                }
            }
            Panel(Modifier.entrance(1), color = cs.secondaryContainer, corner = Radius.xl, padding = Space.l) {
                PrayerHero(view, now, city, cs.onSecondaryContainer, cs.onSecondaryContainer.copy(alpha = 0.15f), cs.onSecondaryContainer)
            }
            Row(Modifier.fillMaxWidth().entrance(2), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                StatTile(doneToday.toDouble(), "Prayed today", cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f), suffix = "/5")
                StatTile(streak.toDouble(), if (streak == 1) "Day streak" else "Day streak", cs.primaryContainer, cs.onPrimaryContainer, Modifier.weight(1f))
            }

            SectionLabel("Today")
            Panel(Modifier.entrance(3), color = cs.surfaceContainerLow, padding = 12.dp) {
                rows.forEachIndexed { i, r ->
                    if (i > 0) Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (r.status == 1) cs.secondaryContainer else cs.surfaceContainer
                    ) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            PrayerCheck(
                                state = checkState(r), enabled = r.started,
                                description = if (r.started) "Mark ${r.window.prayer.label} as ${if (r.done) "not prayed" else "prayed"}" else "${r.window.prayer.label} has not started yet",
                                onClick = { Store.togglePrayer(r.date, r.window.prayer) }
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                r.window.prayer.label, style = MaterialTheme.typography.titleMedium,
                                color = if (r.status == 1) cs.onSecondaryContainer else cs.onSurface, modifier = Modifier.weight(1f)
                            )
                            Text(
                                PrayerCalc.formatClock(r.window.start) + " \u2013 " + PrayerCalc.formatClock(r.window.end),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (r.status == 1) cs.onSecondaryContainer else cs.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "A prayer can be ticked once its time has started, even after its time is over.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp)
                )
            }

            SectionLabel("Last 7 days")
            Panel(Modifier.entrance(4), color = cs.surfaceContainerLow) {
                PrayerWeekGrid(date, day, now, days)
                Spacer(Modifier.height(6.dp))
                Text("Tap a circle to fill in or correct a prayer.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }

            SectionLabel("Prohibited times")
            Panel(Modifier.entrance(5), color = cs.surfaceContainerLow, padding = 12.dp) {
                day.prohibited.forEachIndexed { i, p ->
                    if (i > 0) Spacer(Modifier.height(6.dp))
                    val on = danger?.key == p.key
                    val over = p.end <= now
                    Surface(shape = RoundedCornerShape(20.dp), color = if (on) cs.errorContainer else cs.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) cs.error else if (over) cs.outlineVariant else cs.error.copy(alpha = 0.45f)))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                p.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                                color = if (on) cs.onErrorContainer else if (over) cs.onSurfaceVariant.copy(alpha = 0.6f) else cs.onSurface
                            )
                            Text(
                                PrayerCalc.formatClock(p.start) + " \u2013 " + PrayerCalc.formatClock(p.end),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (on) cs.onErrorContainer else cs.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            SectionLabel("District")
            Panel(Modifier.entrance(6), color = cs.surfaceContainerLow) {
                Text(city, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text(
                    "Islamic Foundation Bangladesh rules: Karachi method, Hanafi Asr. A minute or two can differ from the printed timetable. Reminders are in Settings.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                ExpressiveButton("Change district", { pickCity = true }, kind = BtnKind.Tonal)
            }
        }
    }

    if (pickCity) {
        AlertDialog(
            onDismissRequest = { pickCity = false },
            title = { Text("District") },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(BD_CITIES, key = { it.name }) { c ->
                        val sel = c.name == city
                        Text(
                            c.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (sel) cs.primary else cs.onSurface,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    PrayerPrefs.updateCity(c.name)
                                    pickCity = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickCity = false }) { Text("Close") } }
        )
    }
}

/** Shown while the popup is on but the phone does not yet let it appear everywhere. */
@Composable
private fun PopupPermissionPanel() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cs = MaterialTheme.colorScheme
    var overlay by remember { mutableStateOf(PrayerAlert.canOverlay(ctx)) }
    var full by remember { mutableStateOf(PrayerAlert.canFullScreen(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1200)
            overlay = PrayerAlert.canOverlay(ctx)
            full = PrayerAlert.canFullScreen(ctx)
        }
    }
    if (!PrayerPrefs.popup || (overlay && full)) return
    Panel(color = cs.errorContainer) {
        Text("The prayer popup cannot show yet", style = MaterialTheme.typography.titleMedium, color = cs.onErrorContainer)
        Text(
            if (!overlay) "Allow Tally to display over other apps." else "Allow full-screen alerts for the lock screen.",
            style = MaterialTheme.typography.bodyMedium, color = cs.onErrorContainer
        )
        Spacer(Modifier.height(12.dp))
        ExpressiveButton("Allow", { if (!overlay) PrayerAlert.overlaySettings(ctx) else PrayerAlert.fullScreenSettings(ctx) })
    }
}

/** Seven days (oldest first, today last) by five prayers. A prayer that has not started today stays locked. */
@Composable
private fun PrayerWeekGrid(today: LocalDate, day: DayPrayers, now: Long, days: Map<String, Set<String>>) {
    val cs = MaterialTheme.colorScheme
    val dates = (6 downTo 0).map { today.minusDays(it.toLong()) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(44.dp))
        Prayer.entries.forEach {
            Text(
                it.label.take(3), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1
            )
        }
        Spacer(Modifier.width(30.dp))
    }
    dates.forEach { d ->
        val key = d.toString()
        val set = days[key].orEmpty()
        val isToday = d == today
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(44.dp)) {
                Text(
                    d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH),
                    style = MaterialTheme.typography.labelMedium, color = if (isToday) cs.primary else cs.onSurface
                )
                Text(d.dayOfMonth.toString(), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            day.windows.forEach { w ->
                val locked = isToday && now < w.start
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    PrayerCheck(
                        state = if (w.prayer.id in set) 1 else 0, enabled = !locked,
                        description = if (locked) "${w.prayer.label} has not started yet" else "Mark ${w.prayer.label} on ${prettyDate(key)} as ${if (w.prayer.id in set) "not prayed" else "prayed"}",
                        onClick = { Store.togglePrayer(key, w.prayer) }, diameter = 30.dp
                    )
                }
            }
            Text(
                "${set.size}/5", style = MaterialTheme.typography.labelMedium, color = if (set.size == 5) cs.tertiary else cs.onSurfaceVariant,
                modifier = Modifier.width(30.dp), textAlign = TextAlign.End
            )
        }
    }
}
