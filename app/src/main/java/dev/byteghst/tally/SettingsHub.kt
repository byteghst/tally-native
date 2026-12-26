@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import android.net.Uri
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.app.AlarmManager
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import android.media.AudioManager
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Asks for the notification permission once, right after the first sign-in (Android 13+). */
@Composable
fun AskNotificationPermission() {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            val flags = ctx.getSharedPreferences("tally_flags", 0)
            if (!flags.getBoolean("asked_notif", false) && !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                flags.edit().putBoolean("asked_notif", true).apply()
                launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

private val OFFSETS = listOf(1440 to "1 day", 180 to "3 hours", 60 to "1 hour", 30 to "30 min", 10 to "10 min")

@Composable
private fun OffsetChips(selected: List<Int>, onChange: (List<Int>) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        OFFSETS.forEach { (m, label) ->
            val on = m in selected
            FilterChip(
                selected = on,
                onClick = { onChange(if (on) selected - m else selected + m) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    // The whole row is the switch, so the touch target is the full width and at least 56dp tall.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Space.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.width(Space.s))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp).background(if (ok) cs.tertiary else cs.error, androidx.compose.foundation.shape.CircleShape)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** A tappable row that opens another screen: title, one line of detail, optional note and a chevron. */
@Composable
private fun NavRow(label: String, detail: String, note: String? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Space.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (note != null) {
            Text(note, style = MaterialTheme.typography.labelMedium, color = cs.primary)
            Spacer(Modifier.width(Space.xs))
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = cs.onSurfaceVariant)
    }
}

/** Small heading for a group inside a panel. */
@Composable
private fun GroupTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Space.xxs, bottom = Space.xs)
    )
}

/** One entry of the Settings menu: round icon, title, the current choice and a chevron. */
@Composable
private fun MenuRow(icon: ImageVector, label: String, detail: String, note: String? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.m, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = cs.onPrimaryContainer, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Text(
                detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (note != null) {
            Text(note, style = MaterialTheme.typography.labelMedium, color = cs.primary)
            Spacer(Modifier.width(Space.xs))
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = cs.onSurfaceVariant)
    }
}

/** What Android currently allows; reminders and the popup depend on all of it. */
private data class Health(
    val notif: Boolean, val exact: Boolean, val battery: Boolean,
    val overlay: Boolean, val fullScreen: Boolean, val channel: Boolean, val popupReport: String?
) {
    val systemOk: Boolean get() = notif && exact && battery
    val popupOk: Boolean get() = overlay && fullScreen && channel
}

private fun readHealth(ctx: Context) = Health(
    notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
    exact = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() else true,
    battery = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName),
    overlay = PrayerAlert.canOverlay(ctx),
    fullScreen = PrayerAlert.canFullScreen(ctx),
    channel = PrayerAlert.channelOk(ctx),
    popupReport = PrayerAlert.lastReport(ctx)
)

/** Re-read while the screen is open, so it updates when the user comes back from system settings. */
@Composable
private fun rememberHealth(): Health {
    val ctx = LocalContext.current
    var health by remember { mutableStateOf(readHealth(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1200)
            // Equal values do not recompose.
            health = readHealth(ctx)
        }
    }
    return health
}

private fun pushIssue() = Push.status != "Ready" && Push.status != "Not configured" && Push.status != ""

/** Only the system settings that need fixing; draws nothing when all is well. */
@Composable
private fun SystemFixRows(health: Health) {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    if (!health.notif) {
        StatusRow("Notifications blocked", false, "Reminders cannot show until you allow them.", "Allow") {
            if (Build.VERSION.SDK_INT >= 33) {
                permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            ctx.startActivity(
                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    if (!health.exact) {
        StatusRow("Exact alarms off", false, "Reminders may be late. Allow exact alarms.", "Allow") {
            if (Build.VERSION.SDK_INT >= 31) {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
    if (!health.battery) {
        StatusRow("Battery restricted", false, "Android may delay messages to save battery. Turn this off for Tally.", "Fix") {
            ctx.startActivity(
                Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    if (pushIssue()) StatusRow("Push problem", false, Push.status)
}

@Composable
private fun PopupFixRows(health: Health) {
    val ctx = LocalContext.current
    if (!health.overlay) {
        StatusRow("Display over other apps is off", false, "Needed to show the popup while you are using the phone.", "Allow") {
            PrayerAlert.overlaySettings(ctx)
        }
    }
    if (!health.fullScreen) {
        StatusRow("Full-screen alerts are off", false, "Needed to show the popup on the lock screen.", "Allow") {
            PrayerAlert.fullScreenSettings(ctx)
        }
    }
    if (!health.channel) {
        StatusRow("Prayer notifications are silenced", false, "Set the prayer notifications to alert and pop up.", "Fix") {
            PrayerAlert.channelSettings(ctx)
        }
    }
}

private fun offsetSummary(list: List<Int>): String =
    OFFSETS.filter { it.first in list }.joinToString(", ") { it.second }.ifEmpty { "off" }

/** The Settings tab: a short menu. Every group of options has its own page. */
@Composable
fun SettingsHub() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    var confirm by remember { mutableStateOf(false) }
    val health = rememberHealth()
    fun open(section: SettingsSection) = nav.push(Route.SettingsPage(section))

    ScreenFrame(title = "Settings", subtitle = Store.email, logo = true) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            if (!health.systemOk || pushIssue() || (PrayerPrefs.popup && !health.popupOk)) {
                SectionLabel("Needs attention")
                Panel(color = cs.surfaceContainerLow) {
                    SystemFixRows(health)
                    if (PrayerPrefs.popup) PopupFixRows(health)
                }
            }

            Panel(color = cs.surfaceContainerLow, padding = 0.dp) {
                MenuRow(Icons.Filled.Person, Store.userName.ifBlank { "Your profile" }, "Name and default exam type") {
                    open(SettingsSection.Profile)
                }
            }

            SectionLabel("Preferences")
            Panel(color = cs.surfaceContainerLow, padding = 0.dp) {
                MenuRow(
                    Icons.Filled.Face, "Appearance",
                    listOf("System", "Light", "Dark").getOrElse(Store.themeMode) { "System" } + " theme, " +
                        listOf("Tally", "Material You", "Custom").getOrElse(Store.palette) { "Tally" } + " colors"
                ) { open(SettingsSection.Appearance) }
                TallyDivider()
                MenuRow(Icons.Filled.Notifications, "Exams and deadlines", "Exams: " + offsetSummary(NotifPrefs.exam)) {
                    open(SettingsSection.Reminders)
                }
                TallyDivider()
                MenuRow(
                    Icons.Filled.Star, "Prayer",
                    PrayerPrefs.city + if (PrayerPrefs.popup) ", popup on" else ", popup off"
                ) { open(SettingsSection.Prayer) }
                TallyDivider()
                MenuRow(Icons.Filled.PlayArrow, "Alarm sound", PopupSound.selectedName()) { open(SettingsSection.Sound) }
            }

            SectionLabel("App")
            Panel(color = cs.surfaceContainerLow, padding = 0.dp) {
                MenuRow(Icons.AutoMirrored.Filled.List, "Scoring templates", "Marks and negative marking per exam type") {
                    nav.push(Route.Configs)
                }
                TallyDivider()
                MenuRow(
                    Icons.Filled.Refresh, "Sync",
                    when {
                        Store.loading -> "Syncing"
                        Store.pending > 0 -> "${Store.pending} change(s) waiting, tap to sync"
                        Store.offline -> "Offline, showing saved data"
                        else -> "Everything is synced"
                    }
                ) { if (!Store.loading) Store.sync() }
                TallyDivider()
                val u = Store.update
                MenuRow(
                    Icons.Filled.Info, "About Tally", "Version 1.0.${BuildConfig.BUILD_NUMBER}",
                    note = if (u != null) "Build ${u.build} available" else null
                ) { nav.push(Route.About) }
            }

            Spacer(Modifier.height(6.dp))
            ExpressiveButton("Sign out", { confirm = true }, Modifier.fillMaxWidth(), kind = BtnKind.Danger)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Sign out?") },
            text = { Text("Saved data on this device is cleared. Your account data stays in the cloud.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    nav.stack.clear()
                    Store.signOut()
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

enum class SettingsSection(val title: String) {
    Profile("Profile"), Appearance("Appearance"), Reminders("Exams and deadlines"), Prayer("Prayer"), Sound("Alarm sound")
}

@Composable
fun SettingsSectionScreen(section: SettingsSection) {
    val nav = LocalNav.current
    ScreenFrame(title = section.title, onBack = { nav.pop() }) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            when (section) {
                SettingsSection.Profile -> ProfileSection()
                SettingsSection.Appearance -> AppearanceSection()
                SettingsSection.Reminders -> ReminderSection()
                SettingsSection.Prayer -> PrayerSection()
                SettingsSection.Sound -> SoundSection()
            }
        }
    }
}

@Composable
private fun ProfileSection() {
    val cs = MaterialTheme.colorScheme
    Panel(color = cs.surfaceContainerLow) {
        var nameText by remember { mutableStateOf(Store.userName) }
        LaunchedEffect(Store.userName) { if (Store.userName != nameText.trim()) nameText = Store.userName }
        LaunchedEffect(nameText) {
            delay(700)
            if (nameText.trim() != Store.userName) Store.applyName(nameText)
        }
        // Leaving the page within the typing delay must not lose the name.
        DisposableEffect(Unit) {
            onDispose { if (nameText.trim() != Store.userName) Store.applyName(nameText) }
        }
        Text("Your name", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        Text("Shown in the home greeting.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        TField(nameText, { nameText = it }, "Name (optional)")
    }
    Panel(color = cs.surfaceContainerLow) {
        Text("Default exam type", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        Text("Pre-selected when you add an exam.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        ConnectedGroup(
            listOf("Daily", "Weekly", "Monthly"), EXAM_TYPES.indexOf(Store.defaultType).coerceAtLeast(0),
            { Store.applyDefaultType(EXAM_TYPES[it]) }
        )
    }
}

@Composable
private fun AppearanceSection() {
    val cs = MaterialTheme.colorScheme
    Panel(color = cs.surfaceContainerLow) {
        Text("Theme", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        ConnectedGroup(listOf("System", "Light", "Dark"), Store.themeMode, { Store.setTheme(it) })
    }
    Panel(color = cs.surfaceContainerLow) {
        Text("Colors", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        ConnectedGroup(listOf("Tally", "Material You", "Custom"), Store.palette, { Store.applyPalette(it) })
        AnimatedVisibility(visible = Store.palette == 2) {
            Column {
                Spacer(Modifier.height(16.dp))
                AccentPicker()
            }
        }
    }
}

@Composable
private fun ReminderSection() {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val health = rememberHealth()
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    Panel(color = cs.surfaceContainerLow) {
        if (health.systemOk && !pushIssue()) {
            StatusRow("Reminders are on", true, "Notifications, exact alarms and battery are all set")
        } else {
            SystemFixRows(health)
        }
    }

    SectionLabel("Exams")
    Panel(color = cs.surfaceContainerLow) {
        GroupTitle("Remind me before")
        OffsetChips(NotifPrefs.exam) { NotifPrefs.updateExam(it) }
        Spacer(Modifier.height(Space.xs))
        SwitchRow("Evening before", "8:00 PM the night before each exam", NotifPrefs.eveningBefore) { NotifPrefs.updateEvening(it) }
        SwitchRow("Morning briefing", "8:00 AM on days with an exam", NotifPrefs.morningBriefing) { NotifPrefs.updateMorning(it) }
    }

    SectionLabel("Deadlines")
    Panel(color = cs.surfaceContainerLow) {
        GroupTitle("Remind me before")
        OffsetChips(NotifPrefs.deadline) { NotifPrefs.updateDeadline(it) }
        Spacer(Modifier.height(Space.xs))
        Text(
            "Deadlines without a time count as 9:00 AM.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
    }

    SectionLabel("Test")
    Panel(color = cs.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            TextButton(onClick = { Notifier.test(ctx, null) }) { Text("Notify me") }
            if (Push.status == "Ready") {
                TextButton(
                    onClick = {
                        testing = true
                        testResult = null
                        scope.launch {
                            testResult = Push.testRemote()
                            testing = false
                        }
                    },
                    enabled = !testing
                ) { Text(if (testing) "Sending" else "Test push") }
            }
        }
        testResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }
    }
}

@Composable
private fun PrayerSection() {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val health = rememberHealth()

    SectionLabel("Popup")
    Panel(color = cs.surfaceContainerLow) {
        SwitchRow("Full-screen popup", "Shows each prayer time over the screen, locked or not", PrayerPrefs.popup) { PrayerPrefs.updatePopup(it) }
        if (PrayerPrefs.popup) {
            PopupFixRows(health)
            NavRow("Alarm sound", PopupSound.selectedName()) { nav.push(Route.SettingsPage(SettingsSection.Sound)) }
            if (PrayerAlert.needsMakerSettings()) {
                NavRow("Phone's own popup settings", "Allow Autostart, Show on lock screen and Pop-up in background") {
                    PrayerAlert.makerSettings(ctx)
                }
            }
            health.popupReport?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
            TextButton(
                onClick = {
                    PrayerAlert.scheduleTest(ctx)
                    Store.toast.show("Popup in 10 seconds. Lock the phone to try it.")
                }
            ) { Text("Test popup") }
        }
    }

    SectionLabel("Notifications")
    Panel(color = cs.surfaceContainerLow) {
        SwitchRow("When a prayer begins", "As each prayer time starts", PrayerPrefs.remindStart) { PrayerPrefs.updateStart(it) }
        SwitchRow("${PrayerPlan.ENDING_WARNING_MIN} minutes before it ends", "Skipped if you have already ticked it", PrayerPrefs.remindEnding) { PrayerPrefs.updateEnding(it) }
        SwitchRow("Prohibited times", "When no prayer may be offered", PrayerPrefs.remindProhibited) { PrayerPrefs.updateProhibited(it) }
        Text(
            "Times for ${PrayerPrefs.city}, worked out on this phone.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
    }
}

@Composable
private fun SoundSection() {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var remove by remember { mutableStateOf<PopupSound.Option?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { PopupSound.add(uri)?.let { Store.toast.show(it) } }
    }
    // A preview stops when the page is left.
    DisposableEffect(Unit) { onDispose { PopupSound.stop() } }
    val muted = remember { ctx.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0 }

    Text(
        "Rings every time the prayer popup appears. It uses the phone's alarm volume, so it sounds even on silent.",
        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
    )
    if (muted) {
        Panel(color = cs.surfaceContainerLow) {
            StatusRow("Alarm volume is at zero", false, "Turn up the alarm volume to hear the popup.")
        }
    }
    if (!PrayerPrefs.popup) {
        Panel(color = cs.surfaceContainerLow) {
            SwitchRow("Full-screen popup is off", "Turn it on to hear the alarm", false) { PrayerPrefs.updatePopup(it) }
        }
    }

    SectionLabel("Your sounds")
    Panel(color = cs.surfaceContainerLow) {
        if (PopupSound.custom.isEmpty()) {
            Text(
                "No sounds yet. Add an audio file from your phone to use it as the alarm.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
            )
        }
        PopupSound.options().forEach { o ->
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).heightIn(min = 60.dp)
                        .selectable(selected = PopupSound.selected == o.id, role = Role.RadioButton) { PopupSound.select(o.id) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = PopupSound.selected == o.id, onClick = null)
                    Spacer(Modifier.width(Space.s))
                    Column(Modifier.weight(1f)) {
                        Text(o.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(o.detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
                if (o.id != PopupSound.NONE) {
                    val on = PopupSound.playing == o.id
                    IconButton(onClick = { if (on) PopupSound.stop() else PopupSound.play(o.id) }) {
                        Icon(
                            if (on) Icons.Filled.Close else Icons.Filled.PlayArrow,
                            contentDescription = (if (on) "Stop " else "Play ") + o.name, tint = cs.primary
                        )
                    }
                }
                if (PopupSound.isCustom(o.id)) {
                    IconButton(onClick = { remove = o }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete " + o.name, tint = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
    ExpressiveButton("Add your own sound", { picker.launch(arrayOf("audio/*")) }, Modifier.fillMaxWidth(), kind = BtnKind.Tonal)

    SectionLabel("Rings for")
    Panel(color = cs.surfaceContainerLow) {
        val lengths = listOf(0, 30, 60)
        ConnectedGroup(
            listOf("Once", "30 sec", "1 min"), lengths.indexOf(PopupSound.seconds).coerceAtLeast(0),
            { PopupSound.updateSeconds(lengths[it]) }
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            "Tapping any button on the popup stops it sooner.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
    }

    remove?.let { o ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Delete this sound?") },
            text = { Text(o.name) },
            confirmButton = {
                TextButton(onClick = {
                    PopupSound.delete(o.id)
                    remove = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } }
        )
    }
}
