package dev.byteghst.tally

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

internal fun JSONObject.s(k: String): String? = if (!has(k) || isNull(k)) null else getString(k)
internal fun JSONObject.d(k: String): Double? = if (!has(k) || isNull(k)) null else getDouble(k)
internal fun JSONObject.i(k: String): Int? = if (!has(k) || isNull(k)) null else getDouble(k).toInt()
internal fun JSONObject.nul(k: String, v: Any?): JSONObject = put(k, v ?: JSONObject.NULL)

val EXAM_TYPES = listOf("daily", "weekly", "monthly")

fun cap(s: String): String = s.replaceFirstChar { it.uppercase() }

/** Whole numbers without a decimal point, everything else with at most two decimals. */
fun num(d: Double): String {
    val r = Math.floor(d * 100.0 + 0.5) / 100.0
    return if (r == Math.floor(r) && Math.abs(r) < 1e9) {
        r.toLong().toString()
    } else {
        String.format(Locale.US, "%.2f", r).trimEnd('0').trimEnd('.')
    }
}

fun parseNum(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

fun prettyDate(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)) }
        .getOrDefault(iso)

fun prettyTime(t: String): String =
    runCatching { LocalTime.parse(t).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)) }
        .getOrDefault(t.take(5))

// ---------------------------------------------------------------------------
// Scoring: identical to the web app. Every screen goes through score().
// ---------------------------------------------------------------------------

data class Score(
    val total: Double,
    val mcqScore: Double,
    val writtenScore: Double,
    val calculated: Double,
    val finalScore: Double,
    val manual: Boolean,
    val percentage: Double?,
    val accuracy: Double?,
    val attemptRate: Double?
)

private fun r2(n: Double): Double = Math.floor(n * 100.0 + 0.5) / 100.0

fun score(
    mcqCount: Int,
    mcqMarks: Double,
    writtenCount: Int,
    writtenMarks: Double,
    negative: Double,
    correct: Int?,
    wrong: Int?,
    written: Double?,
    manual: Double?
): Score {
    val c = (correct ?: 0).toDouble()
    val w = (wrong ?: 0).toDouble()
    val total = r2(mcqCount * mcqMarks + writtenCount * writtenMarks)
    val mcqScore = r2(c * mcqMarks - w * negative)
    val writtenScore = r2(written ?: 0.0)
    val calc = r2(mcqScore + writtenScore)
    val fin = manual ?: calc
    val pct = if (total > 0) r2((fin / total * 100.0).coerceIn(-100.0, 100.0)) else null
    val attempted = c + w
    val acc = if (attempted > 0) r2(c / attempted * 100.0) else null
    val rate = if (mcqCount > 0) r2(attempted / mcqCount * 100.0) else null
    return Score(total, mcqScore, writtenScore, calc, fin, manual != null, pct, acc, rate)
}

// ---------------------------------------------------------------------------
// Exams
// ---------------------------------------------------------------------------

