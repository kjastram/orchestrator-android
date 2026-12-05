package com.orchestrator.app.ui.calendar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.BackButton
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** PLACEHOLDER (Calendar UI agent): event detail, target of `orchestrator://event/{cal}/{id}`. */
@Composable
fun EventDetailScreen(
    calendarId: String,
    eventId: String,
    onBack: () -> Unit,
    viewModel: EventDetailViewModel = hiltViewModel()
) {
    val flow = remember(calendarId, eventId) { viewModel.repository.observeEvent(calendarId, eventId) }
    val event by flow.collectAsStateWithLifecycle(initialValue = null)
    Scaffold(topBar = { AppTopBar(title = "Event", navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Text(event?.title ?: "Event not in cache", style = MaterialTheme.typography.headlineSmall)
            event?.location?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            event?.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@HiltViewModel
class EventDetailViewModel @Inject constructor(val repository: CalendarRepository) : ViewModel()
