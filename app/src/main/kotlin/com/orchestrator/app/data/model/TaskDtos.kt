package com.orchestrator.app.data.model

import com.google.gson.annotations.SerializedName

/** Wire shape of `TaskResponse` (`api/tasks*`). Subtasks are nested one level deep. */
data class TaskDto(
    @SerializedName("id") val id: String,
    @SerializedName("title") val title: String,
    @SerializedName("description") val description: String? = null,
    @SerializedName("status") val status: String, // "todo" | "in_progress" | "done"
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("updated_at") val updatedAt: String,
    @SerializedName("due_date") val dueDate: String? = null, // YYYY-MM-DD
    @SerializedName("due_time") val dueTime: String? = null, // HH:MM, local (user tz)
    @SerializedName("completed_at") val completedAt: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("parent_id") val parentId: String? = null,
    @SerializedName("position") val position: Int = 0,
    @SerializedName("subtasks") val subtasks: List<TaskDto>? = emptyList()
)

data class TaskCreate(
    @SerializedName("title") val title: String,
    @SerializedName("description") val description: String? = null,
    @SerializedName("due_date") val dueDate: String? = null,
    @SerializedName("due_time") val dueTime: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("parent_id") val parentId: String? = null,
    @SerializedName("position") val position: Int? = null
)

/**
 * PATCH body. Gson drops null fields, so a null here means "leave unchanged".
 * To set a field to null, list it in [clear] (`description`, `due_date`, `due_time`,
 * `category_id`). Clearing `due_date` also clears `due_time` on the backend.
 */
data class TaskUpdate(
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("status") val status: String? = null,
    @SerializedName("due_date") val dueDate: String? = null,
    @SerializedName("due_time") val dueTime: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("position") val position: Int? = null,
    @SerializedName("clear") val clear: List<String>? = null
)

data class TaskReorderItem(
    @SerializedName("id") val id: String,
    @SerializedName("position") val position: Int,
    @SerializedName("category_id") val categoryId: String? = null
)

/** Nest under [parentId], or promote to top level with [toTopLevel] (always serialized). */
data class TaskMove(
    @SerializedName("parent_id") val parentId: String? = null,
    @SerializedName("to_top_level") val toTopLevel: Boolean = false
)

data class CategoryDto(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("position") val position: Int = 0,
    @SerializedName("task_count") val taskCount: Int = 0,
    @SerializedName("created_at") val createdAt: String? = null
)

data class CategoryCreate(@SerializedName("name") val name: String)

data class CategoryUpdate(
    @SerializedName("name") val name: String? = null,
    @SerializedName("position") val position: Int? = null
)
