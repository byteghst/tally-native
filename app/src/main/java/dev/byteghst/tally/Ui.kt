@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.foundation.text.TextAutoSize
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// ---------------------------------------------------------------------------
// Theme: Material 3 Expressive (material3 1.5.x), same engine as PermLens.
// Three palettes: the Tally brand scheme (black, white and orange #FF5016, the default),
// Material You on Android 12+, or Custom: the Tally surfaces with an accent colour the user picks (Accent.kt).
// ---------------------------------------------------------------------------

private val LightScheme = lightColorScheme(
    primary = Color(0xFFD93C0A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBCF),
    onPrimaryContainer = Color(0xFF3B0D00),
    inversePrimary = Color(0xFFFF5016),
    secondary = Color(0xFF5C5C5C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEBEBEB),
    onSecondaryContainer = Color(0xFF1A1A1A),
    tertiary = Color(0xFF2F6B3C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC6EFCB),
    onTertiaryContainer = Color(0xFF00210C),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF0A0A0A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0A0A0A),
    surfaceVariant = Color(0xFFEDEDED),
    onSurfaceVariant = Color(0xFF4A4A4A),
    surfaceTint = Color(0xFFD93C0A),
    inverseSurface = Color(0xFF121212),
    inverseOnSurface = Color(0xFFF5F5F5),
    outline = Color(0xFF767676),
    outlineVariant = Color(0xFFD6D6D6),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE6E6E6),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceContainer = Color(0xFFF1F1F1),
    surfaceContainerHigh = Color(0xFFEBEBEB),
    surfaceContainerHighest = Color(0xFFE4E4E4)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFF5016),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF4A1A09),
    onPrimaryContainer = Color(0xFFFFDBCF),
    inversePrimary = Color(0xFFD93C0A),
    secondary = Color(0xFFC9C9C9),
    onSecondary = Color(0xFF1A1A1A),
    secondaryContainer = Color(0xFF262626),
    onSecondaryContainer = Color(0xFFF2F2F2),
    tertiary = Color(0xFFA5D395),
    onTertiary = Color(0xFF0F3909),
    tertiaryContainer = Color(0xFF1F3F1A),
    onTertiaryContainer = Color(0xFFC0F0B0),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF262626),
    onSurfaceVariant = Color(0xFFB8B8B8),
    surfaceTint = Color(0xFFFF5016),
    inverseSurface = Color(0xFFF2F2F2),
    inverseOnSurface = Color(0xFF1A1A1A),
    outline = Color(0xFF7A7A7A),
    outlineVariant = Color(0xFF2E2E2E),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2A2A2A),
    surfaceDim = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF242424)
)

/** One spacing scale for every screen. */
object Space {
    val xxs = 4.dp
    val xs = 8.dp
    val s = 12.dp
    val m = 16.dp
    val l = 24.dp
    val xl = 32.dp
}

/** One corner-radius scale: small chips and fields, cards, big cards. */
object Radius {
    val s = 12.dp
    val m = 20.dp
    val l = 28.dp
    val xl = 36.dp
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    largeIncreased = RoundedCornerShape(32.dp),
    extraLarge = RoundedCornerShape(40.dp),
    extraLargeIncreased = RoundedCornerShape(48.dp),
    extraExtraLarge = RoundedCornerShape(64.dp)
)

/**
 * Fonts: Bricolage Grotesque for headings and numbers, Figtree for everything else.
 * Both are variable fonts downloaded into res/font by CI (scripts/fetch-fonts.sh).
 */
internal val HeadingFont = FontFamily(
    Font(R.font.bricolage_grotesque, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.bricolage_grotesque, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.bricolage_grotesque, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    Font(R.font.bricolage_grotesque, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800)))
)

internal val BodyFont = FontFamily(
    Font(R.font.figtree, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.figtree, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.figtree, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.figtree, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))
)

