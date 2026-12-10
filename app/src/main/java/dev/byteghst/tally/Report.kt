package dev.byteghst.tally

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Which analysis a monthly report belongs to. [Full] is every analysis in one PDF. */
enum class ReportKind(val label: String, val tag: String) {
    Exams("Exam analysis", "Exams"),
    Prayers("Prayer analysis", "Prayer"),
    Full("Full monthly report", "Monthly")
}

/** A snapshot of the data a report needs, taken on the main thread so PDF drawing can run in the background. */
class ReportInput(
    val exams: List<Exam>,
    val prayerDays: Map<String, Set<String>>,
    val today: LocalDate
)

object Report {
    fun input(): ReportInput = ReportInput(Store.exams.toList(), Store.prayerDays.toMap(), PrayerCalc.today())

    /** The last 12 months, newest first. */
    fun months(inp: ReportInput): List<YearMonth> {
        val now = YearMonth.from(inp.today)
        return (0 until 12).map { now.minusMonths(it.toLong()) }
    }

    fun hasExamData(inp: ReportInput, ym: YearMonth): Boolean =
        inp.exams.any { it.hasResult() && it.date.startsWith(ym.toString()) && it.score().percentage != null }

    /** First and last day of [ym] that the prayer log can speak for (the app keeps 60 days; today is still running). */
    fun prayerRange(inp: ReportInput, ym: YearMonth): Pair<LocalDate, LocalDate>? {
        val first = maxOf(ym.atDay(1), inp.today.minusDays((PRAYER_HISTORY_DAYS - 1).toLong()))
        val last = minOf(ym.atEndOfMonth(), inp.today.minusDays(1))
        return if (last.isBefore(first)) null else first to last
    }

    fun hasPrayerData(inp: ReportInput, ym: YearMonth): Boolean {
        val r = prayerRange(inp, ym) ?: return false
        return inp.prayerDays.entries.any { (k, v) ->
            val d = runCatching { LocalDate.parse(k) }.getOrNull()
            d != null && v.isNotEmpty() && !d.isBefore(r.first) && !d.isAfter(r.second)
        }
    }

    fun available(inp: ReportInput, kind: ReportKind, ym: YearMonth): Boolean = when (kind) {
        ReportKind.Exams -> hasExamData(inp, ym)
        ReportKind.Prayers -> hasPrayerData(inp, ym)
        ReportKind.Full -> hasExamData(inp, ym) || hasPrayerData(inp, ym)
    }

    /** Draws the PDF and saves it to Downloads/Tally. Blocking: call from a background dispatcher. */
    fun build(ctx: Context, inp: ReportInput, kind: ReportKind, ym: YearMonth, bw: Boolean): Uri? {
        RptFonts.load(ctx)
        val pen = Pen(bw, kind.label, monthLabel(ym))
        try {
            pen.newPage()
            pen.titleBlock(kind.label, monthLabel(ym))
            when (kind) {
                ReportKind.Exams -> examSection(pen, inp, ym)
                ReportKind.Prayers -> prayerSection(pen, inp, ym)
                ReportKind.Full -> {
                    glance(pen, inp, ym)
                    examSection(pen, inp, ym)
                    prayerSection(pen, inp, ym)
                }
            }
            pen.finish()
            val name = "Tally_${kind.tag}_Report_${ym}_${if (bw) "bw" else "color"}.pdf"
            return save(ctx, name, pen.doc)
        } finally {
            pen.doc.close()
        }
    }

    private fun save(ctx: Context, name: String, doc: PdfDocument): Uri? {
        val res = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tally")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = res.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        val ok = runCatching { res.openOutputStream(uri)?.use { doc.writeTo(it) } != null }.getOrDefault(false)
        if (!ok) {
            runCatching { res.delete(uri, null, null) }
            return null
        }
        val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        res.update(uri, done, null, null)
        return uri
    }
}

// ---------------------------------------------------------------------------
// Content
// ---------------------------------------------------------------------------

private fun monthLabel(ym: YearMonth): String = ym.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))

private fun dayLabel(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))

