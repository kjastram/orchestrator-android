package com.orchestrator.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Name of the signed-in user; the main shell provides it so top bars can show an avatar. */
val LocalAccountName = staticCompositionLocalOf<String?> { null }

enum class TopBarStyle { Small, Centered, Large }

/**
 * Standard top bar. Pass [onOpenSettings] to show the account avatar (opens Settings) as the
 * last action. Pass a [scrollBehavior] (e.g. `TopAppBarDefaults.pinnedScrollBehavior()`) and
 * `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)` on the content for the
 * elevation/colour change on scroll.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    style: TopBarStyle = TopBarStyle.Small,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    val titleContent: @Composable () -> Unit = {
        Column {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null && style != TopBarStyle.Large) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
    val allActions: @Composable RowScope.() -> Unit = {
        actions()
        if (onOpenSettings != null) AccountAvatarButton(onClick = onOpenSettings)
    }
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.surface,
        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
    )
    when (style) {
        TopBarStyle.Small -> TopAppBar(
            title = titleContent, modifier = modifier, navigationIcon = navigationIcon,
            actions = allActions, colors = colors, scrollBehavior = scrollBehavior
        )
        TopBarStyle.Centered -> CenterAlignedTopAppBar(
            title = titleContent, modifier = modifier, navigationIcon = navigationIcon,
            actions = allActions, colors = colors, scrollBehavior = scrollBehavior
        )
        TopBarStyle.Large -> LargeTopAppBar(
            title = titleContent, modifier = modifier, navigationIcon = navigationIcon,
            actions = allActions,
            colors = TopAppBarDefaults.largeTopAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            scrollBehavior = scrollBehavior
        )
    }
}

/** Circle with the user's initial (or a person icon). Opens Settings. */
@Composable
fun AccountAvatarButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val name = LocalAccountName.current
    IconButton(onClick = onClick, modifier = modifier) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            val initial = name?.trim()?.firstOrNull()?.uppercaseChar()
            if (initial != null) {
                Text(
                    initial.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            } else {
                Icon(
                    Icons.Outlined.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun BackButton(onClick: () -> Unit, close: Boolean = false) {
    IconButton(onClick = onClick) {
        Icon(
            if (close) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = if (close) "Close" else "Back"
        )
    }
}
