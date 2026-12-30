package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal val TAB_GRID_CARD_HEIGHT = 152.dp

internal data class TabCloseItemTransform(
    val translationXFraction: Float,
    val translationYDp: Float,
    val scale: Float,
    val alpha: Float,
)

internal data class SingleCloseResolvedTransform(
    val translationXPx: Float,
    val translationYDp: Float,
    val scale: Float,
    val alpha: Float,
)

internal fun batchCloseDurationMs(visibleCount: Int, motion: YuukaMotionSpec): Int {
    if (!motion.systemAnimationsEnabled) return 0
    val staggerTotalBase = ((visibleCount - 1).coerceAtLeast(0) * 28).coerceAtMost(140)
    return motion.effectsDuration(200 + staggerTotalBase)
}

internal fun computeBatchCloseItemTransform(
    progress: Float,
    orderIndex: Int,
    visibleCount: Int,
    listMode: Boolean,
    easing: Easing,
): TabCloseItemTransform {
    if (orderIndex < 0) {
        return if (listMode) {
            TabCloseItemTransform(translationXFraction = 0.24f, translationYDp = 0f, scale = 0.96f, alpha = 0f)
        } else {
            TabCloseItemTransform(translationXFraction = 0f, translationYDp = 16f, scale = 0.82f, alpha = 0f)
        }
    }
    val staggerTotalBase = ((visibleCount - 1).coerceAtLeast(0) * 28f).coerceAtMost(140f)
    val totalBase = 200f + staggerTotalBase
    val itemSpan = 200f / totalBase
    val itemStart = if (visibleCount <= 1) {
        0f
    } else {
        (orderIndex.toFloat() / (visibleCount - 1)) * (staggerTotalBase / totalBase)
    }
    val rawT = ((progress - itemStart) / itemSpan).coerceIn(0f, 1f)
    val t = easing.transform(rawT)
    return if (listMode) {
        TabCloseItemTransform(
            translationXFraction = 0.24f * t,
            translationYDp = 0f,
            scale = 1f - 0.04f * t,
            alpha = (1f - t).coerceIn(0f, 1f),
        )
    } else {
        TabCloseItemTransform(
            translationXFraction = 0f,
            translationYDp = 16f * t,
            scale = 1f - 0.18f * t,
            alpha = (1f - t).coerceIn(0f, 1f),
        )
    }
}

internal fun orderedVisibleClosingIds(
    visibleItems: List<Pair<String, Int>>,
    targetIds: Set<String>,
    listMode: Boolean,
    fallbackTabs: List<BrowserTabState>,
): List<String> {
    val matching = visibleItems.filter { it.first in targetIds }
    if (matching.isNotEmpty()) {
        val sorted = if (listMode) {
            matching.sortedByDescending { it.second }
        } else {
            matching.sortedBy { it.second }
        }
        return sorted.map { it.first }
    }
    val orderedFallback = if (listMode) fallbackTabs.asReversed() else fallbackTabs
    return orderedFallback.filter { it.id in targetIds }.take(12).map { it.id }
}

internal fun singleCloseDurationMs(
    listMode: Boolean,
    fromSwipe: Boolean,
    remainingFraction: Float,
    motion: YuukaMotionSpec,
): Int {
    if (!motion.systemAnimationsEnabled) return 0
    val clampedRemaining = remainingFraction.coerceIn(0.25f, 1f)
    val base = when {
        listMode && !fromSwipe -> 230
        listMode && fromSwipe -> (170f + 50f * clampedRemaining).roundToInt()
        !listMode && fromSwipe -> (100f + 60f * clampedRemaining).roundToInt()
        else -> 200
    }
    return motion.effectsDuration(base)
}

