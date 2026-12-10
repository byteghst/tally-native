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
import androidx.compose.ui.platform.LocalUriHandler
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

@Composable
fun SettingsHub() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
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
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOn = readNotif() }

    // Re-read the system state while this screen is open so it updates when the user comes back from system settings.
    // Only the three values are written (and only when they change), so the screen is not recomposed on every poll.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1200)
            notifOn = readNotif()
            batteryOk = readBattery()
            exactOk = readExact()
        }
    }

    ScreenFrame(title = "Settings", subtitle = Store.email, logo = true) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            SectionLabel("Notifications")
            Panel(color = cs.surfaceContainerLow) {
                StatusRow(
                    "Notifications", notifOn,
                    if (notifOn) "Allowed" else "Blocked. Reminders cannot show until you allow them.",
                    if (notifOn) null else "Allow"
                ) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                    ctx.startActivity(
                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                StatusRow(
                    "Exact alarms", exactOk,
                    if (exactOk) "Reminders fire on the exact minute" else "Reminders may be late. Allow exact alarms.",
                    if (exactOk) null else "Allow"
                ) {
                    if (Build.VERSION.SDK_INT >= 31) {
                        ctx.startActivity(
                            Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
                StatusRow(
                    "Battery restriction", batteryOk,
                    if (batteryOk) "Tally is not restricted, so push arrives instantly" else "Android may delay messages to save battery. Turn this off for Tally.",
                    if (batteryOk) null else "Fix"
                ) {
                    ctx.startActivity(
                        Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                StatusRow(
                    "Push (Firebase)", Push.status == "Ready",
                    when (Push.status) {
                        "Ready" -> "This phone is registered for instant push"
                        "Not configured" -> "Not set up yet. On-device reminders still work."
                        "" -> "Starting"
                        else -> Push.status
                    }
                )
            }
            SectionLabel("Remind me before exams")
            Panel(color = cs.surfaceContainerLow) {
                OffsetChips(NotifPrefs.exam) { NotifPrefs.updateExam(it) }
            }
            SectionLabel("Exam heads-up")
            Panel(color = cs.surfaceContainerLow) {
                SwitchRow("Evening before", "8:00 PM the night before each exam", NotifPrefs.eveningBefore) { NotifPrefs.updateEvening(it) }
                Spacer(Modifier.height(6.dp))
                SwitchRow("Morning briefing", "8:00 AM on days with an exam", NotifPrefs.morningBriefing) { NotifPrefs.updateMorning(it) }
            }
            SectionLabel("Remind me before deadlines")
            Panel(color = cs.surfaceContainerLow) {
                OffsetChips(NotifPrefs.deadline) { NotifPrefs.updateDeadline(it) }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Deadlines without a time count as 9:00 AM.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
            }
            SectionLabel("Prayer reminders")
            Panel(color = cs.surfaceContainerLow) {
                SwitchRow("When a prayer begins", "A notification as each prayer time starts", PrayerPrefs.remindStart) { PrayerPrefs.updateStart(it) }
                SwitchRow("${PrayerPlan.ENDING_WARNING_MIN} minutes before it ends", "Skipped for a prayer you have already ticked", PrayerPrefs.remindEnding) { PrayerPrefs.updateEnding(it) }
                SwitchRow("Prohibited times", "A red alert when a time begins in which no prayer may be offered", PrayerPrefs.remindProhibited) { PrayerPrefs.updateProhibited(it) }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Times for ${PrayerPrefs.city}, worked out on this phone. Planned a week ahead and topped up whenever you open Tally.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                ExpressiveButton("Open prayer times", { nav.push(Route.PrayerTimes) }, kind = BtnKind.Tonal)
            }
            Panel(color = cs.surfaceContainerLow) {
                Text("Test", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Spacer(Modifier.height(10.dp))
                ExpressiveButton("Notify me now", { Notifier.test(ctx, null) }, kind = BtnKind.Tonal)
                Spacer(Modifier.height(10.dp))
                ExpressiveButton(
                    if (testing) "Sending" else "Send a test push",
                    {
                        testing = true
                        testResult = null
                        scope.launch {
                            testResult = Push.testRemote()
                            testing = false
                        }
                    },
                    kind = BtnKind.Tonal, enabled = !testing
                )
                testResult?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            }

            SectionLabel("Personal")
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
            SectionLabel("Exams")
            Panel(color = cs.surfaceContainerLow) {
                Text("Scoring templates", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text("Reusable marks and negative marking per exam type.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                ExpressiveButton("Manage templates", { nav.push(Route.Configs) }, kind = BtnKind.Tonal)
                Spacer(Modifier.height(10.dp))
                ExpressiveButton("Deadlines", { nav.push(Route.Deadlines()) }, kind = BtnKind.Tonal)
            }
            SectionLabel("Data")
            Panel(color = cs.surfaceContainerLow) {
                Text(
                    when {
                        Store.pending > 0 -> "${Store.pending} change(s) waiting to sync"
                        Store.offline -> "Offline, showing saved data"
                        else -> "Everything is synced"
                    },
                    style = MaterialTheme.typography.titleMedium, color = cs.onSurface
                )
                Spacer(Modifier.height(12.dp))
                ExpressiveButton(if (Store.loading) "Syncing" else "Sync now", { Store.sync() }, kind = BtnKind.Tonal, enabled = !Store.loading)
            }
            SectionLabel("App")
            Panel(color = cs.surfaceContainerLow) {
                Text("Version 1.0.${BuildConfig.BUILD_NUMBER}", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                val u = Store.update
                Text(
                    if (u != null) "Build ${u.build} is available" else "Updates come from GitHub Releases",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                if (u != null) {
                    ExpressiveButton("Download build ${u.build}", { uri.openUri(u.url) })
                    Spacer(Modifier.height(10.dp))
                }
                ExpressiveButton(
                    if (Store.checkingUpdate) "Checking" else "Check for updates",
                    { Store.checkUpdate() }, kind = BtnKind.Tonal, enabled = !Store.checkingUpdate
                )
                Spacer(Modifier.height(10.dp))
                ExpressiveButton("About Tally", { nav.push(Route.About) }, kind = BtnKind.Tonal)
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
