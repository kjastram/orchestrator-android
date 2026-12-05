package com.orchestrator.app.ui.calendar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.ui.components.DateLabels
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.theme.AppTheme
import com.orchestrator.app.ui.theme.Motion
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Formatting context for one screen: zone, 12/24h, locale. */
@Immutable
data class CalFormat(val zone: ZoneId, val is24: Boolean, val locale: Locale) {
    fun time(t: LocalTime): String = DateLabels.friendlyTime(t, is24, locale)

    /** Compact hour label for the timeline gutter: "9 AM" / "09:00". */
    fun hour(h: Int): String =
        if (is24) "%02d:00".format(h)
        else LocalTime.of(h, 0).format(DateTimeFormatter.ofPattern("h a", locale))

    /** "9:30 – 10:15 AM" style range for a timed event on [day] (clips multi-day ends). */
    fun eventTimes(e: CalendarEvent, day: LocalDate? = null): String {
        if (e.allDay) {
            val (s, l) = e.dateSpan(zone)
            return if (s == l) "All day" else "All day · ${shortDate(s)} – ${shortDate(l)}"
        }
        val s = e.start.atZone(zone)
        val en = e.end.atZone(zone)
        if (day != null && (s.toLocalDate() != day || en.toLocalDate() != day)) {
            val startTxt = if (s.toLocalDate() == day) time(s.toLocalTime()) else "Earlier"
            val endTxt = if (en.toLocalDate() == day) time(en.toLocalTime()) else "Later"
            return "$startTxt – $endTxt"
        }
        return "${time(s.toLocalTime())} – ${time(en.toLocalTime())}"
    }

    fun shortDate(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("MMM d", locale))

