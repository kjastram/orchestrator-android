package com.orchestrator.app.ui.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset

/** M3 motion tokens (durations in ms, easings) plus ready-made transitions. */
object Motion {
    const val SHORT_1 = 50
    const val SHORT_2 = 100
    const val SHORT_3 = 150
    const val SHORT_4 = 200
    const val MEDIUM_1 = 250
    const val MEDIUM_2 = 300
    const val MEDIUM_3 = 350
    const val MEDIUM_4 = 400
    const val LONG_1 = 450
    const val LONG_2 = 500

    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val StandardDecelerate: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)
    val StandardAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)

    fun <T> emphasized(duration: Int = MEDIUM_4): FiniteAnimationSpec<T> = tween(duration, easing = Emphasized)
    fun <T> standard(duration: Int = MEDIUM_2): FiniteAnimationSpec<T> = tween(duration, easing = Standard)

    /** Springs for list items, checkmarks, drag. */
    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)
    fun <T> snappy(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)

    private const val SHARED_AXIS_OFFSET = 0.12f // fraction of width/height travelled

    // ---- Shared axis X (forward/back between peers, e.g. month to month, list to detail) ----

    fun sharedAxisXEnter(forward: Boolean = true): EnterTransition =
        slideInHorizontally(tween(MEDIUM_4, easing = Emphasized)) { w ->
            ((if (forward) 1 else -1) * w * SHARED_AXIS_OFFSET).toInt()
        } + fadeIn(tween(MEDIUM_1, delayMillis = SHORT_2, easing = EmphasizedDecelerate))

    fun sharedAxisXExit(forward: Boolean = true): ExitTransition =
        slideOutHorizontally(tween(MEDIUM_4, easing = Emphasized)) { w ->
            ((if (forward) -1 else 1) * w * SHARED_AXIS_OFFSET).toInt()
        } + fadeOut(tween(SHORT_2, easing = EmphasizedAccelerate))

    // ---- Shared axis Y (vertical hierarchy, e.g. week strip <-> month) ----

    fun sharedAxisYEnter(forward: Boolean = true): EnterTransition =
        slideInVertically(tween(MEDIUM_4, easing = Emphasized)) { h ->
            ((if (forward) 1 else -1) * h * SHARED_AXIS_OFFSET).toInt()
        } + fadeIn(tween(MEDIUM_1, delayMillis = SHORT_2))

    fun sharedAxisYExit(forward: Boolean = true): ExitTransition =
        slideOutVertically(tween(MEDIUM_4, easing = Emphasized)) { h ->
            ((if (forward) -1 else 1) * h * SHARED_AXIS_OFFSET).toInt()
        } + fadeOut(tween(SHORT_2))

    // ---- Shared axis Z / fade-through (tab switches, unrelated content) ----

    val fadeThroughEnter: EnterTransition =
        fadeIn(tween(MEDIUM_1, delayMillis = SHORT_3 / 2, easing = EmphasizedDecelerate)) +
            scaleIn(tween(MEDIUM_1, delayMillis = SHORT_3 / 2, easing = EmphasizedDecelerate), initialScale = 0.96f)

    val fadeThroughExit: ExitTransition = fadeOut(tween(SHORT_3, easing = EmphasizedAccelerate))

    /** Container-style transition for opening a detail/full-screen route from a list. */
    val containerEnter: EnterTransition =
        fadeIn(tween(MEDIUM_2, easing = EmphasizedDecelerate)) +
            scaleIn(tween(MEDIUM_4, easing = Emphasized), initialScale = 0.92f)

    val containerExit: ExitTransition =
        fadeOut(tween(SHORT_4, easing = EmphasizedAccelerate)) +
            scaleOut(tween(MEDIUM_2, easing = Emphasized), targetScale = 0.96f)

    /** For `AnimatedContent` keyed by an ordered value (dates, months): slides in the direction of travel. */
    fun <S : Comparable<S>> AnimatedContentTransitionScope<S>.sharedAxisXBy(): ContentTransform {
        val forward = targetState > initialState
        return sharedAxisXEnter(forward) togetherWith sharedAxisXExit(forward)
    }

    /** Offset spec for item placement animations in lazy lists. */
    val itemPlacement: FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntOffset(1, 1)
    )
}
