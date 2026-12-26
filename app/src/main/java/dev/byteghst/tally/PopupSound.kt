package dev.byteghst.tally

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ---------------------------------------------------------------------------
// The alarm that rings with the prayer popup. The app ships no sounds: the user adds their own audio files in
// Settings. Until then popups use the usual notification sound. Plays on the alarm stream.
// ---------------------------------------------------------------------------

object PopupSound {
    const val NONE = "none"
    private const val FILE = "file:"
    private const val MAX_BYTES = 15L * 1024 * 1024

    data class Option(val id: String, val name: String, val detail: String)

    private lateinit var p: SharedPreferences
    private lateinit var app: Context

    var selected by mutableStateOf(NONE)
        private set

    /** How long the alarm repeats, in seconds. 0 plays it once. */
    var seconds by mutableStateOf(30)
        private set

    /** File names of the sounds the user added. */
    var custom by mutableStateOf(listOf<String>())
        private set

    /** The id that is sounding now, or null. */
    var playing by mutableStateOf<String?>(null)
        private set

    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private val main = Handler(Looper.getMainLooper())
    private val stopper = Runnable { stop() }
    private var lastRef = ""
    private var lastAt = 0L

    fun init(ctx: Context) {
        app = ctx.applicationContext
        p = app.getSharedPreferences("tally_sound", Context.MODE_PRIVATE)
        seconds = p.getInt("seconds", 30)
        refresh()
        val saved = p.getString("selected", null)
        selected = if (options().any { it.id == saved }) saved!! else fallback()
        // Tones written by older builds are no longer used.
        File(app.filesDir, "tones").deleteRecursively()
    }

    private fun dir(): File = File(app.filesDir, "sounds").apply { mkdirs() }

    private fun refresh() {
        custom = dir().list()?.filter { !it.startsWith(".") }?.sorted().orEmpty()
    }

    private fun fallback(): String = custom.firstOrNull()?.let { FILE + it } ?: NONE

    fun options(): List<Option> =
        custom.map { Option(FILE + it, it.substringBeforeLast('.'), "Added by you") } +
            Option(NONE, "No alarm", "Only the usual notification sound")

    fun isCustom(id: String) = id.startsWith(FILE)

    fun selectedName(): String = options().firstOrNull { it.id == selected }?.name ?: "No alarm"

    fun select(id: String) {
        selected = id
        p.edit().putString("selected", id).apply()
    }

    fun updateSeconds(value: Int) {
        seconds = value
        p.edit().putInt("seconds", value).apply()
    }

    fun delete(id: String) {
        if (!isCustom(id)) return
        if (playing == id) stop()
        File(dir(), id.removePrefix(FILE)).delete()
        refresh()
        if (selected == id) select(fallback())
    }

    /** Copies a picked audio file into the app and selects it. Returns a message when it cannot be used. */
    suspend fun add(uri: Uri): String? {
        val result = withContext(Dispatchers.IO) { copy(uri) }
        refresh()
        val name = result.first ?: return result.second
        select(FILE + name)
        return null
    }

    /** (stored file name, null) on success, or (null, reason). */
    private fun copy(uri: Uri): Pair<String?, String?> {
        val temp = File(dir(), ".incoming")
        return try {
            val shown = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "My sound"
            var total = 0L
            app.contentResolver.openInputStream(uri)!!.use { input ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (total <= MAX_BYTES) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        total += n
                    }
                }
            }
            if (total > MAX_BYTES) return null to "That file is over 15 MB. Pick a shorter one."
            // Only keep files the phone can really play.
            val probe = MediaPlayer()
            try {
                probe.setDataSource(temp.absolutePath)
                probe.prepare()
            } finally {
                probe.release()
            }
            val clean = shown.replace(Regex("[^\\p{L}\\p{M}\\p{N} ._()-]"), "_").trimStart('.').takeLast(60).ifBlank { "My sound" }
            var name = clean
            var i = 2
            while (File(dir(), name).exists()) name = "${i++} $clean"
            if (temp.renameTo(File(dir(), name))) name to null else null to "Could not save that file."
        } catch (e: Exception) {
            null to "This phone cannot play that file."
        } finally {
            temp.delete()
        }
    }

    /** Rings for a popup. The same popup delivered twice within a few seconds rings once. */
    fun ring(ref: String) {
        val now = System.currentTimeMillis()
        if (ref == lastRef && now - lastAt < 5_000L) return
        lastRef = ref
        lastAt = now
        play(selected, seconds)
    }

    /** Plays [id], one of the user's own sounds. */
    fun play(id: String, repeatSeconds: Int = 0) {
        stop()
        if (!isCustom(id)) return
        // Never ring into a phone call.
        if (app.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
        start(id, repeatSeconds)
    }

    private fun source(id: String): Uri = Uri.fromFile(File(dir(), id.removePrefix(FILE)))

    private fun start(id: String, repeatSeconds: Int): Boolean {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(app, source(id))
            mp.isLooping = repeatSeconds > 0
            mp.setOnCompletionListener { stop() }
            mp.prepare()
            // Music or video pauses while the alarm sounds and resumes afterwards.
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build()
            app.getSystemService(AudioManager::class.java).requestAudioFocus(request)
            focus = request
            mp.start()
        } catch (e: Exception) {
            mp.release()
            return false
        }
        player = mp
        playing = id
        if (repeatSeconds > 0) main.postDelayed(stopper, repeatSeconds * 1000L)
        return true
    }

    fun stop() {
        main.removeCallbacks(stopper)
        player?.let { mp -> runCatching { mp.release() } }
        player = null
        focus?.let { app.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
        playing = null
    }
}
