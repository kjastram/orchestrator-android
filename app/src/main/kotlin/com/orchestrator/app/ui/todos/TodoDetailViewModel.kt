package com.orchestrator.app.ui.todos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskCategory
import com.orchestrator.app.data.model.TaskChanges
import com.orchestrator.app.data.model.TaskStatus
import com.orchestrator.app.data.repository.CategoryRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.di.ApplicationScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

data class TodoDetailState(
    /** False until the first database read for this id. */
    val loaded: Boolean = false,
    val task: Task? = null,
    /** Parent when [task] is a subtask. */
    val parent: Task? = null,
    val categories: List<TaskCategory> = emptyList(),
    /** Open top-level tasks this one could be nested under. */
    val nestCandidates: List<Task> = emptyList()
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class TodoDetailViewModel @Inject constructor(
    private val repository: TaskRepository,
    categoryRepository: CategoryRepository,
    @ApplicationScope private val appScope: CoroutineScope
) : ViewModel() {

    private val taskId = MutableStateFlow<String?>(null)

    val state: StateFlow<TodoDetailState> = taskId.flatMapLatest { id ->
        combine(
            if (id == null) kotlinx.coroutines.flow.flowOf(null) else repository.observeTask(id),
            repository.tasks,
            categoryRepository.categories
        ) { task, all, cats ->
            TodoDetailState(
                loaded = id != null,
                task = task,
                parent = task?.parentId?.let { pid -> all.firstOrNull { it.id == pid } },
                categories = cats,
                nestCandidates = all.filter { it.id != id && !it.isDone }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodoDetailState())

    private var pendingTitle: String? = null
    private var pendingNotes: String? = null
    private var saveJob: Job? = null

    fun bind(id: String) {
        if (taskId.value != id) taskId.value = id
    }

    private val id: String? get() = taskId.value

    /** Debounced: typing saves 500 ms after the last keystroke (and on leaving the screen). */
    fun editTitle(value: String) {
        pendingTitle = value
        scheduleSave()
    }

    fun editNotes(value: String) {
        pendingNotes = value
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            flushEdits()
        }
    }

    private fun takePendingChanges(): TaskChanges? {
        val title = pendingTitle?.trim()?.takeIf { it.isNotEmpty() }
        val notes = pendingNotes
        pendingTitle = null
        pendingNotes = null
        if (title == null && notes == null) return null
        return TaskChanges(
            title = title,
            description = notes?.takeIf { it.isNotBlank() },
            clearDescription = notes != null && notes.isBlank()
        )
    }

    private suspend fun flushEdits() {
        val target = id ?: return
        val changes = takePendingChanges() ?: return
        repository.update(target, changes)
    }

    private fun change(changes: TaskChanges) {
        val target = id ?: return
        viewModelScope.launch { repository.update(target, changes) }
    }

    fun setStatus(status: TaskStatus) = change(TaskChanges(status = status))

    fun setDone(done: Boolean) = setStatus(if (done) TaskStatus.DONE else TaskStatus.TODO)

    fun setDueDate(date: LocalDate?) = change(
        if (date == null) TaskChanges(clearDueDate = true, clearDueTime = true) else TaskChanges(dueDate = date)
    )

    fun setDueTime(time: LocalTime?) = change(
        if (time == null) TaskChanges(clearDueTime = true) else TaskChanges(dueTime = time)
    )

    fun setCategory(categoryId: String?) = change(
        if (categoryId == null) TaskChanges(clearCategory = true) else TaskChanges(categoryId = categoryId)
    )

    fun addSubtask(title: String) {
        val parent = id ?: return
        if (title.isBlank()) return
        viewModelScope.launch { repository.create(title = title.trim(), parentId = parent) }
    }

    fun setSubtaskDone(subId: String, done: Boolean) {
        viewModelScope.launch { repository.setCompleted(subId, done) }
    }

    fun renameSubtask(subId: String, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { repository.update(subId, TaskChanges(title = title.trim())) }
    }

    fun deleteSubtask(subId: String) {
        viewModelScope.launch { repository.delete(subId) }
    }

    suspend fun undoDeleteSubtask(subId: String): Boolean = repository.undoDelete(subId)

    fun reorderSubtasks(ids: List<String>) {
        viewModelScope.launch { repository.reorder(ids) }
    }

    fun nestUnder(parentId: String) {
        val target = id ?: return
        viewModelScope.launch { repository.move(target, parentId) }
    }

    fun moveToTopLevel() {
        val target = id ?: return
        viewModelScope.launch { repository.move(target, null) }
    }

    fun delete(onDone: () -> Unit) {
        val target = id ?: return
        saveJob?.cancel()
        pendingTitle = null
        pendingNotes = null
        viewModelScope.launch {
            repository.delete(target)
            onDone()
        }
    }

    override fun onCleared() {
        // Leaving the screen: save what was typed in the last half second.
        saveJob?.cancel()
        val target = id
        val changes = takePendingChanges()
        if (target != null && changes != null) appScope.launch { repository.update(target, changes) }
        super.onCleared()
    }

    companion object {
        const val SAVE_DEBOUNCE_MS = 500L
    }
}
