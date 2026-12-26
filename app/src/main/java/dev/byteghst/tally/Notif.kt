package dev.byteghst.tally

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume

// ---------------------------------------------------------------------------
// How reminders reach the phone (two independent paths; whichever arrives first is shown, the other is dropped):
//  1. On-device exact alarms (AlarmManager.setExactAndAllowWhileIdle): fire to the second, with no internet.
//  2. Firebase push, high priority, sent by the server within a minute of the reminder time: covers a phone
//     where the alarm was killed (battery savers) or a change made on another device.
// Daily quotes are sent only by push, as system notification messages (they show even if the app is dead).
// ---------------------------------------------------------------------------

object Notifier {
    const val CH_REMINDERS = "tally_reminders"
    const val CH_QUOTES = "tally_quotes"
    const val CH_PRAYER = "tally_prayer"
    /** For popups that ring by themselves (PopupSound.kt): vibrates but has no sound of its own. */
    const val CH_PRAYER_POPUP = "tally_prayer_popup"
    const val CH_PROHIBITED = "tally_prohibited"
    const val CH_UPDATES = "tally_updates"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val reminders = NotificationChannel(CH_REMINDERS, "Exam and deadline reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Reminders shortly before an exam or a deadline"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 150, 250)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        val quotes = NotificationChannel(CH_QUOTES, "Quote of the day", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "The daily motivational quote"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        val prayer = NotificationChannel(CH_PRAYER, "Prayer times", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When a prayer time begins and before it runs out"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 150, 250)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        val prohibited = NotificationChannel(CH_PROHIBITED, "Prohibited prayer times", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A red alert when a time begins in which no prayer may be offered"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 200, 400)
            enableLights(true)
            lightColor = 0xFFE53935.toInt()
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        val prayerPopup = NotificationChannel(CH_PRAYER_POPUP, "Prayer popup with alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Used when the popup plays its own alarm sound"
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 150, 250)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        val updates = NotificationChannel(CH_UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When a new version of Tally is ready"
            setShowBadge(true)
        }
        nm.createNotificationChannels(listOf(reminders, quotes, prayer, prohibited, prayerPopup, updates))
    }

    /** True the first time a key is seen (remembered for two days): the alarm and the push show only one notification. */
    @Synchronized
    private fun firstTime(ctx: Context, key: String): Boolean {
        val p = ctx.getSharedPreferences("tally_notif_seen", Context.MODE_PRIVATE)
        val all = p.all
        if (all.containsKey(key)) return false
        val now = System.currentTimeMillis()
        val e = p.edit()
        for ((k, v) in all) if (v is Long && now - v > 2 * 86_400_000L) e.remove(k)
        e.putLong(key, now)
        e.commit()
        return true
    }

    /** The colour logo on a black tile, shown beside the text; the small icon in the status bar stays flat white. */
    private fun largeIcon(ctx: Context): android.graphics.Bitmap? = try {
        androidx.core.content.ContextCompat.getDrawable(ctx, R.drawable.ic_notif_large)
            ?.let { androidx.core.graphics.drawable.DrawableCompat.wrap(it) }
            ?.let { d ->
                val bmp = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(bmp)
                d.setBounds(0, 0, 192, 192)
                d.draw(c)
                bmp
            }
    } catch (e: Exception) {
        null
    }