data class Exam(
    val id: String,
    val name: String,
    val type: String,
    val date: String,
    val startTime: String?,
    val endTime: String?,
    val status: String,
    val mcqCount: Int,
    val mcqMarks: Double,
    val writtenCount: Int,
    val writtenMarks: Double,
    val negative: Double,
    val mcqCorrect: Int?,
    val mcqWrong: Int?,
    val mcqUnanswered: Int?,
    val writtenObtained: Double?,
    val manualScore: Double?,
    val rank: Int?,
    val participants: Int?,
    val notes: String?,
    val configId: String?
) {
    fun score(): Score = score(
        mcqCount, mcqMarks, writtenCount, writtenMarks, negative,
        mcqCorrect, mcqWrong, writtenObtained, manualScore
    )

    fun hasResult(): Boolean = mcqCorrect != null || writtenObtained != null || manualScore != null

    fun startAt(): LocalDateTime? = runCatching {
        LocalDateTime.of(LocalDate.parse(date), startTime?.let { LocalTime.parse(it) } ?: LocalTime.MIDNIGHT)
    }.getOrNull()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("type", type).put("date", date)
        .nul("start_time", startTime).nul("end_time", endTime)
        .put("status", status)
        .put("mcq_count", mcqCount).put("mcq_marks_each", mcqMarks)
        .put("written_count", writtenCount).put("written_marks_each", writtenMarks)
        .put("negative_mark_per_wrong", negative)
        .nul("mcq_correct", mcqCorrect).nul("mcq_wrong", mcqWrong).nul("mcq_unanswered", mcqUnanswered)
        .nul("written_marks_obtained", writtenObtained).nul("manual_score_override", manualScore)
        .nul("rank", rank).nul("participants", participants)
        .nul("notes", notes).nul("config_id", configId)

    companion object {
        fun from(j: JSONObject) = Exam(
            id = j.getString("id"),
            name = j.optString("name", ""),
            type = j.optString("type", "daily"),
            date = j.optString("date", ""),
            startTime = j.s("start_time"),
            endTime = j.s("end_time"),
            status = j.optString("status", "upcoming"),
            mcqCount = j.i("mcq_count") ?: 0,
            mcqMarks = j.d("mcq_marks_each") ?: 0.0,
            writtenCount = j.i("written_count") ?: 0,
            writtenMarks = j.d("written_marks_each") ?: 0.0,
            negative = j.d("negative_mark_per_wrong") ?: 0.0,
            mcqCorrect = j.i("mcq_correct"),
            mcqWrong = j.i("mcq_wrong"),
            mcqUnanswered = j.i("mcq_unanswered"),
            writtenObtained = j.d("written_marks_obtained"),
            manualScore = j.d("manual_score_override"),
            rank = j.i("rank"),
            participants = j.i("participants"),
            notes = j.s("notes"),
            configId = j.s("config_id")
        )
    }
}

// ---------------------------------------------------------------------------
// Exam configs (scoring templates)
// ---------------------------------------------------------------------------

data class ConfigType(
    val type: String,
    val mcqCount: Int,
    val mcqMarks: Double,
    val writtenCount: Int,
    val writtenMarks: Double
)

data class Config(val id: String, val name: String, val negative: Double, val types: List<ConfigType>) {
    fun forType(t: String): ConfigType? = types.firstOrNull { it.type == t }

    /** The row for the exam_configs table only. */
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("negative_mark_per_wrong", negative)

    fun typesJson(): JSONArray {
        val a = JSONArray()
        for (t in types) {
            a.put(
                JSONObject().put("id", newId()).put("config_id", id).put("type", t.type)
                    .put("mcq_count", t.mcqCount).put("mcq_marks_each", t.mcqMarks)
                    .put("written_count", t.writtenCount).put("written_marks_each", t.writtenMarks)
            )
        }
        return a
    }

    /** Same shape the server returns, so one parser serves both the network and the cache. */
    fun toCacheJson(): JSONObject = toJson().put("exam_config_types", typesJson())

    companion object {
        fun from(j: JSONObject): Config {
            val arr = j.optJSONArray("exam_config_types") ?: JSONArray()
            val types = (0 until arr.length()).map { k ->
                val t = arr.getJSONObject(k)
                ConfigType(
                    t.optString("type", "daily"),
                    t.i("mcq_count") ?: 0, t.d("mcq_marks_each") ?: 0.0,
                    t.i("written_count") ?: 0, t.d("written_marks_each") ?: 0.0
                )
            }
            return Config(j.getString("id"), j.optString("name", ""), j.d("negative_mark_per_wrong") ?: 0.0, types)
        }
    }
}

// ---------------------------------------------------------------------------
// Deadlines
// ---------------------------------------------------------------------------

