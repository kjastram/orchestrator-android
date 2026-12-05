package com.orchestrator.app.ui.todos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.ui.components.AppBottomSheet
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.DateLabels
import com.orchestrator.app.ui.components.EmptyState
import com.orchestrator.app.ui.components.QuickDateChips
import com.orchestrator.app.ui.components.SkeletonList
import com.orchestrator.app.ui.components.SwipeAction
import com.orchestrator.app.ui.components.SwipeableRow
import com.orchestrator.app.ui.components.hideSheet
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showUndo
import com.orchestrator.app.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * PLACEHOLDER (Todos UI agent replaces this): flat list of todos with check, swipe
 * complete/delete (+undo) and a create sheet, wired to [TodosViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    var showCreate by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = { AppTopBar(title = "Todos", onOpenSettings = onOpenSettings) },
        snackbarHost = { AppSnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) { Icon(Icons.Filled.Add, "New todo") }
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            when {
                state.loading -> SkeletonList()
                state.tasks.isEmpty() -> EmptyState(
                    icon = Icons.Outlined.TaskAlt,
                    title = "All clear",
                    message = "Tap + to add a todo."
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(state.tasks, key = { it.id }) { task ->
                        SwipeableRow(
                            modifier = Modifier.animateItem(),
                            startAction = SwipeAction(
                                Icons.Filled.Check, if (task.isDone) "Undo" else "Done",
                                AppTheme.colors.swipeComplete
                            ) { viewModel.setCompleted(task.id, !task.isDone) },
                            endAction = SwipeAction(
                                Icons.Outlined.Delete, "Delete", AppTheme.colors.swipeDelete, dismiss = true
                            ) {
                                viewModel.delete(task.id)
                                scope.launch {
                                    snackbar.showUndo("Todo deleted", onUndo = { viewModel.undoDelete(task.id) })
                                }
                            }
                        ) {
                            Checkbox(
                                checked = task.isDone,
                                onCheckedChange = {
                                    if (it) haptics.confirm() else haptics.tick()
                                    viewModel.setCompleted(task.id, it)
                                }
                            )
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clickable { onOpenTodo(task.id) }
                                    .padding(vertical = 12.dp)
                            ) {
                                Text(
                                    task.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                                    color = if (task.isDone) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                val meta = listOfNotNull(
                                    task.dueDate?.let { DateLabels.friendlyDate(it) },
                                    task.subtasks.takeIf { it.isNotEmpty() }?.let { s ->
                                        "${s.count { it.isDone }}/${s.size} subtasks"
                                    }
                                ).joinToString(" · ")
                                if (meta.isNotEmpty()) {
                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var title by rememberSaveable { mutableStateOf("") }
        var due by remember { mutableStateOf<LocalDate?>(null) }
        AppBottomSheet(onDismissRequest = { showCreate = false }, sheetState = sheetState, title = "New todo") {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text("What needs doing?") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            QuickDateChips(date = due, onDateChange = { due = it }, modifier = Modifier.padding(vertical = 12.dp))
            Button(
                onClick = {
                    viewModel.create(title, due)
                    hideSheet(scope, sheetState) { showCreate = false }
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Add") }
        }
    }
}