/** The daily quote's font, Bangla and English. */
internal val QuoteFont = FontFamily(
    Font(R.font.hind_siliguri_regular, FontWeight.Normal),
    Font(R.font.hind_siliguri_medium, FontWeight.Medium),
    Font(R.font.hind_siliguri_bold, FontWeight.Bold)
)

// Bricolage and Figtree have no Bengali glyphs, so those characters come from the system font. Keeping the half-leading
// (Trim.None) and centring the line stops their taller marks being cut off in tight line boxes.
private val TallLineStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private fun TextStyle.body(weight: FontWeight? = null): TextStyle =
    copy(fontFamily = BodyFont, fontWeight = weight ?: fontWeight, lineHeightStyle = TallLineStyle)

private fun TextStyle.heading(weight: FontWeight): TextStyle =
    copy(fontFamily = HeadingFont, fontWeight = weight, lineHeightStyle = TallLineStyle)

private val AppTypography: Typography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.heading(FontWeight.ExtraBold),
        displayMedium = t.displayMedium.heading(FontWeight.ExtraBold),
        displaySmall = t.displaySmall.heading(FontWeight.Bold).copy(letterSpacing = (-0.5).sp),
        headlineLarge = t.headlineLarge.heading(FontWeight.Bold),
        headlineMedium = t.headlineMedium.heading(FontWeight.Bold),
        headlineSmall = t.headlineSmall.heading(FontWeight.SemiBold),
        titleLarge = t.titleLarge.heading(FontWeight.SemiBold),
        titleMedium = t.titleMedium.body(FontWeight.SemiBold),
        titleSmall = t.titleSmall.body(FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.body(),
        bodyMedium = t.bodyMedium.body(),
        bodySmall = t.bodySmall.body(),
        labelLarge = t.labelLarge.body(FontWeight.SemiBold),
        labelMedium = t.labelMedium.body(FontWeight.SemiBold),
        labelSmall = t.labelSmall.body(FontWeight.Medium)
    )
}

@Composable
fun isDark(): Boolean = when (Store.themeMode) {
    1 -> false
    2 -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun TallyTheme(content: @Composable () -> Unit) {
    val dark = isDark()
    val ctx = LocalContext.current
    val accent = Store.accent
    val scheme = if (Store.palette == 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (Store.palette == 2) {
        remember(dark, accent) { accentScheme(if (dark) DarkScheme else LightScheme, accent, dark) }
    } else if (dark) {
        DarkScheme
    } else {
        LightScheme
    }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        shapes = AppShapes,
        typography = AppTypography,
        content = content
    )
}

// ---------------------------------------------------------------------------
// Motion: the springs of MotionScheme.expressive(), for custom animations.
// ---------------------------------------------------------------------------

object Motion {
    fun <T> spatial(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)
    fun <T> fastSpatial(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f)
    fun <T> effects(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)
}

/** Spring fade + slide-up, played once when the element first appears. */
fun Modifier.entrance(index: Int): Modifier = composed {
    val motion = rememberAnimationsEnabled()
    val a = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (!motion) return@LaunchedEffect
        delay(if (index < 10) index * 45L else 0L)
        a.animateTo(1f, Motion.spatial())
    }
    Modifier.graphicsLayer {
        alpha = a.value.coerceIn(0f, 1f)
        translationY = (1f - a.value) * 48f
    }
}

// ---------------------------------------------------------------------------
// Semantic colors
// ---------------------------------------------------------------------------

@Immutable
class Tone(val accent: Color, val container: Color, val onContainer: Color)

@Composable
fun typeTone(type: String): Tone {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    return when (type) {
        "weekly" -> if (dark) Tone(Color(0xFFF2B84B), Color(0xFF4A3800), Color(0xFFFFE08A))
        else Tone(Color(0xFFC98B12), Color(0xFFFFE9B5), Color(0xFF4A3500))
        "monthly" -> Tone(cs.primary, cs.primaryContainer, cs.onPrimaryContainer)
        else -> Tone(cs.tertiary, cs.tertiaryContainer, cs.onTertiaryContainer)
    }
}

