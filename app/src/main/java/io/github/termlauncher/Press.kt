package io.github.termlauncher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Segno del tocco: un fondo arrotondato nel colore del tema, che svanisce al rilascio.
 * [outset] lo fa sporgere ai lati, perché il testo non ne tocchi il bordo.
 */
data class PressGlow(val color: Color, val radius: Dp = 10.dp, val outset: Dp = 8.dp) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(this, interactionSource)
}

private class PressNode(val look: PressGlow, val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val level = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var active = 0
            source.interactions.collect {
                when (it) {
                    is PressInteraction.Press, is FocusInteraction.Focus -> active++
                    is PressInteraction.Release, is PressInteraction.Cancel, is FocusInteraction.Unfocus -> active--
                }
                launch { if (active > 0) level.snapTo(1f) else level.animateTo(0f, tween(250)) }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        if (level.value > 0f) {
            val side = look.outset.toPx()
            drawRoundRect(
                look.color.copy(alpha = 0.2f * level.value), Offset(-side, 0f), Size(size.width + 2 * side, size.height),
                CornerRadius(look.radius.toPx()),
            )
        }
        drawContent()
    }
}
