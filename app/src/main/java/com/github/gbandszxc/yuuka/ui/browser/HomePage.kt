package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.HomeQuickDialPresets
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCapsule
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassSwitch
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import com.github.gbandszxc.yuuka.ui.theme.yuukaSystemBarCutoutInsets
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val QuickDialPalette = listOf(
    Color(0xFFEF4444),
    Color(0xFFF59E0B),
    Color(0xFF3B82F6),
    Color(0xFF10B981),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899),
    Color(0xFF0EA5E9),
    Color(0xFF06B6D4),
)

private fun <T> List<T>.moveDial(from: Int, to: Int): List<T> = toMutableList().apply {
    add(to, removeAt(from))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomePage(
    state: BrowserWorkspaceState,
    onOpenOmnibox: () -> Unit,
    onOpenHomeCustomize: () -> Unit,
    onOpenAccountSwitcher: () -> Unit,
    actions: BrowserWorkspaceActions,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val haptic = LocalHapticFeedback.current
    val isIncognito = state.activeTab?.isIncognito == true
    var showAddDialog by remember { mutableStateOf(false) }
    var editingDial by remember { mutableStateOf<QuickDialEntity?>(null) }

    val wallpaperBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        state.homeWallpaperPath,
        state.settings.homeWallpaperUpdatedAt,
    ) {
        val path = state.homeWallpaperPath
        value = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    val opacity = state.settings.homeWallpaperOpacity / 100f
    val hasWallpaper = wallpaperBitmap != null && opacity >= 0.55f

    val cols = state.settings.homeGridColumns.coerceIn(4, 6)
    val rows = state.settings.homeGridRows.coerceIn(3, 4)
    Box(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        if (wallpaperBitmap != null) {
            Image(
                bitmap = wallpaperBitmap!!,
                alpha = opacity,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = opacity }
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.36f to Color.Black.copy(alpha = 0.06f),
                            0.68f to Color.Black.copy(alpha = if (colors.isDark) 0.56f else 0.34f),
                            1f to Color.Black.copy(alpha = if (colors.isDark) 0.72f else 0.48f),
                        ),
                    ),
            )
        }

        if (isIncognito) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.incognitoTint.copy(alpha = if (hasWallpaper) 0.45f else 0.28f)),
            )
        }

        Box(
            modifier = Modifier
                .matchParentSize()
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onOpenHomeCustomize()
                    },
                ),
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .yuukaSystemBarCutoutInsets()
                .padding(
                    start = if (state.isCompactWidth) YuukaSpacing.lg else YuukaSpacing.xxxl,
                    end = if (state.isCompactWidth) YuukaSpacing.lg else YuukaSpacing.xxxl,
                    top = if (state.isCompactWidth) YuukaSpacing.md else 112.dp,
                    bottom = if (state.isCompactWidth) 66.dp else YuukaSpacing.xl,
                ),
        ) {
            val rowHeight = if (state.isCompactWidth) 78.dp else 82.dp
            val rowSpacing = YuukaSpacing.md
            val gridHeight = rowHeight * rows + rowSpacing * (rows - 1)
            val neededBottomHeight = gridHeight + 96.dp
            val compactVertical = maxHeight < neededBottomHeight + 100.dp

            val contentColumn: @Composable (useWeightedSpacer: Boolean) -> Unit = { useWeightedSpacer ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (useWeightedSpacer) Modifier.fillMaxSize() else Modifier),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (useWeightedSpacer) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (state.settings.homeShowLogo) {
                                HomeBrandBlock(
                                    isIncognito = isIncognito,
                                    onWallpaper = hasWallpaper,
                                )
                            } else if (isIncognito) {
                                ValueChip(
                                    text = "无痕模式",
                                    tint = colors.incognitoTint,
                                    textColor = colors.textPrimary,
                                )
                            }
                        }
                    } else if (state.settings.homeShowLogo || isIncognito) {
                        Spacer(Modifier.height(YuukaSpacing.sm))
                        if (state.settings.homeShowLogo) {
                            HomeBrandBlock(
                                isIncognito = isIncognito,
                                onWallpaper = hasWallpaper,
                            )
                        } else {
                            ValueChip(
                                text = "无痕模式",
                                tint = colors.incognitoTint,
                                textColor = colors.textPrimary,
                            )
                        }
                        Spacer(Modifier.height(YuukaSpacing.lg))
                    }

                    HomeSearchBar(
                        engineLabel = state.settings.searchEngine.displayName,
                        isIncognito = isIncognito,
                        onWallpaper = hasWallpaper,
                        onClick = onOpenOmnibox,
                    )

                    Spacer(Modifier.height(YuukaSpacing.lg))

                    QuickDialGrid(
                        state, actions, cols, rows, rowHeight, gridHeight, hasWallpaper,
                        onEdit = { editingDial = it },
                        onAdd = { showAddDialog = true },
                        onOpenHomeCustomize = onOpenHomeCustomize,
                    )
                }
            }

            if (compactVertical) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    contentColumn(false)
                }
            } else {
                contentColumn(true)
            }

            if (state.isCompactWidth) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onOpenAccountSwitcher),
                ) {
                    AccountAvatarBadge(
                        account = state.activeAccount,
                        size = 34.dp,
                    )
                }
            }
        }
    }

    QuickDialEditorDialog(
        visible = showAddDialog,
        initialTitle = "",
        initialUrl = "",
        confirmLabel = "添加",
        canMoveLeft = false,
        canMoveRight = false,
        onMoveLeft = {},
        onMoveRight = {},
        onDismiss = { showAddDialog = false },
        onConfirm = { title, url ->
            actions.onAddQuickDial(title, url)
            showAddDialog = false
        },
        onDelete = null,
    )

    val currentEdit = editingDial
    val currentIndex = remember(currentEdit, state.quickDials) {
        if (currentEdit == null) -1 else state.quickDials.indexOfFirst { it.id == currentEdit.id }
    }
    QuickDialEditorDialog(
        visible = currentEdit != null,
        initialTitle = currentEdit?.title.orEmpty(),
        initialUrl = currentEdit?.url.orEmpty(),
        confirmLabel = "保存",
        canMoveLeft = currentIndex > 0,
        canMoveRight = currentIndex >= 0 && currentIndex < state.quickDials.lastIndex,
        onMoveLeft = {
            if (currentIndex > 0) {
                actions.onReorderQuickDials(state.quickDials.moveDial(currentIndex, currentIndex - 1).map { it.id })
            }
        },
        onMoveRight = {
            if (currentIndex >= 0 && currentIndex < state.quickDials.lastIndex) {
                actions.onReorderQuickDials(state.quickDials.moveDial(currentIndex, currentIndex + 1).map { it.id })
            }
        },
        onDismiss = { editingDial = null },
        onConfirm = { title, url ->
            if (currentEdit != null) {
                actions.onUpdateQuickDial(currentEdit.id, title, url)
            }
            editingDial = null
        },
        onDelete = if (currentEdit != null) {
            {
                actions.onDeleteQuickDial(currentEdit.id)
                editingDial = null
            }
        } else {
            null
        },
    )
}

