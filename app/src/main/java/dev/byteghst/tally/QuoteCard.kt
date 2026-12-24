package dev.byteghst.tally

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.time.format.DateTimeFormatter
import java.util.Locale

val QUOTE_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

/**
 * 1080 x 1350 quote card in the Tally identity: the mark and "Tally." wordmark as on the share cards, black / white /
 * brand orange only (never the custom accent), Bricolage Grotesque for the quote, Figtree for the rest and Tiro Bangla
 * for Bangla.
 */
object QuoteCard {
    private const val PAD = 90f
    private const val WIDTH = 900
    private const val ORANGE = 0xFFFF5016.toInt()
    private const val BLACK = 0xFF0A0A0B.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun job(q: Quote, style: Int) = ShareJob("Share quote", "Quote") { ctx -> draw(ctx, q, style) }

    fun draw(ctx: Context, q: Quote, style: Int): Bitmap {
        CardFonts.load(ctx)
        val bmp = Bitmap.createBitmap(ShareCards.W, ShareCards.H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = ShareCards.W.toFloat()
        val h = ShareCards.H.toFloat()
        val bg: Int
        val ink: Int
        val muted: Int
        var mark = ORANGE // the logo slash, the wordmark dot and the rule above the quote
        when (style) {
            1 -> { // Paper
                bg = 0xFFF7F5F2.toInt()
                ink = BLACK
                muted = 0xFF5C5C63.toInt()
            }
            2 -> { // Orange
                bg = ORANGE
                ink = BLACK
                muted = 0xFF2E0E05.toInt()
                mark = WHITE
            }
            else -> { // Ink
                bg = BLACK
                ink = WHITE
                muted = 0xFFA5A5AC.toInt()
            }
        }
        c.drawColor(bg)
        if (style == 0) {
            val glow = Paint().apply {
                shader = RadialGradient(w, 0f, 900f, (ORANGE and 0x00FFFFFF) or 0x38000000, ORANGE and 0x00FFFFFF, Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, w, h, glow)
        }

        fun paint(size: Float, color: Int, weight: Int, display: Boolean = false) =
            TextPaint(CardFonts.paint(size, color, weight, display))
        fun layout(text: String, p: TextPaint): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, p, WIDTH)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(true)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .build()
        fun StaticLayout.at(y: Float) {
            c.save()
            c.translate(PAD, y)
            draw(c)
            c.restore()
        }

        // Logo, wordmark and date
        ShareCards.drawLogo(c, PAD, 92f, 76f, ink, mark)
        val word = paint(54f, ink, 800, true)
        val wx = PAD + 76f * 760f / 612f + 22f
        c.drawText("Tally", wx, 152f, word)
        c.drawText(".", wx + word.measureText("Tally"), 152f, paint(54f, mark, 800, true))
        c.drawText(q.date.format(QUOTE_DATE), w - PAD, 149f, paint(30f, muted, 500).apply { textAlign = Paint.Align.RIGHT })

        // Author and source are measured from the bottom; the quote gets everything in between.
        val src = layout(q.source, paint(28f, muted, 500))
        val who = layout(q.author, paint(40f, ink, 700))
        val srcTop = h - 80f - src.height
        val whoTop = srcTop - 8f - who.height
        src.at(srcTop)
        who.at(whoTop)
        c.drawRect(PAD, whoTop - 34f, w - PAD, whoTop - 32f, Paint().apply { color = (ink and 0x00FFFFFF) or 0x26000000 })

        val top = 270f
        val bottom = whoTop - 80f
        val room = bottom - top - 60f // 60 is kept for the slash above the text
        var size = 88f
        var body = layout(q.text, paint(size, ink, 600, true))
        while (body.height > room && size > 16f) {
            size -= 2f
            body = layout(q.text, paint(size, ink, 600, true))
        }
        val bodyTop = top + 60f + (room - body.height).coerceAtLeast(0f) / 2f
        // A short slash cut at the same angle as the one in the logo.
        val slash = Path().apply {
            moveTo(PAD, bodyTop - 24f)
            lineTo(PAD + 120f, bodyTop - 76f)
            lineTo(PAD + 120f, bodyTop - 60f)
            lineTo(PAD, bodyTop - 8f)
            close()
        }
        c.drawPath(slash, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark })
        body.at(bodyTop)
        return bmp
    }
}