    fun longDate(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", locale))

    fun weekdayShort(d: LocalDate): String = d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
    fun weekdayNarrow(d: LocalDate): String = d.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
}

@Composable
fun rememberCalFormat(): CalFormat {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val locale = context.resources.configuration.locales[0]
    return remember(is24, locale) { CalFormat(ZoneId.systemDefault(), is24, locale) }
}

/** Calendar colour tuned for the current scheme: soft fill + strong accent + readable text. */
@Immutable
data class EventColors(val fill: Color, val accent: Color, val content: Color)

@Composable
fun eventColors(argb: Int, muted: Boolean = false): EventColors {
    val base = Color(argb)
    val surface = MaterialTheme.colorScheme.surface
    val dark = surface.luminance() < 0.5f
    val fillAlpha = if (dark) 0.28f else 0.20f
    val fill = base.copy(alpha = if (muted) fillAlpha * 0.5f else fillAlpha).compositeOver(surface)
    val content = MaterialTheme.colorScheme.onSurface.copy(alpha = if (muted) 0.6f else 1f)
    return EventColors(fill = fill, accent = if (muted) base.copy(alpha = 0.55f) else base, content = content)
}

/** Agenda row for an event: time column, colour bar, title, location / meet hints. */
@Composable
fun EventAgendaRow(
    event: CalendarEvent,
    day: LocalDate,
    fmt: CalFormat,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = eventColors(event.color, muted = event.isDeclined)
    val spacing = AppTheme.spacing
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = 3.dp)
            .clip(MaterialTheme.shapes.small)
            .background(colors.fill)
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .testTag("event_row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .padding(start = 6.dp)
                .width(4.dp)
                .height(36.dp)
                .clip(CircleShape)
                .background(colors.accent)
        )
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = spacing.md, vertical = spacing.sm)
        ) {
            Text(
                event.title.ifBlank { "(No title)" },
                style = MaterialTheme.typography.titleSmall,
                color = colors.content,
                textDecoration = if (event.isDeclined) TextDecoration.LineThrough else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    fmt.eventTimes(event, day),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                val hint = event.location?.takeIf { it.isNotBlank() }
                if (hint != null) {
                    Text(
                        "  ·  $hint",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }
        Row(Modifier.padding(end = spacing.md), horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            if (event.meetLink != null) SmallHintIcon(Icons.Outlined.Videocam, "Has video call")
            if (event.recurring) SmallHintIcon(Icons.Outlined.Repeat, "Repeats")
        }
    }
}

@Composable
private fun SmallHintIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String) {
    Icon(icon, desc, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun PlaceHint(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Place, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Round check used for todos everywhere in the calendar. Fills with the tertiary colour and
 * pops the check mark in with a spring.
 */
@Composable
fun TodoCheck(done: Boolean, size: Dp = 20.dp, color: Color = MaterialTheme.colorScheme.tertiary) {
    val fill by animateFloatAsState(if (done) 1f else 0f, Motion.bouncy(), label = "check")
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .border(2.dp, color, CircleShape)
            .background(color.copy(alpha = fill)),
        contentAlignment = Alignment.Center
    ) {
        if (fill > 0.01f) {
            Icon(
                Icons.Filled.Check, null,
                tint = MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.size(size * 0.7f * fill.coerceIn(0f, 1.15f))
            )
        }
    }
}

/** Text with an animated strike-through line (draws from left to right when [struck]). */
@Composable
fun StrikeText(
    text: String,
    struck: Boolean,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onSurface,
    maxLines: Int = 1
) {
    val progress by animateFloatAsState(if (struck) 1f else 0f, Motion.emphasized(Motion.MEDIUM_2), label = "strike")
    val textColor by animateColorAsState(
        if (struck) color.copy(alpha = 0.55f) else color, Motion.standard(), label = "strikeColor"
    )
    Text(
        text,
        style = style,
        color = textColor,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.drawWithContent {
            drawContent()
            if (progress > 0f) {
                val y = size.height / 2f
                drawLine(textColor, Offset(0f, y), Offset(size.width * progress, y), strokeWidth = 1.5.dp.toPx())
            }
        }
    )
}

/** Checkable todo row for day agendas. Tapping the circle completes; tapping the row opens it. */
@Composable
fun TodoAgendaRow(
    task: Task,
    fmt: CalFormat,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    val spacing = AppTheme.spacing
    val tint = MaterialTheme.colorScheme.tertiary
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = 3.dp)
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, tint.copy(alpha = 0.35f), MaterialTheme.shapes.small)
            .clickable(onClick = onOpen)
            .heightIn(min = 48.dp)
            .testTag("todo_row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Checkbox) {
                    if (!task.isDone) haptics.confirm() else haptics.tick()
                    onToggle(!task.isDone)
                }
                .semantics {
                    contentDescription = (if (task.isDone) "Reopen " else "Complete ") + task.title
                    stateDescription = if (task.isDone) "Done" else "Not done"
                }
                .testTag("todo_check"),
            contentAlignment = Alignment.Center
        ) { TodoCheck(task.isDone) }
        Column(Modifier.weight(1f).padding(end = spacing.md, top = spacing.xs, bottom = spacing.xs)) {
            StrikeText(task.title, task.isDone, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            Text(
                task.dueTime?.let { "Todo · due ${fmt.time(it)}" } ?: "Todo",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Compact chip for todos in timeline all-day rows and month cells. */
@Composable
fun TodoChip(
    task: Task,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    timeLabel: String? = null
) {
    val haptics = rememberHaptics()
    val tint = MaterialTheme.colorScheme.tertiary
    Row(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = if (task.isDone) 0.45f else 0.9f))
            .clickable(onClick = onOpen)
            .padding(end = 6.dp)
            .heightIn(min = 22.dp)
            .semantics { role = Role.Button }
            .testTag("todo_chip"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .clickable {
                    if (!task.isDone) haptics.confirm() else haptics.tick()
                    onToggle(!task.isDone)
                }
                .padding(horizontal = 4.dp)
                .semantics { contentDescription = (if (task.isDone) "Reopen " else "Complete ") + task.title },
            contentAlignment = Alignment.Center
        ) { TodoCheck(task.isDone, size = 14.dp, color = tint) }
        StrikeText(
            listOfNotNull(timeLabel, task.title).joinToString(" "),
            task.isDone,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.widthIn(min = 0.dp)
        )
    }
}
