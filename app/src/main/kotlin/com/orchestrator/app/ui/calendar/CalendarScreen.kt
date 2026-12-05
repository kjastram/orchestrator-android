package com.orchestrator.app.ui.calendar

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.ColorDot
import com.orchestrator.app.ui.components.DateLabels
import com.orchestrator.app.ui.components.EmptyState
import com.orchestrator.app.ui.components.SectionHeader
import com.orchestrator.app.ui.components.SkeletonList
import java.time.ZoneId

/**
 * PLACEHOLDER (Calendar UI agent replaces this): agenda list of the next two weeks of
 * events plus todos due, wired to [CalendarViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    onOpenSettings: () -> Unit,
    onOpenEvent: (calendarId: String, eventId: String) -> Unit,
    viewModel: CalendarViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    val zone = ZoneId.systemDefault()

    Scaffold(
        topBar = { AppTopBar(title = "Calendar", onOpenSettings = onOpenSettings) }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            when {
                state.loading -> SkeletonList()
                state.days.isEmpty() -> EmptyState(
                    icon = Icons.Outlined.EventAvailable,
                    title = "Nothing scheduled",
                    message = "Events and todos with a due date in the next two weeks show here."
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    state.days.forEach { day ->
                        item(key = "h-${day.date}") { SectionHeader(DateLabels.friendlyDate(day.date)) }
                        items(day.events, key = { "e-${it.calendarId}-${it.id}" }) { event ->
                            AgendaRow(
                                color = Color(event.color),
                                title = event.title,
                                subtitle = if (event.allDay) "All day" else
                                    DateLabels.friendlyTime(event.start.atZone(zone).toLocalTime(), is24) +
                                        " - " + DateLabels.friendlyTime(event.end.atZone(zone).toLocalTime(), is24),
                                onClick = { onOpenEvent(event.calendarId, event.id) }
                            )
                        }
                        items(day.tasks, key = { "t-${it.id}" }) { task ->
                            AgendaRow(
                                color = MaterialTheme.colorScheme.tertiary,
                                title = (if (task.isDone) "✓ " else "") + task.title,
                                subtitle = task.dueTime?.let { DateLabels.friendlyTime(it, is24) } ?: "Todo",
                                onClick = {}
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaRow(color: Color, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ColorDot(color, size = 12.dp)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