    fun post(
        ctx: Context, channel: String, tag: String, title: String, body: String, quoteId: String? = null,
        fullScreen: PendingIntent? = null
    ) {
        val tap = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (channel == CH_QUOTES) tap.putExtra("type", "quote").putExtra("quoteId", quoteId.orEmpty())
        if (channel == CH_UPDATES) tap.putExtra("type", "update")
        val open = PendingIntent.getActivity(
            ctx, tag.hashCode(),
            tap,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_tally)
            .setColor(0xFFFF5016.toInt())
            .setLargeIcon(largeIcon(ctx))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .apply { if (fullScreen != null) setFullScreenIntent(fullScreen, true) }
            .build()
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            // A full-screen intent only fires for a new notification, not for an update of one still in the shade.
            if (fullScreen != null) nm.cancel(tag, 1)
            nm.notify(tag, 1, n)
        } catch (e: SecurityException) {
            // Notification permission denied: nothing to show.
        }
    }

    /**
     * The channel for a popup's notification. The silent one is used only when the popup can open and ring; if it
     * still has not appeared a few seconds later, the alarm is played once from here so the time is not missed.
     */
    private fun popupChannel(ctx: Context): String {
        val opens = if (PrayerAlert.inUse(ctx)) PrayerAlert.canOverlay(ctx) else PrayerAlert.canFullScreen(ctx)
        if (!opens || PopupSound.selected == PopupSound.NONE) return CH_PRAYER
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            if (!PrayerAlert.wasShown(app)) PopupSound.play(PopupSound.selected)
        }, 4_000L)
        return CH_PRAYER_POPUP
    }

    private fun leadText(mins: Int): String = when {
        mins < 60 -> "$mins min"
        mins < 1440 -> {
            val h = mins / 60
            val m = mins % 60
            if (m == 0) "$h hour" + (if (h > 1) "s" else "") else "${h}h ${m}m"
        }
        else -> {
            val d = mins / 1440
            val h = (mins % 1440) / 60
            if (h == 0) "$d day" + (if (d > 1) "s" else "") else "${d}d ${h}h"
        }
    }

    /**
     * [kind] is "exam", "deadline", or one of the prayer kinds ("prayer", "prayer-end", "prohibited"), whose [body]
     * is written when the alarm is planned and whose [ref] is "yyyy-mm-dd:prayer". The alarm and the push both
     * come through here, and [firstTime] lets only the first one show.
     */
    fun reminder(ctx: Context, kind: String, ref: String, title: String, startsAt: Long, fireAt: Long, body: String? = null) {
        if (Api.session == null) return // signed out: never show someone else's data
        if (kind == "popup-test") {
            PrayerAlert.arrived(ctx, fireAt)
            val full = if (PrayerAlert.inUse(ctx)) null else PrayerAlert.pendingIntent(ctx, ref)
            post(ctx, popupChannel(ctx), "prayer:$ref", "Prayer popup test", "This is how the prayer reminder arrives", fullScreen = full)
            PrayerAlert.launch(ctx, ref)
            return
        }
        if (kind == "prayer-end" && Store.isPrayed(ref)) return // already prayed: no "time is running out"
        if (!firstTime(ctx, "$kind:$ref:${fireAt / 60_000}")) return
        if (kind == "exam-eve" || kind == "brief") {
            post(ctx, CH_REMINDERS, "$kind:$ref", title, body.orEmpty())
            return
        }
        if (kind == "prayer" || kind == "prayer-end") {
            // A late push for a time that is already over, or a prayer already ticked, gets no popup.
            val w = PrayerAlert.window(ref)
            val popup = PrayerPrefs.popup && w != null && System.currentTimeMillis() < w.end && !Store.isPrayed(ref)
            // With "a prayer begins" switched off the start alarm exists only for the popup.
            val text = body ?: w?.let { "Time ends at ${PrayerCalc.formatClock(it.end)}" }.orEmpty()
            if (popup) PrayerAlert.arrived(ctx, fireAt)
            // With the phone in use the overlay window is the popup; a full-screen intent would only repeat it.
            val overlay = PrayerAlert.inUse(ctx) && PrayerAlert.canOverlay(ctx)
            post(ctx, if (popup) popupChannel(ctx) else CH_PRAYER, "$kind:$ref", title, text, fullScreen = if (popup && !overlay) PrayerAlert.pendingIntent(ctx, ref) else null)
            if (popup) PrayerAlert.launch(ctx, ref)
            return
        }
        if (body != null) {
            val channel = if (kind == "prohibited") CH_PROHIBITED else CH_PRAYER
            post(ctx, channel, "$kind:$ref", title, body)
            return
        }
        val mins = Math.round((startsAt - System.currentTimeMillis()) / 60_000.0).toInt()
        val at = Instant.ofEpochMilli(startsAt).atZone(ZoneId.systemDefault()).toLocalTime()
            .format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
        val verb = if (kind == "exam") "Starts" else "Due"
        val now = if (kind == "exam") "Starting now" else "Due now"
        val body = (if (mins > 0) "$verb in ${leadText(mins)}" else now) + " \u00B7 " + at
        post(ctx, CH_REMINDERS, "$kind:$ref", title.ifBlank { if (kind == "exam") "Exam" else "Deadline" }, body)
    }

    fun test(ctx: Context, sentAt: Long?) {
        val body = if (sentAt != null) {
            "Delivered through Firebase in " + String.format(Locale.US, "%.1f", (System.currentTimeMillis() - sentAt) / 1000.0) + " s"
        } else {
            "Notifications work on this phone"
        }
        post(ctx, CH_REMINDERS, "test", "Tally is ready", body)
    }
}