private fun pctColor(pal: Pal, p: Double): Int = when {
    p >= 75 -> pal.good
    p >= 50 -> pal.mid
    else -> pal.bad
}

private fun glance(pen: Pen, inp: ReportInput, ym: YearMonth) {
    val pal = pen.pal
    val tiles = ArrayList<Pen.Tile>()
    val vals = inp.exams.filter { it.date.startsWith(ym.toString()) }.mapNotNull { it.score().percentage }
    if (vals.isNotEmpty()) {
        tiles.add(Pen.Tile("Exam average", num(vals.average()) + "%", pctColor(pal, vals.average())))
        tiles.add(Pen.Tile("Exams scored", vals.size.toString(), pal.ink))
    }
    val range = Report.prayerRange(inp, ym)
    if (range != null && Report.hasPrayerData(inp, ym)) {
        val days = datesOf(range)
        val done = days.sumOf { d -> prayersOn(inp, d) }
        val pct = done * 100.0 / (days.size * 5)
        tiles.add(Pen.Tile("Prayer completion", num(pct) + "%", pctColor(pal, pct)))
        tiles.add(Pen.Tile("Full prayer days", days.count { prayersOn(inp, it) == 5 }.toString(), pal.ink))
    }
    pen.section("Month at a glance")
    if (tiles.isEmpty()) pen.para("Nothing was recorded this month.") else pen.tiles(tiles)
}

private fun datesOf(r: Pair<LocalDate, LocalDate>): List<LocalDate> =
    generateSequence(r.first) { it.plusDays(1) }.takeWhile { !it.isAfter(r.second) }.toList()

private fun prayersOn(inp: ReportInput, d: LocalDate): Int =
    inp.prayerDays[d.toString()]?.count { Prayer.byId(it) != null } ?: 0

