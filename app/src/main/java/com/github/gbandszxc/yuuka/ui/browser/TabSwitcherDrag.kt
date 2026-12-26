package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.TabGroup
import com.github.gbandszxc.yuuka.ui.components.TabFaviconBadge
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import com.github.gbandszxc.yuuka.ui.theme.yuukaGlassLayer
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import java.util.Locale
import kotlin.math.hypot

private val TWO_LEVEL_PUBLIC_SUFFIXES = setOf(
    "co.uk", "org.uk", "gov.uk", "ac.uk",
    "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn",
    "co.jp", "ne.jp", "or.jp",
    "com.hk", "com.tw", "com.au", "com.sg",
)

internal data class TabGroupDropTarget(
    val group: TabGroup?,
    val rect: Rect,
)

internal sealed interface TabDragIntent {
    data object None : TabDragIntent
    data class ReorderPending(val targetIndex: Int) : TabDragIntent
    data class Reorder(val targetIndex: Int) : TabDragIntent
    data class MergePending(val targetTabId: String) : TabDragIntent
    data class MergeArmed(val targetTabId: String) : TabDragIntent
    data class DropToGroup(val group: TabGroup) : TabDragIntent
    data object DropToNewGroup : TabDragIntent
}

internal data class SettlingGhost(
    val tab: BrowserTabState,
    val thumbnail: Bitmap?,
    val listMode: Boolean,
    val startCenter: Offset,
    val targetCenter: Offset,
    val cardSize: IntSize,
    val startPillProgress: Float,
    val startScale: Float,
    val startRotation: Float,
    val fadeIntoTarget: Boolean,
)

internal fun extractGroupBrandName(url: String): String? {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return null
    }
    val authority = trimmed.substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringAfterLast('@')
    if (authority.startsWith('[')) return null
    val hostPart = authority.substringBefore(':').lowercase(Locale.ROOT).trimEnd('.')
    if (hostPart.isEmpty() || hostPart == "localhost" || hostPart.all { it.isDigit() || it == '.' }) {
        return null
    }
    val stripped = hostPart
        .removePrefix("www.")
        .removePrefix("m.")
        .removePrefix("mobile.")
    val labels = stripped.split('.').filter { it.isNotEmpty() }
    if (labels.size < 2) return null
    val lastTwo = "${labels[labels.size - 2]}.${labels.last()}"
    val stemIndex = if (labels.size >= 3 && lastTwo in TWO_LEVEL_PUBLIC_SUFFIXES) {
        labels.size - 3
    } else {
        labels.size - 2
    }
    val stem = labels.getOrNull(stemIndex)?.takeIf { it.isNotBlank() } ?: return null
    return stem.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
}

internal fun suggestAutoTabGroupName(
    tabs: List<BrowserTabState>,
    existingNames: Set<String>,
    defaultPrefix: String,
    reservedLabels: Set<String> = emptySet(),
): String {
    val blocked = existingNames + reservedLabels
    val brand = if (tabs.size >= 2 && tabs.none { it.isHome }) {
        val names = tabs.map { extractGroupBrandName(it.url) }
        names.firstOrNull()?.takeIf { first -> names.all { it == first } }
    } else {
        null
    }
    if (brand != null) {
        if (brand !in blocked) return brand
        var index = 2
        while ("$brand $index" in blocked) index++
        return "$brand $index"
    }
    var index = 1
    while ("$defaultPrefix $index" in blocked) index++
    return "$defaultPrefix $index"
}

internal fun listItemTopInContainer(
    itemOffset: Int,
    itemSize: Int,
    viewportHeight: Int,
    reverseLayout: Boolean,
): Float = if (reverseLayout) {
    (viewportHeight - itemOffset - itemSize).toFloat()
} else {
    itemOffset.toFloat()
}

internal fun mergeDwellDurationMs(motion: YuukaMotionSpec): Long {
    if (!motion.systemAnimationsEnabled) return 280L
    return motion.effectsDuration(320).coerceIn(220, 420).toLong()
}

internal fun reorderDwellDurationMs(motion: YuukaMotionSpec): Long {
    if (!motion.systemAnimationsEnabled) return 140L
    return motion.effectsDuration(160).coerceIn(110, 220).toLong()
}

private fun Rect.containsInset(point: Offset, fraction: Float): Boolean {
    val dx = width * fraction
    val dy = height * fraction
    return point.x >= left + dx && point.x < right - dx && point.y >= top + dy && point.y < bottom - dy
}