@Composable
fun priorityTone(p: String): Tone {
    val cs = MaterialTheme.colorScheme
    return when (p) {
        "high" -> Tone(cs.error, cs.errorContainer, cs.onErrorContainer)
        "low" -> Tone(cs.outline, cs.surfaceContainerHighest, cs.onSurfaceVariant)
        else -> typeTone("weekly")
    }
}

@Composable
fun scoreColor(pct: Double?): Color {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    return when {
        pct == null -> cs.onSurfaceVariant
        pct >= 75 -> if (dark) Color(0xFF5FC092) else Color(0xFF2F7D5B)
        pct >= 50 -> if (dark) Color(0xFFF2B84B) else Color(0xFFC98B12)
        else -> if (dark) Color(0xFFF07496) else Color(0xFFC9486B)
    }
}

// ---------------------------------------------------------------------------
// Frame: large flexible collapsing top app bar + body. Every screen uses this.
// ---------------------------------------------------------------------------

@Composable
fun ScreenFrame(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    logo: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    body: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val subtitleContent: (@Composable () -> Unit)? = if (subtitle != null) {
        { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    } else {
        null
    }
    Box(modifier.fillMaxSize().background(cs.surface)) {
        Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
            LargeFlexibleTopAppBar(
                title = {
                    // Shrinks a long title (e.g. the home greeting) so it stays whole on one line.
                    Text(
                        title,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = 14.sp,
                            maxFontSize = LocalTextStyle.current.fontSize,
                            stepSize = 0.5.sp
                        )
                    )
                },
                subtitle = subtitleContent,
                navigationIcon = {
                    if (onBack != null) {
                        FilledTonalIconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    } else if (logo) {
                        TallyLogo(30.dp, modifier = Modifier.padding(start = Space.m, end = Space.xxs))
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = cs.surface,
                    scrolledContainerColor = cs.surfaceContainer
                ),
                scrollBehavior = scroll
            )
            body()
        }
        overlay()
    }
}

// ---------------------------------------------------------------------------
// Components
// ---------------------------------------------------------------------------

/** Clickable tonal surface whose corners morph and which squishes slightly while pressed. */
@Composable
fun PressSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    restCorner: Dp = Radius.m,
    pressedCorner: Dp = Radius.s,
    content: @Composable () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) pressedCorner else restCorner, Motion.fastSpatial(), label = "corner")
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, Motion.spatial(), label = "scale")
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = color,
        interactionSource = src,
        content = content
    )
}

/** Plain (non-clickable) rounded tonal panel. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    corner: Dp = Radius.l,
    padding: Dp = Space.m,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(modifier = modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(corner), color = color) {
        Column(Modifier.padding(padding), content = content)
    }
}

enum class BtnKind { Filled, Tonal, Danger }

@Composable
fun ExpressiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.Filled,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val size = ButtonDefaults.MediumContainerHeight
    val click: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }
    val padding = ButtonDefaults.contentPaddingFor(size, hasStartIcon = icon != null)
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(size)))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        }
        Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
    when (kind) {
        BtnKind.Filled -> Button(
            onClick = click, enabled = enabled, shapes = ButtonDefaults.shapes(),
            modifier = modifier.heightIn(size), contentPadding = padding, content = content
        )
        BtnKind.Tonal -> FilledTonalButton(
            onClick = click, enabled = enabled, shapes = ButtonDefaults.shapes(),
            modifier = modifier.heightIn(size), contentPadding = padding, content = content
        )
        BtnKind.Danger -> Button(
            onClick = click, enabled = enabled, shapes = ButtonDefaults.shapes(),
            modifier = modifier.heightIn(size),
            colors = ButtonDefaults.buttonColors(containerColor = cs.errorContainer, contentColor = cs.onErrorContainer),
            contentPadding = padding, content = content
        )
    }
}

/** Official connected button group: toggle buttons whose shapes morph when pressed and checked. */
@Composable
fun ConnectedGroup(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        options.forEachIndexed { i, label ->
            ToggleButton(
                checked = i == selected,
                onCheckedChange = {
                    if (i != selected) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(i)
                    }
                },
                modifier = Modifier.weight(1f),
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = Space.xs, top = Space.s, bottom = Space.xxs)
    )
}

