package dev.byteghst.tally

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** How many days of the prayer tracker are pulled from the server and kept on the device. */
const val PRAYER_HISTORY_DAYS = 60

/** One queued change. [kind] is "upsert" (full row or array of rows) or "delete" (filtered by [filter]). */
class Op(val table: String, val kind: String, val filter: String, val body: String?)

class AuthResult(val ok: Boolean, val message: String?)

/**
 * Single source of truth for the app. Screens read the observable lists; every change is applied
 * locally first and then queued, so the app works offline and syncs in order when a connection returns.
 */
object Store {
    private lateinit var ctx: Context
    private lateinit var settings: SharedPreferences
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var signedIn by mutableStateOf(false)
    var email by mutableStateOf("")
    var passwordResetMode by mutableStateOf(false)
    var authNotice by mutableStateOf<String?>(null)

    var exams by mutableStateOf<List<Exam>>(emptyList())
        private set
    var configs by mutableStateOf<List<Config>>(emptyList())
        private set
    var deadlines by mutableStateOf<List<Deadline>>(emptyList())
        private set

    /** yyyy-mm-dd (Asia/Dhaka) to the prayers ticked that day, as ids ("fajr", "dhuhr", ...). */
    var prayerDays by mutableStateOf<Map<String, Set<String>>>(emptyMap())
        private set

