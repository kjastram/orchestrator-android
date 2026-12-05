package com.orchestrator.app.nav

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.orchestrator.app.ui.calendar.CalendarScreen
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.LocalAccountName
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showMessage
import com.orchestrator.app.ui.theme.Motion
import com.orchestrator.app.ui.todos.TodosScreen
import kotlin.reflect.KClass

private data class Tab(
    val route: Any,
    val routeClass: KClass<*>,
    val label: String,
    val selectedIcon: ImageVector,
    val icon: ImageVector
)

private val tabs = listOf(
    Tab(CalendarTab, CalendarTab::class, "Calendar", Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth),
    Tab(TodosTab, TodosTab::class, "Todos", Icons.Filled.CheckCircle, Icons.Outlined.CheckCircle)
)

/**
 * The two-tab shell. Each tab is a destination of a nested NavHost, switched with
 * save/restore state so scroll position and ViewModels survive tab changes. Tab screens draw
 * their own top bar (use AppTopBar with onOpenSettings) and get the bottom-bar padding.
 */
@Composable
fun MainShell(
    onOpenSettings: () -> Unit,
    onOpenTodo: (String) -> Unit,
    onOpenEvent: (calendarId: String, eventId: String) -> Unit,
    onOpenSuggestion: (String) -> Unit,
    viewModel: MainViewModel = hiltViewModel()
) {
    val tabNav = rememberNavController()
    val backStack by tabNav.currentBackStackEntryAsState()
    val haptics = rememberHaptics()
    val accountName by viewModel.accountName.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbar.showMessage(it) }
    }

    CompositionLocalProvider(LocalAccountName provides accountName) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { AppSnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { tab ->
                        val selected = backStack?.destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true
                        val scale by animateFloatAsState(
                            targetValue = if (selected) 1f else 0.92f,
                            animationSpec = Motion.bouncy(),
                            label = "tabScale"
                        )
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) haptics.tick()
                                tabNav.navigate(tab.route) {
                                    popUpTo(tabNav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (selected) tab.selectedIcon else tab.icon,
                                    contentDescription = null,
                                    modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
                                )
                            },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = padding.calculateBottomPadding())
                    .consumeWindowInsets(padding)
            ) {
                NavHost(
                    navController = tabNav,
                    startDestination = CalendarTab,
                    enterTransition = { Motion.fadeThroughEnter },
                    exitTransition = { Motion.fadeThroughExit },
                    popEnterTransition = { Motion.fadeThroughEnter },
                    popExitTransition = { Motion.fadeThroughExit }
                ) {
                    composable<CalendarTab> {
                        CalendarScreen(
                            onOpenSettings = onOpenSettings,
                            onOpenEvent = onOpenEvent,
                            onOpenTodo = onOpenTodo,
                            onOpenSuggestion = onOpenSuggestion
                        )
                    }
                    composable<TodosTab> {
                        TodosScreen(onOpenSettings = onOpenSettings, onOpenTodo = onOpenTodo, onOpenSuggestion = onOpenSuggestion)
                    }
                }
            }
        }
    }
}
