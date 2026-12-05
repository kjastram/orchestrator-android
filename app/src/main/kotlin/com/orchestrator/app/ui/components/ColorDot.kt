package com.orchestrator.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Small filled circle (calendar colour, event dot). [outlined] draws a ring only. */
@Composable
fun ColorDot(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 10.dp,
    outlined: Boolean = false
) {
    Box(
        modifier
            .size(size)
            .then(
                if (outlined) Modifier.border(2.dp, color, CircleShape)
                else Modifier.background(color, CircleShape)
            )
    )
}

/** Ring around a dot to mark selection (e.g. colour pickers). */
@Composable
fun SelectableColorDot(color: Color, selected: Boolean, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Box(
        modifier
            .size(size)
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                else Modifier
            ),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        ColorDot(color, size = if (selected) size - 8.dp else size)
    }
}
