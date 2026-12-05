package com.orchestrator.app.ui.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.EventDraft
import com.orchestrator.app.data.model.UserCalendar
import com.orchestrator.app.ui.components.AppBottomSheet
import com.orchestrator.app.ui.components.ColorDot
import com.orchestrator.app.ui.components.DateChip
import com.orchestrator.app.ui.components.TimeChip
import com.orchestrator.app.ui.components.hideSheet
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.theme.AppTheme
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Reminder choices in minutes. */
internal val REMINDER_CHOICES = listOf(5, 10, 30, 60, 1440)

internal fun reminderLabel(min: Int): String = when {
    min == 0 -> "At start"
    min % 1440 == 0 -> if (min == 1440) "1 day" else "${min / 1440} days"
    min % 60 == 0 -> if (min == 60) "1 hour" else "${min / 60} hours"
    else -> "$min min"
}

/** Mutable form state for the create/edit sheet. End follows start so the duration is kept. */
@Stable
class EventEditorState(
    val editing: CalendarEvent?,
    title: String,
    allDay: Boolean,
    start: LocalDateTime,
    end: LocalDateTime,
    calendarId: String?,
    location: String,
    description: String,
    reminders: Set<Int>?
) {
    var title by mutableStateOf(title)
    var allDay by mutableStateOf(allDay)
    var start by mutableStateOf(start); private set
    var end by mutableStateOf(end); private set
    var calendarId by mutableStateOf(calendarId)
    var location by mutableStateOf(location)
    var description by mutableStateOf(description)
    /** null = calendar default. */
    var reminders by mutableStateOf(reminders)
    var triedSave by mutableStateOf(false)

    fun setStartDate(d: LocalDate) = moveStart(LocalDateTime.of(d, start.toLocalTime()))
    fun setStartTime(t: LocalTime) = moveStart(LocalDateTime.of(start.toLocalDate(), t))
    fun setEndDate(d: LocalDate) { end = LocalDateTime.of(d, end.toLocalTime()) }
    fun setEndTime(t: LocalTime) { end = LocalDateTime.of(end.toLocalDate(), t) }

    private fun moveStart(newStart: LocalDateTime) {
        val duration = Duration.between(start, end).coerceAtLeast(Duration.ZERO)
        start = newStart
        end = newStart.plus(duration)
    }

    val titleError: String? get() = if (title.isBlank()) "Add a title" else null
    val timeError: String?
        get() = when {
            allDay && end.toLocalDate().isBefore(start.toLocalDate()) -> "End date is before the start"
            !allDay && !end.isAfter(start) -> "End must be after the start"
            else -> null
        }
    val calendarError: String? get() = if (calendarId == null) "Pick a calendar" else null
    val isValid: Boolean get() = titleError == null && timeError == null && calendarError == null

    fun toDraft(zone: ZoneId): EventDraft = EventDraft(
        calendarId = calendarId!!,
        title = title.trim(),
        // Gson drops nulls, so a PATCH with null leaves the field as is: send "" to clear it
        // (the backend treats "" as clear). New events just omit it.
        description = description.trim().ifBlank { if (editing != null) "" else null },
        location = location.trim().ifBlank { if (editing != null) "" else null },
        allDay = allDay,
        start = if (allDay) null else start.atZone(zone).toInstant(),
        end = if (allDay) null else end.atZone(zone).toInstant(),
        startDate = if (allDay) start.toLocalDate() else null,
        endDateExclusive = if (allDay) end.toLocalDate().plusDays(1) else null,
        reminders = reminders?.sorted(),
        taskId = editing?.taskId
    )

    companion object {
        fun forNew(
            start: LocalDateTime,
            end: LocalDateTime = start.plusHours(1),
            allDay: Boolean = false,
            calendars: List<UserCalendar>
        ) = EventEditorState(
            editing = null, title = "", allDay = allDay, start = start, end = end,
            calendarId = (calendars.firstOrNull { it.primary && it.writable } ?: calendars.firstOrNull { it.writable })?.id,
            location = "", description = "", reminders = null
        )

        fun forEdit(event: CalendarEvent, zone: ZoneId): EventEditorState {
            val (s, e) = if (event.allDay) {
                val (first, last) = event.dateSpan(zone)
                first.atTime(9, 0) to last.atTime(10, 0)
            } else {
                LocalDateTime.ofInstant(event.start, zone) to LocalDateTime.ofInstant(event.end, zone)
            }
            return EventEditorState(
                editing = event, title = event.title, allDay = event.allDay, start = s, end = e,
                calendarId = event.calendarId, location = event.location.orEmpty(),
                description = event.description.orEmpty(), reminders = event.reminders.toSet()
            )
        }
    }
}

