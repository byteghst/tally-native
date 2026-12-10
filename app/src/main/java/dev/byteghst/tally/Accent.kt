@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------
// Custom accent color. The "Custom" palette keeps the Tally surfaces (black and white) and swaps only the
// primary family (primary, container, their on-colors, inversePrimary, surfaceTint) for one chosen colour.
// No third-party colour library: the tones are derived with plain HSV maths.
// ---------------------------------------------------------------------------

/** The Tally brand orange. It is the starting point of the Custom palette. */
val DEFAULT_ACCENT: Int = 0xFFFF5016.toInt()

/** Ready-made accents shown as swatches in Settings. The first one is the brand orange. */
val AccentPresets: List<Pair<String, Int>> = listOf(
    "Orange" to 0xFFFF5016.toInt(),
    "Red" to 0xFFE53935.toInt(),
    "Pink" to 0xFFD81B60.toInt(),
    "Purple" to 0xFF8E24AA.toInt(),
    "Indigo" to 0xFF3F51B5.toInt(),
    "Blue" to 0xFF1E88E5.toInt(),
    "Teal" to 0xFF00897B.toInt(),
    "Green" to 0xFF43A047.toInt(),
    "Amber" to 0xFFFFB300.toInt(),
    "Slate" to 0xFF607D8B.toInt()
)

private fun hsvOf(argb: Int): FloatArray {
    val a = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, a)
    return a
}

private fun colorFromHsv(h: Float, s: Float, v: Float): Int =
    android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))

/** Black or white, whichever reads better on [argb]. */
private fun onColor(argb: Int): Color = if (Color(argb).luminance() > 0.179f) Color.Black else Color.White

/**
 * The accent adjusted so it stays readable as text and as a button fill: on white it is darkened until its luminance
 * is at most 0.2 (about the brand orange's light tone); on black it is lightened until it is at least 0.2.
 */
private fun readable(accent: Int, dark: Boolean): Int {
    val a = hsvOf(accent)
    var s = a[1]
    var v = a[2]
    var c = accent
    var guard = 0
    if (dark) {
        while (Color(c).luminance() < 0.2f && guard++ < 40) {
            v = (v + 0.03f).coerceAtMost(1f)
            s = (s - 0.01f).coerceAtLeast(0f)
            c = colorFromHsv(a[0], s, v)
        }
    } else {
        while (Color(c).luminance() > 0.2f && guard++ < 40) {
            v = (v - 0.03f).coerceAtLeast(0f)
            c = colorFromHsv(a[0], s, v)
        }
    }
    return c
}

/** Builds the Custom scheme: [base] (the Tally light or dark scheme) with the primary family replaced by [accent]. */
fun accentScheme(base: ColorScheme, accent: Int, dark: Boolean): ColorScheme {
    val a = hsvOf(accent)
    val h = a[0]
    val s = a[1]
    val forLight = readable(accent, dark = false)
    val forDark = readable(accent, dark = true)
    val primary = if (dark) forDark else forLight
    val inverse = if (dark) forLight else forDark
    val container = if (dark) colorFromHsv(h, s * 0.9f, 0.30f) else colorFromHsv(h, s * 0.22f, 1f)
    val onContainer = if (dark) colorFromHsv(h, s * 0.2f, 1f) else colorFromHsv(h, s, 0.22f)
    return base.copy(
        primary = Color(primary),
        onPrimary = onColor(primary),
        primaryContainer = Color(container),
        onPrimaryContainer = Color(onContainer),
        inversePrimary = Color(inverse),
        surfaceTint = Color(primary)
    )
}

/** "FF5016" or "#ff5016" to an opaque ARGB int, or null when it is not six hex digits. */
fun parseHex(text: String): Int? {
    val t = text.trim().removePrefix("#")
    if (t.length != 6) return null
    val rgb = t.toIntOrNull(16) ?: return null
    return 0xFF000000.toInt() or rgb
}

private fun hexOf(argb: Int): String = "%06X".format(argb and 0xFFFFFF)

// ---------------------------------------------------------------------------
// Settings UI
// ---------------------------------------------------------------------------

@Composable
private fun AccentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onDone,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Swatches, hue / saturation / brightness sliders and a hex box. Every change is applied and saved at once. */
@Composable
fun AccentPicker() {
    val cs = MaterialTheme.colorScheme
    val accent = Store.accent
    var h by remember { mutableStateOf(hsvOf(accent)[0]) }
    var s by remember { mutableStateOf(hsvOf(accent)[1]) }
    var v by remember { mutableStateOf(hsvOf(accent)[2]) }
    var hex by remember { mutableStateOf(hexOf(accent)) }

    // A swatch, the hex box or anything else that changes the accent moves the sliders and the box to match.
    LaunchedEffect(accent) {
        if (colorFromHsv(h, s, v) != accent) {
            val a = hsvOf(accent)
            h = a[0]
            s = a[1]
            v = a[2]
        }
        if (parseHex(hex) != accent) hex = hexOf(accent)
    }

    // The sliders only change the preview while dragging; the whole app re-themes once, when the finger lifts.
    val live = colorFromHsv(h, s, v)
    val commit = { Store.applyAccent(colorFromHsv(h, s, v)) }

    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text("Accent color", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        Text(
            "Buttons, highlights and the main cards use it. Surfaces stay black and white.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(vertical = Space.xxs),
            horizontalArrangement = Arrangement.spacedBy(Space.xs)
        ) {
            for ((name, argb) in AccentPresets) {
                val sel = argb == accent
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Color(argb))
                        .border(if (sel) 3.dp else 1.dp, if (sel) cs.onSurface else cs.outlineVariant, CircleShape)
                        .selectable(selected = sel, role = Role.RadioButton, onClick = { Store.applyAccent(argb) })
                        .semantics { contentDescription = name }
                )
            }
        }
        AccentSlider("Hue", h, 0f..360f, { h = it }, commit)
        AccentSlider("Saturation", s, 0f..1f, { s = it }, commit)
        AccentSlider("Brightness", v, 0.2f..1f, { v = it }, commit)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Surface(shape = CircleShape, color = Color(live), contentColor = onColor(live)) {
                Text(
                    "Preview",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = Space.m, vertical = Space.s)
                )
            }
            TField(
                hex,
                { t ->
                    hex = t
                    parseHex(t)?.let { Store.applyAccent(it) }
                },
                "Hex color",
                modifier = Modifier.weight(1f),
                keyboard = KeyboardType.Ascii
            )
        }
    }
}
