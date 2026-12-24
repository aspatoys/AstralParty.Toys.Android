package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset

/**
 * 进出二级页的方向穿梭（demo-12，520 / 36）：前进时新页从右侧滑入、旧页向左让位，返回时反向。
 * 减弱动画时直接切换。
 */
fun toysShuttle(forward: Boolean, reduced: Boolean): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val sign = if (forward) 1 else -1
    return (slideInHorizontally(ShuttleSpring) { sign * it / 4 } + fadeIn(tween(MotionDurations.Enter))) togetherWith
        (slideOutHorizontally(ShuttleSpring) { -sign * it / 6 } + fadeOut(tween(MotionDurations.Swap)))
}

private val ShuttleSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)