/** Which reminders the user wants, in minutes before the start. Saved on the phone and copied to the server. */
object NotifPrefs {
    private lateinit var p: SharedPreferences

    var exam by mutableStateOf(listOf(1440, 60))
        private set
    var deadline by mutableStateOf(listOf(1440, 60))
        private set

    /** 8 PM the evening before each upcoming exam. On unless switched off (same default as the web app). */
    var eveningBefore by mutableStateOf(true)
        private set

    /** 8 AM on days that have an exam. */
    var morningBriefing by mutableStateOf(true)
        private set

    private fun read(key: String, def: String): List<Int> =
        p.getString(key, def).orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.sortedDescending()

    fun init(ctx: Context) {
        p = ctx.getSharedPreferences("tally_notif_prefs", Context.MODE_PRIVATE)
        exam = read("exam", "1440,60")
        deadline = read("deadline", "1440,60")
        eveningBefore = p.getBoolean("evening", true)
        morningBriefing = p.getBoolean("morning", true)
    }

    fun updateEvening(on: Boolean) {
        eveningBefore = on
        p.edit().putBoolean("evening", on).putBoolean("briefing_dirty", true).apply()
        uploadBriefing()
    }

    fun updateMorning(on: Boolean) {
        morningBriefing = on
        p.edit().putBoolean("morning", on).putBoolean("briefing_dirty", true).apply()
        uploadBriefing()
    }

    private fun uploadBriefing() {
        Store.scope.launch {
            try {
                if (Api.session == null) return@launch
                SettingsCloud.patchIn(
                    "notificationPrefs",
                    JSONObject().put("examEveningBefore", eveningBefore).put("morningBriefing", morningBriefing)
                )
                p.edit().putBoolean("briefing_dirty", false).apply()
            } catch (e: Exception) {
                // Stays marked as unsent and goes up on the next sync.
            }
        }
    }

    /** Takes the two switches from the account unless this phone has a change that has not gone up yet. */
    suspend fun pull() {
        if (p.getBoolean("briefing_dirty", false)) {
            uploadBriefing()
            return
        }
        val n = runCatching { SettingsCloud.fetch() }.getOrNull()?.optJSONObject("notificationPrefs") ?: return
        val e = p.edit()
        if (n.has("examEveningBefore")) {
            eveningBefore = n.optBoolean("examEveningBefore", true)
            e.putBoolean("evening", eveningBefore)
        }
        if (n.has("morningBriefing")) {
            morningBriefing = n.optBoolean("morningBriefing", true)
            e.putBoolean("morning", morningBriefing)
        }
        e.apply()
    }

    fun updateExam(l: List<Int>) {
        exam = l.sortedDescending()
        p.edit().putString("exam", exam.joinToString(",")).apply()
        upload()
    }

    fun updateDeadline(l: List<Int>) {
        deadline = l.sortedDescending()
        p.edit().putString("deadline", deadline.joinToString(",")).apply()
        upload()
    }

    fun upload() {
        Store.scope.launch {
            try {
                if (Api.session == null) return@launch
                SettingsCloud.patch(JSONObject().put("examReminders", JSONArray(exam)).put("deadlineReminders", JSONArray(deadline)))
            } catch (e: Exception) {
                // Retried on the next sign-in or change; the on-device alarms do not depend on it.
            }
        }
    }
}

object Reminders {
    private const val ACTION = "dev.byteghst.tally.REMIND"
    private const val MAX_ALARMS = 300

    private class Item(
        val code: Int, val fireMs: Long, val kind: String, val id: String, val title: String, val startMs: Long,
        val body: String? = null
    )

