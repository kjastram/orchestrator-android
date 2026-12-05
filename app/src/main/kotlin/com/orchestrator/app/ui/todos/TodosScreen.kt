package com.orchestrator.app.ui.todos

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskCategory
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.ColorDot
import com.orchestrator.app.ui.components.DateLabels
import com.orchestrator.app.ui.components.EmptyState
import com.orchestrator.app.ui.components.QuickDateChips
import com.orchestrator.app.ui.components.SkeletonList
import com.orchestrator.app.ui.components.SwipeAction
import com.orchestrator.app.ui.components.SwipeableRow
import com.orchestrator.app.ui.components.TimeChip
import com.orchestrator.app.ui.components.TopBarStyle
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showMessage
import com.orchestrator.app.ui.components.showUndo
import com.orchestrator.app.ui.theme.AppTheme
import com.orchestrator.app.ui.theme.Motion
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

private const val COMPLETED_LIMIT = 50

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TodosScreen(
    onOpenSettings: () -> Unit,
    onOpenTodo: (String) -> Unit,
    viewModel: TodosViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val is24 = remember(context) { DateFormat.is24HourFormat(context) }
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var adding by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.writeErrors.collect { snackbar.showMessage(it) } }
    BackHandler(enabled = adding) { adding = false }

    val categoriesById = remember(state.categories) { state.categories.associateBy { it.id } }

    // ---- Drag to reorder / nest (category view) ----
    // While dragging (and until the repository echoes the new order) the section uses this order.
    var dragOrder by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var dragSectionKey by remember { mutableStateOf<String?>(null) }
    // Section order when the drag started (the displayed order follows dragOrder while dragging).
    var dragOrigin by remember { mutableStateOf<List<String>>(emptyList()) }
    val density = LocalDensity.current
    val nestThresholdPx = with(density) { 56.dp.toPx() }
    val dragDrop = rememberLazyDragDropState(listState) { from, to ->
        val sectionKey = dragSectionKey ?: return@rememberLazyDragDropState false
        val current = dragOrder?.takeIf { it.first == sectionKey }?.second ?: return@rememberLazyDragDropState false
        val fromId = (from as? String)?.removePrefix("t:") ?: return@rememberLazyDragDropState false
        val toId = (to as? String)?.takeIf { it.startsWith("t:") }?.removePrefix("t:")
            ?: return@rememberLazyDragDropState false
        if (toId !in current) return@rememberLazyDragDropState false
        val moved = TodoGrouping.move(current, fromId, toId)
        if (moved == current) return@rememberLazyDragDropState false
        dragOrder = sectionKey to moved
        haptics.segmentTick()
        true
    }
    // Drop the local order once the repository has caught up (or the section changed).
    LaunchedEffect(state.grouped) {
        if (dragDrop.draggingKey == null) {
            dragOrder = null
            dragSectionKey = null
        }
    }
    val nestArmed by remember { derivedStateOf { dragDrop.draggingKey != null && dragDrop.dragX > nestThresholdPx } }
    LaunchedEffect(nestArmed) { if (nestArmed) haptics.threshold() }

    val sections = remember(state.grouped.sections, dragOrder) {
        val override = dragOrder
        if (override == null) state.grouped.sections
        else state.grouped.sections.map { s ->
            if (s.key != override.first) s
            else {
                val byId = s.tasks.associateBy { it.id }
                s.copy(tasks = override.second.mapNotNull { byId[it] } + s.tasks.filter { it.id !in override.second })
            }
        }
    }

    fun completeWithUndo(task: Task) {
        haptics.confirm()
        viewModel.complete(task.id)
        scope.launch {
            snackbar.showUndo("Completed “${task.title.take(40)}”", onUndo = { viewModel.reopen(task.id) })
        }
    }

    // Lazy items save their swipe state by key; a restored row must not come back "swiped
    // away" (it would fire delete again), so bump a generation that resets it.
    val swipeGen = remember { mutableStateMapOf<String, Int>() }

    fun deleteWithUndo(task: Task) {
        viewModel.delete(task.id)
        scope.launch {
            snackbar.showUndo("Deleted “${task.title.take(40)}”", onUndo = {
                if (viewModel.undoDelete(task.id)) swipeGen[task.id] = (swipeGen[task.id] ?: 0) + 1
                else snackbar.showMessage("Too late to undo")
            })
        }
    }

    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex < 2 } }

    Scaffold(
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            AppTopBar(
                title = "Todos",
                style = TopBarStyle.Large,
                onOpenSettings = onOpenSettings,
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { AppSnackbarHost(snackbar) },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !adding,
                enter = fadeIn(Motion.standard()) + slideInVertically(Motion.emphasized()) { it / 2 },
                exit = fadeOut(Motion.standard(Motion.SHORT_3))
            ) {
                ExtendedFloatingActionButton(
                    onClick = { haptics.tick(); adding = true },
                    expanded = fabExpanded,
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("New todo") },
                    modifier = Modifier.testTag("todo_fab")
                )
            }
        },
        bottomBar = {
            AnimatedVisibility(
                visible = adding,
                enter = slideInVertically(Motion.emphasized(Motion.MEDIUM_2)) { it } + fadeIn(),
                exit = slideOutVertically(Motion.emphasized(Motion.SHORT_4)) { it } + fadeOut()
            ) {
                QuickAddBar(
                    categories = state.categories,
                    today = state.today,
                    onAdd = { title, date, time, cat ->
                        haptics.confirm()
                        viewModel.quickAdd(title, date, time, cat)
                    },
                    onClose = { adding = false }
                )
            }
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.loading) {
                Column {
                    ControlsRow(state.mode, null, onMode = {})
                    SkeletonList(count = 8)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("todos_list")
                ) {
                    item(key = "controls", contentType = "controls") {
                        ControlsRow(
                            mode = state.mode,
                            summary = summaryText(state.grouped),
                            onMode = { haptics.tick(); viewModel.setMode(it) }
                        )
                    }
                    if (sections.isEmpty()) {
                        item(key = "empty", contentType = "empty") {
                            EmptyState(
                                icon = Icons.Outlined.TaskAlt,
                                title = "All clear",
                                message = if (state.grouped.completed.isEmpty()) "Nothing to do yet. Tap New todo to add one."
                                else "Everything is done. Enjoy the quiet.",
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                    sections.forEach { section ->
                        item(key = "h:${section.key}", contentType = "header") {
                            TodoSectionHeader(
                                section = section,
                                modifier = Modifier.animateItem(placementSpec = Motion.itemPlacement)
                            )
                        }
                        val sectionIds = section.tasks.map { it.id }
                        section.tasks.forEachIndexed { index, task ->
                            val key = "t:${task.id}"
                            item(key = key, contentType = "task") {
                                val dragging = dragDrop.isDragging(key)
                                // The gesture block outlives recompositions: read the latest values.
                                val latestIds by rememberUpdatedState(sectionIds)
                                val latestTask by rememberUpdatedState(task)
                                val canDrag = section.reorderable && !task.isDone
                                val above = section.tasks.getOrNull(index - 1)
                                val nestTarget = if (dragging && nestArmed && task.subtasks.isEmpty() && above != null) above else null
                                TaskListItem(
                                    task = task,
                                    swipeGen = swipeGen[task.id] ?: 0,
                                    section = section,
                                    category = task.categoryId?.let(categoriesById::get),
                                    showCategory = !section.isCategory,
                                    today = state.today,
                                    is24 = is24,
                                    expanded = task.id in state.expanded,
                                    dragging = dragging,
                                    dragOffsetY = if (dragging) dragDrop.draggedOffsetY else 0f,
                                    dragX = if (dragging) dragDrop.dragX else 0f,
                                    nestTarget = nestTarget,
                                    onCheck = { checked ->
                                        if (checked) completeWithUndo(task) else { haptics.tick(); viewModel.reopen(task.id) }
                                    },
                                    onOpen = { onOpenTodo(task.id) },
                                    onToggleExpand = { haptics.tick(); viewModel.toggleExpanded(task.id) },
                                    onDelete = { deleteWithUndo(task) },
                                    dragModifier = if (!canDrag) Modifier else Modifier.pointerInput(task.id, section.key) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptics.dragStart()
                                                dragSectionKey = section.key
                                                dragOrder = section.key to latestIds
                                                dragOrigin = latestIds
                                                dragDrop.start(key)
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragDrop.drag(amount)
                                            },
                                            onDragEnd = {
                                                val nest = nestArmed
                                                dragDrop.end()
                                                val order = dragOrder?.second
                                                if (order == null) return@detectDragGesturesAfterLongPress
                                                val pos = order.indexOf(task.id)
                                                val parentId = order.getOrNull(pos - 1)
                                                if (nest && parentId != null && latestTask.subtasks.isEmpty()) {
                                                    haptics.confirm()
                                                    dragOrder = null
                                                    viewModel.nest(task.id, parentId)
                                                } else if (order != dragOrigin) {
                                                    viewModel.reorder(order, section.categoryId)
                                                } else {
                                                    dragOrder = null
                                                }
                                            },
                                            onDragCancel = {
                                                dragDrop.end()
                                                dragOrder = null
                                            }
                                        )
                                    },
                                    modifier = if (dragging) Modifier.zIndex(1f)
                                    else Modifier.animateItem(placementSpec = Motion.itemPlacement)
                                )
                            }
                            if (task.id in state.expanded && task.subtasks.isNotEmpty() && !dragDrop.isDragging(key)) {
                                subtaskItems(
                                    parent = task,
                                    swipeGen = { swipeGen[it] ?: 0 },
                                    onOpenTodo = onOpenTodo,
                                    onToggle = { sub, done ->
                                        if (done) haptics.confirm() else haptics.tick()
                                        viewModel.setSubtaskDone(sub.id, done)
                                    },
                                    onDelete = { deleteWithUndo(it) },
                                    onPromote = { sub ->
                                        haptics.confirm()
                                        viewModel.promote(sub.id)
                                        scope.launch { snackbar.showMessage("Moved “${sub.title.take(40)}” to top level") }
                                    },
                                    onAdd = { title -> viewModel.addSubtask(task.id, title) }
                                )
                            }
                        }
                    }
                    if (state.grouped.completed.isNotEmpty()) {
                        item(key = "h:completed", contentType = "header") {
                            CompletedHeader(
                                count = state.grouped.completed.size,
                                expanded = state.completedExpanded,
                                onToggle = { haptics.tick(); viewModel.toggleCompletedSection() },
                                modifier = Modifier.animateItem(placementSpec = Motion.itemPlacement)
                            )
                        }
                        if (state.completedExpanded) {
                            val shown = state.grouped.completed.take(COMPLETED_LIMIT)
                            shown.forEach { task ->
                                item(key = "t:${task.id}", contentType = "task") {
                                    TaskListItem(
                                        task = task,
                                        swipeGen = swipeGen[task.id] ?: 0,
                                        section = null,
                                        category = task.categoryId?.let(categoriesById::get),
                                        showCategory = true,
                                        today = state.today,
                                        is24 = is24,
                                        expanded = false,
                                        dragging = false,
                                        dragOffsetY = 0f,
                                        dragX = 0f,
                                        nestTarget = null,
                                        onCheck = { checked ->
                                            if (!checked) { haptics.tick(); viewModel.reopen(task.id) }
                                        },
                                        onOpen = { onOpenTodo(task.id) },
                                        onToggleExpand = {},
                                        onDelete = { deleteWithUndo(task) },
                                        dragModifier = Modifier,
                                        modifier = Modifier.animateItem(placementSpec = Motion.itemPlacement)
                                    )
                                }
                            }
                            if (state.grouped.completed.size > COMPLETED_LIMIT) {
                                item(key = "completed_more", contentType = "note") {
                                    Text(
                                        "Showing the ${COMPLETED_LIMIT} most recent",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                                    )
                                }
                            }
                        }
                    }
                    item(key = "bottom_space", contentType = "space") { Spacer(Modifier.height(96.dp)) }
                }
            }
        }
    }
}

