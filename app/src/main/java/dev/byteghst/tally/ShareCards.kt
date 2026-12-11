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
    val accuracy: Double?,
    val bestRank: Int?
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
            accuracy = if (accs.isEmpty()) null else accs.average(),
            bestRank = scored.mapNotNull { it.first.rank }.minOrNull()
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

        val all = t.points
        val values = all.map { it.pct }
        val avg = values.average()
        val latest = values.last()

        c.drawText("SCORE TREND", PAD, 262f, label(MUTED))

        // Big average and its caption.
        val big = CardFonts.paint(150f, pctColor(avg), 800, true)
        val avgText = num(avg) + "%"
        c.drawText(avgText, PAD - 6f, 410f, big)
        val capX = PAD + big.measureText(avgText) + 28f
        val cap1 = CardFonts.paint(34f, INK, 600, false)
        val cap2 = CardFonts.paint(30f, MUTED, 500, false)
        c.drawText("average", capX, 352f, cap1)
        c.drawText(if (values.size == 1) "from 1 exam" else "across ${values.size} exams", capX, 396f, cap2)

        // Latest vs the average of everything before it.
        if (values.size >= 2) {
            val before = values.dropLast(1).average()
            val delta = latest - before
            val up = delta >= 0
            val chipText = (if (up) "\u25B2 " else "\u25BC ") + num(Math.abs(delta)) + " pts"
            val chipPaint = CardFonts.paint(30f, if (up) GOOD else BAD, 700, false)
            val cw = chipPaint.measureText(chipText) + 44f
            val chip = RectF(PAD, 440f, PAD + cw, 496f)
            c.drawRoundRect(chip, 28f, 28f, fill(((if (up) GOOD else BAD) and 0x00FFFFFF) or 0x24000000))
            c.drawText(chipText, chip.left + 22f, 479f, chipPaint)
            c.drawText("latest ${num(latest)}% vs earlier average", chip.right + 20f, 479f, CardFonts.paint(28f, MUTED, 500, false))
        }

        // Chart panel.
        val panel = RectF(PAD, 530f, W - PAD, 1050f)
        c.drawRoundRect(panel, 44f, 44f, fill(PANEL))
        val pts = all.takeLast(24)
        val pv = pts.map { it.pct }
        val minV = minOf(0.0, pv.minOrNull() ?: 0.0)
        val maxV = maxOf(100.0, pv.maxOrNull() ?: 100.0)
        val plot = RectF(panel.left + 96f, panel.top + 50f, panel.right - 44f, panel.bottom - 92f)
        fun yOf(v: Double): Float = (plot.bottom - (v - minV) / (maxV - minV) * plot.height()).toFloat()
        fun xOf(i: Int): Float =
            if (pts.size == 1) plot.centerX() else plot.left + i * plot.width() / (pts.size - 1)

        val axis = CardFonts.paint(24f, MUTED, 500, false).apply { textAlign = Paint.Align.RIGHT }
        val gridPaint = stroke(GRID, 2f)
        for (g in listOf(0.0, 25.0, 50.0, 75.0, 100.0)) {
            if (g < minV || g > maxV) continue
            val gy = yOf(g)
            c.drawLine(plot.left, gy, plot.right, gy, gridPaint)
            c.drawText(num(g), plot.left - 20f, gy + 8f, axis)
        }

        val line = Path()
        pts.forEachIndexed { i, p ->
            val x = xOf(i)
            val y = yOf(p.pct)
            if (i == 0) {
                line.moveTo(x, y)
            } else {
                val px = xOf(i - 1)
                val py = yOf(pts[i - 1].pct)
                val mx = (px + x) / 2f
                line.cubicTo(mx, py, mx, y, x, y)
            }
        }
        if (pts.size >= 2) {
            val area = Path(line).apply {
                lineTo(xOf(pts.size - 1), plot.bottom)
                lineTo(xOf(0), plot.bottom)
                close()
            }
            val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, plot.top, 0f, plot.bottom,
                    (ORANGE and 0x00FFFFFF) or 0x66000000, ORANGE and 0x00FFFFFF, Shader.TileMode.CLAMP
                )
            }
            c.drawPath(area, shade)
            c.drawPath(line, stroke(ORANGE, 8f))
        }

        // Every point a small dot; the best one green with a tag; the latest one a big ring.
        val best = pts.indices.maxByOrNull { pts[it].pct } ?: 0
        pts.forEachIndexed { i, p ->
            if (i != best && i != pts.size - 1) c.drawCircle(xOf(i), yOf(p.pct), 7f, fill(ORANGE))
        }
        if (pts.size >= 2 && best != pts.size - 1) {
            val bx = xOf(best)
            val by = yOf(pts[best].pct)
            c.drawCircle(bx, by, 12f, fill(GOOD))
            val tag = "Best " + num(pts[best].pct) + "%"
            val tp = CardFonts.paint(24f, GOOD, 700, false).apply { textAlign = Paint.Align.CENTER }
            val tx = bx.coerceIn(plot.left + 60f, plot.right - 60f)
            val ty = if (by - 26f < plot.top + 10f) by + 44f else by - 26f
            c.drawText(tag, tx, ty, tp)
        }
        val lx = xOf(pts.size - 1)
        val ly = yOf(pts.last().pct)
        c.drawCircle(lx, ly, 20f, fill((ORANGE and 0x00FFFFFF) or 0x55000000))
        c.drawCircle(lx, ly, 12f, fill(INK))
        c.drawCircle(lx, ly, 7f, fill(ORANGE))

        // X axis: first and last date of the plotted window.
        val dl = CardFonts.paint(24f, MUTED, 500, false)
        c.drawText(dayText(pts.first().date), plot.left, panel.bottom - 40f, dl)
        if (pts.size >= 2) {
            c.drawText(dayText(pts.last().date), plot.right, panel.bottom - 40f, dl.apply { textAlign = Paint.Align.RIGHT })
        }
        if (all.size > pts.size) {
            val note = CardFonts.paint(22f, MUTED, 500, false).apply { textAlign = Paint.Align.CENTER }
            c.drawText("last ${pts.size} of ${all.size}", plot.centerX(), panel.bottom - 40f, note)
        }

        // Three stat tiles.
        val third = when {
            t.bestRank != null -> Triple("#" + t.bestRank, "Best rank", INK)
            t.accuracy != null -> Triple(num(t.accuracy) + "%", "Accuracy", pctColor(t.accuracy))
            else -> Triple(values.size.toString(), "Exams", INK)
        }
        val top = values.max()
        val tiles = listOf(
            Triple(num(top) + "%", "Top score", pctColor(top)),
            Triple(num(latest) + "%", "Latest", pctColor(latest)),
            third
        )
        val gap = 24f
        val tw = (W - 2 * PAD - 2 * gap) / 3f
        tiles.forEachIndexed { i, (v, l, col) ->
            val r = RectF(PAD + i * (tw + gap), 1078f, PAD + i * (tw + gap) + tw, 1218f)
            c.drawRoundRect(r, 34f, 34f, fill(PANEL))
            c.drawText(v, r.left + 28f, r.top + 72f, fitPaint(v, 54f, tw - 56f, col, 800, true))
            c.drawText(l, r.left + 28f, r.top + 112f, CardFonts.paint(26f, MUTED, 500, false))
        }

        footer(c, rangeText(all.first().date, all.last().date))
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

        // Tally marks: one mark per day to go (or per day overdue), in the brand's 4 bars + slash groups.
        val day = d.dueDay()
        val days = if (day == null) 0L else Math.abs(ChronoUnit.DAYS.between(now.toLocalDate(), day))
        if (!d.done && days in 1L..40L) {
            val caption = if (overdue) {
                if (days == 1L) "1 day overdue" else "$days days overdue"
            } else {
                if (days == 1L) "1 day to go" else "$days days to go"
            }
            y += 44f
            c.drawText(caption.uppercase(Locale.ENGLISH), PAD, y, label(MUTED))
            y += 36f
            drawTallies(c, days.toInt(), PAD, y, 1225f, if (overdue) BAD else ORANGE)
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

    /** Groups of five: four bars and the orange slash, like the logo. Stops at [bottom]. */
    private fun drawTallies(c: Canvas, count: Int, left: Float, top: Float, bottom: Float, slashColor: Int) {
        val barW = 14f
        val barGap = 22f
        val barH = 96f
        val groupW = 4 * barW + 3 * barGap
        val groupGap = 58f
        val rowGap = 36f
        val perRow = ((W - 2 * PAD + groupGap) / (groupW + groupGap)).toInt().coerceAtLeast(1)
        val bars = fill(INK)
        val slash = stroke(slashColor, 15f)
        var left5 = count
        var row = 0
        var col = 0
        while (left5 > 0) {
            val gx = left + col * (groupW + groupGap)
            val gy = top + row * (barH + rowGap)
            if (gy + barH > bottom) break
            val n = minOf(left5, 5)
            for (b in 0 until minOf(n, 4)) {
                val bx = gx + b * (barW + barGap)
                c.drawRoundRect(RectF(bx, gy, bx + barW, gy + barH), 3f, 3f, bars)
            }
            if (n == 5) c.drawLine(gx - 14f, gy + barH * 0.72f, gx + groupW + 14f, gy + barH * 0.22f, slash)
            left5 -= n
            col++
            if (col == perRow) {
                col = 0
                row++
            }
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