private fun examSection(pen: Pen, inp: ReportInput, ym: YearMonth) {
    val pal = pen.pal
    val scored = inp.exams
        .filter { it.hasResult() && it.date.startsWith(ym.toString()) }
        .sortedBy { it.date }
        .mapNotNull { e -> e.score().percentage?.let { e to it } }
    pen.section("Exam analysis", "${scored.size} scored")
    if (scored.isEmpty()) {
        pen.para("No exam results were recorded in ${monthLabel(ym)}.")
        return
    }
    val values = scored.map { it.second }
    val avg = values.average()
    val prevKey = ym.minusMonths(1).toString()
    val prev = inp.exams.filter { it.hasResult() && it.date.startsWith(prevKey) }.mapNotNull { it.score().percentage }
    val delta: Double? = if (prev.isEmpty()) null else avg - prev.average()
    val hi = scored.maxByOrNull { it.second }
    val lo = scored.minByOrNull { it.second }
    val accs = scored.mapNotNull { it.first.score().accuracy }
    val rates = scored.mapNotNull { it.first.score().attemptRate }
    val bestRank = scored.mapNotNull { it.first.rank }.minOrNull()

    pen.tiles(
        listOf(
            Pen.Tile("Average score", num(avg) + "%", pctColor(pal, avg)),
            Pen.Tile("Exams scored", scored.size.toString(), pal.ink),
            Pen.Tile("Highest", num(hi?.second ?: 0.0) + "%", pal.good),
            Pen.Tile("Lowest", num(lo?.second ?: 0.0) + "%", pctColor(pal, lo?.second ?: 0.0))
        )
    )
    val second = ArrayList<Pen.Tile>()
    if (accs.isNotEmpty()) second.add(Pen.Tile("MCQ accuracy", num(accs.average()) + "%", pal.ink))
    if (rates.isNotEmpty()) second.add(Pen.Tile("MCQ attempted", num(rates.average()) + "%", pal.ink))
    if (delta != null) second.add(Pen.Tile("Vs last month", (if (delta >= 0) "+" else "") + num(delta) + " pts", if (delta >= 0) pal.good else pal.bad))
    if (bestRank != null) second.add(Pen.Tile("Best rank", bestRank.toString(), pal.ink))
    if (second.isNotEmpty()) pen.tiles(second)

    val verdict = when {
        avg >= 75 -> "A strong month: your average stayed above 75%."
        avg >= 50 -> "A steady month: you stayed above the halfway mark on average."
        else -> "A tough month: the average fell below 50%, so there is clear room to grow."
    }
    val trend = when {
        delta == null -> ""
        delta >= 0 -> " That is ${num(delta)} points better than the month before."
        else -> " That is ${num(-delta)} points lower than the month before."
    }
    pen.para(verdict + trend)

    if (values.size >= 2) {
        pen.sub("Score trend", 210f)
        pen.lineChart(values, scored.map { dayLabel(LocalDate.parse(it.first.date)) })
    }

    val byType = EXAM_TYPES.mapNotNull { t ->
        val v = scored.filter { it.first.type == t }.map { it.second }
        if (v.isEmpty()) null else Triple(cap(t), v.average(), v.size)
    }
    if (byType.isNotEmpty()) {
        pen.sub("Average by exam type", 40f + 24f * byType.size)
        byType.forEach { (label, a, n) -> pen.bar("$label ($n)", a / 100.0, num(a) + "%", pctColor(pal, a)) }
    }

    pen.sub("Score bands", 100f)
    val total = values.size.toDouble()
    val strong = values.count { it >= 75 }
    val okay = values.count { it >= 50 && it < 75 }
    val weak = values.count { it < 50 }
    pen.bar("75% and above", strong / total, strong.toString(), pal.good)
    pen.bar("50% to 74%", okay / total, okay.toString(), pal.mid)
    pen.bar("Below 50%", weak / total, weak.toString(), pal.bad)

    pen.sub("All exams", 110f)
    val showRank = scored.any { it.first.rank != null }
    val rows = scored.map { (e, p) ->
        val s = e.score()
        val base = listOf(dayLabel(LocalDate.parse(e.date)), e.name, cap(e.type), num(s.finalScore) + "/" + num(s.total), num(p) + "%")
        if (showRank) base + (e.rank?.toString() ?: "-") else base
    }
    pen.table(
        if (showRank) listOf("Date", "Exam", "Type", "Score", "%", "Rank") else listOf("Date", "Exam", "Type", "Score", "%"),
        if (showRank) listOf(0.9f, 3.7f, 0.9f, 1.5f, 0.9f, 0.7f) else listOf(0.9f, 4.0f, 0.9f, 1.5f, 0.9f),
        rows,
        rightCols = if (showRank) setOf(3, 4, 5) else setOf(3, 4),
        emCol = 4,
        em = scored.map { pctColor(pal, it.second) }
    )
}

