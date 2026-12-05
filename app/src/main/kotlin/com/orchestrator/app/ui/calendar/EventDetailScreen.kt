package com.orchestrator.app.ui.calendar

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.EventDraft
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.UserCalendar
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.BackButton
import com.orchestrator.app.ui.components.EmptyState
import com.orchestrator.app.ui.components.SkeletonBlock
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showMessage
import com.orchestrator.app.ui.theme.AppTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class EventDetailState(
    val loaded: Boolean = false,
    val event: CalendarEvent? = null,
    val calendar: UserCalendar? = null,
    val linkedTask: Task? = null,
    val busy: Boolean = false,
    val calendars: List<UserCalendar> = emptyList()
) {
    val canEdit: Boolean get() = calendar?.writable == true && event != null
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EventDetailViewModel @Inject constructor(
    private val repository: CalendarRepository,
    private val taskRepository: TaskRepository
) : ViewModel() {
    private val ids = MutableStateFlow<Pair<String, String>?>(null)
    private val busy = MutableStateFlow(false)
    /** Shown while an edit is in flight. */
    private val optimistic = MutableStateFlow<CalendarEvent?>(null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()
    private val _closed = Channel<Unit>(Channel.CONFLATED)
    val closed: Flow<Unit> = _closed.receiveAsFlow()

    private val event = ids.filterNotNull().flatMapLatest { (cal, id) -> repository.observeEvent(cal, id) }
        .map { it to true }

    private val linkedTask = event.flatMapLatest { (e, _) ->
        e?.taskId?.let { taskRepository.observeTask(it) } ?: flowOf(null)
    }

    val state: StateFlow<EventDetailState> = combine(
        event, optimistic, repository.calendars, linkedTask, busy
    ) { (e, loaded), opt, cals, task, isBusy ->
        val shown = opt ?: e
        EventDetailState(
            loaded = loaded,
            event = shown,
            calendar = cals.firstOrNull { it.id == shown?.calendarId },
            linkedTask = task,
            busy = isBusy,
            calendars = cals
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EventDetailState())

    fun bind(calendarId: String, eventId: String) {
        ids.value = calendarId to eventId
    }

    fun update(current: CalendarEvent, draft: EventDraft) {
        optimistic.value = draft.toOptimisticEvent(current.id, current.color, ZoneId.systemDefault())
            .copy(recurring = current.recurring, htmlLink = current.htmlLink, meetLink = current.meetLink, responseStatus = current.responseStatus)
        viewModelScope.launch {
            busy.value = true
            repository.updateEvent(current.calendarId, current.id, draft)
                .onSuccess { _messages.send("Event updated") }
                .onFailure { _messages.send("Couldn't update: ${it.message ?: "error"}") }
            optimistic.value = null
            busy.value = false
        }
    }

    fun delete(event: CalendarEvent) {
        viewModelScope.launch {
            busy.value = true
            repository.deleteEvent(event.calendarId, event.id)
                .onSuccess { _closed.send(Unit) }
                .onFailure { _messages.send("Couldn't delete: ${it.message ?: "error"}") }
            busy.value = false
        }
    }
}

/** Event detail, also the target of `orchestrator://event/{cal}/{id}`. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun EventDetailScreen(
    calendarId: String,
    eventId: String,
    onBack: () -> Unit,
    onOpenTodo: (String) -> Unit = {},
    viewModel: EventDetailViewModel = hiltViewModel()
) {
    LaunchedEffect(calendarId, eventId) { viewModel.bind(calendarId, eventId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val fmt = rememberCalFormat()
    val haptics = rememberHaptics()
    var editor by remember { mutableStateOf<EventEditorState?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showMessage(it) } }
    LaunchedEffect(Unit) { viewModel.closed.collect { onBack() } }

    val event = state.event
    Scaffold(
        topBar = {
            AppTopBar(
                title = "",
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (state.canEdit && event != null) {
                        IconButton(
                            onClick = { editor = EventEditorState.forEdit(event, fmt.zone) },
                            modifier = Modifier.testTag("event_edit")
                        ) { Icon(Icons.Outlined.Edit, "Edit") }
                        IconButton(
                            onClick = { haptics.tick(); confirmDelete = true },
                            modifier = Modifier.testTag("event_delete")
                        ) { Icon(Icons.Outlined.DeleteOutline, "Delete") }
                    }
                }
            )
        },
        snackbarHost = { AppSnackbarHost(snackbar) }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                !state.loaded -> DetailSkeleton()
                event == null -> EmptyState(
                    icon = Icons.Outlined.EventBusy,
                    title = "Event not found",
                    message = "It may have been deleted, or it is outside the synced range.",
                    actionLabel = "Back",
                    onAction = onBack
                )
                else -> EventDetailBody(event, state, fmt, onOpenTodo)
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }

    if (confirmDelete && event != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            // Dialogs are separate windows and don't inherit the root's testTagsAsResourceId.
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            icon = { Icon(Icons.Outlined.DeleteOutline, null) },
            title = { Text(if (event.recurring) "Delete this event?" else "Delete event?") },
            text = {
                Text(
                    if (event.recurring) "Only this occurrence of \"${event.title}\" is deleted. The rest of the series stays."
                    else "\"${event.title}\" will be removed from ${state.calendar?.name ?: "the calendar"}."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { confirmDelete = false; haptics.reject(); viewModel.delete(event) },
                    modifier = Modifier.testTag("confirm_delete")
                ) { Text(if (event.recurring) "Delete this event" else "Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    editor?.let { ed ->
        EventEditorSheet(
            state = ed,
            calendars = state.calendars,
            onDismiss = { editor = null },
            onSave = { draft -> event?.let { viewModel.update(it, draft) } }
        )
    }
}

@Composable
private fun EventDetailBody(event: CalendarEvent, state: EventDetailState, fmt: CalFormat, onOpenTodo: (String) -> Unit) {
    val context = LocalContext.current
    val spacing = AppTheme.spacing
    fun open(uri: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) { /* no app for it */ }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = spacing.xxl)
    ) {
        // Title block
        Row(Modifier.padding(horizontal = spacing.screen, vertical = spacing.sm), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(top = 9.dp, start = 3.dp, end = 3.dp)
                    .size(18.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(Color(event.color))
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    event.title.ifBlank { "(No title)" },
                    style = MaterialTheme.typography.headlineSmall,
                    textDecoration = if (event.isDeclined) TextDecoration.LineThrough else null,
                    modifier = Modifier.testTag("event_detail_title")
                )
                Spacer(Modifier.height(spacing.xs))
                val (line1, line2) = timeLines(event, fmt)
                Text(line1, style = MaterialTheme.typography.bodyLarge)
                line2?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (event.recurring || event.isDeclined) {
                    Row(Modifier.padding(top = spacing.xs), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                        if (event.recurring) MetaPill(Icons.Outlined.Repeat, "Repeats")
                        if (event.isDeclined) MetaPill(Icons.Outlined.EventBusy, "Declined")
                    }
                }
            }
        }

        event.meetLink?.let { link ->
            FilledTonalButton(
                onClick = { open(link) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 50.dp, end = spacing.screen, top = spacing.sm)
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Outlined.Videocam, null)
                Spacer(Modifier.width(spacing.sm))
                Text("Join Google Meet")
            }
        }

        Spacer(Modifier.height(spacing.md))

        event.location?.takeIf { it.isNotBlank() }?.let { loc ->
            DetailRow(Icons.Outlined.Place, onClick = { open("geo:0,0?q=" + Uri.encode(loc)) }) {
                Text(loc, style = MaterialTheme.typography.bodyLarge)
                Text("Open in maps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        state.calendar?.let { cal ->
            DetailRow(null, leading = {
                Box(Modifier.size(14.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(cal.color)))
            }) {
                Text(cal.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(cal.accountEmail, if (!cal.writable) "Read only" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        DetailRow(Icons.Outlined.NotificationsNone) {
            Text(
                if (event.reminders.isEmpty()) "No reminders"
                else event.reminders.sorted().joinToString(", ") { "${reminderLabel(it)} before" },
                style = MaterialTheme.typography.bodyLarge
            )
        }

        event.taskId?.let { taskId ->
            val task = state.linkedTask
            DetailRow(Icons.Outlined.CheckCircle, onClick = { onOpenTodo(taskId) }) {
                Text("Linked todo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StrikeText(task?.title ?: "Open todo", struck = task?.isDone == true, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            }
        }

        event.description?.takeIf { it.isNotBlank() }?.let { desc ->
            val linked = remember(desc) { linkify(desc) }
            DetailRow(Icons.AutoMirrored.Outlined.Notes, alignTop = true) {
                Text(linked, style = MaterialTheme.typography.bodyLarge)
            }
        }

        event.htmlLink?.let { link ->
            AnimatedVisibility(visible = true, enter = fadeIn()) {
                OutlinedButton(
                    onClick = { open(link) },
                    modifier = Modifier.padding(start = 50.dp, top = spacing.lg)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(spacing.sm))
                    Text("Open in Google Calendar")
                }
            }
        }
    }
}

@Composable
private fun MetaPill(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetailRow(
    icon: ImageVector?,
    onClick: (() -> Unit)? = null,
    alignTop: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = AppTheme.spacing.screen, vertical = 10.dp),
        verticalAlignment = if (alignTop) Alignment.Top else Alignment.CenterVertically
    ) {
        Box(Modifier.width(34.dp), contentAlignment = Alignment.CenterStart) {
            when {
                leading != null -> Box(Modifier.padding(start = 3.dp)) { leading() }
                icon != null -> Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun DetailSkeleton() {
    Column(Modifier.padding(AppTheme.spacing.screen), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SkeletonBlock(height = 28.dp, width = 240.dp)
        SkeletonBlock(height = 16.dp, width = 180.dp)
        Spacer(Modifier.height(12.dp))
        repeat(3) { SkeletonBlock(height = 18.dp) }
    }
}

/** Two lines describing when the event happens. */
internal fun timeLines(e: CalendarEvent, fmt: CalFormat): Pair<String, String?> {
    val zone = fmt.zone
    val day = DateTimeFormatter.ofPattern("EEEE, MMMM d", fmt.locale)
    if (e.allDay) {
        val (s, l) = e.dateSpan(zone)
        return if (s == l) s.format(day) to "All day"
        else "${fmt.shortDate(s)} – ${fmt.shortDate(l)}" to "All day · ${java.time.temporal.ChronoUnit.DAYS.between(s, l) + 1} days"
    }
    val s = LocalDateTime.ofInstant(e.start, zone)
    val en = LocalDateTime.ofInstant(e.end, zone)
    return if (s.toLocalDate() == en.toLocalDate()) {
        s.format(day) to "${fmt.time(s.toLocalTime())} – ${fmt.time(en.toLocalTime())}"
    } else {
        "${fmt.shortDate(s.toLocalDate())}, ${fmt.time(s.toLocalTime())} –" to "${fmt.shortDate(en.toLocalDate())}, ${fmt.time(en.toLocalTime())}"
    }
}

private val URL_REGEX = Regex("""(https?://[^\s<>"')\]]+)""")

/** Plain text (HTML from Google stripped) with tappable URLs. */
private fun linkify(raw: String): AnnotatedString {
    val text = if (raw.contains('<')) HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim() else raw
    return buildAnnotatedString {
        var last = 0
        URL_REGEX.findAll(text).forEach { m ->
            append(text.substring(last, m.range.first))
            withLink(LinkAnnotation.Url(m.value, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) {
                append(m.value)
            }
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
}
