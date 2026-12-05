package com.orchestrator.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Moving highlight over the element. Use on [SkeletonBlock]s, not on real content. */
fun Modifier.shimmer(): Modifier = composed {
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val highlight = MaterialTheme.colorScheme.surfaceContainerLow
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress"
    )
    drawWithContent {
        val width = size.width
        val x = progress * width
        drawRect(
            Brush.linearGradient(
                colors = listOf(base, highlight, base),
                start = Offset(x - width * 0.6f, 0f),
                end = Offset(x, size.height)
            )
        )
    }
}

/** Grey placeholder block with shimmer. */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp = 14.dp,
    shape: Shape = MaterialTheme.shapes.extraSmall
) {
    Box(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .height(height)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, shape)
            .shimmer()
    )
}

/** Placeholder shaped like a list row: optional leading circle and 1-3 text lines. */
@Composable
fun SkeletonListItem(modifier: Modifier = Modifier, lines: Int = 2, leading: Boolean = true) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading) {
            Box(
                Modifier
                    .size(24.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                    .shimmer()
            )
            Spacer(Modifier.width(16.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.7f), height = 16.dp)
            repeat((lines - 1).coerceIn(0, 2)) { i ->
                SkeletonBlock(Modifier.fillMaxWidth(if (i == 0) 0.45f else 0.3f), height = 12.dp)
            }
        }
    }
}

/** [count] skeleton rows, for first load before the cache has data. */
@Composable
fun SkeletonList(modifier: Modifier = Modifier, count: Int = 6, lines: Int = 2, leading: Boolean = true) {
    Column(modifier) {
        repeat(count) { SkeletonListItem(lines = lines, leading = leading) }
    }
}