@Composable
fun Pill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = CircleShape, color = container, contentColor = content) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Space.s, vertical = 6.dp)
        )
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TallyLogo(88.dp, animated = true)
        Spacer(Modifier.height(Space.m))
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.xxs))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/** Something went wrong or something is missing: a muted, flat logo, a short message and an optional retry. */
@Composable
fun ErrorState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = Space.l),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TallyLogo(72.dp, tint = cs.outline)
        Spacer(Modifier.height(Space.m))
        Text(title, style = MaterialTheme.typography.titleLarge, color = cs.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(Space.xxs))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Space.m))
            ExpressiveButton(actionLabel, onAction, kind = BtnKind.Tonal)
        }
    }
}

// ---------------------------------------------------------------------------
// Skeletons: shimmering placeholders with the same size as the real content, so nothing jumps when data arrives.
// ---------------------------------------------------------------------------

fun Modifier.shimmer(): Modifier = composed {
    val cs = MaterialTheme.colorScheme
    val base = cs.surfaceContainerHigh
    val glow = cs.surfaceContainerHighest
    val motion = rememberAnimationsEnabled()
    val phase = if (motion) {
        rememberInfiniteTransition(label = "shimmer").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
            label = "shimmerPhase"
        )
    } else {
        null
    }
    drawBehind {
        val w = size.width.coerceAtLeast(1f)
        val x = w * (-1f + 3f * (phase?.value ?: 0.5f))
        drawRect(Brush.linearGradient(listOf(base, glow, base), start = Offset(x, 0f), end = Offset(x + w, 0f)))
    }
}

@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, corner: Dp = Radius.s) {
    Box(modifier.clip(RoundedCornerShape(corner)).shimmer())
}

/** Same footprint as ExamRow and DeadlineRow. */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.m)).background(cs.surfaceContainerLow).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeletonBlock(Modifier.size(56.dp), 18.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(16.dp), 8.dp)
            Spacer(Modifier.height(Space.xs))
            SkeletonBlock(Modifier.fillMaxWidth(0.35f).height(12.dp), 6.dp)
        }
    }
}

@Composable
fun SkeletonRows(count: Int, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s)) {
        repeat(count) { SkeletonRow() }
    }
}

/** Pull-to-refresh whose indicator is the Tally logo; it loops while a sync is running. */
@Composable
fun TallyRefreshBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val state = rememberPullToRefreshState()
    val loading = Store.loading
    PullToRefreshBox(
        isRefreshing = loading,
        onRefresh = { Store.sync() },
        modifier = modifier,
        state = state,
        indicator = {
            Box(
                Modifier.align(Alignment.TopCenter).graphicsLayer {
                    val f = if (loading) 1f else state.distanceFraction
                    translationY = f.coerceIn(0f, 1.3f) * 64.dp.toPx() - size.height
                    alpha = f.coerceIn(0f, 1f)
                }
            ) {
                Surface(shape = CircleShape, color = cs.surfaceContainerHigh, shadowElevation = 3.dp) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        TallyLogo(28.dp, animated = loading, loop = loading, contentDescription = if (loading) "Syncing" else null)
                    }
                }
            }
        }
    ) { content() }
}

@Composable
fun TallyDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier.padding(vertical = Space.xxs), thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

