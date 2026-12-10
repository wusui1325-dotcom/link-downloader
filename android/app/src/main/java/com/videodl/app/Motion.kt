package com.videodl.app

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Cohesive motion system: smooth spring physics, directional page transitions,
 * tactile press feedback, and subtle ambient status indicators.
 */
object Motion {
    val snappySpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )
    val gentleSpring = spring<Float>(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessMediumLow,
    )
    val bouncySpring = spring<Float>(
        dampingRatio = 0.62f,
        stiffness = Spring.StiffnessMedium,
    )

    fun screenTransition(): ContentTransform =
        (fadeIn(tween(220, easing = EaseOutCubic)) +
            slideInVertically(tween(240, easing = EaseOutCubic)) { it / 28 } +
            scaleIn(tween(220, easing = EaseOutCubic), initialScale = 0.985f))
            .togetherWith(
                fadeOut(tween(140, easing = EaseInOutCubic)) +
                    scaleOut(tween(140, easing = EaseInOutCubic), targetScale = 0.99f)
            )

    fun horizontalTransition(forward: Boolean = true): ContentTransform {
        val dir = if (forward) 1 else -1
        return (fadeIn(tween(220, easing = EaseOutCubic)) +
            slideInHorizontally(tween(260, easing = EaseOutCubic)) { dir * it / 5 })
            .togetherWith(
                fadeOut(tween(150, easing = EaseInOutCubic)) +
                    slideOutHorizontally(tween(200, easing = EaseInOutCubic)) { -dir * it / 7 }
            )
    }

    fun gentleFadeScale(): ContentTransform =
        (fadeIn(tween(220, easing = EaseOutCubic)) +
            scaleIn(tween(220, easing = EaseOutCubic), initialScale = 0.97f))
            .togetherWith(
                fadeOut(tween(140, easing = EaseInOutCubic))
            )

    val expandEnter: EnterTransition =
        fadeIn(tween(180, easing = EaseOutCubic)) +
            expandVertically(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow))

    val shrinkExit: ExitTransition =
        fadeOut(tween(130, easing = EaseInOutCubic)) +
            shrinkVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium))

    val toastEnter: EnterTransition =
        fadeIn(tween(180, easing = EaseOutCubic)) +
            slideInVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)) { it / 2 } +
            scaleIn(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium), initialScale = 0.92f)

    val toastExit: ExitTransition =
        fadeOut(tween(150, easing = EaseInOutCubic)) +
            slideOutVertically(tween(150, easing = EaseInOutCubic)) { it / 3 } +
            scaleOut(tween(150), targetScale = 0.94f)
}

/** Tactile spring press scale driven by an existing [InteractionSource]. */
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.955f,
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = Motion.bouncySpring,
        label = "pressScale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Subtle pulsing status dot for live parsing / active transfers. */
@Composable
fun PulsingDot(color: Color, size: Dp = 7.dp, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "pulse")
    val alpha by inf.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )
    val scale by inf.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )
    Box(
        modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .alpha(alpha)
            .clip(CircleShape)
            .background(color)
    )
}
