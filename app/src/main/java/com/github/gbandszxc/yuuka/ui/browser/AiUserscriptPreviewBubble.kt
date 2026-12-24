package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredReveal
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.yuukaBrowserInsets
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun AiUserscriptPreviewBubble(
    visible: Boolean,
    topClearance: Dp,
    bottomClearance: Dp,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val expandDesc = stringResource(R.string.ai_userscript_preview_bubble_desc)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .yuukaBrowserInsets(),
    ) {
        val containerWidthPx = constraints.maxWidth.toFloat()
        val bubbleSize = 52.dp
        val marginPx = with(density) { 12.dp.toPx() }
        val bubblePx = with(density) { bubbleSize.toPx() }
        val maxXPx = (containerWidthPx - bubblePx - marginPx).coerceAtLeast(marginPx)
        val minYPx = (with(density) { topClearance.toPx() } + marginPx).coerceAtLeast(marginPx)
        val maxYPx = (constraints.maxHeight - with(density) { bottomClearance.toPx() } - bubblePx - marginPx)
            .coerceAtLeast(minYPx)

        var initialized by remember { mutableStateOf(false) }
        var snappedRight by remember { mutableStateOf(true) }
        var offsetX by remember { mutableFloatStateOf(maxXPx) }
        var offsetY by remember { mutableFloatStateOf(minYPx + (maxYPx - minYPx) * 0.72f) }
        var snapJob by remember { mutableStateOf<Job?>(null) }

        LaunchedEffect(maxXPx, minYPx, maxYPx) {
            snapJob?.cancel()
            if (!initialized) {
                offsetX = maxXPx
                offsetY = minYPx + (maxYPx - minYPx) * 0.72f
                initialized = true
            } else {
                offsetX = if (snappedRight) maxXPx else marginPx
                offsetY = offsetY.coerceIn(minYPx, maxYPx)
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) },
        ) {
            GlassAnchoredReveal(
                visible = visible,
                origin = TransformOrigin(0.5f, 0.5f),
                collapsedScale = 0.72f,
                slideOffsetRatioY = 0f,
            ) {
                Box(
                    modifier = Modifier
                        .size(bubbleSize)
                        .yuukaLiquidGlass(
                            shape = CircleShape,
                            tint = colors.glassStrong,
                            rimWidth = 1.dp,
                            shadowElevation = 12.dp,
                            opticalSheen = true,
                        )
                        .border(1.dp, colors.accent.copy(alpha = 0.55f), CircleShape)
                        .clip(CircleShape)
                        .pointerInput(containerWidthPx, marginPx, maxXPx, minYPx, maxYPx) {
                            detectDragGestures(
                                onDragStart = {
                                    snapJob?.cancel()
                                },
                                onDragEnd = {
                                    val targetRight = offsetX + bubblePx / 2f >= containerWidthPx / 2f
                                    snappedRight = targetRight
                                    val targetX = if (targetRight) maxXPx else marginPx
                                    snapJob?.cancel()
                                    snapJob = scope.launch {
                                        animate(
                                            initialValue = offsetX,
                                            targetValue = targetX,
                                            animationSpec = motion.spatialSpring(),
                                        ) { value, _ ->
                                            offsetX = value
                                        }
                                    }
                                },
                                onDragCancel = {
                                    val targetX = if (snappedRight) maxXPx else marginPx
                                    snapJob?.cancel()
                                    snapJob = scope.launch {
                                        animate(
                                            initialValue = offsetX,
                                            targetValue = targetX,
                                            animationSpec = motion.spatialSpring(),
                                        ) { value, _ ->
                                            offsetX = value
                                        }
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    offsetX = (offsetX + dragAmount.x).coerceIn(marginPx, maxXPx)
                                    offsetY = (offsetY + dragAmount.y).coerceIn(minYPx, maxYPx)
                                },
                            )
                        }
                        .clickable(role = Role.Button, onClick = onExpand)
                        .semantics { contentDescription = expandDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Script,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = (-9).dp, y = 9.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(colors.success)
                            .border(1.2.dp, colors.glassStrong, CircleShape),
                    )
                }
            }
        }
    }
}
