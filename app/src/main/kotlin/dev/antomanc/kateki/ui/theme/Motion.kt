package dev.antomanc.kateki.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/** Critically damped motion only: no overshoot, no bounce (SPEC §2.3). */
object Motion {
    const val STIFFNESS = 450f

    /** The (0.22, 1, 0.36, 1) ease-out for tweens, matching the prototype. */
    val InkEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    fun <T> settle(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = STIFFNESS)

    fun <T> ease(durationMillis: Int = 400): FiniteAnimationSpec<T> = tween(durationMillis, easing = InkEase)
}
