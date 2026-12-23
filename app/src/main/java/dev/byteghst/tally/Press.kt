package dev.byteghst.tally

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Gives every clickable, toggleable and selectable inside [content] a rounded press highlight. */
@Composable
fun RoundedPress(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIndication provides PressIndication, content = content)
}

private object PressIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = -1
}

private class PressNode(private val source: InteractionSource) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {

    private val alpha = Animatable(0f)
    private val grow = Animatable(0f)
    private var origin = Offset.Unspecified
    private val path = Path()

    override fun onAttach() {
        coroutineScope.launch {
            alpha.snapTo(0f)
            var growing: Job? = null
            var fading: Job? = null
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> {
                        fading?.cancel()
                        origin = i.pressPosition
                        growing = launch {
                            grow.snapTo(0f)
                            grow.animateTo(1f, tween(220))
                        }
                        launch { alpha.animateTo(1f, tween(80)) }
                    }
                    is FocusInteraction.Focus -> {
                        fading?.cancel()
                        origin = Offset.Unspecified
                        launch { alpha.animateTo(1f, tween(80)) }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel, is FocusInteraction.Unfocus -> {
                        fading = launch {
                            // A quick tap still shows the whole highlight before it fades.
                            growing?.join()
                            alpha.animateTo(0f, tween(220))
                        }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = alpha.value
        if (a <= 0f) return
        // Wide rows reach a little past their text, so it does not touch the rounded edge.
        val out = if (size.width > 240.dp.toPx()) 8.dp.toPx() else 0f
        val r = min(16.dp.toPx(), size.minDimension / 2f)
        val color = currentValueOf(LocalContentColor).copy(alpha = 0.06f * a)
        path.reset()
        path.addRoundRect(RoundRect(-out, 0f, size.width + out, size.height, CornerRadius(r)))
        clipPath(path) {
            drawRect(color, topLeft = Offset(-out, 0f), size = size.copy(width = size.width + out * 2))
            if (origin.isSpecified) {
                val far = hypot(max(origin.x, size.width - origin.x) + out, max(origin.y, size.height - origin.y))
                drawCircle(color, radius = far * grow.value, center = origin)
            }
        }
    }
}