data class Deadline(
    val id: String,
    val title: String,
    val dueDate: String,
    val dueTime: String?,
    val priority: String,
    val category: String?,
    val notes: String?,
    val done: Boolean
) {
    fun dueAt(): LocalDateTime? = runCatching {
        LocalDateTime.of(LocalDate.parse(dueDate), dueTime?.let { LocalTime.parse(it) } ?: LocalTime.of(23, 59))
    }.getOrNull()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("due_date", dueDate)
        .nul("due_time", dueTime).put("priority", priority)
        .nul("category", category).nul("notes", notes)
        .put("status", if (done) "done" else "open")

    companion object {
        fun from(j: JSONObject) = Deadline(
            id = j.getString("id"),
            title = j.optString("title", ""),
            dueDate = j.optString("due_date", ""),
            dueTime = j.s("due_time"),
            priority = j.optString("priority", "medium"),
            category = j.s("category"),
            notes = j.s("notes"),
            done = j.optString("status", "open") == "done"
        )
    }
}

// ---------------------------------------------------------------------------
// Deadline helpers shared by Home, the Deadlines screen and the Calendar
// ---------------------------------------------------------------------------

enum class DueBucket(val label: String) {
    Overdue("Overdue"), Today("Today"), Tomorrow("Tomorrow"), Week("This week"), Later("Later"), Done("Done")
}

fun Deadline.dueDay(): LocalDate? = runCatching { LocalDate.parse(dueDate) }.getOrNull()

/** Open and past its due moment. A deadline without a time is due at 23:59 (see [Deadline.dueAt]). */
fun Deadline.isOverdue(now: LocalDateTime): Boolean = !done && (dueAt()?.isBefore(now) ?: false)

fun Deadline.bucket(now: LocalDateTime): DueBucket {
    if (done) return DueBucket.Done
    val day = dueDay() ?: return DueBucket.Later
    if (isOverdue(now)) return DueBucket.Overdue
    val days = ChronoUnit.DAYS.between(now.toLocalDate(), day)
    return when {
        days <= 0L -> DueBucket.Today
        days == 1L -> DueBucket.Tomorrow
        days <= 7L -> DueBucket.Week
        else -> DueBucket.Later
    }
}

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

fun shortDate(d: LocalDate): String = d.format(SHORT_DATE)

/** "Today, 9:00 PM", "in 3 days . Mon, 14 Dec", "2 days overdue". */
fun Deadline.dueText(now: LocalDateTime): String {
    val day = dueDay() ?: return prettyDate(dueDate)
    val time = dueTime?.let { prettyTime(it) }
    val days = ChronoUnit.DAYS.between(now.toLocalDate(), day)
    if (done) return "Due " + shortDate(day) + (time?.let { ", $it" } ?: "")
    if (isOverdue(now)) {
        if (days < 0L) {
            val n = -days
            return if (n == 1L) "1 day overdue" else "$n days overdue"
        }
        val at = dueAt() ?: return "Overdue"
        val mins = maxOf(ChronoUnit.MINUTES.between(at, now), 1L)
        return if (mins < 60L) "Overdue by $mins min" else "Overdue by ${mins / 60}h"
    }
    return when {
        days <= 0L -> "Today" + (time?.let { ", $it" } ?: "")
        days == 1L -> "Tomorrow" + (time?.let { ", $it" } ?: "")
        days <= 14L -> "in $days days \u00B7 " + shortDate(day) + (time?.let { ", $it" } ?: "")
        days <= 60L -> "in ${days / 7} weeks \u00B7 " + shortDate(day)
        else -> prettyDate(dueDate)
    }
}

fun prioRank(p: String): Int = when (p) {
    "high" -> 0
    "medium" -> 1
    else -> 2
}

// ---------------------------------------------------------------------------
// Countdown + greeting
// ---------------------------------------------------------------------------

fun countdownText(ms: Long, zero: String = "Started"): String {
    if (ms <= 0) return zero
    val s = ms / 1000
    val d = s / 86400
    val h = (s % 86400) / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return when {
        d > 0 -> "${d}d ${h}h ${m}m"
        h > 0 -> "${h}h ${m}m ${sec}s"
        else -> "${m}m ${sec}s"
    }
}

fun greeting(): String {
    val h = LocalTime.now().hour
    return when {
        h < 5 -> "Late night"
        h < 12 -> "Good morning"
        h < 17 -> "Good afternoon"
        h < 21 -> "Good evening"
        else -> "Good night"
    }
}
