@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * "Update available" popup. Shown over the app when a newer build exists on GitHub Releases, unless the person already
 * chose "Maybe later" for that build (remembered per build, so the next build asks again). A manual "Check for updates"
 * in Settings clears that choice. "Update now" opens the APK link and hides the popup until the next launch.
 */
@Composable
fun UpdateDialog() {
    val u = Store.update
    val uri = LocalUriHandler.current
    var openedBuild by rememberSaveable { mutableStateOf(0) }
    if (u != null && u.build > Store.updateDismissed && u.build != openedBuild) {
        UpdateCard(
            u,
            onLater = { Store.dismissUpdate(u.build) },
            onUpdate = {
                openedBuild = u.build
                uri.openUri(u.url)
            }
        )
    }
}

@Composable
private fun UpdateCard(u: UpdateInfo, onLater: () -> Unit, onUpdate: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val motion = rememberAnimationsEnabled()
    val intro = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { if (motion) intro.animateTo(1f, Motion.spatial()) }
    val pulseClock = rememberInfiniteTransition(label = "updatePulse")
    val pulse by pulseClock.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "updatePulseScale"
    )
    val notes = u.notes.trim().ifEmpty { "Improvements and fixes." }

    Dialog(onDismissRequest = onLater, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().widthIn(max = 460.dp).graphicsLayer {
                alpha = intro.value.coerceIn(0f, 1f)
                val k = 0.92f + 0.08f * intro.value
                scaleX = k
                scaleY = k
            },
            shape = RoundedCornerShape(Radius.xl),
            color = cs.surface
        ) {
            Column {
                // Header: accent gradient with two soft circles, and the brand mark on a black tile that gently pulses.
                Box(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(cs.primary, cs.primaryContainer)))
                        .drawBehind {
                            drawCircle(Color.White.copy(alpha = 0.10f), radius = size.width * 0.38f, center = Offset(size.width * 0.92f, size.height * 0.05f))
                            drawCircle(Color.White.copy(alpha = 0.08f), radius = size.width * 0.26f, center = Offset(size.width * 0.06f, size.height * 0.96f))
                        }
                        .padding(vertical = Space.l),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .graphicsLayer {
                                    val k = if (motion) pulse else 1f
                                    scaleX = k
                                    scaleY = k
                                }
                                .size(96.dp).clip(RoundedCornerShape(28.dp)).background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            // The logo draws its bars in the theme's onSurface colour; on the black tile they must be white.
                            MaterialTheme(colorScheme = cs.copy(onSurface = Color.White)) {
                                TallyLogo(56.dp, animated = true)
                            }
                        }
                        Spacer(Modifier.height(Space.s))
                        Pill("NEW  ·  1.0.${u.build}", Color.Black.copy(alpha = 0.30f), Color.White)
                    }
                }
                Column(Modifier.padding(Space.l), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Update available",
                        style = MaterialTheme.typography.headlineMedium, color = cs.onSurface, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(Space.xxs))
                    Text(
                        "Tally 1.0.${u.build} is ready to install. You are on 1.0.${BuildConfig.BUILD_NUMBER}.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(Space.m))
                    Panel(color = cs.surfaceContainerLow, corner = Radius.l, padding = Space.m) {
                        Text("WHAT'S NEW", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                        Spacer(Modifier.height(Space.xxs))
                        Text(
                            notes,
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurface,
                            maxLines = 6, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(Space.m))
                    ExpressiveButton("Update now", onUpdate, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Space.xs))
                    ExpressiveButton("Maybe later", onLater, Modifier.fillMaxWidth(), kind = BtnKind.Tonal)
                    Spacer(Modifier.height(Space.s))
                    Text(
                        "Installs over the current app. Your data stays.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
