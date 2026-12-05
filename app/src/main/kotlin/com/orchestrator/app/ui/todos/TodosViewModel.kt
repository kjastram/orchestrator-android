package com.orchestrator.app.ui.todos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.sync.SyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class TodosUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val tasks: List<Task> = emptyList()
)

/** PLACEHOLDER view model (Todos UI agent replaces it). */
@HiltViewModel
class TodosViewModel @Inject constructor(
    private val repository: TaskRepository,
    private val syncManager: SyncManager
) : ViewModel() {

    private val refreshing = MutableStateFlow(false)

    val state: StateFlow<TodosUiState> = combine(repository.tasks, refreshing) { tasks, r ->
        TodosUiState(loading = false, refreshing = r, tasks = tasks.sortedBy { it.isDone })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodosUiState())

    fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            syncManager.syncAll()
            refreshing.value = false
        }
    }

    fun create(title: String, due: LocalDate?) {
        viewModelScope.launch { repository.create(title = title, dueDate = due) }
    }

    fun setCompleted(id: String, done: Boolean) {
        viewModelScope.launch { repository.setCompleted(id, done) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id) }
    }

    suspend fun undoDelete(id: String) {
        repository.undoDelete(id)
    }
}