    /** True once the tracker has been read from the account or the device copy, so a missing tick is a real miss. */
    var prayerLoaded by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)

    /** True once the lists came from the device copy or a finished sync, so an empty list is real, not "still loading". */
    var hydrated by mutableStateOf(false)
        private set
    var offline by mutableStateOf(false)
    var pending by mutableStateOf(0)
    var themeMode by mutableStateOf(0) // 0 system, 1 light, 2 dark
    var palette by mutableStateOf(0) // 0 Tally, 1 Material You, 2 Custom (uses [accent])
    var accent by mutableStateOf(DEFAULT_ACCENT) // ARGB of the Custom palette's accent colour
    var userName by mutableStateOf("")
    var defaultType by mutableStateOf("daily")
    var update by mutableStateOf<UpdateInfo?>(null)
    var checkingUpdate by mutableStateOf(false)
    /** The newest build the person answered "Maybe later" to; the popup stays quiet until a newer build exists. */
    var updateDismissed by mutableStateOf(0)
    val toast = ToastState()

    private val outbox = mutableListOf<Op>()
    private val flushLock = Mutex()

    fun init(c: Context) {
        ctx = c.applicationContext
        Api.init(ctx)
        settings = ctx.getSharedPreferences("tally_settings", Context.MODE_PRIVATE)
        themeMode = settings.getInt("theme", 0)
        palette = settings.getInt("palette", 0)
        accent = settings.getInt("accent", DEFAULT_ACCENT)
        updateDismissed = settings.getInt("update_dismissed", 0)
        userName = settings.getString("user_name", "").orEmpty()
        defaultType = settings.getString("default_type", "daily")?.takeIf { it in EXAM_TYPES } ?: "daily"
        signedIn = Api.session != null
        email = Api.session?.email ?: ""
        if (signedIn) {
            loadCache()
            if (exams.isNotEmpty() || deadlines.isNotEmpty() || configs.isNotEmpty()) hydrated = true
            loadOutbox()
            sync()
            checkUpdate(silent = true)
        }
    }

    fun setTheme(v: Int) {
        themeMode = v
        settings.edit().putInt("theme", v).apply()
    }

    fun applyPalette(v: Int) {
        palette = v
        settings.edit().putInt("palette", v).apply()
    }

    /** Not named setAccent: that would clash with the `accent` property's setter on the JVM. */
    fun applyAccent(argb: Int) {
        accent = argb
        settings.edit().putInt("accent", argb).apply()
    }

    /** Name and default exam type live on the phone and are shared with the account (and the web app). */
    fun applyName(v: String) {
        userName = v.trim()
        settings.edit().putString("user_name", userName).apply()
        pushProfile()
    }

    fun applyDefaultType(v: String) {
        defaultType = v
        settings.edit().putString("default_type", v).apply()
        pushProfile()
    }

    private fun pushProfile() {
        settings.edit().putBoolean("profile_dirty", true).apply()
        scope.launch {
            try {
                SettingsCloud.patch(JSONObject().put("userName", userName).put("defaultExamType", defaultType))
                settings.edit().putBoolean("profile_dirty", false).apply()
            } catch (e: Exception) {
                // Stays marked as unsent and goes up on the next sync.
            }
        }
    }

    /** Takes the account's name and default type unless this phone has a change that has not gone up yet. */
    private suspend fun pullProfile() {
        if (settings.getBoolean("profile_dirty", false)) {
            pushProfile()
            return
        }
        val d = runCatching { SettingsCloud.fetch() }.getOrNull() ?: return
        val e = settings.edit()
        if (d.has("userName")) {
            userName = d.optString("userName").trim()
            e.putString("user_name", userName)
        }
        d.optString("defaultExamType").takeIf { it in EXAM_TYPES }?.let {
            defaultType = it
            e.putString("default_type", it)
        }
        e.apply()
    }

    // ------------------------------------------------------------------ auth

    private fun friendly(e: HttpFail): String {
        val j = runCatching { JSONObject(e.body) }.getOrNull()
        val m = j?.optString("msg").orEmpty().ifEmpty {
            j?.optString("error_description").orEmpty().ifEmpty { j?.optString("message").orEmpty() }
        }
        return m.ifEmpty { "Something went wrong (${e.code})" }
    }

    private fun afterAuth() {
        passwordResetMode = false
        authNotice = null
        signedIn = true
        email = Api.session?.email ?: ""
        exams = emptyList(); configs = emptyList(); deadlines = emptyList()
        userName = ""; defaultType = "daily"
        settings.edit().remove("user_name").remove("default_type").remove("profile_dirty").apply()
        prayerDays = emptyMap(); prayerLoaded = false; hydrated = false
        outbox.clear(); saveOutbox(); pending = 0
        sync()
        checkUpdate(silent = true)
    }

    suspend fun signIn(email: String, password: String): AuthResult = try {
        Api.signIn(email.trim(), password)
        afterAuth()
        AuthResult(true, null)
    } catch (e: HttpFail) {
        AuthResult(false, friendly(e))
    } catch (e: IOException) {
        AuthResult(false, "No connection. Check your internet and try again.")
    }

    suspend fun signUp(email: String, password: String): AuthResult = try {
        if (Api.signUp(email.trim(), password)) {
            afterAuth()
            AuthResult(true, null)
        } else {
            AuthResult(false, "Account created. Confirm your email, then sign in.")
        }
    } catch (e: HttpFail) {
        AuthResult(false, friendly(e))
    } catch (e: IOException) {
        AuthResult(false, "No connection. Check your internet and try again.")
    }

    suspend fun signInWithGoogle(context: Context): AuthResult = try {
        Api.signInWithGoogle(context)
        AuthResult(true, null)
    } catch (e: Exception) {
        AuthResult(false, e.message ?: "Could not open Google sign-in.")
    }

    suspend fun sendPasswordReset(address: String): AuthResult = try {
        Api.sendPasswordReset(address.trim())
        AuthResult(true, "If an account exists for that email, a password-reset link is on its way.")
    } catch (e: HttpFail) {
        AuthResult(false, friendly(e))
    } catch (e: IOException) {
        AuthResult(false, "No connection. Check your internet and try again.")
    }

    suspend fun handleAuthCallback(uri: android.net.Uri) {
        try {
            val isReset = Api.handleAuthCallback(uri)
            if (isReset) {
                passwordResetMode = true
                authNotice = "Choose a new password for your account."
            } else {
                passwordResetMode = false
                authNotice = null
                afterAuth()
            }
        } catch (e: Exception) {
            passwordResetMode = false
            authNotice = e.message ?: "This authentication link is invalid or has expired."
        }
    }

    suspend fun completePasswordReset(password: String): AuthResult = try {
        Api.updatePassword(password)
        passwordResetMode = false
        authNotice = "Your password has been updated. You can now continue using Tally."
        Api.signOut()
        signedIn = false
        email = ""
        AuthResult(true, authNotice)
    } catch (e: HttpFail) {
        AuthResult(false, friendly(e))
    } catch (e: IOException) {
        AuthResult(false, e.message ?: "Could not update the password.")
    }

    fun signOut() {
        scope.launch {
            Api.signOut()
            signedIn = false
            email = ""
            exams = emptyList(); configs = emptyList(); deadlines = emptyList()
            prayerDays = emptyMap(); prayerLoaded = false
            outbox.clear(); pending = 0
            withContext(Dispatchers.IO) {
                for (n in listOf("exams", "configs", "deadlines", "prayer_log", "outbox")) File(ctx.filesDir, "$n.json").delete()
            }
        }
    }

    // ------------------------------------------------------------------ sync

    fun sync() {
        scope.launch { refreshAll() }
    }

    suspend fun refreshAll() {
        if (!signedIn) return
        loading = true
        try {
            Quotes.refresh()
            flush()
            // While changes are still waiting to upload, the device copy is the truth.
            if (outbox.isEmpty()) {
                val ex = Api.rest("GET", "exams?select=*&order=date.desc")
                val cf = Api.rest("GET", "exam_configs?select=*,exam_config_types(*)&order=created_at.asc")
                val dl = Api.rest("GET", "deadlines?select=*&order=due_date.asc")
                exams = sortExams(parse(ex) { Exam.from(it) })
                configs = parse(cf) { Config.from(it) }
                deadlines = sortDeadlines(parse(dl) { Deadline.from(it) })
                saveCache()
                refreshPrayerLog()
                pullProfile()
                NotifPrefs.pull()
            }
            offline = false
        } catch (e: HttpFail) {
            if (e.code == 401) {
                signedIn = Api.session != null
            } else {
                offline = true
            }
        } catch (e: IOException) {
            offline = true
        } catch (e: Exception) {
            offline = true
        } finally {
            loading = false
            hydrated = true
            if (Api.session == null) signedIn = false
        }
    }

    /**
     * Pulls the last 60 days of the prayer tracker. A failed read throws before anything is replaced, so an
     * outage never looks like "nothing prayed".
     */
    private suspend fun refreshPrayerLog() {
        val since = PrayerCalc.today().minusDays(PRAYER_HISTORY_DAYS.toLong()).toString()
        val text = Api.rest("GET", "prayer_log?select=prayed_on,prayer&prayed_on=gte.$since&order=prayed_on.asc")
        val a = JSONArray(text)
        val days = HashMap<String, MutableSet<String>>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            days.getOrPut(o.getString("prayed_on")) { HashSet() }.add(o.getString("prayer"))
        }
        prayerDays = days
        prayerLoaded = true
        savePrayerCache()
    }

    private fun <T> parse(text: String, f: (JSONObject) -> T): List<T> {
        val a = JSONArray(text)
        val out = ArrayList<T>(a.length())
        for (i in 0 until a.length()) out.add(f(a.getJSONObject(i)))
        return out
    }

    private fun sortExams(l: List<Exam>) =
        l.sortedWith(compareByDescending<Exam> { it.date }.thenByDescending { it.startTime ?: "" })

    private fun sortDeadlines(l: List<Deadline>) =
        l.sortedWith(compareBy<Deadline> { it.done }.thenBy { it.dueDate }.thenBy { it.dueTime ?: "24" })

    // ------------------------------------------------------------------ changes

    fun saveExam(e: Exam) {
        exams = sortExams(exams.filter { it.id != e.id } + e)
        saveCache()
        enqueue(Op("exams", "upsert", "", e.toJson().toString()))
    }

    /** A fresh upcoming copy of an exam: same name, type, date, time and marks, with the result cleared. */
    fun duplicateExam(id: String) {
        val e = exams.firstOrNull { it.id == id } ?: return
        saveExam(
            e.copy(
                id = newId(), status = "upcoming",
                mcqCorrect = null, mcqWrong = null, mcqUnanswered = null,
                writtenObtained = null, manualScore = null
            )
        )
        toast.show("Exam duplicated")
    }

    fun deleteExam(id: String) {
        exams = exams.filter { it.id != id }
        saveCache()
        enqueue(Op("exams", "delete", "id=eq.$id", null))
    }

    fun saveConfig(c: Config) {
        configs = configs.filter { it.id != c.id } + c
        saveCache()
        enqueue(Op("exam_configs", "upsert", "", c.toJson().toString()))
        enqueue(Op("exam_config_types", "delete", "config_id=eq.${c.id}", null))
        if (c.types.isNotEmpty()) enqueue(Op("exam_config_types", "upsert", "", c.typesJson().toString()))
    }

    fun deleteConfig(id: String) {
        configs = configs.filter { it.id != id }
        exams = exams.map { if (it.configId == id) it.copy(configId = null) else it }
        saveCache()
        enqueue(Op("exam_configs", "delete", "id=eq.$id", null))
    }

    fun saveDeadline(d: Deadline) {
        deadlines = sortDeadlines(deadlines.filter { it.id != d.id } + d)
        saveCache()
        enqueue(Op("deadlines", "upsert", "", d.toJson().toString()))
    }

    fun deleteDeadline(id: String) {
        deadlines = deadlines.filter { it.id != id }
        saveCache()
        enqueue(Op("deadlines", "delete", "id=eq.$id", null))
    }

    /** True when the prayer named by a "yyyy-mm-dd:prayer" reference is ticked. */
    fun isPrayed(ref: String): Boolean {
        val i = ref.indexOf(':')
        if (i < 0) return false
        return prayerDays[ref.substring(0, i)]?.contains(ref.substring(i + 1)) == true
    }

    /** Ticks a prayer for a day, or takes the tick back. Applied on the device first, then queued like every other change. */
    fun togglePrayer(date: String, prayer: Prayer) {
        val s = Api.session ?: return
        val current = prayerDays[date].orEmpty()
        val had = prayer.id in current
        val next = if (had) current - prayer.id else current + prayer.id
        prayerDays = if (next.isEmpty()) prayerDays - date else prayerDays + (date to next)
        savePrayerCache()
        if (had) {
            enqueue(Op("prayer_log", "delete", "prayed_on=eq.$date&prayer=eq.${prayer.id}", null))
        } else {
            val row = JSONObject().put("user_id", s.userId).put("prayed_on", date).put("prayer", prayer.id)
            enqueue(Op("prayer_log", "upsert", "", row.toString()))
        }
    }

    private fun enqueue(op: Op) {
        outbox.add(op)
        saveOutbox()
        pending = outbox.size
        scope.launch {
            try {
                flush()
                offline = false
            } catch (e: HttpFail) {
                offline = e.code != 401
            } catch (e: Exception) {
                offline = true
            }
        }
    }

    /** Sends queued changes oldest first. A change the server rejects is dropped so it cannot block the rest. */
    private suspend fun flush() = flushLock.withLock {
        while (outbox.isNotEmpty()) {
            val op = outbox.first()
            try {
                if (op.kind == "upsert") {
                    Api.rest("POST", op.table, withoutDroppedColumns(op.table, op.body), "resolution=merge-duplicates,return=minimal")
                } else {
                    Api.rest("DELETE", "${op.table}?${op.filter}", null, "return=minimal")
                }
                outbox.removeAt(0)
            } catch (e: HttpFail) {
                if (e.code == 401 || e.code == 408 || e.code == 429 || e.code >= 500) throw e
                outbox.removeAt(0)
                toast.show("One change was rejected by the server and skipped")
            }
            saveOutbox()
            pending = outbox.size
        }
    }

    /**
     * The exams.rank and exams.participants columns were dropped. Changes queued by an older build may still carry
     * them, and the server would reject the whole row, so strip them before sending.
     */
    private fun withoutDroppedColumns(table: String, body: String?): String? {
        if (table != "exams" || body == null || (!body.contains("\"rank\"") && !body.contains("\"participants\""))) return body
        return runCatching {
            val t = body.trim()
            if (t.startsWith("[")) {
                val a = JSONArray(t)
                for (i in 0 until a.length()) a.optJSONObject(i)?.apply { remove("rank"); remove("participants") }
                a.toString()
            } else {
                JSONObject(t).apply { remove("rank"); remove("participants") }.toString()
            }
        }.getOrDefault(body)
    }

    // ------------------------------------------------------------------ device copy

    private fun file(n: String) = File(ctx.filesDir, "$n.json")

    private fun saveCache() {
        val ex = JSONArray().also { a -> exams.forEach { a.put(it.toJson()) } }.toString()
        val cf = JSONArray().also { a -> configs.forEach { a.put(it.toCacheJson()) } }.toString()
        val dl = JSONArray().also { a -> deadlines.forEach { a.put(it.toJson()) } }.toString()
        scope.launch(Dispatchers.IO) {
            runCatching {
                file("exams").writeText(ex)
                file("configs").writeText(cf)
                file("deadlines").writeText(dl)
            }
        }
    }

    private fun savePrayerCache() {
        val a = JSONArray()
        for ((d, set) in prayerDays) for (p in set) a.put(JSONObject().put("d", d).put("p", p))
        val text = a.toString()
        scope.launch(Dispatchers.IO) { runCatching { file("prayer_log").writeText(text) } }
    }

    private fun loadCache() {
        runCatching {
            if (file("prayer_log").exists()) {
                val days = HashMap<String, MutableSet<String>>()
                parse(file("prayer_log").readText()) { j -> j.getString("d") to j.getString("p") }
                    .forEach { (d, p) -> days.getOrPut(d) { HashSet() }.add(p) }
                prayerDays = days
                prayerLoaded = true
            }
        }
        runCatching {
            if (file("exams").exists()) exams = sortExams(parse(file("exams").readText()) { Exam.from(it) })
            if (file("configs").exists()) configs = parse(file("configs").readText()) { Config.from(it) }
            if (file("deadlines").exists()) {
                deadlines = sortDeadlines(parse(file("deadlines").readText()) { Deadline.from(it) })
            }
        }
    }

    private fun saveOutbox() {
        val a = JSONArray()
        for (o in outbox) {
            a.put(JSONObject().put("t", o.table).put("k", o.kind).put("f", o.filter).nul("b", o.body))
        }
        val text = a.toString()
        scope.launch(Dispatchers.IO) { runCatching { file("outbox").writeText(text) } }
    }

    private fun loadOutbox() {
        outbox.clear()
        runCatching {
            if (file("outbox").exists()) {
                parse(file("outbox").readText()) { j -> Op(j.getString("t"), j.getString("k"), j.optString("f", ""), j.s("b")) }
                    .forEach { outbox.add(it) }
            }
        }
        pending = outbox.size
    }

    // ------------------------------------------------------------------ updates

    fun dismissUpdate(build: Int) {
        updateDismissed = build
        settings.edit().putInt("update_dismissed", build).apply()
    }

    fun checkUpdate(silent: Boolean = false) {
        scope.launch {
            checkingUpdate = true
            try {
                val info = fetchUpdate()
                update = info
                // Asking by hand brings the popup back even if "Maybe later" was chosen before.
                if (!silent && info != null) dismissUpdate(0)
                if (!silent) toast.show(if (info != null) "Update available: build ${info.build}" else "You have the latest build")
            } catch (e: Exception) {
                if (!silent) toast.show("Could not check for updates")
            } finally {
                checkingUpdate = false
            }
        }
    }
}
