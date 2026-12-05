package com.orchestrator.app.ui.suggestions

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.orchestrator.app.data.model.Suggestion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.model.SuggestionStatus
import com.orchestrator.app.data.repository.SuggestionRepository
import com.orchestrator.app.notification.NotificationKind
import com.orchestrator.app.notification.NotificationPoster
import com.orchestrator.app.ui.theme.Motion
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Top-of-screen banner for the first open suggestion (Calendar and Todos tabs). Tap opens the
 * suggestion screen; swipe sideways or tap X dismisses it on the server. Renders nothing when
 * there is no open suggestion.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenSuggestionBanner(
    onOpenSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SuggestionBannerViewModel = hiltViewModel()
) {
    val suggestion by viewModel.current.collectAsStateWithLifecycle()
    // Keep the last one while the exit animation runs.
    var shown by remember { mutableStateOf(suggestion) }
    if (suggestion != null) shown = suggestion
    AnimatedVisibility(
        visible = suggestion != null,
        enter = expandVertically(Motion.emphasized()) + fadeIn(Motion.standard()),
        exit = shrinkVertically(Motion.emphasized(Motion.SHORT_4)) + fadeOut(Motion.standard(Motion.SHORT_3)),
        modifier = modifier
    ) {
        val s = shown ?: return@AnimatedVisibility
        key(s.id) {
            val density = LocalDensity.current
            val swipe = remember(density) {
                SwipeToDismissBoxState(
                    initialValue = SwipeToDismissBoxValue.Settled,
                    density = density,
                    positionalThreshold = { it * 0.4f }
                )
            }
            LaunchedEffect(swipe.currentValue) {
                if (swipe.currentValue != SwipeToDismissBoxValue.Settled) viewModel.dismiss(s.id)
            }
            SwipeToDismissBox(
                state = swipe,
                backgroundContent = {},
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                SuggestionBanner(
                    suggestion = s,
                    onOpen = { onOpenSuggestion(s.id) },
                    onDismiss = { viewModel.dismiss(s.id) },
                    modifier = Modifier.testTag("suggestion_banner")
                )
            }
        }
    }
}

/** Card for one suggestion. [onOpen] should navigate to `SuggestionRoute(suggestion.id)`. */
@Composable
fun SuggestionBanner(
    suggestion: Suggestion,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null
) {
    val context = LocalContext.current
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(32.dp).background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Lightbulb, null, Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    suggestion.taskTitle ?: "Suggestion",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val detail = suggestion.slotStart?.let { start ->
                    "Suggested " + DateUtils.formatDateTime(
                        context, start.toEpochMilli(),
                        DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
                    )
                } ?: suggestion.message
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("suggestion_banner_dismiss")) {
                    Icon(
                        Icons.Outlined.Close, "Dismiss suggestion",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight, "Open suggestion",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@HiltViewModel
class SuggestionBannerViewModel @Inject constructor(
    private val suggestions: SuggestionRepository,
    private val poster: NotificationPoster
) : ViewModel() {
    /** Hidden at once on dismiss; un-hidden if the server call fails. */
    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    val current: StateFlow<Suggestion?> = combine(suggestions.open, hidden) { open, h ->
        open.firstOrNull { it.status != SuggestionStatus.SNOOZED && it.id !in h }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun dismiss(id: String) {
        if (id in hidden.value) return
        hidden.update { it + id }
        viewModelScope.launch {
            suggestions.dismiss(id)
                .onSuccess { poster.cancel(NotificationKind.SUGGESTION, id) }
                .onFailure { hidden.update { it - id } }
        }
    }
}
