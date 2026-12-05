package com.orchestrator.app.nav

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import androidx.navigation.toRoute
import com.orchestrator.app.notification.NotificationPermissionPrompt
import com.orchestrator.app.ui.calendar.EventDetailScreen
import com.orchestrator.app.ui.login.LoginScreen
import com.orchestrator.app.ui.settings.SettingsScreen
import com.orchestrator.app.ui.suggestions.SuggestionScreen
import com.orchestrator.app.ui.theme.Motion
import com.orchestrator.app.ui.todos.TodoDetailScreen
import kotlinx.coroutines.flow.Flow

/**
 * Root graph: Login -> Main (two tabs) plus full-screen routes (Settings, todo/event/suggestion
 * detail) reachable by deep link. [loggedOut] (401 from the backend) sends the user to Login;
 * [newIntents] are deep links delivered while the activity is running.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppNavGraph(
    isLoggedIn: Boolean,
    loggedOut: Flow<Unit>,
    newIntents: Flow<Intent>,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    LaunchedEffect(navController) {
        loggedOut.collect { navController.toLogin() }
    }
    LaunchedEffect(navController) {
        newIntents.collect { navController.handleDeepLink(it) }
    }

    NavHost(
        navController = navController,
        startDestination = if (isLoggedIn) MainRoute else LoginRoute,
        // Expose Compose test tags as resource ids for Maestro/uiautomator, once for every screen.
        modifier = modifier.semantics { testTagsAsResourceId = true },
        enterTransition = { Motion.sharedAxisXEnter(forward = true) },
        exitTransition = { Motion.sharedAxisXExit(forward = true) },
        popEnterTransition = { Motion.sharedAxisXEnter(forward = false) },
        popExitTransition = { Motion.sharedAxisXExit(forward = false) }
    ) {
        composable<LoginRoute>(
            enterTransition = { Motion.fadeThroughEnter },
            exitTransition = { Motion.fadeThroughExit }
        ) {
            LoginScreen(
                viewModel = hiltViewModel(),
                onLoginSuccess = {
                    navController.navigate(MainRoute) {
                        popUpTo(LoginRoute) { inclusive = true }
                    }
                }
            )
        }

        composable<MainRoute>(
            enterTransition = { Motion.fadeThroughEnter },
            exitTransition = { Motion.fadeThroughExit }
        ) {
            MainShell(
                onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } },
                onOpenTodo = { id -> navController.navigate(TodoRoute(id)) },
                onOpenEvent = { cal, ev -> navController.navigate(EventRoute(cal, ev)) },
                onOpenSuggestion = { id -> navController.navigate(SuggestionRoute(id)) }
            )
            NotificationPermissionPrompt()
        }

        composable<SettingsRoute> {
            SettingsScreen(
                viewModel = hiltViewModel(),
                onNavigateBack = { navController.popBackStack() },
                onLoggedOut = { navController.toLogin() }
            )
        }

        composable<TodoRoute>(
            deepLinks = listOf(navDeepLink<TodoRoute>(basePath = DeepLinks.TODO_BASE)),
            enterTransition = { Motion.containerEnter },
            popExitTransition = { Motion.containerExit }
        ) { entry ->
            TodoDetailScreen(
                taskId = entry.toRoute<TodoRoute>().id,
                onBack = { navController.popOrMain() }
            )
        }

        composable<EventRoute>(
            deepLinks = listOf(navDeepLink<EventRoute>(basePath = DeepLinks.EVENT_BASE)),
            enterTransition = { Motion.containerEnter },
            popExitTransition = { Motion.containerExit }
        ) { entry ->
            val route = entry.toRoute<EventRoute>()
            EventDetailScreen(
                calendarId = route.calendarId,
                eventId = route.eventId,
                onBack = { navController.popOrMain() },
                onOpenTodo = { id -> navController.navigate(TodoRoute(id)) }
            )
        }

        composable<SuggestionRoute>(
            deepLinks = listOf(navDeepLink<SuggestionRoute>(basePath = DeepLinks.SUGGESTION_BASE)),
            enterTransition = { Motion.containerEnter },
            popExitTransition = { Motion.containerExit }
        ) { entry ->
            SuggestionScreen(
                suggestionId = entry.toRoute<SuggestionRoute>().id,
                onBack = { navController.popOrMain() },
                onOpenTodo = { id -> navController.navigate(TodoRoute(id)) }
            )
        }
    }
}

private fun NavHostController.toLogin() {
    if (currentDestination?.route?.contains("LoginRoute") == true) return
    navigate(LoginRoute) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/** Back from a deep-linked screen: pop if there is somewhere to go, else open Main. */
private fun NavHostController.popOrMain() {
    if (!popBackStack()) {
        navigate(MainRoute) { launchSingleTop = true }
    }
}

