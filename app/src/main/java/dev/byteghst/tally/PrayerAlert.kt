@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------------------
// The full-screen prayer popup. It reaches the screen in two ways:
//  - locked or screen off: the notification's full-screen intent opens PrayerAlertActivity over the lock screen;
//  - phone in use: an overlay window ("Display over other apps"). A window is used, not an activity start, because
//    many phones silently block activities started from the background.
// Without that permission an unlocked phone shows the ordinary heads-up notification.
// ---------------------------------------------------------------------------

object PrayerAlert {
    const val EXTRA_REF = "ref"
    private const val AUTO_CLOSE_MS = 2 * 60_000L
    val autoCloseMs: Long get() = AUTO_CLOSE_MS

    fun canOverlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    fun canFullScreen(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun overlaySettings(ctx: Context) = open(ctx, Settings.ACTION_MANAGE_OVERLAY_PERMISSION)

    fun fullScreenSettings(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 34) open(ctx, Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
    }

    private fun open(ctx: Context, action: String) {
        runCatching {
            ctx.startActivity(Intent(action, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun intent(ctx: Context, ref: String): Intent =
        Intent(ctx, PrayerAlertActivity::class.java)
            .setData(Uri.parse("tally://prayer-alert/$ref"))
            .putExtra(EXTRA_REF, ref)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

    fun pendingIntent(ctx: Context, ref: String): PendingIntent =
        PendingIntent.getActivity(ctx, ref.hashCode(), intent(ctx, ref), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** True when the phone is in use, so the popup has to be a window over the other app. */
    fun inUse(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java).isInteractive &&
            !ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Shows the popup right away. */
    fun launch(ctx: Context, ref: String) {
        if (!canOverlay(ctx)) return
        if (inUse(ctx) && PrayerOverlay.show(ctx.applicationContext, ref)) return
        runCatching { ctx.startActivity(intent(ctx, ref)) }
    }

    private fun log(ctx: Context) = ctx.getSharedPreferences("tally_popup_log", Context.MODE_PRIVATE)

    /** A popup alarm was delivered; [dueAt] is when it should have been. */
    fun arrived(ctx: Context, dueAt: Long) {
        log(ctx).edit().putLong("due", dueAt).putLong("arrived", System.currentTimeMillis()).putBoolean("shown", false).apply()
    }

    /** The popup really reached the screen. */
    fun shown(ctx: Context) {
        log(ctx).edit().putBoolean("shown", true).apply()
    }

    fun wasShown(ctx: Context): Boolean = log(ctx).getBoolean("shown", false)

    /** What happened to the last popup, for Settings: it tells a late alarm apart from a blocked window. */
    fun lastReport(ctx: Context): String? {
        val l = log(ctx)
        val due = l.getLong("due", 0L)
        if (due == 0L) return null
        val late = ((l.getLong("arrived", due) - due) / 1000).coerceAtLeast(0)
        val result = if (l.getBoolean("shown", false)) "opened" else "did not open"
        return "Last popup: due ${PrayerCalc.formatClock(due)}, arrived ${late}s later, $result."
    }

    /** Phones from these makers block popups and background alarms until two extra switches are allowed. */
    fun needsMakerSettings(): Boolean =
        Build.MANUFACTURER.lowercase(Locale.ROOT) in setOf("xiaomi", "redmi", "poco", "oppo", "realme", "oneplus", "vivo", "iqoo", "huawei", "honor", "infinix", "tecno", "itel")

    fun makerSettings(ctx: Context) {
        // Xiaomi has its own page with "Show on Lock screen" and "pop-up windows while running in the background".
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", ctx.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(miui) }.isFailure) open(ctx, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    }

    private fun silencedChannel(ctx: Context): String? {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        return listOf(Notifier.CH_PRAYER, Notifier.CH_PRAYER_POPUP).firstOrNull { id ->
            val channel = nm.getNotificationChannel(id)
            channel != null && channel.importance < NotificationManager.IMPORTANCE_HIGH
        }
    }

    /** False when notifications, or a prayer channel alone, are switched off or silenced. */
    fun channelOk(ctx: Context): Boolean =
        ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled() && silencedChannel(ctx) == null

    fun channelSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, silencedChannel(ctx) ?: Notifier.CH_PRAYER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** The prayer window a "yyyy-mm-dd:prayer" reference points at, in the chosen district. */
    fun window(ref: String): PrayerWindow? {
        val date = runCatching { LocalDate.parse(ref.substringBefore(':')) }.getOrNull() ?: return null
        val prayer = Prayer.byId(ref.substringAfter(':')) ?: return null
        val city = findCity(PrayerPrefs.city)
        return PrayerCalc.computeDay(date, city.lat, city.lng).windows.firstOrNull { it.prayer == prayer }
    }

    /** The prayer running now, or else the next one: used by the test button in Settings. */
    fun currentRef(now: Long = System.currentTimeMillis()): String {
        val today = PrayerCalc.today(now)
        val city = findCity(PrayerPrefs.city)
        val day = PrayerCalc.computeDay(today, city.lat, city.lng)
        val view = prayerView(day, now)
        val w = view.active ?: view.next ?: day.windows.last()
        val date = if (view.beforeFajr && w.prayer == Prayer.Isha) today.minusDays(1) else today
        return "$date:${w.prayer.id}"
    }

    /** A popup ten seconds from now, so there is time to lock the phone and see it arrive. */
    fun scheduleTest(ctx: Context) {
        val at = System.currentTimeMillis() + 10_000L
        val i = Intent(ctx, ReminderReceiver::class.java)
            .setData(Uri.parse("tally://remind/popup-test"))
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra("kind", "popup-test").putExtra("ref", currentRef()).putExtra("fireAt", at)
        val pi = PendingIntent.getBroadcast(ctx, 7001, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = ctx.getSystemService(AlarmManager::class.java)
        // The same kind of alarm as a real prayer, so the test measures the real delay.
        Reminders.alarmClock(ctx, am, at, pi)
    }
}

class PrayerAlertActivity : ComponentActivity() {
    private var ref by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        ref = intent.getStringExtra(PrayerAlert.EXTRA_REF).orEmpty()
        if (PrayerAlert.window(ref) == null) {
            finish()
            return
        }
        PrayerAlert.shown(this)
        // The volume keys change the alarm volume while the popup is up.
        volumeControlStream = AudioManager.STREAM_ALARM
        if (savedInstanceState == null) PopupSound.ring(ref)
        setContent {
            TallyTheme {
                // Closes by itself so a popup nobody saw does not keep the screen on; the notification stays.
                LaunchedEffect(ref) {
                    delay(PrayerAlert.autoCloseMs)
                    finish()
                }
                PrayerAlertScreen(ref, onClose = { finish() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(PrayerAlert.EXTRA_REF)?.let {
            if (PrayerAlert.window(it) != null) {
                ref = it
                PopupSound.ring(it)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) PopupSound.stop()
        super.onDestroy()
    }
}

/** The popup as a window over whatever app is open. */
private object PrayerOverlay {
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private val main = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { close() }

    /** Compose needs a lifecycle and a saved-state owner, which a bare window does not have. */
    private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    fun show(app: Context, ref: String): Boolean {
        if (PrayerAlert.window(ref) == null) return false
        close()
        return runCatching {
            val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val windowCtx = app.createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val ctx = ContextThemeWrapper(windowCtx, R.style.Theme_Tally)
            val newOwner = OverlayOwner()
            val v = ComposeView(ctx)
            v.setViewTreeLifecycleOwner(newOwner)
            v.setViewTreeSavedStateRegistryOwner(newOwner)
            v.setContent { TallyTheme { PrayerAlertScreen(ref, onClose = { close() }) } }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE
            )
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            ctx.getSystemService(WindowManager::class.java).addView(v, params)
            view = v
            owner = newOwner
            main.postDelayed(autoClose, PrayerAlert.autoCloseMs)
            PrayerAlert.shown(app)
            PopupSound.ring(ref)
        }.isSuccess
    }

    fun close() {
        main.removeCallbacks(autoClose)
        val v = view ?: return
        view = null
        PopupSound.stop()
        runCatching { v.context.getSystemService(WindowManager::class.java).removeView(v) }
        owner?.destroy()
        owner = null
    }
}

private fun banglaDigits(s: String): String =
    s.map { if (it in '0'..'9') '\u09E6' + (it - '0') else it }.joinToString("")

private val clock12 = DateTimeFormatter.ofPattern("h:mm", Locale.US)

/** "বিকাল ৩:৪২" */
private fun banglaClock(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(PrayerZone)
    val part = when (t.hour) {
        in 4..5 -> "ভোর"
        in 6..11 -> "সকাল"
        in 12..14 -> "দুপুর"
        in 15..17 -> "বিকাল"
        in 18..19 -> "সন্ধ্যা"
        else -> "রাত"
    }
    return part + " " + banglaDigits(t.format(clock12))
}

private fun banglaCountdown(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    val text = if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%02d:%02d", m, sec)
    return banglaDigits(text)
}

private fun banglaName(p: Prayer, friday: Boolean): String = when (p) {
    Prayer.Fajr -> "ফজর"
    Prayer.Dhuhr -> if (friday) "জুমা" else "যোহর"
    Prayer.Asr -> "আসর"
    Prayer.Maghrib -> "মাগরিব"
    Prayer.Isha -> "এশা"
}

/** Two sky colours for the time of day; the text on top is always white. */
private fun sky(p: Prayer): List<Color> = when (p) {
    Prayer.Fajr -> listOf(Color(0xFF0B1437), Color(0xFF3B2E6E), Color(0xFF8A4F6D))
    Prayer.Dhuhr -> listOf(Color(0xFF06385C), Color(0xFF0B6E8F), Color(0xFF147D7A))
    Prayer.Asr -> listOf(Color(0xFF3A1F4D), Color(0xFF8A4321), Color(0xFFA8621A))
    Prayer.Maghrib -> listOf(Color(0xFF1B1035), Color(0xFF6E2350), Color(0xFFB4451F))
    Prayer.Isha -> listOf(Color(0xFF03050F), Color(0xFF0C1438), Color(0xFF1D2B5E))
}

@Composable
private fun PrayerAlertScreen(ref: String, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val w = remember(ref, PrayerPrefs.city) { PrayerAlert.window(ref) } ?: return
    val date = ref.substringBefore(':')
    val friday = LocalDate.parse(date).dayOfWeek == java.time.DayOfWeek.FRIDAY
    val name = banglaName(w.prayer, friday)
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    val done = Store.prayerDays[date]?.contains(w.prayer.id) == true
    // 0 asking, 1 and 2 the two confirmations, 3 saved.
    var step by remember(ref) { mutableStateOf(0) }
    var lastTap by remember(ref) { mutableStateOf(0L) }
    // Once saved, the thank-you stays for a moment and the popup closes by itself.
    LaunchedEffect(step) {
        if (step == 3) {
            delay(1200)
            onClose()
        }
    }
    val started = now >= w.start
    val over = now >= w.end
    val left = if (started) w.end - now else w.start - now
    val remaining = if (over) 0f else ((w.end - now).toFloat() / (w.end - w.start).toFloat()).coerceIn(0f, 1f)

    // A slow breathing moon; still when the system has animations turned off.
    val glow = if (rememberAnimationsEnabled()) {
        rememberInfiniteTransition(label = "glow").animateFloat(
            0.94f, 1.06f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glowScale"
        ).value
    } else 1f
    val soft = Color.White.copy(alpha = 0.75f)
    val gold = Color(0xFFFFD58A)

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(sky(w.prayer)))) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(Modifier.size(112.dp).scale(glow).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Canvas(Modifier.size(64.dp)) {
                    // Crescent: a disc with a second disc cut out of it.
                    val disc = androidx.compose.ui.graphics.Path().apply {
                        addOval(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
                    }
                    val bite = androidx.compose.ui.graphics.Path().apply {
                        addOval(androidx.compose.ui.geometry.Rect(size.width * 0.30f, -size.height * 0.10f, size.width * 1.20f, size.height * 0.80f))
                    }
                    drawPath(androidx.compose.ui.graphics.Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, disc, bite), gold)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "নামাজের স্মরণিকা", style = MaterialTheme.typography.titleMedium, color = gold, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (over) "$name-এর ওয়াক্ত শেষ" else if (started) "$name-এর সময় হয়েছে" else "সামনে $name",
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp, lineHeight = 48.sp),
                color = Color.White, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "ওয়াক্ত: ${banglaClock(w.start)} থেকে ${banglaClock(w.end)}",
                style = MaterialTheme.typography.bodyLarge, color = soft, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Surface(shape = RoundedCornerShape(32.dp), color = Color.White.copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (started) "ওয়াক্ত শেষ হতে বাকি" else "ওয়াক্ত শুরু হতে বাকি",
                        style = MaterialTheme.typography.titleSmall, color = soft
                    )
                    Text(
                        banglaCountdown(if (over) 0L else left),
                        style = MaterialTheme.typography.displayLarge.copy(lineHeight = 76.sp),
                        color = Color.White, maxLines = 1
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))) {
                        Box(Modifier.fillMaxWidth(remaining).fillMaxHeight().clip(CircleShape).background(gold))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                when {
                    done || step == 3 -> "আলহামদুলিল্লাহ, $name পড়া হয়েছে"
                    step == 1 -> "আপনি কি সত্যিই $name পড়েছেন?"
                    step == 2 -> "শেষবার নিশ্চিত করুন"
                    else -> "আপনি কি $name-এর নামাজ পড়েছেন?"
                },
                style = MaterialTheme.typography.titleLarge, color = Color.White, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    // A quick double tap must not run through both confirmations.
                    val tapped = System.currentTimeMillis()
                    if (tapped - lastTap >= 600) {
                        lastTap = tapped
                        PopupSound.stop()
                        step++
                        if (step == 3) {
                            Store.togglePrayer(date, w.prayer)
                            val nm = ctx.getSystemService(NotificationManager::class.java)
                            nm.cancel("prayer:$ref", 1)
                            nm.cancel("prayer-end:$ref", 1)
                        }
                    }
                },
                enabled = started && !done && step < 3,
                modifier = Modifier.fillMaxWidth().height(58.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (step == 0) Color.White else gold,
                    contentColor = Color(0xFF111111),
                    disabledContainerColor = if (done || step == 3) Color(0xFF2E7D4F) else Color.White.copy(alpha = 0.25f),
                    disabledContentColor = if (done || step == 3) Color.White else Color.White.copy(alpha = 0.6f)
                )
            ) {
                Text(
                    when {
                        done || step == 3 -> "✓ পড়েছি"
                        step == 1 -> "হ্যাঁ, নিশ্চিত (১/২)"
                        step == 2 -> "হ্যাঁ, পড়েছি (২/২)"
                        else -> "হ্যাঁ, পড়েছি"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = {
                    PopupSound.stop()
                    if (step == 1 || step == 2) step = 0 else onClose()
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(
                    when {
                        step == 1 || step == 2 -> "না, ফিরে যান"
                        done || step == 3 -> "বন্ধ করুন"
                        else -> "এখনো পড়িনি"
                    },
                    style = MaterialTheme.typography.titleMedium, color = Color.White
                )
            }
            if (PopupSound.playing != null) {
                TextButton(onClick = { PopupSound.stop() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("অ্যালার্ম থামান", style = MaterialTheme.typography.titleMedium, color = gold)
                }
            }
        }
    }
}
