package dev.byteghst.tally

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * Share cards: 1080 x 1350 (4:5) PNG images drawn on the phone with android.graphics, like the PDF reports.
 * Two kinds: the exam score trend (Insights) and a single deadline (Deadlines hero, Home, deadline editor).
 * Inputs are plain snapshots taken on the main thread, so drawing can run on a background dispatcher.
 * Cards are always the dark brand look (white tally bars + orange slash on black), whatever the app theme.
 */

class TrendPoint(val name: String, val date: String, val pct: Double)

class TrendInput(
    val label: String,
    val points: List<TrendPoint>,
    val accuracy: Double?
)

/** What the share dialog needs: a title, a file name tag and a background-safe render function. */
class ShareJob(val title: String, val tag: String, val render: (Context) -> Bitmap)

object ShareCards {
    const val W = 1080
    const val H = 1350
    private const val PAD = 80f

    private const val BG = 0xFF0A0A0B.toInt()
    private const val PANEL = 0xFF161618.toInt()
    private const val INK = 0xFFFFFFFF.toInt()
    private const val MUTED = 0xFF9C9CA3.toInt()
    private const val GRID = 0x26FFFFFF
    private const val ORANGE = 0xFFFF5016.toInt()
    private const val GOOD = 0xFF5FC092.toInt()
    private const val MID = 0xFFF2B84B.toInt()
    private const val BAD = 0xFFF07496.toInt()

    private val RANGE_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val RANGE_FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    private fun pctColor(p: Double): Int = when {
        p >= 75 -> GOOD
        p >= 50 -> MID
        else -> BAD
    }

    // -----------------------------------------------------------------------
    // Jobs (snapshots taken on the main thread)
    // -----------------------------------------------------------------------

    fun trendJob(scored: List<Pair<Exam, Double>>, label: String): ShareJob? {
        if (scored.isEmpty()) return null
        val accs = scored.mapNotNull { it.first.score().accuracy }
        val inp = TrendInput(
            label = label,
            points = scored.map { TrendPoint(it.first.name, it.first.date, it.second) },
            accuracy = if (accs.isEmpty()) null else accs.average()
        )
        return ShareJob("Share score trend", "Trend") { ctx -> examTrend(ctx, inp) }
    }

    fun deadlineJob(d: Deadline): ShareJob {
        val now = LocalDateTime.now()
        return ShareJob("Share deadline", "Deadline") { ctx -> deadline(ctx, d, now) }
    }

    // -----------------------------------------------------------------------
    // Files
    // -----------------------------------------------------------------------

