package com.orchestrator.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.orchestrator.app.ui.theme.Motion

/**
 * One side of a [SwipeableRow].
 * @param dismiss true = the row stays swiped away (the caller removes it, e.g. delete);
 *   false = it springs back after [onSwipe] (e.g. complete, snooze).
 */
@Immutable
data class SwipeAction(
    val icon: ImageVector,
    val label: String,
    val background: Color,
    val contentColor: Color = Color.White,
    val dismiss: Boolean = false,
    val onSwipe: () -> Unit
)

/**
 * Row with swipe actions. [startAction] is revealed by swiping right (start to end),
 * [endAction] by swiping left. Haptic tick when the threshold is crossed, confirm/reject
 * haptic when the action fires. Key the row by item id in lazy lists. Swipe state is not
 * saved, so a row that leaves the list and comes back (e.g. delete + Undo) starts Settled.
 */
@Composable
fun SwipeableRow(
    modifier: Modifier = Modifier,
    startAction: SwipeAction? = null,
    endAction: SwipeAction? = null,
    thresholdFraction: Float = 0.35f,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val haptics = rememberHaptics()
    val currentStart by rememberUpdatedState(startAction)
    val currentEnd by rememberUpdatedState(endAction)
    // Plain remember, not rememberSwipeToDismissBoxState: that one is saveable, and lazy lists
    // keep saved state per key, so a row restored by Undo would come back dismissed and fire
    // its delete again. A fresh state per composition always starts Settled.
    val density = LocalDensity.current
    val state = remember(density) {
        SwipeToDismissBoxState(
            initialValue = SwipeToDismissBoxValue.Settled,
            density = density,
            positionalThreshold = { total -> total * thresholdFraction }
        )
    }

    // Threshold crossing feedback.
    LaunchedEffect(state.targetValue) {
        if (state.targetValue != SwipeToDismissBoxValue.Settled) haptics.threshold()
    }
    // Fire the action once the row settles on a side.
    LaunchedEffect(state.currentValue) {
        val action = when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> currentStart
            SwipeToDismissBoxValue.EndToStart -> currentEnd
            SwipeToDismissBoxValue.Settled -> null
        } ?: return@LaunchedEffect
        if (action.dismiss) haptics.reject() else haptics.confirm()
        action.onSwipe()
        if (!action.dismiss) state.reset()
    }

    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = enabled && startAction != null,
        enableDismissFromEndToStart = enabled && endAction != null,
        gesturesEnabled = enabled,
        backgroundContent = {
            val direction = state.dismissDirection
            val action = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> startAction
                SwipeToDismissBoxValue.EndToStart -> endAction
                SwipeToDismissBoxValue.Settled -> null
            }
            val armed = state.targetValue != SwipeToDismissBoxValue.Settled
            val bg by animateColorAsState(
                targetValue = when {
                    action == null -> Color.Transparent
                    armed -> action.background
                    else -> action.background.copy(alpha = 0.55f)
                },
                animationSpec = Motion.standard(Motion.SHORT_4),
                label = "swipeBg"
            )
            val iconScale by animateFloatAsState(
                targetValue = if (armed) 1.15f else 0.85f,
                animationSpec = Motion.bouncy(),
                label = "swipeIcon"
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bg, MaterialTheme.shapes.medium)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (direction == SwipeToDismissBoxValue.EndToStart) {
                    Arrangement.End
                } else {
                    Arrangement.Start
                }
            ) {
                if (action != null) {
                    if (direction == SwipeToDismissBoxValue.EndToStart) {
                        Text(action.label, color = action.contentColor, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.width(12.dp))
                    }
                    Icon(
                        action.icon,
                        contentDescription = action.label,
                        tint = action.contentColor,
                        modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                    )
                    if (direction == SwipeToDismissBoxValue.StartToEnd) {
                        Spacer(Modifier.width(12.dp))
                        Text(action.label, color = action.contentColor, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    ) {
        Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
            Row(verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}