internal fun computeSingleCloseTransform(
    progress: Float,
    listMode: Boolean,
    collapseHeight: Boolean,
    initialSwipeOffsetPx: Float,
    swipeDirection: Float,
    itemWidthPx: Float,
    easing: Easing,
): SingleCloseResolvedTransform {
    val fromSwipe = abs(initialSwipeOffsetPx) > 0.5f
    val exitWindow = if (collapseHeight) 0.68f else 1f
    val t = easing.transform((progress / exitWindow).coerceIn(0f, 1f))
    val width = itemWidthPx.coerceAtLeast(1f)
    if (fromSwipe) {
        val dir = if (swipeDirection < 0f) -1f else 1f
        val startAlpha = (1f - abs(initialSwipeOffsetPx) / width).coerceIn(0.25f, 1f)
        val targetX = dir * width * (if (listMode) 1.0f else 1.15f)
        return SingleCloseResolvedTransform(
            translationXPx = initialSwipeOffsetPx + (targetX - initialSwipeOffsetPx) * t,
            translationYDp = 0f,
            scale = 1f,
            alpha = (startAlpha * (1f - t)).coerceIn(0f, 1f),
        )
    }
    if (listMode) {
        return SingleCloseResolvedTransform(
            translationXPx = width * 0.24f * t,
            translationYDp = 0f,
            scale = 1f - 0.04f * t,
            alpha = (1f - t).coerceIn(0f, 1f),
        )
    }
    return SingleCloseResolvedTransform(
        translationXPx = 0f,
        translationYDp = 16f * t,
        scale = 1f - 0.18f * t,
        alpha = (1f - t).coerceIn(0f, 1f),
    )
}

internal fun computeListRowHeightFraction(progress: Float, easing: Easing): Float {
    val collapseT = easing.transform(((progress - 0.12f) / 0.88f).coerceIn(0f, 1f))
    return (1f - collapseT).coerceIn(0f, 1f)
}

internal fun expectedGridHeightPx(
    itemCount: Int,
    columns: Int,
    cardHeightPx: Int,
    verticalSpacingPx: Int,
    verticalPaddingPx: Int,
    maxHeightPx: Int,
): Int {
    if (itemCount <= 0 || columns <= 0 || maxHeightPx <= 0) return 0
    val rows = (itemCount + columns - 1) / columns
    return (rows * cardHeightPx + (rows - 1) * verticalSpacingPx + verticalPaddingPx * 2).coerceIn(0, maxHeightPx)
}

internal class BatchCloseState(
    val targetIds: Set<String>,
    val visibleOrder: List<String>,
    val listMode: Boolean,
    val progress: Animatable<Float, AnimationVector1D> = Animatable(0f),
) {
    fun orderIndexOf(tabId: String): Int = visibleOrder.indexOf(tabId)
}

internal class SingleCloseState(
    val tabId: String,
    val listMode: Boolean,
    val collapseHeight: Boolean,
    val initialSwipeOffsetPx: Float,
    val swipeDirection: Float,
    val itemWidthPx: Float,
    val progress: Animatable<Float, AnimationVector1D> = Animatable(0f),
)

internal class AnimatedHeightController(
    private val scope: CoroutineScope,
    private val motion: () -> YuukaMotionSpec,
) {
    val heightAnim = Animatable(-1f)
    private var currentTarget = -1
    private var lastMeasuredHeightPx = -1
    private var animationJob: Job? = null

    val isAnimating: Boolean get() = animationJob?.isActive == true

    fun resolveHeight(targetPx: Int, maxHeightPx: Int, animate: Boolean): Int {
        val target = targetPx.coerceIn(0, maxHeightPx)
        val currentMotion = motion()
        if (!animate || !currentMotion.systemAnimationsEnabled || lastMeasuredHeightPx < 0) {
            animationJob?.cancel()
            animationJob = null
            currentTarget = target
            lastMeasuredHeightPx = target
            if (heightAnim.value != target.toFloat()) {
                scope.launch { heightAnim.snapTo(target.toFloat()) }
            }
            return target
        }
        if (currentTarget != target) {
            val startPx = if (animationJob?.isActive == true && heightAnim.value >= 0f) {
                heightAnim.value
            } else {
                lastMeasuredHeightPx.toFloat()
            }
            currentTarget = target
            animationJob?.cancel()
            animationJob = scope.launch {
                if (heightAnim.value != startPx) heightAnim.snapTo(startPx)
                heightAnim.animateTo(
                    targetValue = target.toFloat(),
                    animationSpec = currentMotion.spatialSpring(visibilityThreshold = 0.5f),
                )
            }
            val display = startPx.roundToInt().coerceIn(0, maxHeightPx)
            lastMeasuredHeightPx = display
            return display
        }
        val display = if (animationJob?.isActive == true && heightAnim.value >= 0f) {
            heightAnim.value.roundToInt().coerceIn(0, maxHeightPx)
        } else {
            target
        }
        lastMeasuredHeightPx = display
        return display
    }
}