@Composable
private fun HomeBrandBlock(
    isIncognito: Boolean,
    onWallpaper: Boolean,
) {
    val colors = LocalYuukaColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        YuukaLogo(modifier = Modifier.size(64.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = "Yuuka",
                color = if (onWallpaper) Color.White else colors.textPrimary,
                style = YuukaType.display.copy(
                    shadow = if (onWallpaper) {
                        Shadow(
                            color = Color.Black.copy(alpha = 0.55f),
                            offset = Offset(0f, 2f),
                            blurRadius = 10f,
                        )
                    } else {
                        null
                    },
                ),
            )
            if (isIncognito) {
                ValueChip(
                    text = "无痕",
                    tint = colors.incognitoTint,
                    textColor = colors.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun HomeSearchBar(
    engineLabel: String,
    isIncognito: Boolean,
    onWallpaper: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val tint = when {
        isIncognito -> colors.incognitoTint.copy(alpha = 0.85f)
        onWallpaper -> colors.glassStrong.copy(alpha = 0.78f)
        else -> colors.glassStrong
    }
    GlassCapsule(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(50.dp),
        tint = tint,
        shadowElevation = 12.dp,
        opticalSheen = !onWallpaper,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = YuukaSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = YuukaIcons.Search,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(YuukaSpacing.md))
            Text(
                text = "搜索或输入网址",
                color = colors.textMuted,
                style = YuukaType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ValueChip(text = engineLabel)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickDialGrid(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    cols: Int,
    rows: Int,
    rowHeight: androidx.compose.ui.unit.Dp,
    gridHeight: androidx.compose.ui.unit.Dp,
    hasWallpaper: Boolean,
    onEdit: (QuickDialEntity) -> Unit,
    onAdd: () -> Unit,
    onOpenHomeCustomize: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val haptic = LocalHapticFeedback.current
    val rowSpacing = YuukaSpacing.md
    val perPage = cols * rows
    val dials = state.quickDials
    val pageCount = dials.size / perPage + 1
    val pagerState = rememberPagerState(pageCount = { pageCount })
    var from by remember(dials, perPage) { mutableStateOf(-1) }
    var target by remember(dials, perPage) { mutableStateOf(-1) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var edge by remember { mutableStateOf(0) }
    val preview = remember(dials, from, target) {
        if (from >= 0 && target >= 0) dials.moveDial(from, target) else dials
    }

    BoxWithConstraints(
        modifier = Modifier
            .widthIn(max = if (state.isCompactWidth) 480.dp else 640.dp)
            .fillMaxWidth()
            .height(gridHeight),
    ) {
        val cellWidth = (maxWidth - YuukaSpacing.xs * (cols - 1)) / cols
        val density = androidx.compose.ui.platform.LocalDensity.current
        val strideX = with(density) { (cellWidth + YuukaSpacing.xs).toPx() }
        val strideY = with(density) { (rowHeight + rowSpacing).toPx() }
        fun indexAt(point: Offset): Int {
            val col = (point.x / strideX).toInt().coerceIn(0, cols - 1)
            val row = (point.y / strideY).toInt().coerceIn(0, rows - 1)
            return pagerState.currentPage * perPage + row * cols + col
        }
        LaunchedEffect(edge, from, pagerState.currentPage) {
            if (from < 0 || edge == 0) return@LaunchedEffect
            val next = pagerState.currentPage + edge
            if (next !in 0..dials.lastIndex / perPage) return@LaunchedEffect
            delay(500)
            pagerState.scrollToPage(next)
            target = indexAt(finger).coerceAtMost(dials.lastIndex)
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().pointerInput(dials, cols, rows, strideX, strideY) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    val start = indexAt(press.position)
                    if (start !in dials.indices) {
                        onOpenHomeCustomize()
                        return@awaitEachGesture
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    var moved = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.singleOrNull() ?: break
                            if (change.id != press.id || change.isConsumed) break
                            change.consume()
                            if (!change.pressed) {
                                if (!moved) onEdit(dials[start])
                                else if (target != start && target >= 0) {
                                    actions.onReorderQuickDials(dials.moveDial(start, target).map { it.id })
                                }
                                break
                            }
                            finger = change.position
                            if (!moved && (finger - press.position).getDistance() < viewConfiguration.touchSlop) continue
                            moved = true
                            from = start
                            target = indexAt(finger).coerceAtMost(dials.lastIndex)
                            edge = when {
                                finger.x < 20.dp.toPx() -> -1
                                finger.x > size.width - 20.dp.toPx() -> 1
                                else -> 0
                            }
                        }
                    } finally {
                        from = -1
                        target = -1
                        edge = 0
                    }
                }
            },
        ) { pageIndex ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(rowSpacing)) {
                repeat(rows) { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(rowHeight),
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        repeat(cols) { col ->
                            val index = pageIndex * perPage + row * cols + col
                            val dial = preview.getOrNull(index)
                            Box(Modifier.weight(1f)) {
                                when {
                                    dial != null -> QuickDialTile(
                                        dial = dial,
                                        onWallpaper = hasWallpaper,
                                        onClick = { dispatchQuickDial(dial, actions) },
                                        onLongClick = { onEdit(dial) },
                                        modifier = Modifier.graphicsLayer { alpha = if (index == target) 0.2f else 1f },
                                    )
                                    index == preview.size -> AddQuickDialTile(
                                        onWallpaper = hasWallpaper,
                                        onClick = onAdd,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        dials.getOrNull(from)?.let { dial ->
            QuickDialTile(
                dial, hasWallpaper, {}, {},
                modifier = Modifier.width(cellWidth).graphicsLayer {
                    translationX = finger.x - size.width / 2
                    translationY = finger.y - size.height / 2
                    scaleX = 1.12f
                    scaleY = 1.12f
                },
            )
        }
    }

    if (pageCount > 1) {
        Spacer(Modifier.height(YuukaSpacing.sm))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(pageCount) { index ->
                val selected = index == pagerState.currentPage
                Box(
                    modifier = Modifier
                        .size(if (selected) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                selected -> colors.accent
                                hasWallpaper -> Color.White.copy(alpha = 0.55f)
                                else -> colors.outline
                            },
                        ),
                )
            }
        }
    } else {
        Spacer(Modifier.height(YuukaSpacing.sm))
    }
}

@Composable
private fun QuickDialTile(
    dial: QuickDialEntity,
    onWallpaper: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val host = remember(dial.url) { extractDisplayHost(dial.url) }
    val preset = remember(dial.url) { HomeQuickDialPresets.byUrl(dial.url) }
    val monogram = remember(dial.title, host) {
        val source = dial.title.trim().ifEmpty { host }
        source.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    }
    val badgeColor = remember(dial.url, dial.title, preset) {
        if (preset != null) {
            Color(preset.colorArgb)
        } else {
            val seed = (host.ifEmpty { dial.title }).hashCode().absoluteValue
            QuickDialPalette[seed % QuickDialPalette.size]
        }
    }
    val baseLabelStyle = YuukaType.caption.copy(
        fontSize = 11.sp,
        lineHeight = 14.sp,
    )
    val labelStyle = if (onWallpaper) {
        baseLabelStyle.copy(
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.72f),
                offset = Offset(0f, 1f),
                blurRadius = 6f,
            ),
        )
    } else {
        baseLabelStyle
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics {
                onLongClick("编辑") {
                    onLongClick()
                    true
                }
            }
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .yuukaLiquidGlass(
                    shape = CircleShape,
                    tint = if (onWallpaper) badgeColor.copy(alpha = 0.90f) else badgeColor,
                    rimWidth = 0.75.dp,
                    shadowElevation = 6.dp,
                    opticalSheen = true,
                )
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (preset != null) {
                Icon(
                    imageVector = presetIcon(preset.id),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Text(
                    text = monogram,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = dial.title.ifBlank { preset?.title ?: host },
            color = if (onWallpaper) Color.White else colors.textPrimary,
            style = labelStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AddQuickDialTile(
    onWallpaper: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val baseLabelStyle = YuukaType.caption.copy(
        fontSize = 11.sp,
        lineHeight = 14.sp,
    )
    val labelStyle = if (onWallpaper) {
        baseLabelStyle.copy(
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.72f),
                offset = Offset(0f, 1f),
                blurRadius = 6f,
            ),
        )
    } else {
        baseLabelStyle
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    if (onWallpaper) {
                        Color.White.copy(alpha = 0.24f)
                    } else {
                        colors.surfaceElevated.copy(alpha = 0.72f)
                    },
                )
                .border(
                    width = 0.85.dp,
                    color = if (onWallpaper) Color.White.copy(alpha = 0.45f) else colors.outline,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YuukaIcons.Plus,
                contentDescription = "添加快捷方式",
                tint = if (onWallpaper) Color.White else colors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = "添加",
            color = if (onWallpaper) Color.White else colors.textSecondary,
            style = labelStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickDialEditorDialog(
    visible: Boolean,
    initialTitle: String,
    initialUrl: String,
    confirmLabel: String,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = LocalYuukaColors.current
    var title by remember(visible, initialTitle) { mutableStateOf(initialTitle) }
    var url by remember(visible, initialUrl) { mutableStateOf(initialUrl) }
    var confirmingDelete by remember(visible, initialUrl) { mutableStateOf(false) }
    if (confirmingDelete && onDelete != null) {
        DeleteConfirmDialog(
            title = "删除快捷方式？",
            name = initialTitle.ifBlank { initialUrl },
            onDismiss = { confirmingDelete = false },
            onConfirm = onDelete,
        )
        return
    }
    val submit = {
        val cleanUrl = url.trim()
        if (cleanUrl.isNotEmpty()) {
            val preset = HomeQuickDialPresets.byUrl(cleanUrl)
            val cleanTitle = title.trim().ifEmpty { preset?.title ?: extractDisplayHost(cleanUrl) }
            onConfirm(cleanTitle, cleanUrl)
        }
    }

    GlassDialog(
        visible = visible,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (onDelete == null) "添加快捷方式" else "编辑快捷方式",
                color = colors.textPrimary,
                style = YuukaType.title,
                modifier = Modifier.weight(1f),
            )
            if (onDelete != null && (canMoveLeft || canMoveRight)) {
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                    ValueChip(
                        text = "前移",
                        tint = if (canMoveLeft) colors.accentSoft else colors.surfaceSunken,
                        textColor = if (canMoveLeft) colors.accent else colors.textMuted,
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .clickable(enabled = canMoveLeft, onClick = onMoveLeft),
                    )
                    ValueChip(
                        text = "后移",
                        tint = if (canMoveRight) colors.accentSoft else colors.surfaceSunken,
                        textColor = if (canMoveRight) colors.accent else colors.textMuted,
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .clickable(enabled = canMoveRight, onClick = onMoveRight),
                    )
                }
            }
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            HomeQuickDialPresets.all.forEach { preset ->
                val selected = url.trim() == preset.url
                Row(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(if (selected) colors.accentSoft else colors.surfaceElevated)
                        .border(
                            0.75.dp,
                            if (selected) colors.accent else colors.divider,
                            YuukaShapes.pill,
                        )
                        .clickable {
                            title = preset.title
                            url = preset.url
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = presetIcon(preset.id),
                        contentDescription = null,
                        tint = if (selected) colors.accent else Color(preset.colorArgb),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = preset.title,
                        color = if (selected) colors.accent else colors.textPrimary,
                        style = YuukaType.caption,
                    )
                }
            }
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        GlassTextField(
            value = title,
            onValueChange = { title = it },
            placeholder = "名称",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(YuukaSpacing.md))
        GlassTextField(
            value = url,
            onValueChange = { url = it },
            placeholder = "https://",
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            if (onDelete != null) {
                GlassButton(
                    text = "删除",
                    onClick = { confirmingDelete = true },
                    tone = GlassButtonTone.Danger,
                )
            }
            Spacer(Modifier.weight(1f))
            GlassButton(
                text = "取消",
                onClick = onDismiss,
                tone = GlassButtonTone.Tonal,
            )
            GlassButton(
                text = confirmLabel,
                onClick = submit,
                enabled = url.isNotBlank(),
                tone = GlassButtonTone.Primary,
            )
        }
    }
}

@Composable
fun HomeCustomizationDialog(
    visible: Boolean,
    settings: BrowserSettings,
    hasWallpaper: Boolean,
    onSaveWallpaperBytes: suspend (ByteArray, Int) -> Unit,
    onClearWallpaper: () -> Unit,
    onUpdateSettings: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onShowToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current
    val wallpaperPicker = rememberWallpaperPicker(settings.homeWallpaperOpacity, onSaveWallpaperBytes, onShowToast)

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Text(
            text = "主页定制",
            color = colors.textPrimary,
            style = YuukaType.headline,
        )
        Spacer(Modifier.height(YuukaSpacing.md))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(YuukaShapes.card)
                .background(colors.surfaceElevated),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = wallpaperPicker)
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Icon(
                    imageVector = YuukaIcons.Image,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (hasWallpaper) "更换主页壁纸" else "设置主页壁纸",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (hasWallpaper) {
                    ValueChip(
                        text = "清除壁纸",
                        tint = colors.dangerSoft,
                        textColor = colors.danger,
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .clickable {
                                onClearWallpaper()
                                onShowToast("已恢复默认背景")
                            },
                    )
                } else {
                    ValueChip(text = "相册选择")
                }
            }
            if (hasWallpaper) {
                WallpaperOpacity(settings.homeWallpaperOpacity) { opacity ->
                    onUpdateSettings { it.copy(homeWallpaperOpacity = opacity) }
                }
            }

            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onUpdateSettings { it.copy(homeShowLogo = !settings.homeShowLogo) }
                    }
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "显示主页 Logo",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                GlassSwitch(
                    checked = settings.homeShowLogo,
                    onCheckedChange = { show ->
                        onUpdateSettings { it.copy(homeShowLogo = show) }
                    },
                )
            }

            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.md),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Text(
                    text = "每行图标数",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                )
                GlassSegmentedPill(
                    options = listOf(4, 5, 6),
                    selected = settings.homeGridColumns.coerceIn(4, 6),
                    labelOf = { "${it} 列" },
                    onSelect = { cols ->
                        onUpdateSettings { it.copy(homeGridColumns = cols) }
                    },
                )
            }

            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.md),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Text(
                    text = "每页行数",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                )
                GlassSegmentedPill(
                    options = listOf(3, 4),
                    selected = settings.homeGridRows.coerceIn(3, 4),
                    labelOf = { "${it} 行" },
                    onSelect = { rows ->
                        onUpdateSettings { it.copy(homeGridRows = rows) }
                    },
                )
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))
        GlassButton(
            text = "完成",
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun dispatchQuickDial(
    dial: QuickDialEntity,
    actions: BrowserWorkspaceActions,
) {
    when (HomeQuickDialPresets.byUrl(dial.url)?.id) {
        "bookmarks" -> actions.onOpenRoute(AppRoute.Bookmarks())
        "history" -> actions.onOpenRoute(AppRoute.History)
        "downloads" -> actions.onOpenRoute(AppRoute.Downloads)
        "userscripts" -> actions.onOpenRoute(AppRoute.Userscripts)
        "plugins" -> actions.onOpenRoute(AppRoute.Plugins)
        "incognito" -> actions.onCreateTab(null, true)
        "settings" -> actions.onOpenRoute(AppRoute.Settings)
        "accounts" -> actions.onOpenRoute(AppRoute.ProfileSync)
        else -> actions.onNavigateInput(dial.url)
    }
}

private fun presetIcon(presetId: String): ImageVector = when (presetId) {
    "bookmarks" -> YuukaIcons.Bookmark
    "history" -> YuukaIcons.History
    "downloads" -> YuukaIcons.Download
    "userscripts" -> YuukaIcons.Script
    "plugins" -> YuukaIcons.Plugin
    "incognito" -> YuukaIcons.Incognito
    "settings" -> YuukaIcons.Settings
    "accounts" -> YuukaIcons.Users
    else -> YuukaIcons.Globe
}