    /** Writes the card to the app cache and returns a FileProvider uri for the share sheet. Blocking. */
    fun cacheUri(ctx: Context, bmp: Bitmap, tag: String): Uri? = runCatching {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // keep only the latest card
        val f = File(dir, "Tally_${tag}_${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(ctx, ctx.packageName + ".share", f)
    }.getOrNull()

    /** Saves the card to Pictures/Tally through MediaStore (no storage permission needed). Blocking. */
    fun saveToPictures(ctx: Context, bmp: Bitmap, tag: String): Uri? {
        val res = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Tally_${tag}_${System.currentTimeMillis()}.png")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Tally")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { res.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return null
        val ok = runCatching {
            res.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: false
        }.getOrDefault(false)
        if (!ok) {
            runCatching { res.delete(uri, null, null) }
            return null
        }
        val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        runCatching { res.update(uri, done, null, null) }
        return uri
    }

    // -----------------------------------------------------------------------
    // Exam trend card
    // -----------------------------------------------------------------------

    fun examTrend(ctx: Context, t: TrendInput): Bitmap {
        CardFonts.load(ctx)
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        backdrop(c)
        header(c, t.label)

        val pts = t.points
        val values = pts.map { it.pct }
        val n = pts.size
        val latest = values.last()
        val avg = values.average()
        // First occurrence of the highest and lowest result, marked on the line (same rule as the web card).
        var hiIdx = 0
        var loIdx = 0
        values.forEachIndexed { i, v ->
            if (v > values[hiIdx]) hiIdx = i
            if (v < values[loIdx]) loIdx = i
        }
        val spread = hiIdx != loIdx

        // Title + date range.
        c.drawText("Exam score trend", PAD, 290f, CardFonts.paint(66f, INK, 700, true))
        val range = rangeText(pts.first().date, pts.last().date) + " \u00B7 " + (if (n == 1) "1 exam" else "$n exams")
        c.drawText(range, PAD, 342f, CardFonts.paint(30f, MUTED, 500, false))

        // Stat row: latest, highest, lowest, average, split by thin dividers.
        val cols = listOf(
            Triple("LATEST", latest, ORANGE),
            Triple("HIGHEST", values[hiIdx], GOOD),
            Triple("LOWEST", values[loIdx], BAD),
            Triple("AVERAGE", avg, INK)
        )
        val colW = (W - 2 * PAD) / cols.size
        val statTop = 420f
        cols.forEachIndexed { i, (lab, v, col) ->
            val cx = PAD + i * colW + (if (i > 0) 26f else 0f)
            c.drawText(lab, cx, statTop, label(MUTED).apply { textSize = 24f })
            val txt = num(v) + "%"
            c.drawText(txt, cx, statTop + 68f, fitPaint(txt, 58f, colW - 34f, col, 800, true))
            if (i > 0) c.drawLine(cx - 26f, statTop - 26f, cx - 26f, statTop + 78f, stroke(GRID, 2f))
        }

        // Second line: change vs earlier average and MCQ accuracy.
        var lineX = PAD
        val lineY = 572f
        if (n >= 2) {
            val delta = latest - values.dropLast(1).average()
            val up = delta >= 0
            val chipText = (if (up) "\u25B2 " else "\u25BC ") + num(Math.abs(delta)) + " pts vs earlier average"
            val chipPaint = CardFonts.paint(26f, if (up) GOOD else BAD, 700, false)
            val cw = chipPaint.measureText(chipText) + 40f
            c.drawRoundRect(RectF(lineX, lineY - 36f, lineX + cw, lineY + 14f), 25f, 25f, fill(((if (up) GOOD else BAD) and 0x00FFFFFF) or 0x24000000))
            c.drawText(chipText, lineX + 20f, lineY, chipPaint)
            lineX += cw + 16f
        }
        val extra = t.accuracy?.let { "Accuracy " + num(it) + "%" }
        if (extra != null) {
            val ep = CardFonts.paint(26f, INK, 600, false)
            val ew = ep.measureText(extra) + 40f
            if (lineX + ew <= W - PAD) {
                c.drawRoundRect(RectF(lineX, lineY - 36f, lineX + ew, lineY + 14f), 25f, 25f, fill(PANEL))
                c.drawText(extra, lineX + 20f, lineY, ep)
            }
        }

        // Chart panel with every exam.
        val panel = RectF(PAD, 630f, W - PAD, 1210f)
        c.drawRoundRect(panel, 44f, 44f, fill(PANEL))
        val minV = minOf(0.0, values.min())
        val maxV = maxOf(100.0, values.max())
        // Extra headroom on top so the "High" tag always fits above the highest dot.
        val plot = RectF(panel.left + 88f, panel.top + 96f, panel.right - 40f, panel.bottom - 92f)
        fun yOf(v: Double): Float = (plot.bottom - (v - minV) / (maxV - minV) * plot.height()).toFloat()
        fun xOf(i: Int): Float = if (n == 1) plot.centerX() else plot.left + i * plot.width() / (n - 1)

        val axis = CardFonts.paint(22f, MUTED, 500, false).apply { textAlign = Paint.Align.RIGHT }
        for (g in listOf(0.0, 25.0, 50.0, 75.0, 100.0)) {
            if (g < minV || g > maxV) continue
            val gy = yOf(g)
            c.drawLine(plot.left, gy, plot.right, gy, stroke(GRID, 2f))
            c.drawText(num(g), plot.left - 18f, gy + 8f, axis)
        }

        // Straight segments, soft fill under them.
        if (n >= 2) {
            val line = Path()
            for (i in 0 until n) {
                if (i == 0) line.moveTo(xOf(i), yOf(values[i])) else line.lineTo(xOf(i), yOf(values[i]))
            }
            val area = Path(line).apply {
                lineTo(xOf(n - 1), plot.bottom)
                lineTo(xOf(0), plot.bottom)
                close()
            }
            val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, plot.top, 0f, plot.bottom,
                    (ORANGE and 0x00FFFFFF) or 0x4D000000, ORANGE and 0x00FFFFFF, Shader.TileMode.CLAMP
                )
            }
            c.drawPath(area, shade)
            c.drawPath(line, stroke(ORANGE, 5f).apply { strokeCap = Paint.Cap.BUTT; strokeJoin = Paint.Join.MITER })
        }

