package dev.byteghst.tally

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.time.format.DateTimeFormatter
import java.util.Locale

val QUOTE_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

/** 1080 x 1350 quote card. Hind Siliguri covers Bangla and English, so both get the same font. */
object QuoteCard {
    private const val PAD = 90f
    private const val WIDTH = 900
    private const val ORANGE = 0xFFFF5016.toInt()

    fun job(q: Quote, style: Int, accent: Int?) =
        ShareJob("Share quote", "Quote") { ctx -> draw(ctx, q, style, accent ?: ORANGE) }

    fun draw(ctx: Context, q: Quote, style: Int, accent: Int): Bitmap {
        val bmp = Bitmap.createBitmap(ShareCards.W, ShareCards.H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = ShareCards.W.toFloat()
        val h = ShareCards.H.toFloat()
        val ink: Int
        val muted: Int
        when (style) {
            1 -> { // Paper
                c.drawColor(0xFFF6EEDF.toInt())
                ink = 0xFF2B2119.toInt()
                muted = 0xFF6E5F50.toInt()
            }
            2 -> { // Dawn
                val bg = Paint().apply {
                    shader = LinearGradient(
                        0f, 0f, w, h,
                        intArrayOf(0xFFFFE3C9.toInt(), 0xFFFFC9C4.toInt(), 0xFFD9CCF5.toInt()), null, Shader.TileMode.CLAMP
                    )
                }
                c.drawRect(0f, 0f, w, h, bg)
                ink = 0xFF231B33.toInt()
                muted = 0xFF54496A.toInt()
            }
            else -> { // Ink
                c.drawColor(0xFF0A0A0B.toInt())
                val glow = Paint().apply {
                    shader = RadialGradient(w, 0f, 1000f, (accent and 0x00FFFFFF) or 0x55000000, accent and 0x00FFFFFF, Shader.TileMode.CLAMP)
                }
                c.drawRect(0f, 0f, w, h, glow)
                ink = 0xFFFFFFFF.toInt()
                muted = 0xFFA5A5AC.toInt()
            }
        }

        fun load(id: Int) = runCatching { ctx.resources.getFont(id) }.getOrNull() ?: Typeface.SANS_SERIF
        val regular = load(R.font.hind_siliguri_regular)
        val medium = load(R.font.hind_siliguri_medium)
        val bold = load(R.font.hind_siliguri_bold)
        fun paint(size: Float, color: Int, weight: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = when {
                weight >= 700 -> bold
                weight >= 500 -> medium
                else -> regular
            }
            textSize = size
            this.color = color
        }
        fun layout(text: String, p: TextPaint): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, p, WIDTH)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(true)
                .build()
        fun StaticLayout.at(y: Float) {
            c.save()
            c.translate(PAD, y)
            draw(c)
            c.restore()
        }

        // Wordmark and date
        val word = paint(48f, ink, 800)
        c.drawText("Tally", PAD, 128f, word)
        c.drawText(".", PAD + word.measureText("Tally"), 128f, paint(48f, accent, 800))
        c.drawText(q.date.format(QUOTE_DATE), w - PAD, 128f, paint(30f, muted, 500).apply { textAlign = Paint.Align.RIGHT })
        c.drawText("\u201C", PAD - 8f, 330f, paint(230f, accent, 800))

        // Author and source are measured from the bottom; the quote gets everything in between.
        val src = layout(q.source, paint(28f, muted, 400))
        val who = layout("\u2014 " + q.author, paint(40f, ink, 700))
        val srcTop = h - 80f - src.height
        val whoTop = srcTop - 14f - who.height
        src.at(srcTop)
        who.at(whoTop)

        val top = 280f
        val room = whoTop - 40f - top
        var size = 76f
        var body = layout(q.text, paint(size, ink, 500))
        while (body.height > room && size > 16f) {
            size -= 2f
            body = layout(q.text, paint(size, ink, 500))
        }
        body.at(top + (room - body.height).coerceAtLeast(0f) / 2f)
        return bmp
    }
}
