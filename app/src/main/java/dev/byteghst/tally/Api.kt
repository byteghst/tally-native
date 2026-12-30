package dev.byteghst.tally

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64

// Tally Native uses the existing Supabase project. The publishable key is public by design;
// all account data remains protected by Supabase Auth and database Row Level Security.
const val SUPABASE_URL = "https://czcjtylbazknesypsjhy.supabase.co"
const val SUPABASE_KEY = "sb_publishable_Lz8252gxKlBhlNUN8Hix_w_ETgqhSk9"
private const val AUTH_REDIRECT = "dev.byteghst.tally://auth"
private const val RESET_REDIRECT = "dev.byteghst.tally://reset"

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

    private fun raw(method: String, path: String, body: String?, extra: Map<String, String>, bearer: String?): Pair<Int, String> {
        val c = URL(SUPABASE_URL + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 25000
            c.setRequestProperty("apikey", SUPABASE_KEY)
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
            c.setRequestProperty("Content-Type", "application/json")
            extra.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return code to text
        } finally { c.disconnect() }
    }

    private fun save(j: JSONObject) {
        val u = j.getJSONObject("user")
        val s = Session(j.getString("access_token"), j.getString("refresh_token"),
            System.currentTimeMillis() / 1000 + j.optLong("expires_in", 3600L),
            u.getString("id"), u.optString("email", ""))
        session = s
        prefs.edit().putString("access", s.access).putString("refresh", s.refresh)
            .putLong("exp", s.expiresAt).putString("uid", s.userId).putString("email", s.email).apply()
    }

    private fun clear() { session = null; prefs.edit().clear().apply() }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun createVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return b64(bytes)
    }

    private fun challenge(verifier: String): String =
        b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun storeVerifier(verifier: String) {
        prefs.edit().putString("pkce_verifier", verifier).apply()
    }

    suspend fun signIn(email: String, password: String) = withContext(Dispatchers.IO) {
        val (c, t) = raw("POST", "/auth/v1/token?grant_type=password",
            JSONObject().put("email", email).put("password", password).toString(), emptyMap(), null)
        if (c !in 200..299) throw HttpFail(c, t)
        save(JSONObject(t))
    }

    /** Returns false when email confirmation is required before the first sign-in. */
    suspend fun signUp(email: String, password: String): Boolean = withContext(Dispatchers.IO) {
        val (c, t) = raw("POST", "/auth/v1/signup",
            JSONObject().put("email", email).put("password", password).toString(), emptyMap(), null)
        if (c !in 200..299) throw HttpFail(c, t)
        val j = JSONObject(t)
        if (j.has("access_token") && j.has("user")) { save(j); true } else false
    }

    /** Starts Supabase-hosted Google OAuth in the browser using PKCE. */
    suspend fun signInWithGoogle(context: Context) = withContext(Dispatchers.IO) {
        val verifier = createVerifier()
        storeVerifier(verifier)
        val url = "$SUPABASE_URL/auth/v1/authorize?provider=google" +
            "&redirect_to=${enc(AUTH_REDIRECT)}&code_challenge=${enc(challenge(verifier))}&code_challenge_method=s256"
        withContext(Dispatchers.Main) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Sends a one-time password recovery link, bound to this app through PKCE. */
    suspend fun sendPasswordReset(email: String) = withContext(Dispatchers.IO) {
        val verifier = createVerifier()
        storeVerifier(verifier)
        val body = JSONObject().put("email", email)
            .put("code_challenge", challenge(verifier)).put("code_challenge_method", "s256").toString()
        val (c, t) = raw("POST", "/auth/v1/recover?redirect_to=${enc(RESET_REDIRECT)}", body, emptyMap(), null)
        if (c !in 200..299) throw HttpFail(c, t)
    }

    /** Exchanges the one-time callback code for a Supabase session. */
    suspend fun handleAuthCallback(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (uri.scheme != "dev.byteghst.tally" || uri.host !in listOf("auth", "reset")) return@withContext false
        val error = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
        if (error != null) throw IOException(error.replace('+', ' '))
        val code = uri.getQueryParameter("code") ?: throw IOException("The sign-in link is invalid or has expired.")
        val verifier = prefs.getString("pkce_verifier", null)
            ?: throw IOException("This link was opened on a different device. Request a new link on this phone.")
        val body = JSONObject().put("auth_code", code).put("code_verifier", verifier).toString()
        val (c, t) = raw("POST", "/auth/v1/token?grant_type=pkce", body, emptyMap(), null)
        if (c !in 200..299) throw HttpFail(c, t)
        save(JSONObject(t))
        prefs.edit().remove("pkce_verifier").apply()
        uri.host == "reset"
    }

    suspend fun updatePassword(password: String) = withContext(Dispatchers.IO) {
        val s = session ?: throw IOException("Your reset session has expired. Request another password-reset email.")
        val (c, t) = raw("PUT", "/auth/v1/user", JSONObject().put("password", password).toString(), emptyMap(), s.access)
        if (c !in 200..299) throw HttpFail(c, t)
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val s = session
        if (s != null) runCatching { raw("POST", "/auth/v1/logout", null, emptyMap(), s.access) }
        clear()
    }

    @Synchronized private fun refreshBlocking(): Boolean {
        val s = session ?: return false
        val (c, t) = raw("POST", "/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", s.refresh).toString(), emptyMap(), null)
        return when {
            c in 200..299 -> { save(JSONObject(t)); true }
            c in 400..499 -> { clear(); false }
            else -> throw HttpFail(c, t)
        }
    }

    suspend fun rest(method: String, path: String, body: String? = null, prefer: String? = null): String =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis() / 1000
            val cur = session ?: throw HttpFail(401, "not signed in")
            if (cur.expiresAt - now < 90) refreshBlocking()
            var s = session ?: throw HttpFail(401, "session expired")
            val extra = if (prefer != null) mapOf("Prefer" to prefer) else emptyMap()
            var r = raw(method, "/rest/v1/$path", body, extra, s.access)
            if (r.first == 401 && refreshBlocking()) {
                s = session ?: throw HttpFail(401, "session expired")
                r = raw(method, "/rest/v1/$path", body, extra, s.access)
            }
            if (r.first !in 200..299) throw HttpFail(r.first, r.second)
            r.second
        }

    suspend fun latestTag(): String = withContext(Dispatchers.IO) {
        val c = URL("https://github.com/byteghst/tally-native/releases/latest").openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false; c.requestMethod = "HEAD"; c.connectTimeout = 10000; c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "Tally-Android")
            val loc = c.getHeaderField("Location")
            if (c.responseCode !in 300..399 || loc == null) throw HttpFail(c.responseCode, "")
            loc.substringAfter("/tag/", "").ifEmpty { throw HttpFail(c.responseCode, "no tag") }
        } finally { c.disconnect() }
    }

    suspend fun latestRelease(): String = withContext(Dispatchers.IO) {
        val c = URL("https://api.github.com/repos/byteghst/tally-native/releases/latest").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10000; c.readTimeout = 15000
            c.setRequestProperty("Accept", "application/vnd.github+json"); c.setRequestProperty("User-Agent", "Tally-Android")
            if (c.responseCode !in 200..299) throw HttpFail(c.responseCode, "")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
