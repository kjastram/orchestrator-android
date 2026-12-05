package com.orchestrator.app.ui.todos

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orchestrator.app.data.model.TaskCategory
import com.orchestrator.app.ui.components.ColorDot
import com.orchestrator.app.ui.theme.Motion

/**
 * Categories have no colour on the backend, so each gets a stable colour from its id.
 * Two tuned sets so the dots read on both light and dark surfaces.
 */
object CategoryColors {
    private val light = listOf(
        0xFF3F6AE0, 0xFF1E8A6E, 0xFFC2571A, 0xFF9B4DCA,
        0xFFC23B6B, 0xFF0B8BA8, 0xFF8A7A12, 0xFF5E6B7D
    ).map { Color(it) }
    private val dark = listOf(
        0xFF8FA9FF, 0xFF6FD3B0, 0xFFFFA26B, 0xFFD3A0F5,
        0xFFFF8FB4, 0xFF6CD2EE, 0xFFE3CF62, 0xFFAEB9C9
    ).map { Color(it) }

    fun index(categoryId: String): Int = Math.floorMod(categoryId.hashCode(), light.size)

    @Composable
    fun of(categoryId: String?): Color {
        if (categoryId == null) return MaterialTheme.colorScheme.outline
        val palette = if (isSystemInDarkTheme()) dark else light
        return palette[index(categoryId)]
    }
}

/**
 * Round checkbox: ring in [tint]; checking fills it with a springy pop and draws the check
 * stroke progressively. 48dp touch target around a [size] circle.
 */
@Composable
fun TodoCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 22.dp,
    label: String? = null
) {
    val fill by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = Motion.bouncy(),
        label = "checkFill"
    )
    val draw by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = Motion.emphasized(if (checked) Motion.MEDIUM_2 else Motion.SHORT_3),
        label = "checkDraw"
    )
    val ring by animateColorAsState(
        targetValue = if (checked) tint else tint.copy(alpha = 0.75f),
        animationSpec = Motion.standard(Motion.SHORT_4),
        label = "checkRing"
    )
    val checkColor = MaterialTheme.colorScheme.surface
    val path = remember { Path() }
    val segment = remember { Path() }
    val measure = remember { PathMeasure() }
    Box(
        modifier
            .size(48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 20.dp),
                role = Role.Checkbox,
                onClick = { onCheckedChange(!checked) }
            )
            .semantics {
                stateDescription = if (checked) "Done" else "Not done"
                if (label != null) contentDescription = label
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2f
            val strokeW = 2.dp.toPx()
            // Ring
            drawCircle(ring, radius = r - strokeW / 2f, style = Stroke(strokeW))
            // Fill pops from the centre (overshoots slightly with the spring).
            if (fill > 0.001f) drawCircle(tint, radius = (r * fill.coerceAtMost(1.08f)).coerceAtMost(r + 1f))
            // Check stroke
            if (draw > 0.001f) {
                path.reset()
                val w = this.size.width
                path.moveTo(w * 0.27f, w * 0.52f)
                path.lineTo(w * 0.44f, w * 0.68f)
                path.lineTo(w * 0.74f, w * 0.36f)
                measure.setPath(path, false)
                segment.reset()
                measure.getSegment(0f, measure.length * draw, segment, true)
                drawPath(
                    segment, checkColor,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
    }
}

/**
 * Chip showing the chosen category (with its colour dot); tap opens a menu of categories plus
 * "No category".
 */
@Composable
fun CategoryChip(
    categoryId: String?,
    categories: List<TaskCategory>,
    onCategoryChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Category"
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = categories.firstOrNull { it.id == categoryId }
    Box(modifier) {
        FilterChip(
            selected = current != null,
            onClick = { open = true },
            label = { Text(current?.name ?: placeholder) },
            leadingIcon = {
                if (current != null) ColorDot(CategoryColors.of(current.id), size = 10.dp)
                else Icon(Icons.AutoMirrored.Outlined.Label, null, Modifier.size(FilterChipDefaults.IconSize))
            },
            shape = MaterialTheme.shapes.small
        )
        CategoryMenu(
            expanded = open,
            categories = categories,
            selectedId = categoryId,
            onDismiss = { open = false },
            onSelect = { open = false; onCategoryChange(it) }
        )
    }
}

@Composable
fun CategoryMenu(
    expanded: Boolean,
    categories: List<TaskCategory>,
    selectedId: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        categories.sortedWith(compareBy<TaskCategory> { it.position }.thenBy { it.name.lowercase() }).forEach { cat ->
            DropdownMenuItem(
                text = { Text(cat.name) },
                leadingIcon = { ColorDot(CategoryColors.of(cat.id), size = 12.dp) },
                trailingIcon = if (cat.id == selectedId) ({ Icon(Icons.Filled.Check, "Selected", tint = MaterialTheme.colorScheme.primary) }) else null,
                onClick = { onSelect(cat.id) }
            )
        }
        DropdownMenuItem(
            text = { Text("No category") },
            leadingIcon = { ColorDot(MaterialTheme.colorScheme.outline, size = 12.dp, outlined = true) },
            trailingIcon = if (selectedId == null) ({ Icon(Icons.Filled.Check, "Selected", tint = MaterialTheme.colorScheme.primary) }) else null,
            onClick = { onSelect(null) }
        )
    }
}
