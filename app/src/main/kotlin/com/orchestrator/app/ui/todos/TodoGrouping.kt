package com.orchestrator.app.ui.todos

import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskCategory
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** How the open todos are split into sections. */
enum class GroupMode { DUE, CATEGORY }

/** Buckets for [GroupMode.DUE], in display order. */
enum class DueBucket(val title: String) {
    OVERDUE("Overdue"),
    TODAY("Today"),
    TOMORROW("Tomorrow"),
    NEXT_7_DAYS("Next 7 days"),
    LATER("Later"),
    NO_DATE("No date");

    companion object {
        fun of(date: LocalDate?, today: LocalDate): DueBucket = when {
            date == null -> NO_DATE
            date.isBefore(today) -> OVERDUE
            date == today -> TODAY
            date == today.plusDays(1) -> TOMORROW
            !date.isAfter(today.plusDays(6)) -> NEXT_7_DAYS
            else -> LATER
        }
    }
}

/**
 * One list section. [key] is stable across recompositions ("due:TODAY", "cat:<id>", "cat:none").
 * [categoryId] is set for category sections (null for "No category" and due sections).
 * [reorderable]: drag-to-reorder persists for this section (category sections only: task
 * positions are per category on the backend).
 */
data class TodoSection(
    val key: String,
    val title: String,
    val tasks: List<Task>,
    val bucket: DueBucket? = null,
    val categoryId: String? = null,
    val isCategory: Boolean = false,
    val reorderable: Boolean = false
)

data class GroupedTodos(
    val sections: List<TodoSection>,
    /** Done top-level tasks, most recently completed first. */
    val completed: List<Task>,
    val openCount: Int,
    val overdueCount: Int,
    val todayCount: Int
)

/** Pure grouping/sorting for the Todos list. Unit-tested in TodoGroupingTest. */
object TodoGrouping {

    const val NO_CATEGORY_KEY = "cat:none"

    /**
     * @param tasks top-level tasks with subtasks nested (TaskRepository.tasks).
     * @param lingering ids just completed that should stay in their open section briefly
     *   (shown checked) before moving to Completed.
     */
    fun group(
        tasks: List<Task>,
        categories: List<TaskCategory>,
        mode: GroupMode,
        today: LocalDate,
        lingering: Set<String> = emptySet()
    ): GroupedTodos {
        val open = tasks.filter { !it.isDone || it.id in lingering }
        val completed = tasks
            .filter { it.isDone && it.id !in lingering }
            .sortedWith(completedOrder)
        val sections = when (mode) {
            GroupMode.DUE -> byDue(open, today)
            GroupMode.CATEGORY -> byCategory(open, categories)
        }
        val reallyOpen = open.filter { !it.isDone }
        return GroupedTodos(
            sections = sections,
            completed = completed,
            openCount = reallyOpen.size,
            overdueCount = reallyOpen.count { DueBucket.of(it.dueDate, today) == DueBucket.OVERDUE },
            todayCount = reallyOpen.count { it.dueDate == today }
        )
    }

    /** Date, then timed before untimed (by time), then manual position, then creation. */
    val dueOrder: Comparator<Task> = compareBy<Task, LocalDate?>(nullsLast()) { it.dueDate }
        .thenBy(nullsLast()) { it.dueTime }
        .thenBy { it.position }
        .thenBy(nullsLast()) { it.createdAt }

    val positionOrder: Comparator<Task> = compareBy<Task> { it.position }
        .thenBy(nullsLast()) { it.createdAt }

    val completedOrder: Comparator<Task> =
        compareByDescending<Task, Instant?>(nullsFirst()) { it.completedAt ?: it.updatedAt }
            .thenBy { it.title.lowercase() }

    fun byDue(open: List<Task>, today: LocalDate): List<TodoSection> =
        open.groupBy { DueBucket.of(it.dueDate, today) }
            .toSortedMap()
            .map { (bucket, list) ->
                TodoSection(
                    key = "due:${bucket.name}",
                    title = bucket.title,
                    tasks = list.sortedWith(if (bucket == DueBucket.NO_DATE) positionOrder else dueOrder),
                    bucket = bucket
                )
            }

    fun byCategory(open: List<Task>, categories: List<TaskCategory>): List<TodoSection> {
        val known = categories.associateBy { it.id }
        val grouped = open.groupBy { t -> t.categoryId?.takeIf { it in known } }
        val ordered = categories.sortedWith(compareBy<TaskCategory> { it.position }.thenBy { it.name.lowercase() })
        val sections = ordered.mapNotNull { cat ->
            grouped[cat.id]?.let { list ->
                TodoSection(
                    key = "cat:${cat.id}",
                    title = cat.name,
                    tasks = list.sortedWith(positionOrder),
                    categoryId = cat.id,
                    isCategory = true,
                    reorderable = true
                )
            }
        }
        val none = grouped[null]?.let { list ->
            TodoSection(
                key = NO_CATEGORY_KEY,
                title = "No category",
                tasks = list.sortedWith(positionOrder),
                isCategory = true,
                reorderable = true
            )
        }
        return sections + listOfNotNull(none)
    }

    /** "2/5" style progress, null when there are no subtasks. */
    fun subtaskProgress(task: Task): Pair<Int, Int>? =
        task.subtasks.takeIf { it.isNotEmpty() }?.let { s -> s.count { it.isDone } to s.size }

    /** Moves [fromId] to [toId]'s slot in [ids] (drag reorder). Unknown ids leave it unchanged. */
    fun move(ids: List<String>, fromId: String, toId: String): List<String> {
        val from = ids.indexOf(fromId)
        val to = ids.indexOf(toId)
        if (from < 0 || to < 0 || from == to) return ids
        return ids.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** True when [task] is due before [now] (date in the past, or today with a passed time). */
    fun isOverdue(task: Task, today: LocalDate, now: LocalTime = LocalTime.MAX): Boolean {
        val date = task.dueDate ?: return false
        if (task.isDone) return false
        return date.isBefore(today) || (date == today && task.dueTime != null && task.dueTime.isBefore(now))
    }
}
