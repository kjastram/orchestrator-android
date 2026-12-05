package com.orchestrator.app.ui.todos

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskCategory
import com.orchestrator.app.data.repository.CategoryRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.store.AppPrefs
import com.orchestrator.app.data.sync.SyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

data class TodosUiState(
    /** First load: nothing cached yet and the first sync has not finished. */
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val mode: GroupMode = GroupMode.DUE,
    val grouped: GroupedTodos = GroupedTodos(emptyList(), emptyList(), 0, 0, 0),
    val categories: List<TaskCategory> = emptyList(),
    val today: LocalDate = LocalDate.now(),
    val completedExpanded: Boolean = false,
    /** Parents whose subtasks are shown inline. */
    val expanded: Set<String> = emptySet(),
    /** Just-checked ids still shown in their open section. */
    val lingering: Set<String> = emptySet(),
    val pendingWrites: Int = 0
)

@HiltViewModel
class TodosViewModel @Inject constructor(
    private val repository: TaskRepository,
    categoryRepository: CategoryRepository,
    private val syncManager: SyncManager,
    prefs: AppPrefs,
    private val clock: Clock,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val mode = savedState.getStateFlow(KEY_MODE, GroupMode.DUE.name)
    private val completedExpanded = savedState.getStateFlow(KEY_COMPLETED, false)
    private val expanded = MutableStateFlow<Set<String>>(emptySet())
    private val lingering = MutableStateFlow<Set<String>>(emptySet())
    private val refreshing = MutableStateFlow(false)

    /** Re-evaluated each minute so sections roll over at midnight. */
    private val today: Flow<LocalDate> = flow {
        while (true) {
            emit(LocalDate.now(clock))
            delay(60_000)
        }
    }.distinctUntilChanged()

    private data class Inputs(
        val tasks: List<Task>,
        val categories: List<TaskCategory>,
        val mode: GroupMode,
        val today: LocalDate,
        val lingering: Set<String>
    )

    private val grouped: Flow<Pair<Inputs, GroupedTodos>> = combine(
        repository.tasks, categoryRepository.categories, mode, today, lingering
    ) { tasks, cats, m, d, l -> Inputs(tasks, cats, GroupMode.valueOf(m), d, l) }
        .map { i -> i to TodoGrouping.group(i.tasks, i.categories, i.mode, i.today, i.lingering) }
        .flowOn(Dispatchers.Default)

    private val firstSyncDone: Flow<Boolean> = prefs.lastSyncAt.map { it != null }

    val state: StateFlow<TodosUiState> = combine(
        grouped,
        combine(refreshing, syncManager.isSyncing, firstSyncDone, ::Triple),
        combine(completedExpanded, expanded, ::Pair),
        repository.pendingWrites
    ) { (inputs, g), (r, syncing, synced), (ce, ex), pending ->
        TodosUiState(
            loading = inputs.tasks.isEmpty() && (!synced || syncing),
            refreshing = r,
            mode = inputs.mode,
            grouped = g,
            categories = inputs.categories,
            today = inputs.today,
            completedExpanded = ce,
            expanded = ex,
            lingering = inputs.lingering,
            pendingWrites = pending
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodosUiState())

    val writeErrors: SharedFlow<String> get() = repository.writeErrors

    fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            try {
                syncManager.syncAll()
            } finally {
                refreshing.value = false
            }
        }
    }

    fun setMode(m: GroupMode) {
        savedState[KEY_MODE] = m.name
    }

    fun toggleCompletedSection() {
        savedState[KEY_COMPLETED] = !completedExpanded.value
    }

    fun toggleExpanded(id: String) = expanded.update { if (id in it) it - id else it + id }

    fun expand(id: String) = expanded.update { it + id }

    /**
     * Adds a todo from the quick-add bar. Date/time chosen with chips win over words parsed from
     * the text; the recognized words are stripped from the title either way.
     */
    fun quickAdd(text: String, chipDate: LocalDate?, chipTime: LocalTime?, categoryId: String?) {
        val parse = QuickAddParser.parse(text, LocalDate.now(clock), LocalTime.now(clock))
        val title = parse.title.trim()
        if (title.isEmpty()) return
        val date = chipDate ?: parse.date
        val time = if (date != null) chipTime ?: parse.time else null
        viewModelScope.launch {
            repository.create(title = title, dueDate = date, dueTime = time, categoryId = categoryId)
        }
    }

    /** Checks a todo: it stays in place (checked) for a moment, then moves to Completed. */
    fun complete(id: String) {
        lingering.update { it + id }
        viewModelScope.launch {
            repository.setCompleted(id, true)
            delay(LINGER_MS)
            lingering.update { it - id }
        }
    }

    fun reopen(id: String) {
        lingering.update { it - id }
        viewModelScope.launch { repository.setCompleted(id, false) }
    }

    fun setSubtaskDone(id: String, done: Boolean) {
        viewModelScope.launch { repository.setCompleted(id, done) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id) }
    }

    suspend fun undoDelete(id: String): Boolean = repository.undoDelete(id)

    fun reorder(orderedIds: List<String>, categoryId: String?) {
        viewModelScope.launch { repository.reorder(orderedIds, categoryId) }
    }

    fun nest(id: String, parentId: String) {
        expanded.update { it + parentId }
        viewModelScope.launch { repository.move(id, parentId) }
    }

    fun promote(id: String) {
        viewModelScope.launch { repository.move(id, null) }
    }

    fun addSubtask(parentId: String, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { repository.create(title = title, parentId = parentId) }
    }

    companion object {
        const val LINGER_MS = 1_100L
        private const val KEY_MODE = "todos.mode"
        private const val KEY_COMPLETED = "todos.completedExpanded"
    }
}
