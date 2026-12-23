package dev.byteghst.tally

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle

/**
 * Typefaces with Tiro Bangla as the Bangla fallback: the Latin font draws what it can, Tiro Bangla draws Bangla, and
 * the system font draws anything else. Tiro Bangla has one weight, so Android emboldens it for heavy styles.
 * The daily quote does not use this; it stays in Hind Siliguri.
 */
object Fonts {
    private val cache = HashMap<String, Typeface>()
    private var bangla: FontFamily? = null

    /** A variable font from res/font at the given weight. */
    fun res(ctx: Context, id: Int, weight: Int): Typeface? = cached(ctx, "res:$id:$weight", weight) {
        Font.Builder(ctx.resources, id).setFontVariationSettings("'wght' $weight").setWeight(weight).build()
    }

    /** A static font from assets. */
    fun asset(ctx: Context, path: String, weight: Int): Typeface? = cached(ctx, "asset:$path:$weight", weight) {
        Font.Builder(ctx.assets, path).setWeight(weight).build()
    }

    @Synchronized
    private fun cached(ctx: Context, key: String, weight: Int, primary: () -> Font): Typeface? =
        cache[key] ?: runCatching {
            val tiro = bangla ?: FontFamily.Builder(Font.Builder(ctx.resources, R.font.tiro_bangla).build()).build()
                .also { bangla = it }
            Typeface.CustomFallbackBuilder(FontFamily.Builder(primary()).build())
                .addCustomFallback(tiro)
                .setSystemFallback("sans-serif")
                .setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
                .build()
        }.getOrNull()?.also { cache[key] = it }
}

/** Lets Compose text use [Fonts]. */
class BanglaFallbackFont(val resId: Int, override val weight: FontWeight) :
    AndroidFont(FontLoadingStrategy.Blocking, Loader, FontVariation.Settings()) {

    override val style: ComposeFontStyle = ComposeFontStyle.Normal

    private object Loader : AndroidFont.TypefaceLoader {
        override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
            val f = font as BanglaFallbackFont
            return Fonts.res(context, f.resId, f.weight.weight)
        }

        override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? = loadBlocking(context, font)
    }
}
