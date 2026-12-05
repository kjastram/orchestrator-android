package com.orchestrator.app.ui.suggestions

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.ui.components.ColorDot
import com.orchestrator.app.ui.components.DateLabels
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private data class Block(
    val start: Instant,
    val end: Instant,
    val title: String,
    val color: Color,
    val isSlot: Boolean,
    var lane: Int = 0
)

/**
 * A few hours of one day around the suggested slot: hour grid, the day's events from the cache
 * and the slot itself (highlighted), so you can see what it sits between.
 */
@Composable
fun MiniDayTimeline(
    events: List<CalendarEvent>,
    slotStart: Instant,
    slotEnd: Instant,
    slotTitle: String,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now(),
    hourHeight: Dp = 52.dp
) {
    val context = LocalContext.current
    val is24 = remember(context) { DateFormat.is24HourFormat(context) }
    val day = slotStart.atZone(zone).toLocalDate()
    val dayStart = day.atStartOfDay(zone).toInstant()
    val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()

    // Window: whole hours from 1.5 h before the slot to 1.5 h after, inside the day.
    val fromHour = (hoursSince(dayStart, slotStart.minus(Duration.ofMinutes(90))).toInt()).coerceIn(0, 22)
    val toHour = (Math.ceil(hoursSince(dayStart, slotEnd.plus(Duration.ofMinutes(90))))).toInt().coerceIn(fromHour + 2, 24)
    val windowStart = dayStart.plus(Duration.ofHours(fromHour.toLong()))
    val windowEnd = dayStart.plus(Duration.ofHours(toHour.toLong())).coerceAtMost(dayEnd)

    val allDay = events.filter { it.allDay }
    val slotColor = MaterialTheme.colorScheme.primary
    val blocks = remember(events, slotStart, slotEnd, windowStart, windowEnd) {
        val list = events.filter { !it.allDay && it.end > windowStart && it.start < windowEnd }
            .map { Block(it.start, it.end, it.title, Color(it.color), isSlot = false) } +
            Block(slotStart, slotEnd, slotTitle, slotColor, isSlot = true)
        assignLanes(list.sortedWith(compareBy<Block> { it.start }.thenBy { it.isSlot }))
    }
    val lanes = (blocks.maxOfOrNull { it.lane } ?: 0) + 1
    val labelWidth = 56.dp
    val totalHeight = hourHeight * (toHour - fromHour)

    Column(modifier) {
        if (allDay.isNotEmpty()) {
            Column(Modifier.padding(start = labelWidth, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                allDay.take(3).forEach { e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(e.color).copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ColorDot(Color(e.color), size = 8.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            e.title, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(totalHeight)) {
            val gridWidth = maxWidth - labelWidth
            val gridLine = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            // Hour grid + labels.
            for (h in fromHour until toHour) {
                val y = hourHeight * (h - fromHour)
                Text(
                    DateLabels.friendlyTime(LocalTime.of(h, 0), is24),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.offset(y = y - 7.dp).width(labelWidth - 8.dp)
                )
                Box(
                    Modifier
                        .offset(x = labelWidth, y = y)
                        .width(gridWidth)
                        .height(1.dp)
                        .background(gridLine)
                )
            }
            val laneWidth = gridWidth / lanes
            for (b in blocks) {
                val top = hourHeight * hoursSince(windowStart, maxOf(b.start, windowStart)).toFloat()
                val bottom = hourHeight * hoursSince(windowStart, minOf(b.end, windowEnd)).toFloat()
                val height = (bottom - top).coerceAtLeast(20.dp)
                val shape = RoundedCornerShape(8.dp)
                Box(
                    Modifier
                        .offset(x = labelWidth + laneWidth * b.lane + 2.dp, y = top + 1.dp)
                        .width(laneWidth - 4.dp)
                        .height(height - 2.dp)
                        .clip(shape)
                        .then(
                            if (b.isSlot) {
                                Modifier
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .border(2.dp, b.color, shape)
                            } else {
                                Modifier.background(b.color.copy(alpha = 0.18f))
                            }
                        )
                ) {
                    if (!b.isSlot) {
                        Box(Modifier.width(4.dp).height(height).background(b.color))
                    }
                    Column(Modifier.padding(start = if (b.isSlot) 10.dp else 10.dp, end = 6.dp, top = 4.dp)) {
                        if (b.isSlot) {
                            Text(
                                "Suggested",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            b.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (b.isSlot) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = if (height > 44.dp) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            // Now line.
            if (now in windowStart..windowEnd) {
                val y = hourHeight * hoursSince(windowStart, now).toFloat()
                val red = MaterialTheme.colorScheme.error
                Box(Modifier.offset(x = labelWidth - 4.dp, y = y - 4.dp).size(8.dp).background(red, CircleShape))
                Box(Modifier.offset(x = labelWidth, y = y - 1.dp).width(gridWidth).height(2.dp).background(red))
            }
        }
    }
}

private fun hoursSince(from: Instant, to: Instant): Double = Duration.between(from, to).toMinutes() / 60.0

/** Greedy lanes so overlapping blocks sit side by side. */
private fun assignLanes(sorted: List<Block>): List<Block> {
    val laneEnds = mutableListOf<Instant>()
    for (b in sorted) {
        val free = laneEnds.indexOfFirst { !it.isAfter(b.start) }
        if (free >= 0) {
            b.lane = free
            laneEnds[free] = b.end
        } else {
            b.lane = laneEnds.size
            laneEnds += b.end
        }
    }
    return sorted
}
