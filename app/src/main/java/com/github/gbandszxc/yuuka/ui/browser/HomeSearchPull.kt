package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

internal val SearchPullDistance = 56.dp

@Composable
internal fun Modifier.swipeDownToSearch(
    scroll: ScrollState?,
    pull: Animatable<Float, AnimationVector1D>?,
    onSearch: () -> Unit,
): Modifier {
    if (pull == null) return this
    val openSearch by rememberUpdatedState(onSearch)
    val haptic = LocalHapticFeedback.current
    val motion = LocalYuukaMotion.current
    val scope = rememberCoroutineScope()
    return pointerInput(pull, motion, haptic) {
        val threshold = SearchPullDistance.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            if (scroll?.canScrollBackward == true || scroll?.isScrollInProgress == true) return@awaitEachGesture
            var peak = 0f
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val delta = change.position - down.position
                    val downward = delta.y > delta.x.absoluteValue * 1.5f
                    if (peak == 0f) {
                        if (change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) break
                        if (delta.getDistance() <= viewConfiguration.touchSlop) {
                            if (!change.pressed) break
                            continue
                        }
                        if (!downward) break
                    }
                    change.consume()
                    val fraction = if (downward) delta.y / threshold else 0f
                    if (peak < 1f && fraction >= 1f) {
                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    }
                    peak = maxOf(peak, fraction)
                    val extra = (fraction - 1f).coerceAtLeast(0f)
                    val progress = fraction.coerceAtMost(1f) + 0.5f * extra / (1f + extra)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { pull.snapTo(progress) }
                    if (!change.pressed) {
                        if (fraction >= 1f) openSearch()
                        break
                    }
                }
            } finally {
                if (peak > 0f) scope.launch { pull.animateTo(0f, motion.sheetCollapseSpring()) }
            }
        }
    }
}

@Composable
internal fun BoxScope.HomeSearchIndicator(top: Dp, progress: () -> Float) {
    val visible by remember(progress) { derivedStateOf { progress() > 0f } }
    if (!visible) return
    val ready by remember(progress) { derivedStateOf { progress() >= 1f } }
    val colors = LocalYuukaColors.current
    Box(
        modifier = Modifier.align(Alignment.TopCenter)
            .padding(top = top)
            .size(width = 72.dp, height = SearchPullDistance * 1.5f + 12.dp)
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Icon(
            imageVector = YuukaIcons.Search,
            contentDescription = null,
            tint = if (ready) colors.onAccent else colors.accent,
            modifier = Modifier
                .size(40.dp)
                .graphicsLayer {
                    val pull = progress()
                    translationY = SearchPullDistance.toPx() * pull - size.height
                    alpha = (pull * 2f).coerceIn(0f, 1f)
                    scaleX = 0.8f + 0.2f * pull.coerceAtMost(1f)
                    scaleY = scaleX
                    shape = CircleShape
                    shadowElevation = 6.dp.toPx()
                }
                .background(if (ready) colors.accent else colors.glassStrong, CircleShape)
                .padding(3.dp)
                .drawBehind {
                    if (!ready) {
                        drawArc(
                            color = colors.accent,
                            startAngle = -90f,
                            sweepAngle = 360f * progress().coerceIn(0f, 1f),
                            useCenter = false,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                .padding(7.dp),
        )
    }
}