private fun prayerSection(pen: Pen, inp: ReportInput, ym: YearMonth) {
    val pal = pen.pal
    val range = Report.prayerRange(inp, ym)
    pen.section("Prayer analysis")
    if (range == null || !Report.hasPrayerData(inp, ym)) {
        pen.para("No prayers were ticked in ${monthLabel(ym)}, or the month is older than the 60 days of history the app keeps.")
        return
    }
    val days = datesOf(range)
    val counts = days.associateWith { prayersOn(inp, it) }
    val possible = days.size * 5
    val done = counts.values.sum()
    val pct = done * 100.0 / possible
    val full = counts.values.count { it == 5 }
    var best = 0
    var run = 0
    for (d in days) {
        if (counts[d] == 5) {
            run++
            if (run > best) best = run
        } else {
            run = 0
        }
    }

    val notes = ArrayList<String>()
    if (range.first.isAfter(ym.atDay(1))) notes.add("starts ${dayLabel(range.first)} (the app keeps 60 days of history)")
    if (range.second.isBefore(ym.atEndOfMonth())) notes.add("runs to ${dayLabel(range.second)} (today is not counted until it ends)")
    if (notes.isNotEmpty()) pen.para("Days counted: ${days.size}. The period " + notes.joinToString(" and ") + ".")

    pen.tiles(
        listOf(
            Pen.Tile("Completion", num(pct) + "%", pctColor(pal, pct)),
            Pen.Tile("Prayers done", "$done/$possible", pal.ink),
            Pen.Tile("Full days", "$full/${days.size}", pal.good),
            Pen.Tile("Longest streak", "$best days", pal.ink)
        )
    )

    val perPrayer = Prayer.entries.map { p ->
        val n = days.count { inp.prayerDays[it.toString()]?.contains(p.id) == true }
        Triple(p, n, n * 100.0 / days.size)
    }
    pen.sub("By prayer", 150f)
    perPrayer.forEach { (p, n, pp) -> pen.bar(p.label, pp / 100.0, "$n/${days.size}", pctColor(pal, pp)) }

    val byDow = DayOfWeek.values().mapNotNull { dow ->
        val ds = days.filter { it.dayOfWeek == dow }
        if (ds.isEmpty()) null else Triple(dow, ds.size, ds.sumOf { counts[it] ?: 0 } * 100.0 / (ds.size * 5))
    }
    pen.sub("By day of the week", 200f)
    byDow.forEach { (dow, _, pp) ->
        pen.bar(dow.getDisplayName(TextStyle.FULL, Locale.ENGLISH), pp / 100.0, num(pp) + "%", pctColor(pal, pp))
    }

    val strongest = perPrayer.maxByOrNull { it.third }
    val weakest = perPrayer.minByOrNull { it.third }
    val bestDay = byDow.maxByOrNull { it.third }
    val worstDay = byDow.minByOrNull { it.third }
    val sb = StringBuilder()
    if (strongest != null && weakest != null && strongest.first != weakest.first) {
        sb.append("${strongest.first.label} was your most consistent prayer (${num(strongest.third)}%) and ${weakest.first.label} the one missed most often (${num(weakest.third)}%). ")
    }
    if (bestDay != null && worstDay != null && bestDay.first != worstDay.first) {
        sb.append("${bestDay.first.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}s went best; ${worstDay.first.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}s need the most attention.")
    }
    if (sb.isNotEmpty()) pen.para(sb.toString().trim())

    pen.sub("Month calendar", 330f)
    pen.heat(ym, counts, range.first, range.second)

    val weak = days.filter { (counts[it] ?: 0) < 5 }.sortedWith(compareBy<LocalDate>({ counts[it] ?: 0 }, { it })).take(8)
    if (weak.isNotEmpty()) {
        pen.sub("Days to improve", 120f)
        pen.table(
            listOf("Date", "Done", "Missed"),
            listOf(1.4f, 0.8f, 3f),
            weak.sortedBy { it }.map { d ->
                val have = inp.prayerDays[d.toString()].orEmpty()
                val missed = Prayer.entries.filter { it.id !in have }.joinToString(", ") { it.label }
                listOf(d.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)), "${counts[d]}/5", missed)
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Fonts, palette and the drawing pen
// ---------------------------------------------------------------------------

/**
 * Uses Technor when `assets/fonts/technor_regular.ttf` (and optionally `technor_bold.ttf`) are bundled,
 * otherwise falls back to the app's own Figtree.
 */
private object RptFonts {
    var regular: Typeface = Typeface.SANS_SERIF
    var bold: Typeface = Typeface.DEFAULT_BOLD
    var variable = false
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val ar = runCatching { Typeface.createFromAsset(ctx.assets, "fonts/technor_regular.ttf") }.getOrNull()
        val ab = runCatching { Typeface.createFromAsset(ctx.assets, "fonts/technor_bold.ttf") }.getOrNull()
        if (ar != null) {
            regular = ar
            bold = ab ?: ar
            return
        }
        val f = runCatching { ctx.resources.getFont(R.font.figtree) }.getOrNull()
        if (f != null) {
            regular = f
            bold = f
            variable = true
        }
    }
}

private class Pal(val bw: Boolean) {
    private fun c(color: Long, grey: Long): Int = (if (bw) grey else color).toInt()

    val paper = c(0xFFFFFAF3, 0xFFFFFFFF)
    val ink = c(0xFF14213D, 0xFF000000)
    val sub = c(0xFF5B6478, 0xFF333333)
    val rule = c(0xFFE3DCCF, 0xFF000000)
    val tile = c(0xFFFFFFFF, 0xFFFFFFFF)
    val head = c(0xFF14213D, 0xFF000000)
    val onHead = 0xFFFFFFFF.toInt()
    val accent = c(0xFFFF5016, 0xFF000000)
    val good = c(0xFF2F7D5B, 0xFF1A1A1A)
    val mid = c(0xFFC98B12, 0xFF6E6E6E)
    val bad = c(0xFFC9486B, 0xFFB0B0B0)
    val track = c(0xFFEFE7D8, 0xFFEAEAEA)
    val zebra = c(0xFFFBF5EA, 0xFFF3F3F3)

    private val heatColor = longArrayOf(0xFFF3D0D7, 0xFFF6E3B4, 0xFFF6E3B4, 0xFFBFE3CF, 0xFFBFE3CF, 0xFF2F7D5B)
    private val heatGrey = longArrayOf(0xFFFFFFFF, 0xFFDDDDDD, 0xFFBBBBBB, 0xFF888888, 0xFF555555, 0xFF000000)

    fun heatFill(n: Int): Int = (if (bw) heatGrey else heatColor)[n.coerceIn(0, 5)].toInt()
    fun heatText(n: Int): Int = if (n >= (if (bw) 4 else 5)) 0xFFFFFFFF.toInt() else ink
}

private class Pen(val bw: Boolean, private val title: String, private val month: String) {
    class Tile(val label: String, val value: String, val color: Int)

    val pal = Pal(bw)
    val doc = PdfDocument()
    private var page: PdfDocument.Page? = null
    private lateinit var cv: Canvas
    private val w = 595f
    private val h = 842f
    private val m = 40f
    private val cw = w - 2 * m
    private var y = 0f
    private var no = 0

    fun paint(size: Float, bold: Boolean = false, color: Int = pal.ink, align: Paint.Align = Paint.Align.LEFT): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            textAlign = align
            wordSpacing = size * 0.2f
            typeface = if (bold) RptFonts.bold else RptFonts.regular
            if (bold && RptFonts.variable) fontVariationSettings = "'wght' 700"
        }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        this.color = color
    }

    fun newPage() {
        closePage()
        no++
        val p = doc.startPage(PdfDocument.PageInfo.Builder(w.toInt(), h.toInt(), no).create())
        page = p
        cv = p.canvas
        cv.drawRect(0f, 0f, w, h, fill(pal.paper))
        val word = paint(16f, true)
        cv.drawText("Tally", m, 40f, word)
        cv.drawText(".", m + word.measureText("Tally"), 40f, paint(16f, true, pal.accent))
        cv.drawText("$title  |  $month", w - m, 40f, paint(9f, false, pal.sub, Paint.Align.RIGHT))
        cv.drawRect(m, 50f, w - m, if (bw) 51.2f else 50.8f, fill(pal.rule))
        y = 72f
    }

    private fun closePage() {
        val p = page ?: return
        cv.drawText("Generated ${LocalDate.now()} by Tally", m, h - 24f, paint(8f, false, pal.sub))
        cv.drawText("Page $no", w - m, h - 24f, paint(8f, false, pal.sub, Paint.Align.RIGHT))
        doc.finishPage(p)
        page = null
    }

    fun finish() = closePage()

    private fun need(height: Float) {
        if (page == null || y + height > h - 48f) newPage()
    }

    fun titleBlock(kind: String, monthText: String) {
        need(80f)
        cv.drawText(kind, m, y + 26f, paint(26f, true))
        cv.drawText(monthText, m, y + 50f, paint(15f, true, pal.accent))
        y += 66f
    }

    fun section(t: String, note: String? = null) {
        need(120f)
        y += 10f
        cv.drawRect(m, y, m + 4f, y + 18f, fill(pal.accent))
        cv.drawText(t, m + 12f, y + 14f, paint(14f, true))
        if (note != null) cv.drawText(note, w - m, y + 14f, paint(9f, false, pal.sub, Paint.Align.RIGHT))
        y += 30f
    }

    fun sub(t: String, keep: Float = 100f) {
        need(keep)
        y += 6f
        cv.drawText(t, m, y + 11f, paint(11f, true, pal.sub))
        y += 20f
    }

    private fun wrapLines(s: String, p: Paint, width: Float): List<String> {
        val out = ArrayList<String>()
        for (para in s.split("\n")) {
            var line = ""
            for (word in para.split(" ")) {
                val t = if (line.isEmpty()) word else "$line $word"
                if (line.isEmpty() || p.measureText(t) <= width) {
                    line = t
                } else {
                    out.add(line)
                    line = word
                }
            }
            out.add(line)
        }
        return out
    }

    private fun clip(s: String, p: Paint, width: Float): String {
        if (p.measureText(s) <= width) return s
        var t = s
        while (t.length > 1 && p.measureText("$t...") > width) t = t.dropLast(1)
        return "$t..."
    }

    fun para(s: String, size: Float = 10.5f, color: Int = pal.sub) {
        val p = paint(size, false, color)
        val lh = size * 1.45f
        for (l in wrapLines(s, p, cw)) {
            need(lh)
            cv.drawText(l, m, y + size, p)
            y += lh
        }
        y += 6f
    }

    fun tiles(items: List<Tile>) {
        val n = maxOf(items.size, 4)
        val gap = 10f
        val tw = (cw - gap * (n - 1)) / n
        need(74f)
        items.forEachIndexed { i, t ->
            val x = m + i * (tw + gap)
            val r = RectF(x, y, x + tw, y + 62f)
            cv.drawRoundRect(r, 10f, 10f, fill(pal.tile))
            cv.drawRoundRect(r, 10f, 10f, stroke(pal.rule, if (bw) 1.2f else 1f))
            val vp = paint(20f, true, t.color)
            cv.drawText(clip(t.value, vp, tw - 16f), x + 10f, y + 32f, vp)
            cv.drawText(clip(t.label, paint(8.5f, false, pal.sub), tw - 16f), x + 10f, y + 50f, paint(8.5f, false, pal.sub))
        }
        y += 74f
    }

    fun bar(label: String, frac: Double, value: String, color: Int, labelW: Float = 120f) {
        need(24f)
        val f = frac.coerceIn(0.0, 1.0).toFloat()
        val lp = paint(10f)
        cv.drawText(clip(label, lp, labelW - 6f), m, y + 13f, lp)
        val x0 = m + labelW
        val x1 = w - m - 56f
        val track = RectF(x0, y + 3f, x1, y + 15f)
        cv.drawRoundRect(track, 6f, 6f, fill(pal.track))
        if (f > 0f) {
            cv.drawRoundRect(RectF(x0, y + 3f, x0 + (x1 - x0) * f.coerceAtLeast(0.04f), y + 15f), 6f, 6f, fill(color))
        }
        if (bw) cv.drawRoundRect(track, 6f, 6f, stroke(pal.ink, 0.8f))
        cv.drawText(value, w - m, y + 13f, paint(10f, true, pal.ink, Paint.Align.RIGHT))
        y += 24f
    }

    fun table(
        headers: List<String>,
        widths: List<Float>,
        rows: List<List<String>>,
        rightCols: Set<Int> = emptySet(),
        emCol: Int = -1,
        em: List<Int> = emptyList()
    ) {
        val total = widths.sum()
        val colW = widths.map { cw * it / total }
        val xs = ArrayList<Float>()
        var acc = m
        for (cwi in colW) {
            xs.add(acc)
            acc += cwi
        }
        fun head() {
            need(46f)
            cv.drawRoundRect(RectF(m, y, w - m, y + 22f), 6f, 6f, fill(pal.head))
            headers.forEachIndexed { i, t ->
                val right = i in rightCols
                cv.drawText(
                    t, if (right) xs[i] + colW[i] - 6f else xs[i] + 6f, y + 15f,
                    paint(9f, true, pal.onHead, if (right) Paint.Align.RIGHT else Paint.Align.LEFT)
                )
            }
            y += 24f
        }
        head()
        rows.forEachIndexed { r, row ->
            if (y + 22f > h - 48f) {
                newPage()
                head()
            }
            if (r % 2 == 1) cv.drawRect(m, y, w - m, y + 21f, fill(pal.zebra))
            if (bw) cv.drawLine(m, y + 21f, w - m, y + 21f, stroke(pal.rule, 0.5f))
            row.forEachIndexed { i, cell ->
                val right = i in rightCols
                val emph = i == emCol && r < em.size
                val p = paint(9.5f, emph, if (emph) em[r] else pal.ink, if (right) Paint.Align.RIGHT else Paint.Align.LEFT)
                cv.drawText(clip(cell, p, colW[i] - 12f), if (right) xs[i] + colW[i] - 6f else xs[i] + 6f, y + 14f, p)
            }
            y += 21f
        }
        y += 10f
    }

    fun lineChart(values: List<Double>, labels: List<String>, height: Float = 140f) {
        need(height + 34f)
        val x0 = m + 28f
        val x1 = w - m - 10f
        val top = y + 8f
        val bot = y + height
        for (g in listOf(0, 50, 100)) {
            val gy = bot - (bot - top) * g / 100f
            cv.drawLine(x0, gy, x1, gy, stroke(pal.rule, 0.8f))
            cv.drawText("$g", x0 - 6f, gy + 3f, paint(8f, false, pal.sub, Paint.Align.RIGHT))
        }
        val n = values.size
        fun px(i: Int): Float = if (n == 1) (x0 + x1) / 2f else x0 + (x1 - x0) * i / (n - 1)
        fun py(v: Double): Float = bot - (bot - top) * (v.coerceIn(0.0, 100.0) / 100.0).toFloat()
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(px(i), py(v)) else path.lineTo(px(i), py(v)) }
        val lp = stroke(pal.accent, 2.2f).apply {
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        cv.drawPath(path, lp)
        values.forEachIndexed { i, v ->
            cv.drawCircle(px(i), py(v), 3.8f, fill(pal.ink))
            cv.drawCircle(px(i), py(v), 2f, fill(pal.paper))
        }
        listOf(0, n / 2, n - 1).distinct().forEach { i ->
            cv.drawText(labels[i], px(i).coerceIn(x0 + 12f, x1 - 12f), bot + 14f, paint(8f, false, pal.sub, Paint.Align.CENTER))
        }
        y += height + 30f
    }

    fun heat(ym: YearMonth, counts: Map<LocalDate, Int>, from: LocalDate, to: LocalDate) {
        val cell = cw / 7f
        val ch = 38f
        need(24f + 6 * (ch + 4f) + 20f)
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { i, d ->
            cv.drawText(d, m + cell * i + cell / 2f, y + 10f, paint(8.5f, true, pal.sub, Paint.Align.CENTER))
        }
        y += 18f
        var col = ym.atDay(1).dayOfWeek.value - 1
        var d = ym.atDay(1)
        while (!d.isAfter(ym.atEndOfMonth())) {
            val x = m + cell * col
            val r = RectF(x + 2f, y, x + cell - 2f, y + ch)
            val inRange = !d.isBefore(from) && !d.isAfter(to)
            if (inRange) {
                val n = counts[d] ?: 0
                cv.drawRoundRect(r, 8f, 8f, fill(pal.heatFill(n)))
                if (bw) cv.drawRoundRect(r, 8f, 8f, stroke(pal.ink, 0.8f))
                val tc = pal.heatText(n)
                cv.drawText(d.dayOfMonth.toString(), x + 8f, y + 14f, paint(9f, true, tc))
                cv.drawText("$n/5", x + cell / 2f, y + 31f, paint(10f, true, tc, Paint.Align.CENTER))
            } else {
                cv.drawRoundRect(r, 8f, 8f, stroke(pal.rule, 0.8f))
                cv.drawText(d.dayOfMonth.toString(), x + 8f, y + 14f, paint(9f, false, pal.sub))
            }
            d = d.plusDays(1)
            col++
            if (col == 7) {
                col = 0
                y += ch + 4f
            }
        }
        if (col != 0) y += ch + 4f
        cv.drawText("Each day shows how many of the five prayers were ticked.", m, y + 10f, paint(8.5f, false, pal.sub))
        y += 22f
    }
}
