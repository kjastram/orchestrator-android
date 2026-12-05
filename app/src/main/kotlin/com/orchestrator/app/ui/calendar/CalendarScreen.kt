package com.orchestrator.app.ui.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CalendarViewDay
import androidx.compose.material.icons.outlined.CalendarViewMonth
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showMessage
import com.orchestrator.app.ui.suggestions.OpenSuggestionBanner
import com.orchestrator.app.ui.theme.AppTheme
import com.orchestrator.app.ui.theme.Motion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private fun CalendarViewMode.icon(): ImageVector = when (this) {
    CalendarViewMode.MONTH -> Icons.Outlined.CalendarViewMonth
    CalendarViewMode.WEEK -> Icons.Outlined.CalendarViewWeek
    CalendarViewMode.THREE_DAY -> Icons.Outlined.ViewColumn
    CalendarViewMode.DAY -> Icons.Outlined.CalendarViewDay
    CalendarViewMode.AGENDA -> Icons.Outlined.ViewAgenda
}

/** Calendar tab: month / week / 3-day / day / agenda views, todos on their days, event editor. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun CalendarScreen(
    onOpenSettings: () -> Unit,
    onOpenEvent: (calendarId: String, eventId: String) -> Unit,
    onOpenTodo: (String) -> Unit = {},
    onOpenSuggestion: (String) -> Unit = {},
    viewModel: CalendarViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val data by viewModel.data.collectAsStateWithLifecycle()
    val fmt = rememberCalFormat()
    val firstDay = remember(fmt.locale) { firstDayOfWeek(fmt.locale) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var editor by remember { mutableStateOf<EventEditorState?>(null) }

    val today by produceState(LocalDate.now(fmt.zone)) {
        while (true) {
            delay(60_000)
            value = LocalDate.now(fmt.zone)
        }
    }

    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showMessage(it) } }

    val currentState by rememberUpdatedState(state)
    val actions = remember(viewModel) {
        CalendarActions(
            onSelect = viewModel::select,
            onVisibleRange = viewModel::onVisibleRange,
            onOpenEvent = { e ->
                if (e.isPending) scope.launch { snackbar.showMessage("Still saving this event…") }
                else onOpenEvent(e.calendarId, e.id)
            },
            onOpenTodo = { t -> onOpenTodo(t.id) },
            onToggleTodo = { t, done -> viewModel.setTodoDone(t.id, done) },
            onCreate = { date, startMin, endMin ->
                val cals = currentState.writableCalendars
                if (cals.isEmpty()) {
                    scope.launch { snackbar.showMessage("No writable calendar. Connect one on the server.") }
                } else {
                    val start = if (startMin != null) date.atStartOfDay().plusMinutes(startMin.toLong())
                    else LocalDateTime.of(date, EventTimes.nextRoundHour(date, LocalTime.now(fmt.zone)))
                    val end = if (endMin != null) date.atStartOfDay().plusMinutes(endMin.toLong()) else start.plusHours(1)
                    editor = EventEditorState.forNew(start, end, calendars = cals)
                }
            },
            onOpenDay = { d ->
                viewModel.select(d)
                viewModel.setMode(CalendarViewMode.DAY)
            }
        )
    }

    val title = remember(state.selectedDate, today) {
        val pattern = if (state.selectedDate.year == today.year) "MMMM" else "MMMM yyyy"
        state.selectedDate.format(DateTimeFormatter.ofPattern(pattern, fmt.locale))
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            AppTopBar(
                title = title,
                onOpenSettings = onOpenSettings,
                actions = {
                    TodayButton(today) { haptics.tick(); viewModel.goToToday() }
                    ViewMenu(
                        mode = state.mode,
                        showTodos = state.showTodos,
                        onMode = { haptics.tick(); viewModel.setMode(it) },
                        onShowTodos = viewModel::setShowTodos
                    )
                }
            )
        },
        snackbarHost = { AppSnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { haptics.tick(); actions.onCreate(state.selectedDate, null, null) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.testTag("fab_new_event")
            ) { Icon(Icons.Filled.Add, contentDescription = "New event") }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            CalendarBannerView(state.banner)
            OpenSuggestionBanner(onOpenSuggestion = onOpenSuggestion)
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize()
            ) {
                AnimatedContent(
                    targetState = state.mode,
                    transitionSpec = { Motion.fadeThroughEnter togetherWith Motion.fadeThroughExit },
                    label = "calendarMode"
                ) { mode ->
                    when (mode) {
                        CalendarViewMode.MONTH -> MonthView(
                            data, state.selectedDate, today, firstDay, fmt, state.loading, actions
                        )
                        CalendarViewMode.AGENDA -> AgendaView(
                            data, state.selectedDate, today, fmt, state.loading, actions
                        )
                        else -> TimelineView(
                            data, mode, state.selectedDate, today, firstDay, fmt, actions
                        )
                    }
                }
            }
        }
    }

    editor?.let { ed ->
        EventEditorSheet(
            state = ed,
            calendars = state.calendars,
            onDismiss = { editor = null },
            onSave = { draft -> viewModel.createEvent(draft) }
        )
    }
}

@Composable
private fun TodayButton(today: LocalDate, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag("today_button").semantics { contentDescription = "Today" }) {
        Box(
            Modifier
                .size(24.dp)
                .border(1.75.dp, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.shapes.extraSmall),
            contentAlignment = Alignment.Center
        ) {
            Text(
                today.dayOfMonth.toString(),
                fontSize = 11.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ViewMenu(
    mode: CalendarViewMode,
    showTodos: Boolean,
    onMode: (CalendarViewMode) -> Unit,
    onShowTodos: (Boolean) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("view_menu")) {
            AnimatedContent(mode, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "modeIcon") {
                Icon(it.icon(), contentDescription = "View: ${it.label}")
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            // Popups are separate windows and don't inherit the root's testTagsAsResourceId.
            modifier = Modifier.semantics { testTagsAsResourceId = true }
        ) {
            CalendarViewMode.entries.forEach { m ->
                val selected = m == mode
                DropdownMenuItem(
                    text = {
                        Text(m.label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                    },
                    leadingIcon = {
                        Icon(m.icon(), null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    trailingIcon = if (selected) {
                        { Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) }
                    } else null,
                    onClick = { open = false; onMode(m) },
                    modifier = Modifier.testTag("view_${m.name.lowercase()}")
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Show todos") },
                trailingIcon = { Checkbox(checked = showTodos, onCheckedChange = null) },
                onClick = { onShowTodos(!showTodos) },
                modifier = Modifier.testTag("toggle_todos")
            )
        }
    }
}

@Composable
private fun CalendarBannerView(banner: CalendarBanner?) {
    var dismissed by remember { mutableStateOf<CalendarBanner?>(null) }
    val show = banner != null && banner != dismissed
    AnimatedVisibility(visible = show, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val b = banner ?: return@AnimatedVisibility
        val container = if (b.reauth) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
        val content = if (b.reauth) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
        Surface(
            color = container,
            contentColor = content,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppTheme.spacing.md, vertical = AppTheme.spacing.xs)
                .testTag("calendar_banner")
        ) {
            Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
                Icon(if (b.reauth) Icons.Outlined.LinkOff else Icons.Outlined.ErrorOutline, null, Modifier.padding(top = 2.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = MaterialTheme.typography.titleSmall)
                    Text(b.message, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { dismissed = b }) { Icon(Icons.Outlined.Close, "Dismiss") }
            }
        }
    }
}