private fun rectDistance(rect: Rect, point: Offset): Float {
    val dx = when {
        point.x < rect.left -> rect.left - point.x
        point.x > rect.right -> point.x - rect.right
        else -> 0f
    }
    val dy = when {
        point.y < rect.top -> rect.top - point.y
        point.y > rect.bottom -> point.y - rect.bottom
        else -> 0f
    }
    return hypot(dx, dy)
}

internal fun resolveTabDragIntent(
    pointer: Offset,
    draggedTabId: String,
    visualTabs: List<BrowserTabState>,
    slotRects: Map<String, Rect>,
    groupTargets: List<TabGroupDropTarget>,
    groupBarBandBottom: Float,
    currentGroup: TabGroup,
    allowStackMerge: Boolean,
    armedMergeTargetId: String?,
    magneticMarginPx: Float,
    allowListRowFallback: Boolean = false,
): TabDragIntent {
    var closest: TabGroupDropTarget? = null
    var closestDistance = magneticMarginPx * 2.5f
    for (target in groupTargets) {
        if (target.group == currentGroup) continue
        val rect = target.rect
        if (pointer.x >= rect.left - 4f && pointer.x < rect.right + 4f &&
            pointer.y >= rect.top - magneticMarginPx && pointer.y < rect.bottom + magneticMarginPx
        ) {
            closest = target
            break
        }
        if (pointer.y > groupBarBandBottom) continue
        val distance = rectDistance(rect, pointer)
        if (distance < closestDistance || (closest == null && distance == closestDistance)) {
            closest = target
            closestDistance = distance
        }
    }
    val hitTarget = closest
    if (hitTarget != null) {
        return if (hitTarget.group == null) TabDragIntent.DropToNewGroup else TabDragIntent.DropToGroup(hitTarget.group)
    }
    if (pointer.y <= groupBarBandBottom) {
        return TabDragIntent.None
    }

    if (allowStackMerge) {
        if (armedMergeTargetId != null && armedMergeTargetId != draggedTabId) {
            val armedRect = slotRects[armedMergeTargetId]
            if (armedRect != null && armedRect.containsInset(pointer, 0.12f)) {
                return TabDragIntent.MergeArmed(armedMergeTargetId)
            }
        }
        val coreHit = visualTabs.firstOrNull { tab ->
            tab.id != draggedTabId &&
                slotRects[tab.id]?.containsInset(pointer, 0.21f) == true
        }
        if (coreHit != null) {
            return TabDragIntent.MergePending(coreHit.id)
        }
    }

    val directSlotIndex = visualTabs.indexOfFirst { tab ->
        tab.id != draggedTabId && slotRects[tab.id]?.contains(pointer) == true
    }
    if (directSlotIndex >= 0) {
        return if (allowStackMerge) TabDragIntent.ReorderPending(directSlotIndex) else TabDragIntent.Reorder(directSlotIndex)
    }

    if (allowListRowFallback) {
        val rowHit = visualTabs.indexOfFirst { tab ->
            val rect = slotRects[tab.id] ?: return@indexOfFirst false
            tab.id != draggedTabId && pointer.y >= rect.top && pointer.y <= rect.bottom
        }
        if (rowHit >= 0) return TabDragIntent.Reorder(rowHit)
    }

    return TabDragIntent.None
}

internal fun computeVerticalEdgeScrollPx(
    pointerY: Float,
    viewportTop: Float,
    viewportBottom: Float,
    edgeBandPx: Float,
    maxStepPx: Float,
    inGroupBar: Boolean,
): Float {
    if (edgeBandPx <= 0f || maxStepPx <= 0f || viewportBottom <= viewportTop) return 0f
    if (!inGroupBar && pointerY >= viewportTop && pointerY < viewportTop + edgeBandPx) {
        val fraction = ((viewportTop + edgeBandPx - pointerY) / edgeBandPx).coerceIn(0f, 1f)
        return -maxStepPx * fraction * fraction
    }
    if (pointerY <= viewportBottom && pointerY > viewportBottom - edgeBandPx) {
        val fraction = ((pointerY - (viewportBottom - edgeBandPx)) / edgeBandPx).coerceIn(0f, 1f)
        return maxStepPx * fraction * fraction
    }
    return 0f
}

internal fun computeHorizontalEdgeScrollPx(
    pointerX: Float,
    barLeft: Float,
    barRight: Float,
    edgeBandPx: Float,
    maxStepPx: Float,
): Float {
    if (edgeBandPx <= 0f || maxStepPx <= 0f || barRight <= barLeft) return 0f
    if (pointerX >= barLeft && pointerX < barLeft + edgeBandPx) {
        val fraction = ((barLeft + edgeBandPx - pointerX) / edgeBandPx).coerceIn(0f, 1f)
        return -maxStepPx * fraction * fraction
    }
    if (pointerX <= barRight && pointerX > barRight - edgeBandPx) {
        val fraction = ((pointerX - (barRight - edgeBandPx)) / edgeBandPx).coerceIn(0f, 1f)
        return maxStepPx * fraction * fraction
    }
    return 0f
}

