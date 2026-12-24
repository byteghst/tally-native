package dev.byteghst.tally

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

class Quote(val id: String, val text: String, val author: String, val source: String, val date: LocalDate)

/** Sent daily quotes, newest first, cached on the device so the page works offline. */
object Quotes {
    var list by mutableStateOf<List<Quote>>(emptyList())
        private set
    var style by mutableStateOf(0) // 0 Ink, 1 Paper, 2 Orange
        private set
    var seenId by mutableStateOf("")
        private set
    /** Set by a tapped notification; "" means the latest quote. */
    var openRequest by mutableStateOf<String?>(null)
    /** Bounds of the Home card, used once by the unfold animation. */
    var origin: Rect? = null

    private lateinit var prefs: SharedPreferences
    private lateinit var cache: File

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("tally_quotes", Context.MODE_PRIVATE)
        cache = File(ctx.filesDir, "quotes.json")
        style = prefs.getInt("style", 0).coerceIn(0, 2)
        seenId = prefs.getString("seen", "") ?: ""
        runCatching { if (cache.exists()) list = parse(cache.readText()) }
    }

    /** Best effort: on any failure the cached list stays. */
    suspend fun refresh() {
        runCatching {
            // The status filter matters: an admin account can also read scheduled rows.
            val text = Api.rest(
                "GET",
                "daily_quotes?select=id,quote,author,source,scheduled_at,sent_at&status=eq.sent&order=sent_at.desc.nullslast&limit=1000"
            )
            list = parse(text)
            withContext(Dispatchers.IO) { cache.writeText(text) }
        }
    }

    private fun parse(text: String): List<Quote> {
        val a = JSONArray(text)
        return (0 until a.length()).map { i ->
            val j = a.getJSONObject(i)
            val at = if (j.isNull("sent_at")) j.getString("scheduled_at") else j.getString("sent_at")
            Quote(
                j.getString("id"), j.getString("quote"), j.getString("author"), j.getString("source"),
                OffsetDateTime.parse(at).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
            )
        }
    }

    fun applyStyle(v: Int) {
        style = v
        prefs.edit().putInt("style", v).apply()
    }

    fun markSeen(id: String) {
        seenId = id
        prefs.edit().putString("seen", id).apply()
    }

    fun handleIntent(i: Intent?) {
        if (i?.getStringExtra("type") != "quote") return
        openRequest = i.getStringExtra("quoteId").orEmpty()
        i.removeExtra("type")
    }
}
