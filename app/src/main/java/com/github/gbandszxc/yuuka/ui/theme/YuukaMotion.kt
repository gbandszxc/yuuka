package com.github.gbandszxc.yuuka.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import com.github.gbandszxc.yuuka.data.repository.MotionSpeedPreset
import kotlin.math.roundToInt

@Immutable
data class YuukaMotionSpec(
    val preset: MotionSpeedPreset,
    val systemAnimationsEnabled: Boolean,
) {
    val ExpoOut: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

    private val stiffnessMultiplier: Float = when (preset) {
        MotionSpeedPreset.Snappy -> 1.65f
        MotionSpeedPreset.Balanced -> 1.0f
        MotionSpeedPreset.Gentle -> 0.62f
    }

    private val dampingBase: Float = when (preset) {
        MotionSpeedPreset.Snappy -> 0.88f
        MotionSpeedPreset.Balanced -> 0.84f
        MotionSpeedPreset.Gentle -> 0.86f
    }

    fun <T> spatialSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
        if (!systemAnimationsEnabled) return snap()
        return spring(
            dampingRatio = dampingBase,
            stiffness = 460f * stiffnessMultiplier,
            visibilityThreshold = visibilityThreshold,
        )
    }

    fun <T> pillSlideSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
        if (!systemAnimationsEnabled) return snap()
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 540f * stiffnessMultiplier,
            visibilityThreshold = visibilityThreshold,
        )
    }

    fun <T> pageSlideSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
        if (!systemAnimationsEnabled) return snap()
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 480f * stiffnessMultiplier,
            visibilityThreshold = visibilityThreshold,
        )
    }

    fun sheetExpandSpring(): FiniteAnimationSpec<Float> {
        if (!systemAnimationsEnabled) return snap()
        return spring(
            dampingRatio = 0.88f,
            stiffness = 500f * stiffnessMultiplier,
            visibilityThreshold = 0.005f,
        )
    }

    fun sheetCollapseSpring(): FiniteAnimationSpec<Float> {
        if (!systemAnimationsEnabled) return snap()
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 500f * stiffnessMultiplier,
            visibilityThreshold = 0.005f,
        )
    }

    fun <T> pressSpring(): FiniteAnimationSpec<T> {
        if (!systemAnimationsEnabled) return snap()
        return spring(
            dampingRatio = 0.72f,
            stiffness = 860f * stiffnessMultiplier,
        )
    }

    fun <T> effectsTween(baseMillis: Int = 220): FiniteAnimationSpec<T> {
        if (!systemAnimationsEnabled) return snap()
        return tween(durationMillis = effectsDuration(baseMillis), easing = ExpoOut)
    }

    fun effectsDuration(baseMillis: Int = 220): Int {
        return (baseMillis * preset.durationScale).roundToInt().coerceAtLeast(80)
    }

    fun originExpandEnter(
        origin: TransformOrigin,
        initialScale: Float = 0.84f,
    ): EnterTransition {
        if (!systemAnimationsEnabled) return fadeIn(snap())
        return fadeIn(effectsTween(180)) + scaleIn(
            animationSpec = spatialSpring(),
            initialScale = initialScale,
            transformOrigin = origin,
        )
    }

    fun originCollapseExit(
        origin: TransformOrigin,
        targetScale: Float = 0.84f,
    ): ExitTransition {
        if (!systemAnimationsEnabled) return fadeOut(snap())
        return fadeOut(effectsTween(150)) + scaleOut(
            animationSpec = spatialSpring(),
            targetScale = targetScale,
            transformOrigin = origin,
        )
    }

    fun sheetOriginEnter(
        origin: TransformOrigin,
        slideOffsetRatioY: Float = 0.14f,
        initialScale: Float = 0.88f,
        slideOffsetRatioX: Float = 0f,
    ): EnterTransition {
        if (!systemAnimationsEnabled) return fadeIn(snap())
        return fadeIn(effectsTween(180)) +
            scaleIn(
                animationSpec = spatialSpring(),
                initialScale = initialScale,
                transformOrigin = origin,
            ) +
            slideInVertically(
                animationSpec = spatialSpring(),
                initialOffsetY = { (it * slideOffsetRatioY).roundToInt() },
            ) + slideInHorizontally(
                animationSpec = spatialSpring(),
                initialOffsetX = { (it * slideOffsetRatioX).roundToInt() },
            )
    }

    fun sheetOriginExit(
        origin: TransformOrigin,
        slideOffsetRatioY: Float = 0.14f,
        targetScale: Float = 0.88f,
        slideOffsetRatioX: Float = 0f,
    ): ExitTransition {
        if (!systemAnimationsEnabled) return fadeOut(snap())
        return fadeOut(effectsTween(180)) +
            scaleOut(
                animationSpec = spatialSpring(),
                targetScale = targetScale,
                transformOrigin = origin,
            ) +
            slideOutVertically(
                animationSpec = spatialSpring(),
                targetOffsetY = { (it * slideOffsetRatioY).roundToInt() },
            ) + slideOutHorizontally(
                animationSpec = spatialSpring(),
                targetOffsetX = { (it * slideOffsetRatioX).roundToInt() },
            )
    }

    fun dockRevealEnter(): EnterTransition {
        if (!systemAnimationsEnabled) return fadeIn(snap())
        return fadeIn(effectsTween(180)) + slideInVertically(
            animationSpec = spatialSpring<IntOffset>(),
            initialOffsetY = { it / 2 },
        )
    }

    fun dockHideExit(): ExitTransition {
        if (!systemAnimationsEnabled) return fadeOut(snap())
        return fadeOut(effectsTween(140)) + slideOutVertically(
            animationSpec = spatialSpring<IntOffset>(),
            targetOffsetY = { it / 2 },
        )
    }

    companion object {
        fun isSystemAnimationsEnabled(context: Context): Boolean {
            val scale = runCatching {
                Settings.Global.getFloat(
                    context.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                )
            }.getOrDefault(1f)
            return scale > 0f
        }
    }
}