private fun summaryText(g: GroupedTodos): String? {
    if (g.openCount == 0) return null
    val parts = buildList {
        if (g.overdueCount > 0) add("${g.overdueCount} overdue")
        if (g.todayCount > 0) add("${g.todayCount} today")
    }
    return parts.joinToString(" · ").ifEmpty { "${g.openCount} open" }
}

@Composable
private fun ControlsRow(mode: GroupMode, summary: String?, onMode: (GroupMode) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 0.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            summary ?: "",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 2
        )
        SingleChoiceSegmentedButtonRow {
            val options = listOf(GroupMode.DUE to "Due", GroupMode.CATEGORY to "Category")
            options.forEachIndexed { i, (m, label) ->
                SegmentedButton(
                    selected = mode == m,
                    onClick = { onMode(m) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {},
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.testTag(if (m == GroupMode.DUE) "group_due" else "group_category")
                )
            }
        }
    }
}

@Composable
private fun TodoSectionHeader(section: TodoSection, modifier: Modifier = Modifier) {
    val accent = when (section.bucket) {
        DueBucket.OVERDUE -> AppTheme.colors.overdue
        DueBucket.TODAY -> MaterialTheme.colorScheme.primary
        null -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (section.isCategory) {
            ColorDot(
                if (section.categoryId != null) CategoryColors.of(section.categoryId) else MaterialTheme.colorScheme.outline,
                size = 10.dp,
                outlined = section.categoryId == null
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            section.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent
        )
        Spacer(Modifier.width(8.dp))
        Text(
            section.tasks.count { !it.isDone }.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CompletedHeader(count: Int, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val rotation by animateFloatAsState(if (expanded) 0f else -90f, Motion.standard(Motion.SHORT_4), label = "chev")
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clickable(onClick = onToggle)
            .testTag("completed_header")
            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Outlined.TaskAlt, null,
            tint = AppTheme.colors.success,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            "Completed",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Icon(
            Icons.Filled.ExpandMore,
            contentDescription = if (expanded) "Hide completed" else "Show completed",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rotate(rotation)
        )
    }
}

/** Label for a task's due date in a given section (the section name already says "Today"). */
internal fun dueText(task: Task, bucket: DueBucket?, today: LocalDate, is24: Boolean): String? {
    val date = task.dueDate ?: return null
    val time = task.dueTime?.let { DateLabels.friendlyTime(it, is24) }
    val hideDate = bucket == DueBucket.TODAY || bucket == DueBucket.TOMORROW
    val dateText = if (hideDate) null else DateLabels.friendlyDate(date, today)
    return listOfNotNull(dateText, time).joinToString(" ").ifEmpty { null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskListItem(
    task: Task,
    swipeGen: Int,
    section: TodoSection?,
    category: TaskCategory?,
    showCategory: Boolean,
    today: LocalDate,
    is24: Boolean,
    expanded: Boolean,
    dragging: Boolean,
    dragOffsetY: Float,
    dragX: Float,
    nestTarget: Task?,
    onCheck: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onToggleExpand: () -> Unit,
    onDelete: () -> Unit,
    dragModifier: Modifier,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val lift by animateFloatAsState(if (dragging) 1f else 0f, Motion.snappy(), label = "lift")
    val indent by animateDpAsState(if (nestTarget != null) 32.dp else 0.dp, Motion.bouncy(), label = "indent")
    val done = task.isDone
    val titleColor by animateColorAsState(
        if (done) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurface,
        Motion.standard(), label = "titleColor"
    )
    val overdue = TodoGrouping.isOverdue(task, today)
    val tint = if (category != null) CategoryColors.of(category.id) else MaterialTheme.colorScheme.primary

    key(swipeGen) {
        SwipeableRow(
            modifier = modifier
                .graphicsLayer {
                    translationY = dragOffsetY
                    translationX = (dragX.coerceIn(-8f, with(density) { 40.dp.toPx() })) * 0.35f
                    scaleX = 1f + 0.02f * lift
                    scaleY = 1f + 0.02f * lift
                }
                .then(
                    if (lift > 0f) Modifier.shadow((8 * lift).dp, MaterialTheme.shapes.medium, clip = false) else Modifier
                )
                .then(dragModifier)
                .testTag("todo_row"),
            enabled = !dragging,
            startAction = if (done) SwipeAction(Icons.Outlined.Replay, "Reopen", AppTheme.colors.swipeSnooze) { onCheck(false) }
            else SwipeAction(Icons.Filled.Check, "Done", AppTheme.colors.swipeComplete) { onCheck(true) },
            endAction = SwipeAction(Icons.Outlined.Delete, "Delete", AppTheme.colors.swipeDelete, dismiss = true) { onDelete() }
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(
                        if (lift > 0f) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = lift)
                        else Color.Transparent,
                        MaterialTheme.shapes.medium
                    )
                    .clickable(onClick = onOpen)
                    .padding(start = 4.dp + indent, end = 8.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TodoCheckbox(
                    checked = done,
                    onCheckedChange = onCheck,
                    tint = if (overdue) AppTheme.colors.overdue else tint,
                    label = "Complete ${task.title}"
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(top = 10.dp, bottom = 10.dp, end = 4.dp)
                ) {
                    if (nestTarget != null) {
                        Text(
                            "Subtask of “${nestTarget.title}”",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        task.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = titleColor,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    TaskMeta(task, section?.bucket, category, showCategory, today, is24, overdue, onToggleExpand, expanded)
                }
                if (task.subtasks.isNotEmpty()) {
                    val rot by animateFloatAsState(if (expanded) 180f else 0f, Motion.standard(Motion.SHORT_4), label = "exp")
                    IconButton(onClick = onToggleExpand) {
                        Icon(
                            Icons.Filled.ExpandMore,
                            contentDescription = if (expanded) "Hide subtasks" else "Show subtasks",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.rotate(rot)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskMeta(
    task: Task,
    bucket: DueBucket?,
    category: TaskCategory?,
    showCategory: Boolean,
    today: LocalDate,
    is24: Boolean,
    overdue: Boolean,
    onToggleExpand: () -> Unit,
    expanded: Boolean
) {
    val due = dueText(task, bucket, today, is24)
    val progress = TodoGrouping.subtaskProgress(task)
    val hasNotes = !task.description.isNullOrBlank()
    val showCat = showCategory && category != null
    if (due == null && progress == null && !hasNotes && !showCat && !task.pendingSync) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    FlowRow(
        Modifier.padding(top = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (due != null) {
            val color = when {
                task.isDone -> muted
                overdue -> AppTheme.colors.overdue
                task.dueDate == today -> MaterialTheme.colorScheme.primary
                else -> muted
            }
            MetaItem(if (task.dueTime != null) Icons.Outlined.Schedule else null, due, color)
        }
        if (showCat) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDot(CategoryColors.of(category!!.id), size = 8.dp)
                Spacer(Modifier.width(5.dp))
                Text(category.name, style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1)
            }
        }
        if (progress != null) {
            val (d, total) = progress
            val complete = d == total
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetaItem(
                    Icons.Outlined.Checklist, "$d/$total",
                    if (complete) AppTheme.colors.success else if (expanded) MaterialTheme.colorScheme.primary else muted
                )
            }
        }
        if (hasNotes) MetaItem(Icons.AutoMirrored.Outlined.Notes, null, muted, "Has notes")
        if (task.pendingSync) MetaItem(Icons.Outlined.CloudUpload, null, muted.copy(alpha = 0.6f), "Not synced yet")
    }
}

@Composable
private fun MetaItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    text: String?,
    color: Color,
    description: String? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, description, tint = color, modifier = Modifier.size(14.dp))
            if (text != null) Spacer(Modifier.width(4.dp))
        }
        if (text != null) Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

// ---------------------------------------------------------------- subtasks inline

private fun LazyListScope.subtaskItems(
    parent: Task,
    swipeGen: (String) -> Int,
    onOpenTodo: (String) -> Unit,
    onToggle: (Task, Boolean) -> Unit,
    onDelete: (Task) -> Unit,
    onPromote: (Task) -> Unit,
    onAdd: (String) -> Unit
) {
    parent.subtasks.forEach { sub ->
        item(key = "s:${sub.id}", contentType = "subtask") {
            key(swipeGen(sub.id)) {
                SubtaskRow(
                    sub = sub,
                    onOpen = { onOpenTodo(sub.id) },
                    onToggle = { onToggle(sub, it) },
                    onDelete = { onDelete(sub) },
                    onPromote = { onPromote(sub) },
                    modifier = Modifier.animateItem(placementSpec = Motion.itemPlacement)
                )
            }
        }
    }
    item(key = "add:${parent.id}", contentType = "subtask_add") {
        InlineAddSubtask(onAdd = onAdd, modifier = Modifier.animateItem(placementSpec = Motion.itemPlacement))
    }
}

@Composable
private fun SubtaskRow(
    sub: Task,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onPromote: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val promotePx = with(density) { 48.dp.toPx() }
    var dragX by remember { mutableFloatStateOf(0f) }
    var holding by remember { mutableStateOf(false) }
    val armed = holding && dragX < -promotePx
    LaunchedEffect(armed) { if (armed) haptics.threshold() }
    SwipeableRow(
        modifier = modifier
            .graphicsLayer { translationX = if (holding) dragX.coerceIn(-promotePx * 1.3f, 0f) else 0f }
            .pointerInput(sub.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { haptics.dragStart(); holding = true; dragX = 0f },
                    onDrag = { change, amount -> change.consume(); dragX += amount.x },
                    onDragEnd = {
                        val promote = dragX < -promotePx
                        holding = false
                        dragX = 0f
                        if (promote) onPromote()
                    },
                    onDragCancel = { holding = false; dragX = 0f }
                )
            },
        enabled = !holding,
        endAction = SwipeAction(Icons.Outlined.Delete, "Delete", AppTheme.colors.swipeDelete, dismiss = true) { onDelete() }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(start = 40.dp, end = 16.dp)
                .heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TodoCheckbox(
                checked = sub.isDone,
                onCheckedChange = onToggle,
                size = 18.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                label = "Complete ${sub.title}"
            )
            Text(
                if (armed) "Release to move to top level" else sub.title,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    armed -> MaterialTheme.colorScheme.primary
                    sub.isDone -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
                textDecoration = if (sub.isDone && !armed) TextDecoration.LineThrough else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (sub.pendingSync) {
                Icon(
                    Icons.Outlined.CloudUpload, "Not synced yet",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun InlineAddSubtask(onAdd: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 53.dp, end = 16.dp)
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Add, null, tint = muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(15.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (text.isNotBlank()) {
                    onAdd(text.trim())
                    text = ""
                }
            }),
            modifier = Modifier
                .weight(1f)
                .testTag("subtask_add_field"),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) Text("Add subtask", style = MaterialTheme.typography.bodyMedium, color = muted)
                    inner()
                }
            }
        )
    }
}

// ---------------------------------------------------------------- quick add

/** Colours the words the parser recognized ("tomorrow 5pm") so the user sees what was understood. */
private class HighlightTransformation(private val start: Int, private val style: SpanStyle) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (start < 0 || start >= text.length) return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(text)
            addStyle(style, start, text.length)
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is HighlightTransformation && other.start == start && other.style == style
    override fun hashCode() = start * 31 + style.hashCode()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAddBar(
    categories: List<TaskCategory>,
    today: LocalDate,
    onAdd: (title: String, date: LocalDate?, time: LocalTime?, categoryId: String?) -> Unit,
    onClose: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }
    // Once the user touches the date chips, they win and the text is not parsed.
    var dateTouched by rememberSaveable { mutableStateOf(false) }
    var chipDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var chipTime by rememberSaveable { mutableStateOf<LocalTime?>(null) }
    var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val parse = remember(text, today, dateTouched) {
        if (dateTouched) null else QuickAddParser.parse(text, today).takeIf { it.recognized }
    }
    val date = if (dateTouched) chipDate else parse?.date
    val time = if (date == null) null else chipTime ?: parse?.time
    val highlight = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    val canAdd = (parse?.title ?: text).isNotBlank()

    fun submit() {
        if (!canAdd) return
        onAdd(parse?.title ?: text.trim(), date, time, categoryId)
        text = ""
        dateTouched = false
        chipDate = null
        chipTime = null
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
    ) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    visualTransformation = HighlightTransformation(parse?.matchStart ?: -1, highlight),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done
                    ),
                    // Enter adds and keeps the bar (and keyboard) open for the next one.
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focus)
                        .testTag("quick_add_field"),
                    decorationBox = { inner ->
                        Box(Modifier.padding(vertical = 12.dp)) {
                            if (text.isEmpty()) {
                                Text(
                                    "Add a todo, e.g. “Pay rent fri 5pm”",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    }
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = { submit() },
                    enabled = canAdd,
                    colors = IconButtonDefaults.filledIconButtonColors(),
                    modifier = Modifier.testTag("quick_add_submit")
                ) {
                    Icon(Icons.Filled.ArrowUpward, "Add todo")
                }
            }
            // Wraps instead of scrolling so every chip (and a parsed time) stays visible,
            // also with large fonts.
            FlowRow(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickDateChips(
                    date = date,
                    onDateChange = { dateTouched = true; chipDate = it },
                    today = today,
                    modifier = Modifier.testTag("quick_add_dates")
                )
                if (date != null) TimeChip(time = time, onTimeChange = { chipTime = it })
                CategoryChip(categoryId = categoryId, categories = categories, onCategoryChange = { categoryId = it })
            }
        }
    }
}
