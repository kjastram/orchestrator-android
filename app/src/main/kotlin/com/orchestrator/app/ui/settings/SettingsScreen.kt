package com.orchestrator.app.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orchestrator.app.notification.rememberNotificationAccess
import com.orchestrator.app.ui.components.AppSnackbarHost
import com.orchestrator.app.ui.components.AppTimePickerDialog
import com.orchestrator.app.ui.components.AppTopBar
import com.orchestrator.app.ui.components.BackButton
import com.orchestrator.app.ui.components.ColorDot
import com.orchestrator.app.ui.components.DateLabels
import com.orchestrator.app.ui.components.SkeletonListItem
import com.orchestrator.app.ui.components.TopBarStyle
import com.orchestrator.app.ui.components.rememberHaptics
import com.orchestrator.app.ui.components.showMessage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onLoggedOut: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbar = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val is24 = DateFormat.is24HourFormat(context)

    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showMessage(it) } }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshOnResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Steps: denial is non-fatal (steps go null, the trail continues).
    val activityRecognitionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshOnResume() }

    // FINE + COARSE together so the user gets the precise/approximate choice.
    val foregroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (viewModel.hasForegroundLocationPermission() && !viewModel.hasActivityRecognitionPermission()) {
            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        viewModel.onForegroundResult()
    }

    fun openAppSettings() {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        )
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(direct) }
            .onFailure { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            AppTopBar(
                title = "Settings",
                style = TopBarStyle.Large,
                navigationIcon = { BackButton(onNavigateBack) },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { AppSnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            // ---- Account ----
            section("Account") {
                ListItem(
                    headlineContent = { Text(state.username ?: "Signed in") },
                    supportingContent = {
                        Text(
                            state.lastSyncAt?.let {
                                val ms = it.toEpochMilli()
                                val now = System.currentTimeMillis()
                                if (now - ms < DateUtils.MINUTE_IN_MILLIS) "Synced just now"
                                else "Last synced " + DateUtils.getRelativeTimeSpanString(ms, now, DateUtils.MINUTE_IN_MILLIS)
                            } ?: "Not synced yet"
                        )
                    },
                    leadingContent = { Avatar(state.username) },
                    trailingContent = {
                        OutlinedButton(onClick = { confirmLogout = true }) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Sign out")
                        }
                    },
                    colors = cardItemColors()
                )
            }

            // ---- Google accounts ----
            section("Google accounts", trailing = {
                IconButton(onClick = viewModel::refreshCalendars) { Icon(Icons.Outlined.Refresh, "Refresh") }
            }) {
                if (state.accountsLoading) {
                    SkeletonListItem(lines = 2)
                } else if (state.accounts.isEmpty()) {
                    ListItem(
                        headlineContent = { Text("No Google account connected") },
                        colors = cardItemColors()
                    )
                } else {
                    state.accounts.forEach { account ->
                        val broken = account.needsReauth || account.id in state.reauthAccountIds
                        ListItem(
                            headlineContent = { Text(account.email) },
                            supportingContent = {
                                Text(
                                    if (broken) "Needs reconnecting" else "Connected",
                                    color = if (broken) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            leadingContent = {
                                Icon(
                                    if (broken) Icons.Outlined.Warning else Icons.Outlined.Event,
                                    null,
                                    tint = if (broken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            },
                            colors = cardItemColors()
                        )
                    }
                }
                HintText(
                    "Accounts are connected from the Linux box: run " +
                        "backend/scripts/google_connect.py there, sign in with Google in the browser it " +
                        "opens, then tap refresh above. Run it again to reconnect an account."
                )
            }

            // ---- Calendars ----
            if (state.calendars.isNotEmpty()) {
                section("Calendars") {
                    state.calendars.forEach { cal ->
                        ListItem(
                            headlineContent = { Text(cal.name) },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        cal.accountEmail,
                                        if (!cal.writable) "read-only" else null
                                    ).joinToString(" · ")
                                )
                            },
                            leadingContent = { ColorDot(Color(cal.color), size = 16.dp) },
                            trailingContent = {
                                Switch(
                                    checked = cal.visible,
                                    onCheckedChange = {
                                        haptics.tick()
                                        viewModel.setCalendarVisible(cal.id, it)
                                    }
                                )
                            },
                            colors = cardItemColors()
                        )
                    }
                }
            }

            // ---- Notifications ----
            section("Notifications") {
                SwitchRow(
                    icon = Icons.Outlined.Event,
                    title = "Event reminders",
                    subtitle = "Uses each event's reminder times",
                    checked = state.notifications.eventReminders,
                    onChange = { haptics.tick(); viewModel.setEventReminders(it) }
                )
                SwitchRow(
                    icon = Icons.Outlined.TaskAlt,
                    title = "Todo due reminders",
                    subtitle = "At the todo's time, or the default time below",
                    checked = state.notifications.todoReminders,
                    onChange = { haptics.tick(); viewModel.setTodoReminders(it) }
                )
                ListItem(
                    headlineContent = { Text("Default reminder time") },
                    supportingContent = { Text("For todos with a date but no time") },
                    leadingContent = { Icon(Icons.Outlined.Schedule, null) },
                    trailingContent = {
                        TextButton(
                            onClick = { pickTime = true },
                            enabled = state.notifications.todoReminders
                        ) { Text(DateLabels.friendlyTime(state.notifications.todoDefaultTime, is24)) }
                    },
                    colors = cardItemColors()
                )
                SwitchRow(
                    icon = Icons.Outlined.Lightbulb,
                    title = "Todo suggestions",
                    subtitle = "Nudges to schedule todos that are slipping",
                    checked = state.notifications.suggestions,
                    onChange = { haptics.tick(); viewModel.setSuggestions(it) }
                )
                val access = rememberNotificationAccess()
                StatusRow(
                    icon = Icons.Outlined.Notifications,
                    title = "Notification permission",
                    ok = access.notificationsAllowed,
                    okText = "Allowed",
                    badText = "Blocked: reminders can't be shown",
                    action = "Allow",
                    onAction = access.fixNotifications
                )
                StatusRow(
                    icon = Icons.Outlined.Alarm,
                    title = "Exact reminder times",
                    ok = access.exactAlarmsAllowed,
                    okText = "On: reminders fire on the minute",
                    badText = "Off: reminders may be a few minutes late",
                    action = "Allow",
                    onAction = access.fixExactAlarms
                )
            }

            // ---- Telemetry ----
            section("Device telemetry") {
                SwitchRow(
                    icon = Icons.Outlined.LocationOn,
                    title = "Background telemetry",
                    subtitle = "Records a GPS trail and uploads it, with battery and step stats, every 15 minutes",
                    checked = telemetry.enabled,
                    onChange = { checked ->
                        haptics.tick()
                        if (checked) {
                            viewModel.onEnableRequested()
                            if (viewModel.hasForegroundLocationPermission()) {
                                if (!viewModel.hasActivityRecognitionPermission()) {
                                    activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                                }
                                viewModel.onForegroundResult()
                            } else {
                                foregroundLauncher.launch(
                                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                                )
                            }
                        } else {
                            viewModel.onDisable()
                        }
                    }
                )
                if (telemetry.awaitingBackgroundGrant && !telemetry.active) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("Allow location \"all the time\"", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Open system settings, tap Permissions > Location and choose \"Allow all the time\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(onClick = ::openAppSettings) { Text("Open app settings") }
                    }
                }
                if (telemetry.enabled) {
                    StatusRow(
                        icon = Icons.AutoMirrored.Outlined.DirectionsWalk,
                        title = "Physical activity (steps)",
                        ok = telemetry.activityRecognitionGranted,
                        okText = "Allowed",
                        badText = "Not allowed: step counts are skipped",
                        action = "Allow",
                        onAction = {
                            if (!viewModel.hasActivityRecognitionPermission()) {
                                activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                            } else openAppSettings()
                        }
                    )
                    StatusRow(
                        icon = if (telemetry.ignoringBatteryOptimizations) Icons.Outlined.BatteryFull else Icons.Outlined.BatteryAlert,
                        title = "Battery optimization",
                        ok = telemetry.ignoringBatteryOptimizations,
                        okText = "Unrestricted: the trail keeps running",
                        badText = "Optimized: the system may pause the trail",
                        action = "Fix",
                        onAction = ::requestIgnoreBatteryOptimizations
                    )
                }
            }

            // ---- About ----
            section("About") {
                ListItem(
                    headlineContent = { Text("Version") },
                    supportingContent = {
                        Text(
                            "${state.versionName} (${state.versionCode})" +
                                if (state.isDebug) " · debug · ${state.baseUrl}" else ""
                        )
                    },
                    leadingContent = { Icon(Icons.Outlined.Info, null) },
                    colors = cardItemColors()
                )
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            icon = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
            title = { Text("Sign out?") },
            text = { Text("Cached calendar data and todos not yet synced on this phone will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    viewModel.logout(onLoggedOut)
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } }
        )
    }

    if (pickTime) {
        AppTimePickerDialog(
            initial = state.notifications.todoDefaultTime,
            title = "Default reminder time",
            onDismiss = { pickTime = false },
            onConfirm = {
                pickTime = false
                viewModel.setTodoDefaultTime(it)
            }
        )
    }
}

/** A titled group drawn as a rounded card. */
private fun LazyListScope.section(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    item(key = "section-$title") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp)
                )
                trailing?.invoke()
            }
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(vertical = 4.dp)) { content() }
            }
        }
    }
}

@Composable
private fun cardItemColors() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = cardItemColors()
    )
}

@Composable
private fun StatusRow(
    icon: ImageVector,
    title: String,
    ok: Boolean,
    okText: String,
    badText: String,
    action: String,
    onAction: () -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(
                if (ok) okText else badText,
                color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
            )
        },
        leadingContent = { Icon(icon, null) },
        trailingContent = if (ok) null else ({ FilledTonalButton(onClick = onAction) { Text(action) } }),
        colors = cardItemColors()
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
private fun Avatar(name: String?) {
    Box(
        Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            (name?.firstOrNull()?.uppercaseChar() ?: '?').toString(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

