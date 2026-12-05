package com.orchestrator.app.ui.suggestions

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.data.model.Suggestion
import com.orchestrator.app.data.model.SuggestionStatus
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.nav.DeepLinks
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.BackButton
import com.orchestrator.app.ui.components.ColorDot
import com.orchestrator.app.ui.components.DateChip
import com.orchestrator.app.ui.components.DateLabels
import com.orchestrator.app.ui.components.EmptyState
import com.orchestrator.app.ui.components.SkeletonListItem
import com.orchestrator.app.ui.components.TimeChip
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showMessage
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Suggestion detail, target of `orchestrator://suggestion/{id}` (tap on a suggestion
 * notification): the nudge, its todo, the suggested slot on a mini timeline, and Schedule /
 * Snooze / Dismiss. The time and calendar can be changed before scheduling.
 */
@Composable
fun SuggestionScreen(
    suggestionId: String,
    onBack: () -> Unit,
    onOpenTodo: (String) -> Unit,
    viewModel: SuggestionViewModel = hiltViewModel()
) {
    LaunchedEffect(suggestionId) { viewModel.bind(suggestionId) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showMessage(it) } }

    Scaffold(
        topBar = { AppTopBar(title = "Suggestion", navigationIcon = { BackButton(onBack, close = true) }) },
        snackbarHost = { AppSnackbarHost(snackbar) },
        bottomBar = {
            val s = state.suggestion
            if (s != null && s.isOpen()) {
                ActionBar(
                    busy = state.busy,
                    canSchedule = state.start != null && state.writableCalendars.isNotEmpty(),
                    snoozeOptions = viewModel.snoozeOptions(),
                    onSchedule = viewModel::schedule,
                    onSnooze = viewModel::snoozeUntil,
                    onDismiss = viewModel::dismiss
                )
            }
        }
    ) { padding ->
        val s = state.suggestion
        when {
            state.loading -> Column(Modifier.padding(padding).padding(16.dp)) {
                repeat(3) { SkeletonListItem(lines = 3, leading = false) }
            }
            s == null -> EmptyState(
                icon = Icons.Outlined.Lightbulb,
                title = "Suggestion not found",
                message = "It may have been handled already.",
                actionLabel = "Close",
                onAction = onBack,
                modifier = Modifier.padding(padding)
            )
            else -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Header(s)
                TaskCard(s, state.task, onOpen = { onOpenTodo(s.taskId) })
                AnimatedContent(targetState = s.status, label = "status") { status ->
                    when (status) {
                        SuggestionStatus.ACCEPTED -> ScheduledCard(
                            s,
                            onViewEvent = {
                                val cal = s.eventCalendarId
                                val ev = s.eventId
                                if (cal != null && ev != null) {
                                    context.startActivity(DeepLinks.intent(context, DeepLinks.event(cal, ev)))
                                }
                            },
                            onDone = onBack
                        )
                        SuggestionStatus.DISMISSED, SuggestionStatus.EXPIRED -> ClosedCard(status)
                        else -> SlotCard(state, viewModel)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

private val RELATIVE_DAYS = setOf("Today", "Tomorrow", "Yesterday")

private fun Suggestion.isOpen() =
    status == SuggestionStatus.PENDING || status == SuggestionStatus.DELIVERED || status == SuggestionStatus.SNOOZED

@Composable
private fun Header(s: Suggestion) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Lightbulb, null, Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (s.status == SuggestionStatus.SNOOZED) "Snoozed suggestion" else "Suggested for you",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(s.message, style = MaterialTheme.typography.headlineSmall)
        s.reason?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TaskCard(s: Suggestion, task: Task?, onOpen: () -> Unit) {
    val today = LocalDate.now()
    val due = task?.dueDate ?: s.taskDueDate
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("suggestion_task")
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.TaskAlt, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    task?.title ?: s.taskTitle ?: "Todo",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val overdue = due?.let { DateLabels.overdueLabel(it, today) }
                val dueText = when {
                    task?.isDone == true -> "Done"
                    overdue != null -> overdue
                    due != null -> "Due " + DateLabels.friendlyDate(due, today).let { if (it in RELATIVE_DAYS) it.lowercase() else it }
                    else -> "No due date"
                }
                Text(
                    dueText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (overdue != null && task?.isDone != true) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                task?.subtasks?.takeIf { it.isNotEmpty() }?.let { subs ->
                    Text(
                        "${subs.count { it.isDone }}/${subs.size} subtasks done",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Open todo", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotCard(state: SuggestionUiState, viewModel: SuggestionViewModel) {
    val s = state.suggestion ?: return
    val start = state.start ?: return
    val end = state.end ?: return
    val zone = ZoneId.systemDefault()
    val local = LocalDateTime.ofInstant(start, zone)
    val context = LocalContext.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (state.customTime || s.slotStart == null) "Your time" else "Suggested time",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                DateUtils.formatDateRange(
                    context, start.toEpochMilli(), end.toEpochMilli(),
                    DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
                ),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DateChip(date = local.toLocalDate(), onDateChange = { it?.let(viewModel::setDate) }, allowClear = false)
                TimeChip(time = local.toLocalTime(), onTimeChange = { it?.let(viewModel::setTime) }, allowClear = false)
                CalendarChip(state, viewModel::setCalendar)
                if (state.customTime && s.slotStart != null) {
                    TextButton(onClick = viewModel::resetTime) { Text("Use suggested") }
                }
            }
            if (state.writableCalendars.isEmpty()) {
                Text(
                    "No writable calendar. Connect a Google account to schedule.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(12.dp))
            val conflicts = state.dayEvents.filter { !it.allDay && it.start < end && it.end > start }
            if (conflicts.isNotEmpty()) {
                Text(
                    "Overlaps " + conflicts.joinToString { it.title },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            MiniDayTimeline(
                events = state.dayEvents,
                slotStart = start,
                slotEnd = end,
                slotTitle = state.task?.title ?: s.taskTitle ?: "Todo",
                modifier = Modifier.testTag("suggestion_timeline")
            )
        }
    }
}

@Composable
private fun CalendarChip(state: SuggestionUiState, onPick: (String) -> Unit) {
    val cal = state.calendar ?: return
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = true,
            onClick = { if (state.writableCalendars.size > 1) open = true },
            label = { Text(cal.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { ColorDot(Color(cal.color), size = 10.dp) },
            trailingIcon = if (state.writableCalendars.size > 1) ({ Icon(Icons.Outlined.ArrowDropDown, null) }) else null
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            state.writableCalendars.forEach { c ->
                DropdownMenuItem(
                    text = { Text(c.name) },
                    leadingIcon = { ColorDot(Color(c.color), size = 12.dp) },
                    onClick = { open = false; onPick(c.id) }
                )
            }
        }
    }
}

@Composable
private fun ScheduledCard(s: Suggestion, onViewEvent: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().testTag("suggestion_scheduled")
    ) {
        Column(Modifier.padding(20.dp)) {
            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(12.dp))
            Text("Scheduled", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            s.slotStart?.let { st ->
                Text(
                    DateUtils.formatDateRange(
                        context, st.toEpochMilli(), (s.slotEnd ?: st).toEpochMilli(),
                        DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.eventId != null) {
                    FilledTonalButton(onClick = onViewEvent) {
                        Icon(Icons.Outlined.EventAvailable, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("View event")
                    }
                }
                TextButton(onClick = onDone) { Text("Done") }
            }
        }
    }
}

@Composable
private fun ClosedCard(status: SuggestionStatus) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            if (status == SuggestionStatus.DISMISSED) "You dismissed this suggestion." else "This suggestion has expired.",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(20.dp)
        )
    }
}

@Composable
private fun ActionBar(
    busy: Boolean,
    canSchedule: Boolean,
    snoozeOptions: List<Pair<String, Instant>>,
    onSchedule: () -> Unit,
    onSnooze: (Instant) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberHaptics()
    var snoozeOpen by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { haptics.tick(); onDismiss() }, enabled = !busy) {
                Icon(Icons.Outlined.Close, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Dismiss")
            }
            Spacer(Modifier.weight(1f))
            Box {
                OutlinedButton(onClick = { snoozeOpen = true }, enabled = !busy) {
                    Icon(Icons.Outlined.Snooze, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Snooze")
                }
                DropdownMenu(expanded = snoozeOpen, onDismissRequest = { snoozeOpen = false }) {
                    snoozeOptions.forEach { (label, at) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { snoozeOpen = false; haptics.tick(); onSnooze(at) }
                        )
                    }
                }
            }
            Button(
                onClick = { haptics.confirm(); onSchedule() },
                enabled = !busy && canSchedule,
                modifier = Modifier.testTag("suggestion_schedule")
            ) { Text(if (busy) "Working…" else "Schedule") }
        }
    }
}
