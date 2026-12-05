package com.orchestrator.app.ui.todos

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SubdirectoryArrowLeft
import androidx.compose.material.icons.outlined.SubdirectoryArrowRight
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskStatus
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.BackButton
import com.orchestrator.app.ui.components.DateChip
import com.orchestrator.app.ui.components.EmptyState
import com.orchestrator.app.ui.components.SkeletonList
import com.orchestrator.app.ui.components.TimeChip
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showMessage
import com.orchestrator.app.ui.components.showUndo
import com.orchestrator.app.ui.theme.AppTheme
import com.orchestrator.app.ui.theme.Motion
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Todo detail (also the target of `orchestrator://todo/{id}`). Every edit saves as you go. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun TodoDetailScreen(
    taskId: String,
    onBack: () -> Unit,
    viewModel: TodoDetailViewModel = hiltViewModel()
) {
    LaunchedEffect(taskId) { viewModel.bind(taskId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val task = state.task
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var nestPicker by rememberSaveable { mutableStateOf(false) }

    // Local text, seeded once from the database so DB echoes never fight the cursor.
    var title by rememberSaveable(taskId) { mutableStateOf<String?>(null) }
    var notes by rememberSaveable(taskId) { mutableStateOf<String?>(null) }
    LaunchedEffect(task?.id) {
        if (task != null) {
            if (title == null) title = task.title
            if (notes == null) notes = task.description.orEmpty()
        }
    }

    Scaffold(
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            AppTopBar(
                title = when {
                    task == null -> ""
                    task.isSubtask -> "Subtask"
                    else -> "Todo"
                },
                navigationIcon = { BackButton(onBack) },
                scrollBehavior = scrollBehavior,
                actions = {
                    if (task != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete todo") }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (task.isSubtask) {
                                    DropdownMenuItem(
                                        text = { Text("Move to top level") },
                                        leadingIcon = { Icon(Icons.Outlined.SubdirectoryArrowLeft, null) },
                                        onClick = {
                                            menuOpen = false
                                            haptics.confirm()
                                            viewModel.moveToTopLevel()
                                            scope.launch { snackbar.showMessage("Moved to top level") }
                                        }
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text("Make subtask of…") },
                                        leadingIcon = { Icon(Icons.Outlined.SubdirectoryArrowRight, null) },
                                        enabled = task.subtasks.isEmpty(),
                                        onClick = { menuOpen = false; nestPicker = true }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        },
        snackbarHost = { AppSnackbarHost(snackbar) }
    ) { padding ->
        when {
            !state.loaded -> SkeletonList(Modifier.padding(padding), count = 4)
            task == null -> EmptyState(
                icon = Icons.Outlined.SearchOff,
                title = "Todo not found",
                message = "It may have been deleted on another device.",
                actionLabel = "Back",
                onAction = onBack,
                modifier = Modifier.padding(padding)
            )
            else -> DetailContent(
                task = task,
                state = state,
                title = title ?: task.title,
                notes = notes ?: task.description.orEmpty(),
                onTitle = { title = it; viewModel.editTitle(it) },
                onNotes = { notes = it; viewModel.editNotes(it) },
                viewModel = viewModel,
                onDeletedSubtask = { sub ->
                    scope.launch {
                        snackbar.showUndo("Deleted “${sub.title.take(40)}”", onUndo = {
                            if (!viewModel.undoDeleteSubtask(sub.id)) snackbar.showMessage("Too late to undo")
                        })
                    }
                },
                modifier = Modifier
                    .padding(padding)
                    .imePadding()
            )
        }
    }

    if (confirmDelete && task != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("Delete this todo?") },
            text = {
                Text(
                    if (task.subtasks.isNotEmpty()) "“${task.title}” and its ${task.subtasks.size} subtasks will be deleted."
                    else "“${task.title}” will be deleted."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    haptics.reject()
                    viewModel.delete(onDone = onBack)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    if (nestPicker && task != null) {
        NestPickerDialog(
            candidates = state.nestCandidates,
            onDismiss = { nestPicker = false },
            onPick = { parent ->
                nestPicker = false
                haptics.confirm()
                viewModel.nestUnder(parent.id)
                scope.launch { snackbar.showMessage("Now a subtask of “${parent.title.take(40)}”") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    task: Task,
    state: TodoDetailState,
    title: String,
    notes: String,
    onTitle: (String) -> Unit,
    onNotes: (String) -> Unit,
    viewModel: TodoDetailViewModel,
    onDeletedSubtask: (Task) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    val listState = rememberLazyListState()
    val today = LocalDate.now()

    // Subtask drag reorder (handle drag, no long press needed).
    var subOrder by remember { mutableStateOf<List<String>?>(null) }
    var subOrigin by remember { mutableStateOf<List<String>>(emptyList()) }
    val dragDrop = rememberLazyDragDropState(listState) { from, to ->
        val order = subOrder ?: return@rememberLazyDragDropState false
        val f = (from as? String)?.removePrefix("sub:") ?: return@rememberLazyDragDropState false
        val t = (to as? String)?.takeIf { it.startsWith("sub:") }?.removePrefix("sub:")
            ?: return@rememberLazyDragDropState false
        val moved = TodoGrouping.move(order, f, t)
        if (moved == order) return@rememberLazyDragDropState false
        subOrder = moved
        haptics.segmentTick()
        true
    }
    LaunchedEffect(task.subtasks) { if (dragDrop.draggingKey == null) subOrder = null }
    val subtasks = remember(task.subtasks, subOrder) {
        val o = subOrder ?: return@remember task.subtasks
        val byId = task.subtasks.associateBy { it.id }
        o.mapNotNull { byId[it] } + task.subtasks.filter { it.id !in o }
    }

    LazyColumn(state = listState, modifier = modifier.fillMaxSize()) {
        item(key = "title") {
            Row(
                Modifier.padding(start = 8.dp, end = 20.dp, top = 8.dp),
                verticalAlignment = Alignment.Top
            ) {
                TodoCheckbox(
                    checked = task.isDone,
                    onCheckedChange = { if (it) haptics.confirm() else haptics.tick(); viewModel.setDone(it) },
                    size = 26.dp,
                    tint = task.categoryId?.let { CategoryColors.of(it) } ?: MaterialTheme.colorScheme.primary,
                    label = "Complete ${task.title}"
                )
                BasicTextField(
                    value = title,
                    onValueChange = { onTitle(it.replace("\n", " ")) },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textDecoration = if (task.isDone) TextDecoration.LineThrough else null
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 8.dp)
                        .testTag("detail_title"),
                    decorationBox = { inner ->
                        Box {
                            if (title.isEmpty()) {
                                Text(
                                    "Title", style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                    }
                )
            }
        }
        state.parent?.let { parent ->
            item(key = "parent") {
                Row(
                    Modifier.padding(start = 56.dp, end = 20.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.SubdirectoryArrowRight, null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Subtask of “${parent.title}”",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        item(key = "status") {
            val options = listOf(TaskStatus.TODO to "To do", TaskStatus.IN_PROGRESS to "In progress", TaskStatus.DONE to "Done")
            SingleChoiceSegmentedButtonRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                options.forEachIndexed { i, (s, label) ->
                    SegmentedButton(
                        selected = task.status == s,
                        onClick = {
                            if (s == TaskStatus.DONE) haptics.confirm() else haptics.tick()
                            viewModel.setStatus(s)
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
        item(key = "fields") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                FieldRow(Icons.Outlined.CalendarToday, "Due") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateChip(
                            date = task.dueDate,
                            onDateChange = { viewModel.setDueDate(it) },
                            placeholder = "Add date",
                            today = today,
                            modifier = Modifier.testTag("detail_date")
                        )
                        if (task.dueDate != null) {
                            TimeChip(time = task.dueTime, onTimeChange = { viewModel.setDueTime(it) }, placeholder = "Add time")
                        }
                    }
                    val overdue = task.dueDate?.let { d -> if (!task.isDone) com.orchestrator.app.ui.components.DateLabels.overdueLabel(d, today) else null }
                    if (overdue != null) {
                        Text(overdue, style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.overdue)
                    }
                }
                FieldRow(Icons.AutoMirrored.Outlined.Label, "Category") {
                    CategoryChip(
                        categoryId = task.categoryId,
                        categories = state.categories,
                        onCategoryChange = { haptics.tick(); viewModel.setCategory(it) },
                        placeholder = "No category"
                    )
                }
                FieldRow(Icons.AutoMirrored.Outlined.Notes, "Notes", alignTop = true) {
                    BasicTextField(
                        value = notes,
                        onValueChange = onNotes,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("detail_notes"),
                        decorationBox = { inner ->
                            Box(Modifier.padding(vertical = 12.dp)) {
                                if (notes.isEmpty()) {
                                    Text(
                                        "Add notes", style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        }
                    )
                }
            }
        }

        if (!task.isSubtask) {
            item(key = "sub_header") {
                val progress = TodoGrouping.subtaskProgress(task)
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Subtasks", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.weight(1f))
                        if (progress != null) {
                            Text(
                                "${progress.first} of ${progress.second} done",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (progress != null) {
                        val fraction by animateFloatAsState(
                            progress.first.toFloat() / progress.second, Motion.emphasized(), label = "progress"
                        )
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            color = if (progress.first == progress.second) AppTheme.colors.success else MaterialTheme.colorScheme.primary,
                            drawStopIndicator = {}
                        )
                    }
                }
            }
            items(subtasks, key = { "sub:${it.id}" }) { sub ->
                val key = "sub:${sub.id}"
                val dragging = dragDrop.isDragging(key)
                val latestIds by rememberUpdatedState(subtasks.map { it.id })
                DetailSubtaskRow(
                    sub = sub,
                    dragging = dragging,
                    offsetY = if (dragging) dragDrop.draggedOffsetY else 0f,
                    onToggle = { done ->
                        if (done) haptics.confirm() else haptics.tick()
                        viewModel.setSubtaskDone(sub.id, done)
                    },
                    onRename = { viewModel.renameSubtask(sub.id, it) },
                    onDelete = {
                        haptics.reject()
                        viewModel.deleteSubtask(sub.id)
                        onDeletedSubtask(sub)
                    },
                    handleModifier = Modifier.pointerInput(sub.id) {
                        detectDragGestures(
                            onDragStart = {
                                haptics.dragStart()
                                subOrder = latestIds
                                subOrigin = latestIds
                                dragDrop.start(key)
                            },
                            onDrag = { change, amount -> change.consume(); dragDrop.drag(amount) },
                            onDragEnd = {
                                dragDrop.end()
                                val order = subOrder
                                if (order != null && order != subOrigin) viewModel.reorderSubtasks(order) else subOrder = null
                            },
                            onDragCancel = { dragDrop.end(); subOrder = null }
                        )
                    },
                    modifier = if (dragging) Modifier.zIndex(1f) else Modifier.animateItem(placementSpec = Motion.itemPlacement)
                )
            }
            item(key = "sub_add") { AddSubtaskField(onAdd = { viewModel.addSubtask(it) }) }
        }

        item(key = "info") { InfoFooter(task) }
        item(key = "bottom") { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
private fun FieldRow(
    icon: ImageVector,
    label: String,
    alignTop: Boolean = false,
    content: @Composable () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = if (alignTop) Alignment.Top else Alignment.CenterVertically
    ) {
        Icon(
            icon, contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = if (alignTop) 12.dp else 0.dp)
                .size(22.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun DetailSubtaskRow(
    sub: Task,
    dragging: Boolean,
    offsetY: Float,
    onToggle: (Boolean) -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    handleModifier: Modifier,
    modifier: Modifier = Modifier
) {
    var text by remember(sub.id) { mutableStateOf(sub.title) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(sub.title) { if (!focused) text = sub.title }
    val lift by animateFloatAsState(if (dragging) 1f else 0f, Motion.snappy(), label = "lift")
    val titleColor by animateColorAsState(
        if (sub.isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        label = "subColor"
    )
    Row(
        modifier
            .graphicsLayer { translationY = offsetY }
            .then(if (lift > 0f) Modifier.shadow((6 * lift).dp, MaterialTheme.shapes.medium) else Modifier)
            .background(
                if (lift > 0f) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                MaterialTheme.shapes.medium
            )
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            handleModifier.size(width = 32.dp, height = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.DragIndicator, "Reorder",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
        TodoCheckbox(
            checked = sub.isDone,
            onCheckedChange = onToggle,
            size = 20.dp,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            label = "Complete ${sub.title}"
        )
        BasicTextField(
            value = text,
            onValueChange = { text = it.replace("\n", " ") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = titleColor,
                textDecoration = if (sub.isDone) TextDecoration.LineThrough else null
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (text != sub.title) onRename(text) }),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged {
                    if (focused && !it.isFocused && text != sub.title) onRename(text)
                    focused = it.isFocused
                }
        )
        if (sub.pendingSync) {
            Icon(
                Icons.Outlined.CloudUpload, "Not synced yet",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(14.dp)
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Close, "Delete subtask", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AddSubtaskField(onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 36.dp, end = 16.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.primary)
        }
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (text.isNotBlank()) {
                    onAdd(text)
                    text = ""
                }
            }),
            modifier = Modifier
                .weight(1f)
                .testTag("detail_subtask_add"),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) Text("Add subtask", style = MaterialTheme.typography.bodyLarge, color = muted)
                    inner()
                }
            }
        )
    }
}

private val infoFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun Instant.pretty(): String = infoFormat.format(atZone(ZoneId.systemDefault()))

@Composable
private fun InfoFooter(task: Task) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        task.createdAt?.let { Text("Created ${it.pretty()}", style = MaterialTheme.typography.labelMedium, color = muted) }
        if (task.isDone) {
            task.completedAt?.let {
                Text("Completed ${it.pretty()}", style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.success)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (task.pendingSync) Icons.Outlined.CloudUpload else Icons.Outlined.CloudDone, null,
                tint = muted.copy(alpha = 0.7f), modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (task.pendingSync) "Changes waiting to sync" else "Synced",
                style = MaterialTheme.typography.labelMedium,
                color = muted.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun NestPickerDialog(candidates: List<Task>, onDismiss: () -> Unit, onPick: (Task) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.SubdirectoryArrowRight, null) },
        title = { Text("Make subtask of…") },
        text = {
            if (candidates.isEmpty()) {
                Text("There are no other open todos.")
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(candidates, key = { it.id }) { t ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(t) }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            com.orchestrator.app.ui.components.ColorDot(
                                t.categoryId?.let { CategoryColors.of(it) } ?: MaterialTheme.colorScheme.outline,
                                size = 10.dp,
                                outlined = t.categoryId == null
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(t.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