/** Big number tile with a count-up animation. */
@Composable
fun StatTile(
    value: Double,
    label: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    suffix: String = ""
) {
    var target by remember { mutableStateOf(0f) }
    LaunchedEffect(value) { target = value.toFloat() }
    val v by animateFloatAsState(target, tween(700, easing = FastOutSlowInEasing), label = "stat")
    Column(
        modifier.clip(RoundedCornerShape(Radius.m)).background(container).padding(vertical = Space.m, horizontal = Space.xs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(num(v.toDouble()) + suffix, color = content, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = content.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Animated progress ring. */
@Composable
fun Donut(fraction: Float, track: Color, color: Color, modifier: Modifier = Modifier, stroke: Dp = 14.dp) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(fraction) { p.animateTo(fraction.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        val sw = stroke.toPx()
        val inset = sw / 2f
        val sz = Size(size.width - sw, size.height - sw)
        drawArc(track, 0f, 360f, false, topLeft = Offset(inset, inset), size = sz, style = Stroke(sw))
        drawArc(color, -90f, 360f * p.value, false, topLeft = Offset(inset, inset), size = sz, style = Stroke(sw, cap = StrokeCap.Round))
    }
}

/** Live countdown driven by a once-a-second clock that only this composable observes. */
@Composable
fun nowTicker(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(1000L - System.currentTimeMillis() % 1000L)
        value = System.currentTimeMillis()
    }
}

// ---------------------------------------------------------------------------
// Toast
// ---------------------------------------------------------------------------

class ToastState {
    var text by mutableStateOf("")
    var tick by mutableStateOf(0)
    var shown by mutableStateOf(false)
    fun show(t: String) {
        text = t
        tick++
        shown = true
    }
}

@Composable
fun ToastHost(modifier: Modifier = Modifier) {
    val s = Store.toast
    LaunchedEffect(s.tick) {
        if (s.tick > 0) {
            delay(2600)
            s.shown = false
        }
    }
    AnimatedVisibility(
        visible = s.shown,
        modifier = modifier,
        enter = slideInVertically(Motion.spatial<IntOffset>()) { it } + fadeIn(tween(200)) + scaleIn(initialScale = 0.85f),
        exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200))
    ) {
        val cs = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(Radius.m),
            color = cs.inverseSurface,
            contentColor = cs.inverseOnSurface,
            shadowElevation = 6.dp
        ) {
            Text(
                s.text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Form fields
// ---------------------------------------------------------------------------

@Composable
fun TField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    password: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(Radius.m),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh,
            unfocusedContainerColor = cs.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun NumField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    TField(value, onChange, label, modifier, keyboard = KeyboardType.Decimal)
}

@Composable
private fun FieldBox(label: String, value: String, onClick: () -> Unit, modifier: Modifier, onClear: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = RoundedCornerShape(Radius.m),
        color = cs.surfaceContainerHigh
    ) {
        Row(Modifier.padding(start = Space.m, top = 10.dp, bottom = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
            }
            if (onClear != null) {
                IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
            }
        }
    }
}

@Composable
fun DateField(label: String, value: String?, onPick: (String?) -> Unit, modifier: Modifier = Modifier, clearable: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    FieldBox(
        label, value?.let { prettyDate(it) } ?: "Not set", { open = true }, modifier,
        if (clearable && value != null) ({ onPick(null) }) else null
    )
    if (open) {
        val initial = value?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val st = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let {
                        onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }
        ) { DatePicker(state = st) }
    }
}

@Composable
fun TimeField(label: String, value: String?, onPick: (String?) -> Unit, modifier: Modifier = Modifier, clearable: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    FieldBox(
        label, value?.let { prettyTime(it) } ?: "Not set", { open = true }, modifier,
        if (clearable && value != null) ({ onPick(null) }) else null
    )
    if (open) {
        val t = value?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() } ?: java.time.LocalTime.of(9, 0)
        val st = rememberTimePickerState(initialHour = t.hour, initialMinute = t.minute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    onPick(String.format(java.util.Locale.US, "%02d:%02d:00", st.hour, st.minute))
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
            text = { TimePicker(state = st) }
        )
    }
}
