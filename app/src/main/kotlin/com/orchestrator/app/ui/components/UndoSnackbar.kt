package com.orchestrator.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Shows "[message]  Undo". Calls [onUndo] if tapped, otherwise [onTimeout].
 * Returns true when the user tapped Undo. Replaces any snackbar already showing.
 */
suspend fun SnackbarHostState.showUndo(
    message: String,
    actionLabel: String = "Undo",
    duration: SnackbarDuration = SnackbarDuration.Short,
    onUndo: suspend () -> Unit,
    onTimeout: suspend () -> Unit = {}
): Boolean {
    currentSnackbarData?.dismiss()
    val result = showSnackbar(
        message = message,
        actionLabel = actionLabel,
        withDismissAction = false,
        duration = duration
    )
    return if (result == SnackbarResult.ActionPerformed) {
        onUndo()
        true
    } else {
        onTimeout()
        false
    }
}

/** Plain message, replacing any snackbar already showing. */
suspend fun SnackbarHostState.showMessage(message: String) {
    currentSnackbarData?.dismiss()
    showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Short)
}

/** Snackbar host with the app's rounded, inverse-surface style. */
@Composable
fun AppSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data ->
        Snackbar(
            snackbarData = data,
            modifier = Modifier.padding(horizontal = 12.dp),
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            actionColor = MaterialTheme.colorScheme.inversePrimary
        )
    }
}
