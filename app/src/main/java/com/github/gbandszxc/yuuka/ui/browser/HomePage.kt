package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.YuukaQrCaptureActivity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.repository.HomeQuickDialPresets
import com.github.gbandszxc.yuuka.data.repository.QuickDialSite
import com.github.gbandszxc.yuuka.data.repository.HomeStyle
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.i18n.AppLocale
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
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
import com.github.gbandszxc.yuuka.ui.theme.yuukaBrowserInsets
import kotlin.math.absoluteValue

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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomePage(
    wallpaper: Bitmap?,
    contentColor: Color,
    state: BrowserWorkspaceState,
    onOpenOmnibox: (String) -> Unit,
    onOpenHomeCustomize: () -> Unit,
    actions: BrowserWorkspaceActions,
    modifier: Modifier = Modifier,
    previewImage: (@Composable () -> Unit)? = null,
    previewInsets: PaddingValues? = null,
) {
    val colors = LocalYuukaColors.current
    val haptic = LocalHapticFeedback.current
    val isIncognito = state.activeTab?.isIncognito == true
    var showAddDialog by remember { mutableStateOf(false) }
    var editingDial by remember { mutableStateOf<QuickDialEntity?>(null) }

    val style = state.settings.homeStyle
    val opacity = state.settings.wallpaper.opacity / 100f
    val hasWallpaper = wallpaper != null && opacity >= 0.55f

    val cols = state.settings.homeGridColumns.coerceIn(4, 6)
    val maxRows = state.settings.homeGridRows.coerceIn(3, 4)
    val rows = if (state.isCompactWidth) maxRows else minOf(maxRows, state.quickDials.size / cols + 1)
    Box(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        if (previewImage != null) {
            previewImage()
        } else if (wallpaper != null) {
            Image(
                bitmap = remember(wallpaper) { wallpaper.asImageBitmap() },
                alpha = opacity,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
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
                .then(if (previewInsets == null) Modifier.yuukaBrowserInsets() else Modifier.padding(previewInsets))
                .padding(
                    start = if (state.isCompactWidth) YuukaSpacing.lg else YuukaSpacing.xxxl,
                    end = if (state.isCompactWidth) YuukaSpacing.lg else YuukaSpacing.xxxl,
                    top = if (state.isCompactWidth) YuukaSpacing.md else state.tabletBarHeight + YuukaSpacing.sm,
                    bottom = if (state.isCompactWidth) 66.dp else YuukaSpacing.xl,
                ),
        ) {
            val density = LocalDensity.current
            val labelHeight = with(density) { (style.labelSize + 3).sp.toDp() }
            val rowHeight = style.iconSize.dp + labelHeight + 16.dp
            val rowSpacing = YuukaSpacing.md
            val gridHeight = rowHeight * rows + rowSpacing * (rows - 1)
            val neededBottomHeight = gridHeight + style.searchHeight.dp + 46.dp
            val brandHeight = if (state.settings.homeShowLogo) {
                style.logoSize.dp + YuukaSpacing.sm + with(density) { YuukaType.display.lineHeight.toDp() }
            } else if (isIncognito) 40.dp else 0.dp
            val compactVertical = maxHeight < neededBottomHeight + brandHeight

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
                                    style = style,
                                    isIncognito = isIncognito,
                                    contentColor = contentColor,
                                )
                            } else if (isIncognito) {
                                ValueChip(
                                    text = stringResource(R.string.common_incognito_mode),
                                    tint = colors.incognitoTint,
                                    textColor = colors.textPrimary,
                                )
                            }
                        }
                    } else if (state.settings.homeShowLogo || isIncognito) {
                        Spacer(Modifier.height(YuukaSpacing.sm))
                        if (state.settings.homeShowLogo) {
                            HomeBrandBlock(
                                style = style,
                                isIncognito = isIncognito,
                                contentColor = contentColor,
                            )
                        } else {
                            ValueChip(
                                text = stringResource(R.string.common_incognito_mode),
                                tint = colors.incognitoTint,
                                textColor = colors.textPrimary,
                            )
                        }
                        Spacer(Modifier.height(YuukaSpacing.lg))
                    }

                    HomeSearchBar(
                        settings = state.settings,
                        contentColor = contentColor,
                        onOpen = onOpenOmnibox,
                        onShowToast = actions.onShowToast,
                    )

                    Spacer(Modifier.height(YuukaSpacing.lg))

                    QuickDialGrid(
                        state, actions, cols, rows, rowHeight, gridHeight, contentColor,
                        onEdit = { editingDial = it },
                        onAdd = { showAddDialog = true },
                        onOpenHomeCustomize = onOpenHomeCustomize,
                    )
                }
            }

            if (compactVertical || !state.isCompactWidth) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    contentColumn(false)
                }
            } else {
                contentColumn(true)
            }

            if (state.isCompactWidth) {
                val accountSyncLabel = stringResource(R.string.common_account_sync)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = accountSyncLabel) { actions.onOpenRoute(AppRoute.ProfileSync) },
                ) {
                    AccountAvatarBadge(
                        account = state.activeAccount,
                        size = 34.dp,
                    )
                }
            }
        }
    }

    if (previewImage != null) return
    QuickDialEditorDialog(
        visible = showAddDialog,
        initialTitle = "",
        initialUrl = "",
        confirmLabel = stringResource(R.string.common_add),
        onDismiss = { showAddDialog = false },
        onConfirm = { title, url, icon ->
            actions.onAddQuickDial(title, url, icon)
            showAddDialog = false
        },
        onDelete = null,
    )

    val currentEdit = editingDial
    QuickDialEditorDialog(
        visible = currentEdit != null,
        initialTitle = currentEdit?.title.orEmpty(),
        initialIcon = currentEdit?.favicon,
        initialUrl = currentEdit?.url.orEmpty(),
        confirmLabel = stringResource(R.string.common_save),
        onDismiss = { editingDial = null },
        onConfirm = { title, url, icon ->
            if (currentEdit != null) {
                actions.onUpdateQuickDial(currentEdit.id, title, url, icon)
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
    style: HomeStyle,
    isIncognito: Boolean,
    contentColor: Color,
) {
    val colors = LocalYuukaColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        YuukaLogo(modifier = Modifier.size(style.logoSize.dp).graphicsLayer { alpha = style.logoOpacity / 100f })
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = "Yuuka",
                color = contentColor,
                style = YuukaType.display.copy(
                    shadow = if (contentColor == Color.White) {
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
                    text = stringResource(R.string.common_incognito),
                    tint = colors.incognitoTint,
                    textColor = colors.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun HomeSearchBar(
    settings: BrowserSettings,
    contentColor: Color,
    onOpen: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.trim()?.takeIf { it.isNotEmpty() }?.let(onOpen)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scanner.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setCaptureActivity(YuukaQrCaptureActivity::class.java)
                    .setPrompt(context.getString(R.string.scan_qr_prompt))
                    .setBeepEnabled(false)
                    .setOrientationLocked(false),
            )
        } else {
            onShowToast(context.getString(R.string.scan_camera_permission_required))
        }
    }
    val style = settings.homeStyle
    val shape = RoundedCornerShape(percent = style.searchRadius / 2)
    val fill = if (contentColor.luminance() > 0.5f) Color.Black else Color.White
    Box(
        Modifier.widthIn(max = 560.dp).fillMaxWidth(style.searchWidth / 100f)
            .height(style.searchHeight.dp)
            .yuukaLiquidGlass(
                shape = shape,
                tint = fill.copy(alpha = style.searchOpacity / 100f),
                rimWidth = (style.searchRim / 10f).dp,
                shadowElevation = 8.dp,
                opticalSheen = true,
            )
            .clip(shape),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(start = YuukaSpacing.lg, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { onOpen("") },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchEngineLogo(settings.searchEngine)
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = stringResource(R.string.browser_search_placeholder),
                    color = contentColor,
                    style = YuukaType.body,
                    fontSize = style.searchFontSize.sp,
                    lineHeight = (style.searchFontSize + 6).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Icon(
                imageVector = YuukaIcons.Scan,
                contentDescription = stringResource(R.string.scan_qr_desc),
                tint = contentColor,
                modifier = Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) {
                    permission.launch(android.Manifest.permission.CAMERA)
                }.padding(13.dp),
            )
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
    contentColor: Color,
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
        if (from >= 0 && target >= 0) dials.moved(from, target) else dials
    }
    fun reorder(start: Int, end: Int) {
        actions.onReorderQuickDials(dials.moved(start, end).map { it.id })
    }

    BoxWithConstraints(
        modifier = Modifier
            .widthIn(max = if (state.isCompactWidth) 480.dp else 560.dp)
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
                                    reorder(start, target)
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
                                        style = state.settings.homeStyle,
                                        contentColor = contentColor,
                                        onClick = { dispatchQuickDial(dial, actions) },
                                        onLongClick = { onEdit(dial) },
                                        modifier = Modifier
                                            .reorderActions(index, dials.lastIndex) { reorder(index, it) }
                                            .graphicsLayer { alpha = if (index == target) 0.2f else 1f },
                                    )
                                    index == preview.size -> AddQuickDialTile(
                                        style = state.settings.homeStyle,
                                        contentColor = contentColor,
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
                dial, state.settings.homeStyle, contentColor, {}, {},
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
                                contentColor == Color.White -> Color.White.copy(alpha = 0.55f)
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
    style: HomeStyle,
    contentColor: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val host = remember(dial.url) { extractDisplayHost(dial.url) }
    val preset = remember(dial.url) { HomeQuickDialPresets.byUrl(dial.url) }
    val favicon = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = dial.favicon?.let { BitmapCaches.cachedSmall("qd:${it.hashCode()}:${it.length}") },
        key1 = dial.favicon,
    ) {
        value = dial.favicon?.let { BitmapCaches.decodeQuickDialIcon(it) }
    }.value
    val monogram = remember(dial.title, host) {
        val source = dial.title.trim().ifEmpty { host }
        source.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    }
    val badgeColor = remember(dial.url, dial.title, preset, favicon) {
        if (favicon != null) return@remember Color.White
        if (preset != null) {
            Color(preset.colorArgb)
        } else {
            val seed = (host.ifEmpty { dial.title }).hashCode().absoluteValue
            QuickDialPalette[seed % QuickDialPalette.size]
        }
    }
    val shape = RoundedCornerShape(percent = style.iconRadius / 2)
    val baseLabelStyle = YuukaType.caption.copy(
        fontSize = style.labelSize.sp,
        lineHeight = (style.labelSize + 3).sp,
    )
    val labelStyle = if (contentColor == Color.White) {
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

    val editLabel = stringResource(R.string.common_edit)
    val displayTitle = when {
        preset != null && AppLocale.isDefaultQuickDialTitle(preset.id, dial.title) ->
            stringResource(AppLocale.quickDialPresetTitleRes(preset.id))
        dial.title.isNotBlank() -> dial.title
        else -> host
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics {
                onLongClick(editLabel) {
                    onLongClick()
                    true
                }
            }
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .width(style.iconSize.dp).aspectRatio(1f)
                .yuukaLiquidGlass(
                    shape = shape,
                    tint = if (contentColor == Color.White) badgeColor.copy(alpha = 0.90f) else badgeColor,
                    rimWidth = 0.75.dp,
                    shadowElevation = 4.dp,
                    opticalSheen = false,
                )
                .clip(shape),
            contentAlignment = Alignment.Center,
        ) {
            if (preset != null && favicon == null) {
                Icon(
                    imageVector = presetIcon(preset.id),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(style.iconSize.dp * (22f / 48)),
                )
            } else if (favicon != null) {
                Image(
                    bitmap = favicon,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = monogram,
                    color = Color.White,
                    fontSize = (style.iconSize * 0.375f).sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = displayTitle,
            color = contentColor,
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
    style: HomeStyle,
    contentColor: Color,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val shape = RoundedCornerShape(percent = style.iconRadius / 2)
    val baseLabelStyle = YuukaType.caption.copy(
        fontSize = style.labelSize.sp,
        lineHeight = (style.labelSize + 3).sp,
    )
    val labelStyle = if (contentColor == Color.White) {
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
                .width(style.iconSize.dp).aspectRatio(1f)
                .clip(shape)
                .background(
                    if (contentColor == Color.White) {
                        Color.White.copy(alpha = 0.24f)
                    } else {
                        colors.surfaceElevated.copy(alpha = 0.72f)
                    },
                )
                .border(
                    width = 0.85.dp,
                    color = if (contentColor == Color.White) Color.White.copy(alpha = 0.45f) else colors.outline,
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YuukaIcons.Plus,
                contentDescription = stringResource(R.string.home_add_shortcut_desc),
                tint = contentColor,
                modifier = Modifier.size(style.iconSize.dp * (20f / 48)),
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = stringResource(R.string.common_add),
            color = contentColor,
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
    initialIcon: String? = null,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String, customIcon: String?) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = LocalYuukaColors.current
    if (!visible) return
    var customIcon by remember { mutableStateOf(initialIcon?.takeIf(QuickDialSite::isCustom)) }
    val pickIcon = rememberAvatarPicker(stringResource(R.string.home_crop_shortcut_icon), allowUrl = true) {
        customIcon = QuickDialSite.customIcon(it)
    }
    val initialPreset = remember(initialUrl) { HomeQuickDialPresets.byUrl(initialUrl) }
    val resolvedInitialTitle = if (initialPreset != null && AppLocale.isDefaultQuickDialTitle(initialPreset.id, initialTitle)) {
        stringResource(AppLocale.quickDialPresetTitleRes(initialPreset.id))
    } else initialTitle
    var title by remember(visible, resolvedInitialTitle) { mutableStateOf(resolvedInitialTitle) }
    var url by remember(visible, initialUrl) { mutableStateOf(initialUrl) }
    var confirmingDelete by remember(visible, initialUrl) { mutableStateOf(false) }
    if (confirmingDelete && onDelete != null) {
        DeleteConfirmDialog(
            title = stringResource(R.string.home_delete_shortcut_title),
            name = resolvedInitialTitle.ifBlank { initialUrl },
            onDismiss = { confirmingDelete = false },
            onConfirm = onDelete,
        )
        return
    }
    val submit = {
        val cleanUrl = url.trim()
        if (cleanUrl.isNotEmpty()) {
            onConfirm(title.trim(), cleanUrl, customIcon)
        }
    }

    GlassDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        modifier = Modifier.verticalScroll(rememberScrollState()),
    ) {
        Text(
            text = stringResource(if (onDelete == null) R.string.home_add_shortcut_title else R.string.home_edit_shortcut_title),
            color = colors.textPrimary,
            style = YuukaType.title,
        )
        Spacer(Modifier.height(YuukaSpacing.md))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            HomeQuickDialPresets.all.forEach { preset ->
                val selected = url.trim() == preset.url
                val presetTitle = stringResource(AppLocale.quickDialPresetTitleRes(preset.id))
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
                            title = presetTitle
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
                        text = presetTitle,
                        color = if (selected) colors.accent else colors.textPrimary,
                        style = YuukaType.caption,
                    )
                }
            }
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            val icon = customIcon ?: initialIcon?.takeIf { !QuickDialSite.isCustom(it) && url.trim() == initialUrl }
            val preview = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                initialValue = icon?.let { BitmapCaches.cachedSmall("qd:${it.hashCode()}:${it.length}") },
                key1 = icon,
            ) {
                value = icon?.let { BitmapCaches.decodeQuickDialIcon(it) }
            }.value
            val preset = HomeQuickDialPresets.byUrl(url.trim())
            Row(
                Modifier.weight(1f).clip(YuukaShapes.pill).clickable(role = Role.Button, onClick = pickIcon),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(preset?.let { Color(it.colorArgb) } ?: colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    if (preview != null) {
                        Image(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Icon(preset?.let { presetIcon(it.id) } ?: YuukaIcons.Image, null,
                            tint = if (preset != null) Color.White else colors.accent, modifier = Modifier.size(21.dp))
                    }
                }
                Text(
                    stringResource(if (customIcon == null) R.string.home_custom_icon else R.string.home_change_image),
                    color = colors.accent,
                    style = YuukaType.label,
                )
            }
            if (customIcon != null) {
                GlassButton(stringResource(R.string.common_reset_default), { customIcon = null }, tone = GlassButtonTone.Tonal)
            }
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        GlassTextField(
            value = title,
            onValueChange = { title = it },
            placeholder = stringResource(R.string.home_shortcut_name_placeholder),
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
                    text = stringResource(R.string.common_delete),
                    onClick = { confirmingDelete = true },
                    tone = GlassButtonTone.Danger,
                )
            }
            Spacer(Modifier.weight(1f))
            GlassButton(
                text = stringResource(R.string.common_cancel),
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