    private fun pending(ctx: Context, code: Int, extras: Intent?): PendingIntent {
        val i = (extras ?: Intent()).setClass(ctx, ReminderReceiver::class.java)
            .setAction(ACTION).setData(Uri.parse("tally://remind/$code"))
            // The foreground broadcast queue: the background one can hold an alarm back for many seconds.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** How far back a sync still plans prayer alarms: re-planning must not drop one that is due but not yet delivered. */
    private const val GRACE_MS = 5 * 60_000L

    /**
     * An alarm-clock alarm is the one kind Android never holds back for Doze or battery saving, so prayer popups use
     * it. The price is the alarm icon in the status bar.
     */
    fun alarmClock(ctx: Context, am: AlarmManager, atMs: Long, pi: PendingIntent) {
        val show = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, show), pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        }
    }

    fun sync(ctx: Context, exams: List<Exam>, deadlines: List<Deadline>, prayerDays: Map<String, Set<String>>) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = ctx.getSharedPreferences("tally_alarms", Context.MODE_PRIVATE)
        for (c in p.getStringSet("codes", emptySet()).orEmpty()) {
            c.toIntOrNull()?.let { am.cancel(pending(ctx, it, null)) }
        }
        val items = ArrayList<Item>()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        fun add(kind: String, id: String, title: String, start: LocalDateTime?, offsets: List<Int>) {
            if (start == null) return
            val startMs = start.atZone(zone).toInstant().toEpochMilli()
            if (startMs <= now) return
            for (off in offsets) {
                val fireMs = startMs - off * 60_000L
                if (fireMs > now) items.add(Item("$kind:$id:$off".hashCode(), fireMs, kind, id, title, startMs))
            }
        }
        if (Api.session != null) {
            for (e in exams) if (e.status == "upcoming" && e.startTime != null) add("exam", e.id, e.name, e.startAt(), NotifPrefs.exam)
            // Automatic extras, planned two weeks / one week ahead and rebuilt on every change.
            val horizon = now + 14 * 86_400_000L
            if (NotifPrefs.eveningBefore) {
                for (e in exams) {
                    if (e.status != "upcoming") continue
                    val day = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: continue
                    val fire = day.minusDays(1).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
                    if (fire <= now || fire > horizon) continue
                    val at = e.startTime?.let { " at " + prettyTime(it) }.orEmpty()
                    val startMs = e.startAt()?.atZone(zone)?.toInstant()?.toEpochMilli() ?: fire
                    items.add(Item("eve:${e.id}".hashCode(), fire, "exam-eve", e.id, "Tomorrow: ${e.name}", startMs, cap(e.type) + " exam" + at))
                }
            }
            if (NotifPrefs.morningBriefing) {
                for (i in 0 until 7) {
                    val day = LocalDate.now(zone).plusDays(i.toLong())
                    val fire = day.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
                    if (fire <= now) continue
                    val today = exams.filter { it.status == "upcoming" && it.date == day.toString() }.sortedBy { it.startTime ?: "99" }
                    if (today.isEmpty()) continue
                    val first = today[0]
                    val at = first.startTime?.let { " at " + prettyTime(it) }.orEmpty()
                    val body = if (today.size == 1) "Exam: ${first.name}$at" else "${today.size} exams today, first: ${first.name}$at"
                    items.add(Item("brief:$day".hashCode(), fire, "brief", day.toString(), "Today on Tally", fire, body))
                }
            }
            for (d in deadlines) {
                if (d.done) continue
                val anchor = runCatching {
                    LocalDateTime.of(LocalDate.parse(d.dueDate), d.dueTime?.let { LocalTime.parse(it) } ?: LocalTime.of(9, 0))
                }.getOrNull()
                add("deadline", d.id, d.title, anchor, NotifPrefs.deadline)
            }
            // Prayer times are calculated on the phone, so the next 7 days are planned ahead and topped up on every change or app start.
            for (pp in PrayerPlan.plan(now - GRACE_MS, PrayerPrefs.city, PrayerPrefs.remindStart || PrayerPrefs.popup, PrayerPrefs.remindEnding, PrayerPrefs.remindProhibited, prayerDays)) {
                items.add(Item("prayer:${pp.kind}:${pp.ref}".hashCode(), pp.fireMs, pp.kind, pp.ref, pp.title, pp.startMs, pp.body))
            }
        }
        items.sortBy { it.fireMs }
        val codes = HashSet<String>()
        for (item in items.take(MAX_ALARMS)) {
            val x = Intent().putExtra("kind", item.kind).putExtra("ref", item.id).putExtra("title", item.title)
                .putExtra("startsAt", item.startMs).putExtra("fireAt", item.fireMs).putExtra("body", item.body)
            val pi = pending(ctx, item.code, x)
            if (PrayerPrefs.popup && (item.kind == "prayer" || item.kind == "prayer-end")) {
                alarmClock(ctx, am, item.fireMs, pi)
                codes.add(item.code.toString())
                continue
            }
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.fireMs, pi)
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.fireMs, pi)
                }
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.fireMs, pi)
            }
            codes.add(item.code.toString())
        }
        p.edit().putStringSet("codes", codes).apply()
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val kind = i.getStringExtra("kind") ?: return
        val ref = i.getStringExtra("ref") ?: return
        Notifier.reminder(ctx, kind, ref, i.getStringExtra("title").orEmpty(), i.getLongExtra("startsAt", 0L), i.getLongExtra("fireAt", 0L), i.getStringExtra("body"))
    }
}

