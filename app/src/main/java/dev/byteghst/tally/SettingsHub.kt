@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.app.AlarmManager
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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

/** Small heading for a group inside a panel (Exams, Deadlines, Prayer). */
@Composable
private fun GroupTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Space.xxs, bottom = Space.xs)
    )
}

@Composable
fun SettingsHub() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    fun readNotif() = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    fun readBattery() = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    fun readExact() = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() else true
    var notifOn by remember { mutableStateOf(readNotif()) }
    var batteryOk by remember { mutableStateOf(readBattery()) }
    var exactOk by remember { mutableStateOf(readExact()) }
    var overlayOk by remember { mutableStateOf(PrayerAlert.canOverlay(ctx)) }
    var fullScreenOk by remember { mutableStateOf(PrayerAlert.canFullScreen(ctx)) }
    var channelOk by remember { mutableStateOf(PrayerAlert.channelOk(ctx)) }
    var popupReport by remember { mutableStateOf(PrayerAlert.lastReport(ctx)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOn = readNotif() }

    // Re-read the system state while this screen is open so it updates when the user comes back from system settings.
    // Only the three values are written (and only when they change), so the screen is not recomposed on every poll.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1200)
            notifOn = readNotif()
            batteryOk = readBattery()
            exactOk = readExact()
            overlayOk = PrayerAlert.canOverlay(ctx)
            fullScreenOk = PrayerAlert.canFullScreen(ctx)
            channelOk = PrayerAlert.channelOk(ctx)
            popupReport = PrayerAlert.lastReport(ctx)
        }
    }

    ScreenFrame(title = "Settings", subtitle = Store.email, logo = true) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            SectionLabel("Profile")
            Panel(color = cs.surfaceContainerLow) {
                var nameText by remember { mutableStateOf(Store.userName) }
                LaunchedEffect(Store.userName) { if (Store.userName != nameText.trim()) nameText = Store.userName }
                LaunchedEffect(nameText) {
                    delay(700)
                    if (nameText.trim() != Store.userName) Store.applyName(nameText)
                }
                Text("Your name", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text("Shown in the home greeting.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                TField(nameText, { nameText = it }, "Name (optional)")
                Spacer(Modifier.height(16.dp))
                Text("Default exam type", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text("Pre-selected when you add an exam.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                ConnectedGroup(
                    listOf("Daily", "Weekly", "Monthly"), EXAM_TYPES.indexOf(Store.defaultType).coerceAtLeast(0),
                    { Store.applyDefaultType(EXAM_TYPES[it]) }
                )
            }

            SectionLabel("Appearance")
            Panel(color = cs.surfaceContainerLow) {
                Text("Theme", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Spacer(Modifier.height(8.dp))
                ConnectedGroup(listOf("System", "Light", "Dark"), Store.themeMode, { Store.setTheme(it) })
                Spacer(Modifier.height(16.dp))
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

            SectionLabel("Reminders")
            Panel(color = cs.surfaceContainerLow) {
                // System state: one calm line when everything works, and only the rows that need fixing otherwise.
                val pushIssue = Push.status != "Ready" && Push.status != "Not configured" && Push.status != ""
                if (notifOn && exactOk && batteryOk && !pushIssue) {
                    StatusRow("Reminders are on", true, "Notifications, exact alarms and battery are all set")
                } else {
                    if (!notifOn) {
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
                    if (!exactOk) {
                        StatusRow("Exact alarms off", false, "Reminders may be late. Allow exact alarms.", "Allow") {
                            if (Build.VERSION.SDK_INT >= 31) {
                                ctx.startActivity(
                                    Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    }
                    if (!batteryOk) {
                        StatusRow("Battery restricted", false, "Android may delay messages to save battery. Turn this off for Tally.", "Fix") {
                            ctx.startActivity(
                                Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    if (pushIssue) StatusRow("Push problem", false, Push.status)
                }

                TallyDivider()
                GroupTitle("Exams")
                Text("Remind me before", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(Space.xs))
                OffsetChips(NotifPrefs.exam) { NotifPrefs.updateExam(it) }
                Spacer(Modifier.height(Space.xs))
                SwitchRow("Evening before", "8:00 PM the night before each exam", NotifPrefs.eveningBefore) { NotifPrefs.updateEvening(it) }
                SwitchRow("Morning briefing", "8:00 AM on days with an exam", NotifPrefs.morningBriefing) { NotifPrefs.updateMorning(it) }

                TallyDivider()
                GroupTitle("Deadlines")
                Text("Remind me before", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(Space.xs))
                OffsetChips(NotifPrefs.deadline) { NotifPrefs.updateDeadline(it) }
                Spacer(Modifier.height(Space.xs))
                Text(
                    "Deadlines without a time count as 9:00 AM.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )

                TallyDivider()
                GroupTitle("Prayer")
                SwitchRow("Full-screen popup", "Shows each prayer time over the screen, locked or not", PrayerPrefs.popup) { PrayerPrefs.updatePopup(it) }
                if (PrayerPrefs.popup) {
                    if (!overlayOk) {
                        StatusRow("Display over other apps is off", false, "Needed to show the popup while you are using the phone.", "Allow") {
                            PrayerAlert.overlaySettings(ctx)
                        }
                    }
                    if (!fullScreenOk) {
                        StatusRow("Full-screen alerts are off", false, "Needed to show the popup on the lock screen.", "Allow") {
                            PrayerAlert.fullScreenSettings(ctx)
                        }
                    }
                    if (!channelOk) {
                        StatusRow("Prayer notifications are silenced", false, "Set Prayer times to alert, with sound and pop-up.", "Fix") {
                            PrayerAlert.channelSettings(ctx)
                        }
                    }
                    if (PrayerAlert.needsMakerSettings()) {
                        NavRow("Phone's own popup settings", "Allow Autostart, Show on lock screen and Pop-up in background") {
                            PrayerAlert.makerSettings(ctx)
                        }
                    }
                    popupReport?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
                    TextButton(
                        onClick = {
                            PrayerAlert.scheduleTest(ctx)
                            Store.toast.show("Popup in 10 seconds. Lock the phone to try it.")
                        }
                    ) { Text("Test popup") }
                }
                SwitchRow("When a prayer begins", "As each prayer time starts", PrayerPrefs.remindStart) { PrayerPrefs.updateStart(it) }
                SwitchRow("${PrayerPlan.ENDING_WARNING_MIN} minutes before it ends", "Skipped if you have already ticked it", PrayerPrefs.remindEnding) { PrayerPrefs.updateEnding(it) }
                SwitchRow("Prohibited times", "When no prayer may be offered", PrayerPrefs.remindProhibited) { PrayerPrefs.updateProhibited(it) }
                Text(
                    "Times for ${PrayerPrefs.city}, worked out on this phone.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )

                TallyDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Test", style = MaterialTheme.typography.titleMedium, color = cs.onSurface, modifier = Modifier.weight(1f))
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
                testResult?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            }

            SectionLabel("More")
            Panel(color = cs.surfaceContainerLow) {
                NavRow("Scoring templates", "Marks and negative marking per exam type") { nav.push(Route.Configs) }
                TallyDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sync", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                        Text(
                            when {
                                Store.pending > 0 -> "${Store.pending} change(s) waiting to sync"
                                Store.offline -> "Offline, showing saved data"
                                else -> "Everything is synced"
                            },
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { Store.sync() }, enabled = !Store.loading) {
                        Text(if (Store.loading) "Syncing" else "Sync now")
                    }
                }
                TallyDivider()
                val u = Store.update
                NavRow(
                    "About Tally", "Version 1.0.${BuildConfig.BUILD_NUMBER}",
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
