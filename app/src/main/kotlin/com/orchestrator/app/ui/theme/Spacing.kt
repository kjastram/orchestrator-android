package com.orchestrator.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 4dp grid. Read with `AppTheme.spacing`. */
@Immutable
data class Spacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val xxxl: Dp = 48.dp,
    /** Horizontal screen padding. */
    val screen: Dp = 16.dp,
    /** Minimum touch target. */
    val touchTarget: Dp = 48.dp,
    /** List row min height. */
    val rowHeight: Dp = 56.dp
)
