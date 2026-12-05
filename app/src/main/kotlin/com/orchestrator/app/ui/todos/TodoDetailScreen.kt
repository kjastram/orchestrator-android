package com.orchestrator.app.ui.todos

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
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.BackButton
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** PLACEHOLDER (Todos UI agent): todo detail, target of `orchestrator://todo/{id}`. */
@Composable
fun TodoDetailScreen(
    taskId: String,
    onBack: () -> Unit,
    viewModel: TodoDetailViewModel = hiltViewModel()
) {
    val flow = remember(taskId) { viewModel.repository.observeTask(taskId) }
    val task by flow.collectAsStateWithLifecycle(initialValue = null)
    Scaffold(topBar = { AppTopBar(title = "Todo", navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Text(task?.title ?: "Todo not found", style = MaterialTheme.typography.headlineSmall)
            task?.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            task?.subtasks?.forEach { Text("• ${it.title}", style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@HiltViewModel
class TodoDetailViewModel @Inject constructor(val repository: TaskRepository) : ViewModel()