/**
 * Create/edit sheet. [onSave] gets a validated draft; the sheet animates closed first so the
 * optimistic event appears under it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun EventEditorSheet(
    state: EventEditorState,
    calendars: List<UserCalendar>,
    onDismiss: () -> Unit,
    onSave: (EventDraft) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val zone = remember { ZoneId.systemDefault() }
    val spacing = AppTheme.spacing
    val titleFocus = remember { FocusRequester() }
    val writable = calendars.filter { it.writable || it.id == state.editing?.calendarId }

    LaunchedEffect(Unit) { if (state.editing == null) titleFocus.requestFocus() }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        title = null
    ) {
        // Header: cancel / title / save
        Row(
            Modifier.fillMaxWidth().padding(horizontal = spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { hideSheet(scope, sheetState, onDismiss) }) { Text("Cancel") }
            Text(
                if (state.editing == null) "New event" else "Edit event",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Button(
                onClick = {
                    state.triedSave = true
                    if (state.isValid) {
                        haptics.confirm()
                        val draft = state.toDraft(zone)
                        hideSheet(scope, sheetState) { onDismiss(); onSave(draft) }
                    } else haptics.reject()
                },
                modifier = Modifier.testTag("event_save")
            ) { Text("Save") }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = spacing.lg)
        ) {
            TextField(
                value = state.title,
                onValueChange = { state.title = it },
                placeholder = { Text("Add title", style = MaterialTheme.typography.headlineSmall) },
                textStyle = MaterialTheme.typography.headlineSmall,
                singleLine = true,
                trailingIcon = if (state.title.isNotEmpty()) {
                    {
                        androidx.compose.material3.IconButton(
                            onClick = { state.title = "" },
                            modifier = Modifier.testTag("event_title_clear")
                        ) { Icon(androidx.compose.material.icons.Icons.Outlined.Close, "Clear title") }
                    }
                } else null,
                isError = state.triedSave && state.titleError != null,
                supportingText = if (state.triedSave && state.titleError != null) {
                    { Text(state.titleError!!) }
                } else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    errorContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.xs)
                    .focusRequester(titleFocus)
                    .testTag("event_title")
            )
            HorizontalDivider(Modifier.padding(horizontal = spacing.screen), color = MaterialTheme.colorScheme.outlineVariant)

            // All-day
            FormRow(Icons.Outlined.Schedule) {
                Text("All day", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = state.allDay,
                    onCheckedChange = { haptics.tick(); state.allDay = it },
                    modifier = Modifier.testTag("event_allday")
                )
            }
            // Start / end
            DateTimeLine(
                label = "Starts",
                date = state.start.toLocalDate(),
                time = state.start.toLocalTime(),
                showTime = !state.allDay,
                onDate = state::setStartDate,
                onTime = state::setStartTime
            )
            DateTimeLine(
                label = "Ends",
                date = state.end.toLocalDate(),
                time = state.end.toLocalTime(),
                showTime = !state.allDay,
                onDate = state::setEndDate,
                onTime = state::setEndTime
            )
            AnimatedVisibility(
                visible = state.timeError != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Text(
                    state.timeError.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 56.dp, top = spacing.xs)
                )
            }

            SheetDivider()
            CalendarPickerRow(
                calendars = writable,
                selectedId = state.calendarId,
                enabled = state.editing == null,
                error = if (state.triedSave) state.calendarError else null,
                onSelect = { haptics.tick(); state.calendarId = it }
            )

            SheetDivider()
            FormRow(Icons.Outlined.Place, alignTop = true) {
                PlainField(state.location, { state.location = it }, "Add location", singleLine = true, tag = "event_location")
            }
            FormRow(Icons.Outlined.Notes, alignTop = true) {
                PlainField(state.description, { state.description = it }, "Add description", singleLine = false, tag = "event_description")
            }

            SheetDivider()
            FormRow(Icons.Outlined.NotificationsNone, alignTop = true) {
                Column(Modifier.weight(1f)) {
                    Text("Reminders", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.size(spacing.sm))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs)
                    ) {
                        val current = state.reminders
                        FilterChip(
                            selected = current == null,
                            onClick = { haptics.tick(); state.reminders = null },
                            label = { Text("Default") }
                        )
                        FilterChip(
                            selected = current != null && current.isEmpty(),
                            onClick = { haptics.tick(); state.reminders = emptySet() },
                            label = { Text("None") }
                        )
                        REMINDER_CHOICES.forEach { min ->
                            val on = current?.contains(min) == true
                            FilterChip(
                                selected = on,
                                onClick = {
                                    haptics.tick()
                                    val set = current.orEmpty()
                                    state.reminders = if (on) set - min else set + min
                                },
                                label = { Text(reminderLabel(min)) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetDivider() {
    HorizontalDivider(
        Modifier.padding(start = 56.dp, top = AppTheme.spacing.xs, bottom = AppTheme.spacing.xs),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun FormRow(
    icon: ImageVector?,
    alignTop: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = AppTheme.spacing.screen, vertical = AppTheme.spacing.xs),
        verticalAlignment = if (alignTop) Alignment.Top else Alignment.CenterVertically
    ) {
        Box(Modifier.width(40.dp).padding(top = if (alignTop) 14.dp else 0.dp)) {
            if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@Composable
private fun DateTimeLine(
    label: String,
    date: LocalDate,
    time: LocalTime,
    showTime: Boolean,
    onDate: (LocalDate) -> Unit,
    onTime: (LocalTime) -> Unit
) {
    // With large fonts the label goes above the chips so nothing wraps mid-word.
    val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
    val labelText: @Composable () -> Unit = {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = if (stacked) Modifier.padding(bottom = AppTheme.spacing.xxs) else Modifier.width(56.dp)
        )
    }
    val chips: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        DateChip(
            date = date, onDateChange = { it?.let(onDate) }, allowClear = false, placeholder = "Date",
            modifier = Modifier.weight(1f)
        )
        AnimatedVisibility(visible = showTime, enter = fadeIn(), exit = fadeOut()) {
            TimeChip(time = time, onTimeChange = { it?.let(onTime) }, allowClear = false)
        }
    }
    val outer = Modifier
        .fillMaxWidth()
        .padding(start = 56.dp, end = AppTheme.spacing.screen, top = AppTheme.spacing.xxs, bottom = AppTheme.spacing.xxs)
    if (stacked) {
        Column(outer) {
            labelText()
            Row(horizontalArrangement = Arrangement.spacedBy(AppTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically, content = chips)
        }
    } else {
        Row(outer, verticalAlignment = Alignment.CenterVertically) {
            labelText()
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(AppTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                content = chips
            )
        }
    }
}

@Composable
private fun CalendarPickerRow(
    calendars: List<UserCalendar>,
    selectedId: String?,
    enabled: Boolean,
    error: String?,
    onSelect: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val selected = calendars.firstOrNull { it.id == selectedId }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(enabled = enabled && calendars.size > 1) { open = true }
                .padding(horizontal = AppTheme.spacing.screen),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterStart) {
                ColorDot(selected?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline, size = 18.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    selected?.name ?: if (calendars.isEmpty()) "No writable calendar" else "Choose calendar",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                selected?.accountEmail?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (enabled && calendars.size > 1) Icon(Icons.Outlined.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            calendars.forEach { cal ->
                DropdownMenuItem(
                    text = {
                        Text(
                            cal.name,
                            fontWeight = if (cal.id == selectedId) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    leadingIcon = { ColorDot(Color(cal.color), size = 14.dp) },
                    onClick = { open = false; onSelect(cal.id) }
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PlainField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean,
    tag: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(placeholder) },
        singleLine = singleLine,
        minLines = 1,
        maxLines = if (singleLine) 1 else 6,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.weight(1f).testTag(tag)
    )
}
