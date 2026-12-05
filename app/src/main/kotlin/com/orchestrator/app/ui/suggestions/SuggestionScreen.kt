package com.orchestrator.app.ui.suggestions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.data.repository.SuggestionRepository
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.BackButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** PLACEHOLDER: suggestion detail, target of `orchestrator://suggestion/{id}`. */
@Composable
fun SuggestionScreen(
    suggestionId: String,
    onBack: () -> Unit,
    onOpenTodo: (String) -> Unit,
    viewModel: SuggestionViewModel = hiltViewModel()
) {
    val flow = remember(suggestionId) { viewModel.repository.observe(suggestionId) }
    val suggestion by flow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { AppTopBar(title = "Suggestion", navigationIcon = { BackButton(onBack, close = true) }) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val s = suggestion
            if (s == null) {
                Text("Suggestion not found", style = MaterialTheme.typography.titleMedium)
                return@Column
            }
            Text(s.taskTitle ?: "Todo", style = MaterialTheme.typography.headlineSmall)
            Text(s.message, style = MaterialTheme.typography.bodyLarge)
            s.reason?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { viewModel.repository.accept(s.id); onBack() } }) { Text("Schedule") }
                OutlinedButton(onClick = { scope.launch { viewModel.repository.snooze(s.id, 60); onBack() } }) { Text("Snooze 1 h") }
                TextButton(onClick = { scope.launch { viewModel.repository.dismiss(s.id); onBack() } }) { Text("Dismiss") }
            }
            TextButton(onClick = { onOpenTodo(s.taskId) }) { Text("Open todo") }
        }
    }
}

@HiltViewModel
class SuggestionViewModel @Inject constructor(val repository: SuggestionRepository) : ViewModel()
