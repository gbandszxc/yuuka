package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec
import com.github.gbandszxc.yuuka.ui.theme.yuukaGlassLayer
import com.github.gbandszxc.yuuka.ui.theme.yuukaGlassShadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Stable
internal class PullFeedback(
    private val scope: CoroutineScope,
    private val motion: YuukaMotionSpec,
    private val haptic: HapticFeedback,
) {
    val distance = 56.dp
    private val animation = Animatable(0f)
    private var peak = 0f
    val progress get() = animation.value

    fun drag(fraction: Float, onThreshold: () -> Unit = ::vibrate) {
        val reached = peak < 1f && fraction >= 1f
        peak = maxOf(peak, fraction)
        val extra = (fraction - 1f).coerceAtLeast(0f)
        val progress = fraction.coerceIn(0f, 1f) + 0.5f * extra / (1f + extra)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { animation.snapTo(progress) }
        if (reached) onThreshold()
    }

    fun vibrate() {
        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    fun cancel() {
        peak = 0f
        scope.launch(start = CoroutineStart.UNDISPATCHED) { animation.snapTo(0f) }
    }

    fun release() {
        if (peak == 0f) return
        peak = 0f
        scope.launch(start = CoroutineStart.UNDISPATCHED) { animation.animateTo(0f, motion.sheetCollapseSpring()) }
    }
}

@Composable
internal fun rememberPullFeedback(key: Any?): PullFeedback {
    val haptic = LocalHapticFeedback.current
    val motion = LocalYuukaMotion.current
    val scope = rememberCoroutineScope()
    return remember(key, motion, haptic) { PullFeedback(scope, motion, haptic) }
}

@Composable
internal fun Modifier.swipeDownToSearch(
    scroll: ScrollState?,
    pull: PullFeedback?,
    onSearch: () -> Unit,
): Modifier {
    if (pull == null) return this
    val openSearch by rememberUpdatedState(onSearch)
    return pointerInput(pull, scroll) {
        val threshold = pull.distance.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            if (scroll?.canScrollBackward == true || scroll?.isScrollInProgress == true) return@awaitEachGesture
            val gesture = PullGesture(down.position.x, down.position.y, viewConfiguration.touchSlop, threshold)
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val (x, y) = change.position
                    if (!change.pressed) {
                        if (gesture.dragging) change.consume()
                        if (gesture.release(x, y)) openSearch()
                        break
                    }
                    val longPressed = change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
                    val fraction = gesture.move(x, y, longPressed)
                    if (gesture.ended) break
                    if (fraction == null) continue
                    change.consume()
                    pull.drag(fraction)
                }
            } finally {
                pull.release()
            }
        }
    }
}

@Composable
internal fun BoxScope.PullIndicator(
    pull: PullFeedback,
    icon: ImageVector,
    top: Dp,
    modifier: Modifier = Modifier,
) {
    val visible by remember(pull) { derivedStateOf { pull.progress > 0f } }
    if (!visible) return
    val ready by remember(pull) { derivedStateOf { pull.progress >= 1f } }
    val elevation = 6.dp
    val colors = LocalYuukaColors.current
    Box(
        modifier = modifier.align(Alignment.TopCenter)
            .padding(top = top)
            .size(width = 72.dp, height = pull.distance * 1.5f + 12.dp)
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (ready) colors.onAccent else colors.accent,
            modifier = Modifier
                .size(40.dp)
                .yuukaGlassLayer(elevation) { contentSize ->
                    val progress = pull.progress
                    val space = pull.distance.toPx() * progress - contentSize.height
                    translationY = minOf(space, space / 2f)
                    alpha = (progress * 2f).coerceIn(0f, 1f)
                    scaleX = 0.8f + 0.2f * progress.coerceAtMost(1f)
                    scaleY = scaleX
                }
                .yuukaGlassShadow(CircleShape, elevation)
                .background(if (ready) colors.accent else colors.glassStrong, CircleShape)
                .padding(3.dp)
                .drawBehind {
                    if (!ready) {
                        drawArc(
                            color = colors.accent,
                            startAngle = -90f,
                            sweepAngle = 360f * pull.progress.coerceIn(0f, 1f),
                            useCenter = false,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                .padding(7.dp),
        )
    }
}