        // A dot for every exam: dark centre, orange ring. Size follows the spacing so dense charts stay readable.
        val spacing = if (n <= 1) 60f else plot.width() / (n - 1)
        val r = (spacing * 0.34f).coerceIn(4.5f, 10f)
        val ringW = (r * 0.45f).coerceIn(2.5f, 4f)
        for (i in 0 until n) {
            if (spread && (i == hiIdx || i == loIdx)) continue
            val x = xOf(i)
            val y = yOf(values[i])
            c.drawCircle(x, y, r, fill(PANEL))
            c.drawCircle(x, y, r, stroke(ORANGE, ringW))
        }

        // Highest and lowest: big rings in green / rose, with a labelled tag.
        if (spread) {
            for ((idx, high) in listOf(hiIdx to true, loIdx to false)) {
                val col = if (high) GOOD else BAD
                val x = xOf(idx)
                val y = yOf(values[idx])
                c.drawCircle(x, y, 22f, fill((col and 0x00FFFFFF) or 0x33000000))
                c.drawCircle(x, y, 13f, fill(INK))
                c.drawCircle(x, y, 13f, stroke(col, 6f))
                val tag = (if (high) "High " else "Low ") + num(values[idx]) + "%"
                val tp = CardFonts.paint(26f, BG, 800, false)
                val tw = tp.measureText(tag) + 32f
                val th = 44f
                // High goes above its dot, Low below: nothing on the line is higher / lower, so the tag never
                // covers a point. Flip only if it would leave the panel (a 0% low near the date labels).
                var top = if (high) y - 26f - th else y + 26f
                if (!high && top + th > panel.bottom - 64f) top = y - 26f - th
                top = top.coerceAtLeast(panel.top + 14f)
                val left = (x - tw / 2f).coerceIn(panel.left + 16f, panel.right - 16f - tw)
                c.drawRoundRect(RectF(left, top, left + tw, top + th), 22f, 22f, fill(col))
                c.drawText(tag, left + 16f, top + 31f, tp)
            }
        } else {
            c.drawCircle(xOf(0), yOf(values[0]), 13f, fill(INK))
            c.drawCircle(xOf(0), yOf(values[0]), 13f, stroke(ORANGE, 6f))
        }

        // Latest exam: white centre so it stands out from the plain dots.
        if (n >= 2 && n - 1 != hiIdx && n - 1 != loIdx) {
            c.drawCircle(xOf(n - 1), yOf(latest), r + 3f, fill(INK))
            c.drawCircle(xOf(n - 1), yOf(latest), r + 3f, stroke(ORANGE, ringW + 1f))
        }

        // X axis: up to 6 evenly spread dates so labels never collide.
        val dl = CardFonts.paint(22f, MUTED, 500, false).apply { textAlign = Paint.Align.CENTER }
        val ticks = if (n <= 6) (0 until n).toSet() else (0 until 6).map { Math.round(it * (n - 1) / 5.0).toInt() }.toSet()
        for (i in ticks) {
            val x = xOf(i).coerceIn(plot.left + 30f, plot.right - 30f)
            c.drawText(dayText(pts[i].date), x, panel.bottom - 34f, dl)
        }