@Composable
internal fun TabDragGhost(
    tab: BrowserTabState,
    thumbnail: Bitmap?,
    listMode: Boolean,
    centerProvider: () -> Offset,
    cardSize: IntSize,
    inGroupBar: Boolean,
    mergeArmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val motion = LocalYuukaMotion.current
    val pillProgressState = animateFloatAsState(
        targetValue = if (inGroupBar) 1f else 0f,
        animationSpec = motion.spatialSpring(),
        label = "drag-ghost-pill",
    )
    val targetScale = when {
        inGroupBar -> 1f
        mergeArmed -> 0.94f
        listMode -> 1.02f
        else -> 1.06f
    }
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = motion.spatialSpring(),
        label = "drag-ghost-scale",
    )
    val rotationState = animateFloatAsState(
        targetValue = if (mergeArmed && !inGroupBar) -4f else 0f,
        animationSpec = motion.spatialSpring(),
        label = "drag-ghost-rotation",
    )
    TabGhostSurface(
        tab = tab,
        thumbnail = thumbnail,
        listMode = listMode,
        centerProvider = centerProvider,
        cardSize = cardSize,
        pillProgressProvider = { pillProgressState.value },
        scaleProvider = { scaleState.value },
        rotationProvider = { rotationState.value },
        alphaProvider = { 0.96f },
        modifier = modifier,
    )
}

@Composable
internal fun SettlingTabGhost(
    ghost: SettlingGhost,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalYuukaMotion.current
    val progress = remember(ghost) { Animatable(0f) }
    LaunchedEffect(ghost, motion.systemAnimationsEnabled) {
        if (!motion.systemAnimationsEnabled) {
            onFinished()
            return@LaunchedEffect
        }
        progress.animateTo(1f, motion.spatialSpring(visibilityThreshold = 0.004f))
        onFinished()
    }
    TabGhostSurface(
        tab = ghost.tab,
        thumbnail = ghost.thumbnail,
        listMode = ghost.listMode,
        centerProvider = {
            val p = progress.value.coerceIn(0f, 1.08f)
            Offset(
                x = ghost.startCenter.x + (ghost.targetCenter.x - ghost.startCenter.x) * p,
                y = ghost.startCenter.y + (ghost.targetCenter.y - ghost.startCenter.y) * p,
            )
        },
        cardSize = ghost.cardSize,
        pillProgressProvider = {
            val clamped = progress.value.coerceIn(0f, 1f)
            if (ghost.fadeIntoTarget) {
                ghost.startPillProgress + (1f - ghost.startPillProgress) * clamped
            } else {
                ghost.startPillProgress * (1f - clamped)
            }
        },
        scaleProvider = {
            val clamped = progress.value.coerceIn(0f, 1f)
            if (ghost.fadeIntoTarget) {
                ghost.startScale + (0.28f - ghost.startScale) * clamped
            } else {
                ghost.startScale + (1f - ghost.startScale) * clamped
            }
        },
        rotationProvider = { ghost.startRotation * (1f - progress.value.coerceIn(0f, 1f)) },
        alphaProvider = {
            val clamped = progress.value.coerceIn(0f, 1f)
            if (ghost.fadeIntoTarget) (1f - clamped * clamped).coerceIn(0f, 1f) else 1f
        },
        modifier = modifier,
    )
}

