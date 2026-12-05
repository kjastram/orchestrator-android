package com.orchestrator.app.ui.components

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * Chip showing a date ("Today", "Fri", "Dec 5"); tap opens the M3 date picker. With
 * [allowClear] a small x clears it (calls [onDateChange] with null).
 */
@Composable
fun DateChip(
    date: LocalDate?,
    onDateChange: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Date",
    allowClear: Boolean = true,
    today: LocalDate = LocalDate.now()
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val haptics = rememberHaptics()
    PickerChip(
        selected = date != null,
        label = date?.let { DateLabels.friendlyDate(it, today) } ?: placeholder,
        leading = { Icon(Icons.Outlined.CalendarToday, null, Modifier.size(FilterChipDefaults.IconSize)) },
        onClick = { open = true },
        onClear = if (allowClear && date != null) ({ haptics.tick(); onDateChange(null) }) else null,
        modifier = modifier
    )
    if (open) {
        AppDatePickerDialog(
            initial = date ?: today,
            onDismiss = { open = false },
            onConfirm = { picked ->
                open = false
                haptics.tick()
                onDateChange(picked)
            }
        )
    }
}

/** Chip showing a time ("9:00 AM"); tap opens the M3 time picker. */
@Composable
fun TimeChip(
    time: LocalTime?,
    onTimeChange: (LocalTime?) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Time",
    allowClear: Boolean = true,
    enabled: Boolean = true
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val is24 = remember(context) { DateFormat.is24HourFormat(context) }
    val haptics = rememberHaptics()
    PickerChip(
        selected = time != null,
        label = time?.let { DateLabels.friendlyTime(it, is24) } ?: placeholder,
        leading = { Icon(Icons.Outlined.Schedule, null, Modifier.size(FilterChipDefaults.IconSize)) },
        onClick = { open = true },
        onClear = if (allowClear && time != null) ({ haptics.tick(); onTimeChange(null) }) else null,
        modifier = modifier,
        enabled = enabled
    )
    if (open) {
        AppTimePickerDialog(
            initial = time ?: LocalTime.of(9, 0),
            onDismiss = { open = false },
            onConfirm = { picked ->
                open = false
                haptics.tick()
                onTimeChange(picked)
            }
        )
    }
}

@Composable
private fun PickerChip(
    selected: Boolean,
    label: String,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    onClear: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = leading,
        enabled = enabled,
        trailingIcon = onClear?.let { clear ->
            {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Clear",
                    modifier = Modifier
                        .size(FilterChipDefaults.IconSize)
                        .clip(CircleShape)
                        .clickable(onClick = clear)
                )
            }
        },
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    )
}

/** M3 date picker dialog working in [LocalDate] (the picker itself uses UTC millis). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDatePickerDialog(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let {
                        onConfirm(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    } ?: onDismiss()
                },
                enabled = state.selectedDateMillis != null
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) {
        DatePicker(state = state, showModeToggle = true)
    }
}

/** M3 time picker in a dialog, with a dial/keyboard toggle. Follows the system 12/24h setting. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTimePickerDialog(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
    title: String = "Select time"
) {
    val context = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = DateFormat.is24HourFormat(context)
    )
    var keyboard by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { keyboard = !keyboard }) {
                    Icon(
                        if (keyboard) Icons.Outlined.Schedule else Icons.Outlined.Keyboard,
                        contentDescription = if (keyboard) "Clock" else "Keyboard"
                    )
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.padding(top = 4.dp)) {
                    if (keyboard) TimeInput(state = state) else TimePicker(state = state)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Row of quick date chips: Today / Tomorrow / pick. Handy for quick-add bars. */
@Composable
fun QuickDateChips(
    date: LocalDate?,
    onDateChange: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now()
) {
    val haptics = rememberHaptics()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Today" to today, "Tomorrow" to today.plusDays(1)).forEach { (label, value) ->
            FilterChip(
                selected = date == value,
                onClick = { haptics.tick(); onDateChange(if (date == value) null else value) },
                label = { Text(label) },
                shape = MaterialTheme.shapes.small
            )
        }
        val custom = date?.takeIf { it != today && it != today.plusDays(1) }
        DateChip(date = custom, onDateChange = onDateChange, placeholder = "Pick date", today = today)
    }
}
