package com.jumergeconflict.omnipay.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * Every control that can be pressed gets one of these. A quick tap lasts about 50 ms, which is over before Material's spring has moved
 * anything, so this keeps the control looking pressed long enough for the spring to be seen. The tap itself isn't delayed.
 */
@Composable
fun rememberTouch(): MutableInteractionSource {
    val scope = rememberCoroutineScope()
    return remember { HeldTouch(scope) }
}

internal class HeldTouch(private val scope: CoroutineScope, private val now: () -> Long = System::nanoTime) : MutableInteractionSource {
    override val interactions = MutableSharedFlow<Interaction>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val since = mutableMapOf<PressInteraction.Press, Long>()

    override suspend fun emit(interaction: Interaction) { tryEmit(interaction) }

    override fun tryEmit(interaction: Interaction): Boolean {
        val press = when (interaction) {
            is PressInteraction.Press -> { since[interaction] = now(); null }
            is PressInteraction.Release -> interaction.press
            is PressInteraction.Cancel -> interaction.press
            else -> null
        }
        val left = press?.let { since.remove(it) }?.let { HOLD_MS - (now() - it) / 1_000_000 } ?: 0
        if (left <= 0) return interactions.tryEmit(interaction)
        scope.launch { delay(left); interactions.tryEmit(interaction) }
        return true
    }

    companion object { const val HOLD_MS = 160L }
}

/** A small springy press, for controls that Material doesn't give a changing shape. */
@Composable
fun Modifier.bouncy(touch: MutableInteractionSource, to: Float = 0.95f): Modifier {
    if (LocalReducedMotion.current) return this
    val pressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) to else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Controls side by side that share the width, like Material's button group: the pressed one grows and its neighbours make room. */
@Composable
fun SpringRow(count: Int, gap: Dp, modifier: Modifier = Modifier, grow: Float = 0.15f, item: @Composable RowScope.(Int, MutableInteractionSource, Modifier) -> Unit) {
    val still = LocalReducedMotion.current
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) {
        repeat(count) { i ->
            val touch = rememberTouch()
            val pressed by touch.collectIsPressedAsState()
            val weight by animateFloatAsState(if (pressed && !still) 1f + grow else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "width")
            item(i, touch, Modifier.weight(weight.coerceAtLeast(0.5f)))
        }
    }
}

/** Waiting. Changes shape as it turns, or is a plain ring when there should be less movement. */
@Composable
fun Loading(modifier: Modifier = Modifier, color: Color = LoadingIndicatorDefaults.indicatorColor) {
    if (LocalReducedMotion.current) CircularProgressIndicator(modifier, color) else LoadingIndicator(modifier, color)
}