        footer(c, "Generated " + LocalDate.now().format(RANGE_FULL))
        return bmp
    }

    // -----------------------------------------------------------------------
    // Deadline card
    // -----------------------------------------------------------------------

    fun deadline(ctx: Context, d: Deadline, now: LocalDateTime): Bitmap {
        CardFonts.load(ctx)
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        backdrop(c)
        val pill = listOfNotNull(
            d.category?.trim()?.takeIf { it.isNotEmpty() },
            cap(d.priority) + " priority"
        ).joinToString(" \u00B7 ")
        header(c, pill)

        val due = d.dueAt()
        val overdue = d.isOverdue(now)
        val state: String
        val bigText: String
        val bigColor: Int
        val sub: String
        when {
            d.done -> {
                state = "DONE"
                bigText = "Done"
                bigColor = GOOD
                sub = "finished, nice work"
            }
            due == null -> {
                state = "DUE"
                bigText = "Soon"
                bigColor = INK
                sub = ""
            }
            overdue -> {
                state = "OVERDUE"
                val mins = maxOf(ChronoUnit.MINUTES.between(due, now), 1L)
                bigText = spanText(mins)
                bigColor = BAD
                sub = "past due"
            }
            else -> {
                state = "DUE IN"
                val mins = ChronoUnit.MINUTES.between(now, due)
                bigText = if (mins < 1L) "Now" else spanText(mins)
                bigColor = ORANGE
                sub = if (d.dueTime == null) "until the end of the day" else "left on the clock"
            }
        }

        c.drawText(state, PAD, 262f, label(if (overdue) BAD else MUTED))
        val bigPaint = fitPaint(bigText, 190f, W - 2 * PAD, bigColor, 800, true)
        c.drawText(bigText, PAD - 8f, 450f, bigPaint)
        if (sub.isNotEmpty()) c.drawText(sub, PAD, 512f, CardFonts.paint(32f, MUTED, 500, false))

        // Title, up to three lines.
        val titlePaint = TextPaint(CardFonts.paint(76f, INK, 700, true))
        val width = (W - 2 * PAD).toInt()
        val title = d.title.ifBlank { "Untitled" }
        val layout = StaticLayout.Builder.obtain(title, 0, title.length, titlePaint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.02f)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        val titleTop = 600f
        c.save()
        c.translate(PAD, titleTop)
        layout.draw(c)
        c.restore()
        var y = titleTop + layout.height + 64f

        // Due line with a small accent bar.
        val dueLine = dueLine(d)
        c.drawRoundRect(RectF(PAD, y - 34f, PAD + 8f, y + 8f), 4f, 4f, fill(if (overdue) BAD else ORANGE))
        c.drawText(dueLine, PAD + 28f, y, CardFonts.paint(36f, INK, 600, false))
        y += 40f

        // Date dots: one circle per calendar day from today to the due day (or from the due day to today when overdue).
        val day = d.dueDay()
        val today = now.toLocalDate()
        val days = if (day == null) -1L else Math.abs(ChronoUnit.DAYS.between(today, day))
        if (!d.done && day != null && days in 0L..366L) {
            val caption = when {
                overdue && days == 0L -> "overdue today"
                overdue -> if (days == 1L) "1 day overdue" else "$days days overdue"
                days == 0L -> "due today"
                else -> if (days == 1L) "1 day to go" else "$days days to go"
            }
            y += 44f
            c.drawText(caption.uppercase(Locale.ENGLISH), PAD, y, label(if (overdue) BAD else MUTED))
            y += 30f
            val from = if (day.isBefore(today)) day else today
            drawDateDots(c, from, days.toInt() + 1, today, day, overdue, PAD, y, 1222f)
        } else if (d.done) {
            y += 70f
            drawCheck(c, PAD + 60f, y + 60f, 60f)
        }

        footer(c, "Shared from Tally")
        return bmp
    }

    private fun spanText(mins: Long): String {
        val d = mins / 1440
        val h = (mins % 1440) / 60
        val m = mins % 60
        return when {
            d >= 2 -> "${d}d ${h}h"
            d == 1L -> "1d ${h}h"
            h > 0 -> "${h}h ${m}m"
            else -> "${m}m"
        }
    }

    private fun dueLine(d: Deadline): String {
        val date = d.dueDay()?.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)) ?: d.dueDate
        val time = d.dueTime?.let { prettyTime(it) } ?: "end of day"
        return "$date \u00B7 $time"
    }

    /**
     * A week-wide grid of day circles (7 per row) from [from], [count] days long. Today is white, the due day is
     * orange (rose when overdue), days in between are outlined (rose tinted when already past the due day).
     * When the range does not fit above [bottom], the earliest days fold into one "+N" circle.
     */
    private fun drawDateDots(
        c: Canvas, from: LocalDate, count: Int, today: LocalDate, due: LocalDate, overdue: Boolean,
        left: Float, top: Float, bottom: Float
    ) {
        val perRow = 7
        val gap = 28f
        val d = (W - 2 * PAD - (perRow - 1) * gap) / perRow
        val pitch = d + 22f
        val rows = ((bottom - top + 22f) / pitch).toInt().coerceIn(1, 6)
        val capacity = rows * perRow
        val folded = if (count > capacity) count - capacity + 1 else 0
        val shown = minOf(count, capacity)
        val dueColor = if (overdue) BAD else ORANGE
        val week = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
        for (k in 0 until shown) {
            val cx = left + (k % perRow) * (d + gap) + d / 2f
            val cy = top + (k / perRow) * pitch + d / 2f
            val r = d / 2f
            if (k == 0 && folded > 0) {
                c.drawCircle(cx, cy, r - 2f, stroke(0x40FFFFFF, 3f).apply {
                    pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 10f), 0f)
                })
                val tp = CardFonts.paint(34f, MUTED, 700, true).apply { textAlign = Paint.Align.CENTER }
                c.drawText("+$folded", cx, cy + 12f, tp)
                continue
            }
            val date = from.plusDays((k + folded).toLong())
            val isToday = date == today
            val isDue = date == due
            val numColor: Int
            val dayColor: Int
            when {
                isDue -> {
                    c.drawCircle(cx, cy, r, fill(dueColor))
                    if (isToday) c.drawCircle(cx, cy, r - 6f, stroke(INK, 4f))
                    numColor = INK
                    dayColor = 0xCCFFFFFF.toInt()
                }
                isToday -> {
                    c.drawCircle(cx, cy, r, fill(INK))
                    numColor = BG
                    dayColor = 0xFF55555B.toInt()
                }
                overdue -> {
                    c.drawCircle(cx, cy, r, fill((BAD and 0x00FFFFFF) or 0x2E000000))
                    numColor = BAD
                    dayColor = (BAD and 0x00FFFFFF) or 0xAA000000.toInt()
                }
                else -> {
                    c.drawCircle(cx, cy, r - 1.5f, stroke(0x40FFFFFF, 3f))
                    numColor = INK
                    dayColor = MUTED
                }
            }
            val wp = CardFonts.paint(19f, dayColor, 700, false).apply {
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.08f
            }
            c.drawText(date.format(week).uppercase(Locale.ENGLISH), cx, cy - d * 0.14f, wp)
            val np = CardFonts.paint(d * 0.36f, numColor, 800, true).apply { textAlign = Paint.Align.CENTER }
            c.drawText(date.dayOfMonth.toString(), cx, cy + d * 0.26f, np)
        }
    }

    private fun drawCheck(c: Canvas, cx: Float, cy: Float, r: Float) {
        c.drawCircle(cx, cy, r, fill((GOOD and 0x00FFFFFF) or 0x33000000))
        val p = Path().apply {
            moveTo(cx - r * 0.42f, cy + r * 0.02f)
            lineTo(cx - r * 0.1f, cy + r * 0.34f)
            lineTo(cx + r * 0.46f, cy - r * 0.3f)
        }
        c.drawPath(p, stroke(GOOD, r * 0.16f))
    }

    // -----------------------------------------------------------------------
    // Shared pieces
    // -----------------------------------------------------------------------

    private fun backdrop(c: Canvas) {
        c.drawColor(BG)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W.toFloat(), 0f, 900f,
                (ORANGE and 0x00FFFFFF) or 0x38000000, ORANGE and 0x00FFFFFF, Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), glow)
    }

    /** Logo + "Tally." wordmark on the left, an optional pill on the right. */
    private fun header(c: Canvas, pill: String?) {
        drawLogo(c, PAD, 92f, 76f)
        val word = CardFonts.paint(54f, INK, 800, true)
        val wx = PAD + 76f * 760f / 612f + 22f
        c.drawText("Tally", wx, 152f, word)
        c.drawText(".", wx + word.measureText("Tally"), 152f, CardFonts.paint(54f, ORANGE, 800, true))
        if (!pill.isNullOrBlank()) {
            val maxW = W - PAD - (wx + word.measureText("Tally.") + 40f)
            val pp = CardFonts.paint(28f, INK, 600, false)
            val text = TextUtils.ellipsize(pill, TextPaint(pp), maxW - 52f, TextUtils.TruncateAt.END).toString()
            val pw = pp.measureText(text) + 52f
            val r = RectF(W - PAD - pw, 96f, W - PAD, 160f)
            c.drawRoundRect(r, 32f, 32f, fill(PANEL))
            c.drawRoundRect(r, 32f, 32f, stroke(0x33FFFFFF, 2f))
            c.drawText(text, r.left + 26f, 139f, pp)
        }
    }

    private fun footer(c: Canvas, left: String) {
        c.drawLine(PAD, H - 108f, W - PAD, H - 108f, stroke(GRID, 2f))
        c.drawText(left, PAD, H - 56f, CardFonts.paint(28f, MUTED, 500, false))
        val r = CardFonts.paint(28f, MUTED, 600, false).apply { textAlign = Paint.Align.RIGHT }
        c.drawText("Tracked with Tally", W - PAD, H - 56f, r)
    }

    /** The mark from ic_tally_logo.xml (760 x 612 viewport), scaled to [h] pixels tall. */
    private fun drawLogo(c: Canvas, x: Float, y: Float, h: Float) {
        val s = h / 612f
        c.save()
        c.translate(x, y)
        c.scale(s, s)
        val white = fill(INK)
        c.drawRect(129f, 0f, 221f, 612f, white)
        c.drawRect(268f, 0f, 357f, 612f, white)
        c.drawRect(404f, 0f, 492f, 612f, white)
        c.drawRect(540f, 0f, 632f, 612f, white)
        val slash = Path().apply {
            moveTo(0f, 387f)
            lineTo(760f, 59f)
            lineTo(760f, 160f)
            lineTo(0f, 486f)
            close()
        }
        c.drawPath(slash, fill(ORANGE))
        c.restore()
    }

    private fun label(color: Int): Paint = CardFonts.paint(28f, color, 700, false).apply { letterSpacing = 0.14f }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun stroke(color: Int, w: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = w
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    /** A paint whose size shrinks until [text] fits in [maxW]. */
    private fun fitPaint(text: String, size: Float, maxW: Float, color: Int, weight: Int, display: Boolean): Paint {
        var s = size
        var p = CardFonts.paint(s, color, weight, display)
        while (p.measureText(text) > maxW && s > 20f) {
            s -= 4f
            p = CardFonts.paint(s, color, weight, display)
        }
        return p
    }

    private fun dayText(iso: String): String =
        runCatching { LocalDate.parse(iso).format(RANGE_DAY) }.getOrDefault(iso)

    private fun rangeText(a: String, b: String): String {
        val da = runCatching { LocalDate.parse(a) }.getOrNull()
        val db = runCatching { LocalDate.parse(b) }.getOrNull()
        if (da == null || db == null) return a
        if (da == db) return da.format(RANGE_FULL)
        val left = if (da.year == db.year) da.format(RANGE_DAY) else da.format(RANGE_FULL)
        return left + " \u2013 " + db.format(RANGE_FULL)
    }
}

/** Figtree for text, Bricolage Grotesque for display numbers; both are variable fonts fetched at build time. */
private object CardFonts {
    private var text: Typeface? = null
    private var display: Typeface? = null
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        text = runCatching { ctx.resources.getFont(R.font.figtree) }.getOrNull()
        display = runCatching { ctx.resources.getFont(R.font.bricolage_grotesque) }.getOrNull() ?: text
    }

    fun paint(size: Float, color: Int, weight: Int, display: Boolean): Paint {
        val base = if (display) this.display else text
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            if (base != null) {
                typeface = base
                fontVariationSettings = "'wght' $weight"
            } else {
                typeface = Typeface.create(Typeface.SANS_SERIF, weight.coerceIn(1, 1000), false)
            }
        }
    }
}