class BootReceiver : BroadcastReceiver() {
    // Receiving the broadcast starts the process, and TallyApp rebuilds the alarms.
    override fun onReceive(ctx: Context, i: Intent) {
        // The app is closed by its own update, so say that it finished.
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updater.installed(ctx)
    }
}

class TallyMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Push.registerSoon()
    }

    override fun onMessageReceived(m: RemoteMessage) {
        val d = m.data
        when (d["type"]) {
            "reminder" -> {
                val ref = d["refId"] ?: return
                Notifier.reminder(
                    this, d["kind"] ?: "exam", ref, d["title"].orEmpty(),
                    d["startsAt"]?.toLongOrNull() ?: 0L, d["fireAt"]?.toLongOrNull() ?: 0L
                )
            }
            "test" -> Notifier.test(this, d["sentAt"]?.toLongOrNull())
            else -> m.notification?.let { Notifier.post(this, Notifier.CH_QUOTES, "quote", it.title ?: "Tally", it.body.orEmpty(), d["quoteId"]) }
        }
    }
}

object Push {
    var status by mutableStateOf("")
        private set

    fun init(ctx: Context) {
        if (!FirebaseConfig.enabled) {
            status = "Not configured"
            return
        }
        if (FirebaseApp.getApps(ctx).isEmpty()) {
            FirebaseApp.initializeApp(
                ctx,
                FirebaseOptions.Builder()
                    .setApplicationId(FirebaseConfig.APP_ID)
                    .setApiKey(FirebaseConfig.API_KEY)
                    .setProjectId(FirebaseConfig.PROJECT_ID)
                    .setGcmSenderId(FirebaseConfig.SENDER_ID)
                    .build()
            )
        }
        status = "Starting"
    }

    private suspend fun token(): String? = suspendCancellableCoroutine { c ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { t ->
            c.resume(if (t.isSuccessful) t.result else null)
        }
    }

    fun registerSoon() {
        Store.scope.launch {
            try {
                register()
            } catch (e: Exception) {
                status = "Could not register: " + (e.message ?: "error").take(80)
            }
        }
    }

    suspend fun register() {
        if (!FirebaseConfig.enabled || Api.session == null) return
        val t = token()
        if (t == null) {
            status = "No Firebase token yet"
            return
        }
        val body = JSONObject().put("p_token", t).put("p_platform", "android").put("p_tz", ZoneId.systemDefault().id)
        Api.rest("POST", "rpc/register_push_token", body.toString())
        status = "Ready"
    }

    /** Asks the server to push a test message to this account's phones; returns a short result for the UI. */
    suspend fun testRemote(): String = withContext(Dispatchers.IO) {
        if (!FirebaseConfig.enabled) return@withContext "Push is not configured yet"
        try {
            register()
            Api.rest("GET", "exams?select=id&limit=1") // refreshes the session token if it is about to expire
            val s = Api.session ?: return@withContext "Sign in first"
            val c = URL("$SUPABASE_URL/functions/v1/dispatch-notifications").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("apikey", SUPABASE_KEY)
                c.setRequestProperty("Authorization", "Bearer ${s.access}")
                c.outputStream.use { it.write("{\"action\":\"test\"}".toByteArray()) }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val j = runCatching { JSONObject(text) }.getOrNull()
                val ok = j?.optInt("ok", 0) ?: 0
                when {
                    code in 200..299 && ok > 0 -> "Sent to $ok phone(s). It should appear within a second or two."
                    code in 200..299 -> "The server accepted it but Firebase delivered to 0 phones"
                    else -> j?.optString("error").orEmpty().ifEmpty { "Server error $code" }
                }
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            "Failed: " + (e.message ?: "error").take(80)
        }
    }
}
