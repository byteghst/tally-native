package dev.byteghst.tally

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// Tally Native has its own Supabase project (the web app keeps using the old one).
// The publishable key is public by design; data access is enforced by Row Level Security.
const val SUPABASE_URL = "https://czcjtylbazknesypsjhy.supabase.co"
const val SUPABASE_KEY = "sb_publishable_Lz8252gxKlBhlNUN8Hix_w_ETgqhSk9"

class HttpFail(val code: Int, val body: String) : IOException("HTTP $code: $body")

class Session(
    val access: String,
    val refresh: String,
    val expiresAt: Long,
    val userId: String,
    val email: String
)

object Api {
    var session: Session? = null
        private set
    private lateinit var prefs: SharedPreferences

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("tally_session", Context.MODE_PRIVATE)
        val a = prefs.getString("access", null)
        val r = prefs.getString("refresh", null)
        val u = prefs.getString("uid", null)
        if (a != null && r != null && u != null) {
            session = Session(a, r, prefs.getLong("exp", 0L), u, prefs.getString("email", "") ?: "")
        }
    }

    private fun raw(
        method: String,
        path: String,
        body: String?,
        extra: Map<String, String>,
        bearer: String?
    ): Pair<Int, String> {
        val c = URL(SUPABASE_URL + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 25000
            c.setRequestProperty("apikey", SUPABASE_KEY)
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
            c.setRequestProperty("Content-Type", "application/json")
            for ((k, v) in extra) c.setRequestProperty(k, v)
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return code to text
        } finally {
            c.disconnect()
        }
    }

    private fun save(j: JSONObject) {
        val u = j.getJSONObject("user")
        val s = Session(
            j.getString("access_token"),
            j.getString("refresh_token"),
            System.currentTimeMillis() / 1000 + j.optLong("expires_in", 3600L),
            u.getString("id"),
            u.optString("email", "")
        )
        session = s
        prefs.edit()
            .putString("access", s.access).putString("refresh", s.refresh)
            .putLong("exp", s.expiresAt).putString("uid", s.userId).putString("email", s.email)
            .apply()
    }

    private fun clear() {
        session = null
        prefs.edit().clear().apply()
    }

    suspend fun signIn(email: String, password: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val (c, t) = raw("POST", "/auth/v1/token?grant_type=password", body, emptyMap(), null)
        if (c !in 200..299) throw HttpFail(c, t)
        save(JSONObject(t))
    }

    /** Returns true when a session was created, false when the email must be confirmed first. */
    suspend fun signUp(email: String, password: String): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val (c, t) = raw("POST", "/auth/v1/signup", body, emptyMap(), null)
        if (c !in 200..299) throw HttpFail(c, t)
        val j = JSONObject(t)
        if (j.has("access_token") && j.has("user")) {
            save(j)
            true
        } else {
            false
        }
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val s = session
        if (s != null) {
            runCatching { raw("POST", "/auth/v1/logout", null, emptyMap(), s.access) }
        }
        clear()
    }

    /** Rotating refresh tokens are single use, so refreshes must never run concurrently. */
    @Synchronized
    private fun refreshBlocking(): Boolean {
        val s = session ?: return false
        val body = JSONObject().put("refresh_token", s.refresh).toString()
        val (c, t) = raw("POST", "/auth/v1/token?grant_type=refresh_token", body, emptyMap(), null)
        return when {
            c in 200..299 -> {
                save(JSONObject(t))
                true
            }
            c in 400..499 -> {
                clear()
                false
            }
            else -> throw HttpFail(c, t)
        }
    }

    suspend fun rest(
        method: String,
        path: String,
        body: String? = null,
        prefer: String? = null
    ): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis() / 1000
        val cur = session ?: throw HttpFail(401, "not signed in")
        if (cur.expiresAt - now < 90) refreshBlocking()
        val extra = if (prefer != null) mapOf("Prefer" to prefer) else emptyMap()
        var s = session ?: throw HttpFail(401, "session expired")
        var r = raw(method, "/rest/v1/$path", body, extra, s.access)
        if (r.first == 401 && refreshBlocking()) {
            s = session ?: throw HttpFail(401, "session expired")
            r = raw(method, "/rest/v1/$path", body, extra, s.access)
        }
        if (r.first !in 200..299) throw HttpFail(r.first, r.second)
        r.second
    }

    /** Build tag of the newest release (e.g. "build-12"), read from the releases/latest redirect.
     *  Not subject to the GitHub API rate limit, which mobile networks hit easily. */
    suspend fun latestTag(): String = withContext(Dispatchers.IO) {
        val c = URL("https://github.com/byteghst/tally-native/releases/latest")
            .openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.requestMethod = "HEAD"
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "Tally-Android")
            val loc = c.getHeaderField("Location")
            if (c.responseCode !in 300..399 || loc == null) throw HttpFail(c.responseCode, "")
            loc.substringAfter("/tag/", "").ifEmpty { throw HttpFail(c.responseCode, "no tag") }
        } finally {
            c.disconnect()
        }
    }

    suspend fun latestRelease(): String = withContext(Dispatchers.IO) {
        val c = URL("https://api.github.com/repos/byteghst/tally-native/releases/latest")
            .openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "Tally-Android")
            if (c.responseCode !in 200..299) throw HttpFail(c.responseCode, "")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