@Composable
private fun TabGhostSurface(
    tab: BrowserTabState,
    thumbnail: Bitmap?,
    listMode: Boolean,
    centerProvider: () -> Offset,
    cardSize: IntSize,
    pillProgressProvider: () -> Float,
    scaleProvider: () -> Float,
    rotationProvider: () -> Float,
    alphaProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val density = LocalDensity.current
    val baseW = with(density) { cardSize.width.coerceAtLeast(1).toDp() }
    val baseH = with(density) { cardSize.height.coerceAtLeast(1).toDp() }
    val pillW = 160.dp
    val pillH = 40.dp
    val pillWidthPx = with(density) { pillW.toPx() }
    val pillHeightPx = with(density) { pillH.toPx() }
    val cardShape = YuukaShapes.control
    val pillShape = YuukaShapes.pill
    val cardElevation = 12.dp
    val pillElevation = 10.dp
    val activeAccent = if (tab.isIncognito) Color(0xFF8B5CF6) else colors.accent
    val host = remember(tab.url) { extractDisplayHost(tab.url) }
    val displayTitle = tab.title.ifBlank {
        when {
            tab.isHome -> stringResource(R.string.common_home)
            host.isNotBlank() -> host
            else -> stringResource(R.string.common_new_tab)
        }
    }
    val glassTint = if (tab.isIncognito) colors.incognitoTint else colors.glassStrong

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .zIndex(10f)
            .preferredFrameRate(FrameRateCategory.High)
            .size(width = baseW, height = baseH)
            .yuukaGlassLayer(cardElevation) { contentSize ->
                val p = pillProgressProvider().coerceIn(0f, 1f)
                val center = centerProvider()
                val liftY = -28.dp.toPx() * p
                translationX = center.x - contentSize.width / 2f
                translationY = center.y - contentSize.height / 2f + liftY
                val s = scaleProvider()
                scaleX = s
                scaleY = s
                rotationZ = rotationProvider()
                alpha = alphaProvider()
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .yuukaGlassLayer(cardElevation) { contentSize ->
                    val p = pillProgressProvider().coerceIn(0f, 1f)
                    val targetSx = (pillWidthPx / contentSize.width.coerceAtLeast(1f)).coerceIn(0.1f, 1f)
                    val targetSy = (pillHeightPx / contentSize.height.coerceAtLeast(1f)).coerceIn(0.1f, 1f)
                    scaleX = 1f + (targetSx - 1f) * p
                    scaleY = 1f + (targetSy - 1f) * p
                    alpha = (1f - p / 0.55f).coerceIn(0f, 1f)
                }
                .yuukaLiquidGlass(
                    shape = cardShape,
                    tint = glassTint,
                    shadowElevation = cardElevation,
                    opticalSheen = true,
                )
                .clip(cardShape)
                .border(1.5.dp, activeAccent.copy(alpha = 0.85f), cardShape),
        ) {
            if (!listMode) {
                val thumbBitmap = remember(thumbnail) { thumbnail?.asImageBitmap() }
                when {
                    !tab.isHome && thumbBitmap != null -> {
                        Image(
                            bitmap = thumbBitmap,
                            contentDescription = null,
                            alignment = Alignment.TopCenter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    tab.isHome -> {
                        Box(
                            modifier = Modifier.fillMaxSize().yuukaCanvasBackdrop(),
                            contentAlignment = Alignment.Center,
                        ) {
                            YuukaLogo(modifier = Modifier.size(40.dp))
                        }
                    }
                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                            modifier = Modifier.align(Alignment.Center).padding(YuukaSpacing.md),
                        ) {
                            Icon(
                                imageVector = if (tab.isIncognito) YuukaIcons.Incognito else YuukaIcons.Globe,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(28.dp),
                            )
                            if (host.isNotBlank()) {
                                Text(
                                    text = host,
                                    color = colors.textSecondary,
                                    style = YuukaType.caption,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            val overlayBrush = remember(colors.surface) {
                Brush.verticalGradient(
                    0f to colors.surface,
                    0.48f to colors.surface.copy(alpha = 0.96f),
                    0.7f to colors.surface.copy(alpha = 0.87f),
                    1f to colors.surface.copy(alpha = 0f),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (listMode) Modifier else Modifier.background(overlayBrush))
                    .padding(
                        horizontal = YuukaSpacing.md,
                        vertical = if (listMode) 12.dp else 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TabFaviconBadge(tab = tab, isActive = true, activeAccent = activeAccent)
                Spacer(Modifier.width(YuukaSpacing.xs))
                Text(
                    text = displayTitle,
                    color = colors.textPrimary,
                    style = if (listMode) YuukaType.bodyMedium else YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(width = pillW, height = pillH)
                .yuukaGlassLayer(pillElevation) {
                    val p = pillProgressProvider().coerceIn(0f, 1f)
                    val s = 0.78f + 0.22f * p
                    scaleX = s
                    scaleY = s
                    alpha = ((p - 0.25f) / 0.5f).coerceIn(0f, 1f)
                }
                .yuukaLiquidGlass(
                    shape = pillShape,
                    tint = glassTint,
                    shadowElevation = pillElevation,
                    opticalSheen = true,
                )
                .clip(pillShape)
                .border(1.5.dp, activeAccent.copy(alpha = 0.85f), pillShape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = YuukaSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                TabFaviconBadge(tab = tab, isActive = true, activeAccent = activeAccent)
                Text(
                    text = displayTitle,
                    color = colors.textPrimary,
                    style = YuukaType.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
