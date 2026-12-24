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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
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
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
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

private fun Rect.insetByFraction(fraction: Float): Rect {
    val dx = width * fraction
    val dy = height * fraction
    return Rect(left + dx, top + dy, right - dx, bottom - dy)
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
    val validTargets = groupTargets.filter { it.group != currentGroup }
    val directGroupHit = validTargets.firstOrNull { target ->
        Rect(
            left = target.rect.left - 4f,
            top = target.rect.top - magneticMarginPx,
            right = target.rect.right + 4f,
            bottom = target.rect.bottom + magneticMarginPx,
        ).contains(pointer)
    }
    val hitTarget = directGroupHit ?: if (pointer.y <= groupBarBandBottom) {
        val maxDistance = magneticMarginPx * 2.5f
        validTargets
            .map { it to rectDistance(it.rect, pointer) }
            .filter { (_, distance) -> distance <= maxDistance }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    } else {
        null
    }
    if (hitTarget != null) {
        return if (hitTarget.group == null) TabDragIntent.DropToNewGroup else TabDragIntent.DropToGroup(hitTarget.group)
    }
    if (pointer.y <= groupBarBandBottom) {
        return TabDragIntent.None
    }

    if (allowStackMerge) {
        if (armedMergeTargetId != null && armedMergeTargetId != draggedTabId) {
            val armedRect = slotRects[armedMergeTargetId]
            if (armedRect != null && armedRect.insetByFraction(0.12f).contains(pointer)) {
                return TabDragIntent.MergeArmed(armedMergeTargetId)
            }
        }
        val coreHit = visualTabs.firstOrNull { tab ->
            tab.id != draggedTabId &&
                slotRects[tab.id]?.insetByFraction(0.21f)?.contains(pointer) == true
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
    center: Offset,
    cardSize: IntSize,
    inGroupBar: Boolean,
    mergeArmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val motion = LocalYuukaMotion.current
    val pillProgress by animateFloatAsState(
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
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = motion.spatialSpring(),
        label = "drag-ghost-scale",
    )
    val rotation by animateFloatAsState(
        targetValue = if (mergeArmed && !inGroupBar) -4f else 0f,
        animationSpec = motion.spatialSpring(),
        label = "drag-ghost-rotation",
    )
    TabGhostSurface(
        tab = tab,
        thumbnail = thumbnail,
        listMode = listMode,
        center = center,
        cardSize = cardSize,
        pillProgress = pillProgress,
        scale = scale,
        rotation = rotation,
        alpha = 0.96f,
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
    val p = progress.value.coerceIn(0f, 1.08f)
    val clamped = p.coerceIn(0f, 1f)
    val center = Offset(
        x = ghost.startCenter.x + (ghost.targetCenter.x - ghost.startCenter.x) * p,
        y = ghost.startCenter.y + (ghost.targetCenter.y - ghost.startCenter.y) * p,
    )
    val pillProgress = if (ghost.fadeIntoTarget) {
        ghost.startPillProgress + (1f - ghost.startPillProgress) * clamped
    } else {
        ghost.startPillProgress * (1f - clamped)
    }
    val scale = if (ghost.fadeIntoTarget) {
        ghost.startScale + (0.28f - ghost.startScale) * clamped
    } else {
        ghost.startScale + (1f - ghost.startScale) * clamped
    }
    val rotation = ghost.startRotation * (1f - clamped)
    val alpha = if (ghost.fadeIntoTarget) (1f - clamped * clamped).coerceIn(0f, 1f) else 1f
    TabGhostSurface(
        tab = ghost.tab,
        thumbnail = ghost.thumbnail,
        listMode = ghost.listMode,
        center = center,
        cardSize = ghost.cardSize,
        pillProgress = pillProgress,
        scale = scale,
        rotation = rotation,
        alpha = alpha,
        modifier = modifier,
    )
}

@Composable
private fun TabGhostSurface(
    tab: BrowserTabState,
    thumbnail: Bitmap?,
    listMode: Boolean,
    center: Offset,
    cardSize: IntSize,
    pillProgress: Float,
    scale: Float,
    rotation: Float,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val density = LocalDensity.current
    val clampedPill = pillProgress.coerceIn(0f, 1f)
    val baseW = with(density) { cardSize.width.coerceAtLeast(1).toDp() }
    val baseH = with(density) { cardSize.height.coerceAtLeast(1).toDp() }
    val pillW = 160.dp
    val pillH = 40.dp
    val widthDp = lerp(baseW, pillW, clampedPill)
    val heightDp = lerp(baseH, pillH, clampedPill)
    val cornerDp = lerp(14.dp, 20.dp, clampedPill)
    val shape = RoundedCornerShape(cornerDp)
    val activeAccent = if (tab.isIncognito) Color(0xFF8B5CF6) else colors.accent
    val host = remember(tab.url) { extractDisplayHost(tab.url) }
    val displayTitle = tab.title.ifBlank {
        when {
            tab.isHome -> stringResource(R.string.common_home)
            host.isNotBlank() -> host
            else -> stringResource(R.string.common_new_tab)
        }
    }
    val cardAlpha = (1f - clampedPill / 0.55f).coerceIn(0f, 1f)
    val pillAlpha = ((clampedPill - 0.25f) / 0.5f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .zIndex(10f)
            .size(width = widthDp, height = heightDp)
            .graphicsLayer {
                val liftY = -28.dp.toPx() * clampedPill
                translationX = center.x - size.width / 2f
                translationY = center.y - size.height / 2f + liftY
                scaleX = scale
                scaleY = scale
                rotationZ = rotation
                this.alpha = alpha
            }
            .yuukaLiquidGlass(
                shape = shape,
                tint = if (tab.isIncognito) colors.incognitoTint else colors.glassStrong,
                shadowElevation = 14.dp,
                opticalSheen = true,
            )
            .clip(shape)
            .border(1.5.dp, activeAccent.copy(alpha = 0.85f), shape),
    ) {
        if (cardAlpha > 0.01f) {
            Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = cardAlpha }) {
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
        }
        if (pillAlpha > 0.01f) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = pillAlpha }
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
