package dev.byteghst.tally

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------
// The alarm that rings with the prayer popup. The built-in tones are synthesised on the phone (no audio files in
// the repo); the user can also use the phone's alarm tone or add their own audio files. Plays on the alarm stream.
// ---------------------------------------------------------------------------

object PopupSound {
    const val DEFAULT = "tone:noor"
    const val PHONE = "phone"
    const val NONE = "none"
    private const val FILE = "file:"
    private const val MAX_BYTES = 15L * 1024 * 1024

    data class Option(val id: String, val name: String, val detail: String)

    private lateinit var p: SharedPreferences
    private lateinit var app: Context

    var selected by mutableStateOf(DEFAULT)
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

    private val builtIn = listOf(
        Option(DEFAULT, "Noor", "Warm bell chime (default)"),
        Option("tone:dawn", "Dawn", "Slow, soft rising notes"),
        Option("tone:drop", "Droplets", "Light and short"),
        Option(PHONE, "Phone alarm", "The alarm tone set on this phone")
    )

    fun init(ctx: Context) {
        app = ctx.applicationContext
        p = app.getSharedPreferences("tally_sound", Context.MODE_PRIVATE)
        seconds = p.getInt("seconds", 30)
        refresh()
        val saved = p.getString("selected", DEFAULT) ?: DEFAULT
        selected = if (options().any { it.id == saved }) saved else DEFAULT
    }

    private fun dir(): File = File(app.filesDir, "sounds").apply { mkdirs() }

    private fun refresh() {
        custom = dir().list()?.filter { !it.startsWith(".") }?.sorted().orEmpty()
    }

    fun options(): List<Option> =
        builtIn + custom.map { Option(FILE + it, it.substringBeforeLast('.'), "Added by you") } +
            Option(NONE, "No alarm", "Only the usual notification sound")

    fun isCustom(id: String) = id.startsWith(FILE)

    fun selectedName(): String = options().firstOrNull { it.id == selected }?.name ?: "Noor"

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
        if (selected == id) select(DEFAULT)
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

    /** Plays [id], falling back to the default tone when it cannot be opened. */
    fun play(id: String, repeatSeconds: Int = 0) {
        stop()
        if (id == NONE) return
        // Never ring into a phone call.
        if (app.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
        if (!start(id, repeatSeconds) && id != DEFAULT) start(DEFAULT, repeatSeconds)
    }

    private fun source(id: String): Uri = when {
        id == PHONE -> RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM)
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        isCustom(id) -> Uri.fromFile(File(dir(), id.removePrefix(FILE)))
        else -> Uri.fromFile(Tones.file(app, id.removePrefix("tone:")))
    }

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

/** Small synthesiser for the built-in tones: bell-like notes written once to a WAV file. */
private object Tones {
    private const val RATE = 44100

    private class Note(val freq: Double, val at: Double, val decay: Double, val attack: Double)

    fun file(ctx: Context, name: String): File {
        val out = File(File(ctx.filesDir, "tones").apply { mkdirs() }, "$name-1.wav")
        if (out.length() > 44) return out
        val (notes, length) = when (name) {
            "dawn" -> listOf(
                Note(392.00, 0.0, 1.6, 0.18), Note(493.88, 0.7, 1.6, 0.18), Note(587.33, 1.4, 1.7, 0.18), Note(783.99, 2.1, 2.0, 0.18)
            ) to 6.0
            "drop" -> listOf(
                Note(1318.51, 0.0, 0.22, 0.004), Note(1975.53, 0.16, 0.30, 0.004), Note(1318.51, 0.9, 0.22, 0.004), Note(1975.53, 1.06, 0.45, 0.004)
            ) to 2.8
            else -> listOf(
                Note(587.33, 0.0, 1.1, 0.008), Note(739.99, 0.28, 1.1, 0.008), Note(880.00, 0.56, 1.2, 0.008), Note(1174.66, 0.84, 1.5, 0.008)
            ) to 4.8
        }
        val mix = DoubleArray((RATE * length).toInt())
        // Partials (frequency multiple, loudness, how fast it fades compared with the fundamental).
        val partials = listOf(Triple(1.0, 1.0, 1.0), Triple(2.0, 0.35, 0.6), Triple(3.01, 0.15, 0.4), Triple(4.2, 0.07, 0.25))
        for (n in notes) {
            val first = (n.at * RATE).toInt()
            for (i in first until mix.size) {
                val t = (i - first).toDouble() / RATE
                val rise = min(1.0, t / n.attack)
                var v = 0.0
                for ((mult, gain, life) in partials) v += gain * sin(2 * PI * n.freq * mult * t) * exp(-t / (n.decay * life))
                mix[i] += v * rise
            }
        }
        var peak = 0.0
        for (v in mix) if (abs(v) > peak) peak = abs(v)
        val fade = RATE / 4
        val data = ByteBuffer.allocate(44 + mix.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + mix.size * 2).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(mix.size * 2)
        for (i in mix.indices) {
            val tail = min(1.0, (mix.size - i).toDouble() / fade)
            data.putShort((mix[i] / peak * 0.85 * tail * Short.MAX_VALUE).toInt().toShort())
        }
        val temp = File(out.path + ".tmp")
        temp.writeBytes(data.array())
        temp.renameTo(out)
        return out
    }
}
