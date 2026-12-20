package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.repository.MenuActionCatalog
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaBottomSystemInsets
import com.github.gbandszxc.yuuka.ui.theme.yuukaTopSystemInsets
import com.github.gbandszxc.yuuka.userscript.RegisteredMenuCommand
import kotlin.math.roundToInt
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private data class MenuActionSpec(
    val label: String,
    val icon: ImageVector,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val badgeCount: Int = 0,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserMenuSheet(
    visible: Boolean,
    openRequest: Int,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
    onClosingChanged: (Boolean) -> Unit,
    onOpenFindInPage: () -> Unit,
    onOpenReader: () -> Unit,
    onOpenDevTools: (initialTab: Int) -> Unit,
    onOpenHomeCustomize: () -> Unit,
    onOpenClearData: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val context = LocalContext.current
    val tab = state.activeTab
    val isHome = tab?.isHome != false
    val isIncognito = tab?.isIncognito == true
    val isDesktopUa = tab?.isDesktopUa == true
    val isLoading = tab?.isLoading == true
    val blockedCount = tab?.blockedAdsCount ?: 0
    var showCustomizeDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var closeJob by remember(tab?.id) { mutableStateOf<Job?>(null) }
    var sheetVisible by remember(tab?.id) { mutableStateOf(visible) }
    var closing by remember(tab?.id) { mutableStateOf(false) }
    LaunchedEffect(visible, openRequest) {
        if (visible) {
            closeJob?.cancel()
            closeJob = null
            sheetVisible = true
            closing = false
            onClosingChanged(false)
        } else if (!closing) {
            sheetVisible = false
            onClosingChanged(false)
        }
    }
    fun collapse() {
        if (!visible || closing) return
        closing = true
        onClosingChanged(true)
        closeJob?.cancel()
        closeJob = scope.launch {
            sheetVisible = false
            val closeDelay = if (motion.systemAnimationsEnabled) motion.effectsDuration(300) + 80 else 0
            delay(closeDelay.toLong())
            closing = false
            onClosingChanged(false)
            onDismiss()
            closeJob = null
        }
    }

    val groups = state.menuCommands.groupBy { it.scriptId }
    var selectedScript by remember(visible, tab?.id) { mutableStateOf<String?>(null) }
    var showScripts by remember(visible, tab?.id) { mutableStateOf(false) }
    var levelBackProgress by remember(visible, tab?.id) { mutableFloatStateOf(0f) }
    fun back() {
        when {
            !showScripts || groups.isEmpty() -> collapse()
            selectedScript != null && groups.size > 1 -> selectedScript = null
            else -> {
                selectedScript = null
                showScripts = false
            }
        }
    }
    BackHandler(enabled = visible && !closing && !showScripts, onBack = ::back)
    PredictiveBackHandler(enabled = visible && !closing && showScripts) { progress ->
        try {
            progress.collect { levelBackProgress = it.progress }
            levelBackProgress = 1f
            back()
        } catch (ce: CancellationException) {
            levelBackProgress = 0f
            throw ce
        } finally {
            levelBackProgress = 0f
        }
    }

    val origin = if (state.isCompactWidth) {
        TransformOrigin(0.92f, 0.96f)
    } else {
        TransformOrigin(0.92f, 0.04f)
    }

    val sheetModifier = if (state.isCompactWidth) {
        Modifier
            .fillMaxWidth()
            .yuukaBottomSystemInsets()
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm)
            .heightIn(max = 640.dp)
    } else {
        Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .yuukaTopSystemInsets()
            .padding(top = 74.dp, end = YuukaSpacing.lg, bottom = YuukaSpacing.lg)
            .heightIn(max = 680.dp)
    }

    val specById = mapOf(
        MenuActionCatalog.NEW_TAB to MenuActionSpec(
            label = stringResource(R.string.menu_new_tab),
            icon = YuukaIcons.Plus,
            onClick = {
                actions.onCreateTab(null, isIncognito)
                onDismiss()
            },
        ),
        MenuActionCatalog.INCOGNITO to MenuActionSpec(
            label = stringResource(R.string.menu_incognito),
            icon = YuukaIcons.Incognito,
            active = isIncognito,
            onClick = {
                actions.onToggleIncognito()
                onDismiss()
            },
        ),
        MenuActionCatalog.BOOKMARK_PAGE to MenuActionSpec(
            label = stringResource(if (state.isCurrentPageBookmarked) R.string.menu_bookmarked else R.string.menu_bookmark_page),
            icon = if (state.isCurrentPageBookmarked) YuukaIcons.BookmarkFilled else YuukaIcons.Bookmark,
            active = state.isCurrentPageBookmarked,
            enabled = !isHome,
            onClick = {
                actions.onToggleBookmark()
                onDismiss()
            },
        ),
        MenuActionCatalog.DESKTOP_UA to MenuActionSpec(
            label = stringResource(R.string.menu_desktop),
            icon = YuukaIcons.Desktop,
            active = isDesktopUa,
            onClick = {
                actions.onToggleDesktopUa()
                onDismiss()
            },
        ),
        MenuActionCatalog.FIND_IN_PAGE to MenuActionSpec(
            label = stringResource(R.string.menu_find),
            icon = YuukaIcons.Search,
            enabled = !isHome,
            onClick = {
                onDismiss()
                onOpenFindInPage()
            },
        ),
        MenuActionCatalog.RELOAD to MenuActionSpec(
            label = stringResource(if (isLoading) R.string.common_stop else R.string.common_reload),
            icon = if (isLoading) YuukaIcons.Close else YuukaIcons.Refresh,
            enabled = !isHome,
            onClick = {
                if (isLoading) actions.onStopLoading() else actions.onReload()
                onDismiss()
            },
        ),
        MenuActionCatalog.SHARE to MenuActionSpec(
            label = stringResource(R.string.common_share),
            icon = YuukaIcons.Share,
            enabled = !isHome && tab.url.isNotBlank(),
            onClick = {
                if (tab != null) {
                    actions.onShareUrl(tab.title, tab.url)
                }
                onDismiss()
            },
        ),
        MenuActionCatalog.COPY_URL to MenuActionSpec(
            label = stringResource(R.string.common_copy_link),
            icon = YuukaIcons.Copy,
            enabled = !isHome && tab.url.isNotBlank(),
            onClick = {
                if (tab != null && tab.url.isNotBlank()) {
                    copyToClipboard(context, tab.url)
                    actions.onShowToast(context.getString(R.string.common_link_copied))
                }
                onDismiss()
            },
        ),
        MenuActionCatalog.HOME_CUSTOMIZE to MenuActionSpec(
            label = stringResource(R.string.menu_home_customize),
            icon = YuukaIcons.Image,
            onClick = {
                onDismiss()
                onOpenHomeCustomize()
            },
        ),
        MenuActionCatalog.CLEAR_DATA to MenuActionSpec(
            label = stringResource(R.string.common_clear_data),
            icon = YuukaIcons.Trash,
            onClick = {
                onDismiss()
                onOpenClearData()
            },
        ),
    )

    fun open(route: AppRoute) {
        onDismiss()
        actions.onOpenRoute(route)
    }

    val bookmarksLabel = stringResource(R.string.common_bookmarks)
    val historyLabel = stringResource(R.string.common_history)
    val downloadsLabel = stringResource(R.string.common_downloads)
    val scriptsLabel = stringResource(R.string.common_scripts)
    val extensionsLabel = stringResource(R.string.common_extensions)
    val readerLabel = stringResource(R.string.menu_reader)
    val devToolsLabel = stringResource(R.string.menu_devtools)
    val mediaSnifferLabel = stringResource(R.string.menu_media_sniffer)
    val menu = buildList {
        add(MenuActionSpec(bookmarksLabel, YuukaIcons.Bookmark) { open(AppRoute.Bookmarks()) })
        add(MenuActionSpec(historyLabel, YuukaIcons.History) { open(AppRoute.History) })
        add(MenuActionSpec(downloadsLabel, YuukaIcons.Download) { open(AppRoute.Downloads) })
        add(MenuActionSpec(scriptsLabel, YuukaIcons.Script, badgeCount = state.scriptUpdates) { open(AppRoute.Userscripts) })
        add(MenuActionSpec(extensionsLabel, YuukaIcons.Plugin) { open(AppRoute.Plugins) })
        state.settings.menuActionIds.mapNotNullTo(this) { specById[it] }
        if (state.pluginStates[PluginIds.READER]?.enabled == true) {
            add(MenuActionSpec(readerLabel, YuukaIcons.Reader, enabled = !isHome) {
                onDismiss()
                onOpenReader()
            })
        }
        if (state.pluginStates[PluginIds.DEVTOOLS]?.enabled == true) {
            add(MenuActionSpec(devToolsLabel, YuukaIcons.WebViewChip) {
                onDismiss()
                onOpenDevTools(0)
            })
        }
        if (state.pluginStates[PluginIds.MEDIA_SNIFFER]?.enabled == true) {
            add(MenuActionSpec(mediaSnifferLabel, YuukaIcons.MediaPlay) {
                onDismiss()
                onOpenDevTools(2)
            })
        }
    }
    val showBlocking = !isHome && (blockedCount > 0 || state.pluginStates[PluginIds.ADBLOCK]?.enabled == true)

    GlassAnchoredSheet(
        visible = sheetVisible,
        onDismiss = ::collapse,
        origin = origin,
        alignment = if (state.isCompactWidth) Alignment.BottomEnd else Alignment.TopEnd,
        modifier = sheetModifier,
        slideOffsetRatioY = if (state.isCompactWidth) 0.22f else 0.14f,
        enterScale = if (state.isCompactWidth) 0.82f else 0.88f,
        exitScale = if (state.isCompactWidth) 0.82f else 0.88f,
        slideOffsetRatioX = if (state.isCompactWidth) 0.12f else 0.08f,
        interactive = !closing,
    ) {
        AnimatedContent(
            targetState = showScripts && groups.isNotEmpty(),
            transitionSpec = {
                val enterFrom = if (targetState) 1 else -1
                (fadeIn(motion.effectsTween(160)) + slideInHorizontally(
                    animationSpec = motion.spatialSpring<IntOffset>(),
                    initialOffsetX = { enterFrom * it / 2 },
                )) togetherWith (fadeOut(motion.effectsTween(140)) + slideOutHorizontally(
                    animationSpec = motion.spatialSpring<IntOffset>(),
                    targetOffsetX = { -enterFrom * it / 2 },
                ))
            },
            label = "menu-level",
        ) { scriptsVisible ->
        if (scriptsVisible) {
            Box(
                modifier = Modifier.graphicsLayer {
                    translationX = size.width * levelBackProgress
                    alpha = 1f - levelBackProgress * 0.12f
                },
            ) {
                AnimatedContent(
                    targetState = selectedScript,
                    transitionSpec = {
                        val forward = targetState != null
                        val enterFrom = if (forward) 1 else -1
                        (fadeIn(motion.effectsTween(150)) + slideInHorizontally(
                            animationSpec = motion.spatialSpring<IntOffset>(),
                            initialOffsetX = { enterFrom * it / 2 },
                        )) togetherWith (fadeOut(motion.effectsTween(130)) + slideOutHorizontally(
                            animationSpec = motion.spatialSpring<IntOffset>(),
                            targetOffsetX = { -enterFrom * it / 2 },
                        ))
                    },
                    label = "menu-script-level",
                ) { scriptId ->
                    val scriptCommands = groups[scriptId]
                    ScriptCommandList(
                        title = scriptCommands?.first()?.scriptName
                            ?: stringResource(R.string.menu_script_menu),
                        rows = scriptCommands ?: groups.values.map { it.first() },
                        showNames = scriptId == null,
                        onBack = ::back,
                        onSelect = { cmd ->
                            if (scriptId == null) {
                                selectedScript = cmd.scriptId
                            } else {
                                actions.onInvokeMenuCommand(cmd.commandId)
                                onDismiss()
                            }
                        },
                    )
                }
            }
        } else {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.sm)) {
            val columns = if (maxWidth >= 280.dp * LocalDensity.current.fontScale) 5 else 4
            val pageColumns = if (maxWidth >= 300.dp * LocalDensity.current.fontScale) 2 else 1
            val cellWidth = maxWidth / columns
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = YuukaSpacing.sm),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val accountLabel = stringResource(R.string.common_account_sync)
                    Row(
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp).clip(YuukaShapes.control)
                            .clickable(role = Role.Button, onClickLabel = accountLabel) { open(AppRoute.ProfileSync) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(cellWidth), contentAlignment = Alignment.Center) {
                            AccountAvatarBadge(account = state.activeAccount, size = 36.dp)
                        }
                        Text(
                            text = state.activeAccount.nickname.ifBlank { accountLabel },
                            color = colors.textPrimary,
                            style = YuukaType.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        YuukaIcons.Sliders, stringResource(R.string.menu_customize_toolbar), tint = colors.textPrimary,
                        modifier = Modifier.width(cellWidth).height(48.dp).clip(YuukaShapes.control)
                            .clickable(role = Role.Button) {
                                onDismiss()
                                showCustomizeDialog = true
                            }.padding(vertical = 13.dp),
                    )
                    Icon(
                        YuukaIcons.Settings, stringResource(R.string.common_settings), tint = colors.textPrimary,
                        modifier = Modifier.width(cellWidth).height(48.dp).clip(YuukaShapes.control)
                            .clickable(role = Role.Button) { open(AppRoute.Settings) }.padding(vertical = 13.dp),
                    )
                }
                MenuDivider()
                menu.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { action ->
                            QuickActionTile(action, Modifier.width(cellWidth))
                        }
                    }
                }
                if (groups.isNotEmpty() || showBlocking) {
                    MenuDivider()
                    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = pageColumns) {
                        if (groups.isNotEmpty()) {
                            PageAction(YuukaIcons.Script, stringResource(R.string.menu_script_menu), groups.size, Modifier.weight(1f)) {
                                showScripts = true
                            }
                        }
                        if (showBlocking) {
                            PageAction(YuukaIcons.Shield, stringResource(R.string.menu_blocked), blockedCount, Modifier.weight(1f)) {
                                open(AppRoute.AdBlock)
                            }
                        }
                    }
                }
                MenuDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    MenuFooterAction(
                        icon = YuukaIcons.Power,
                        label = stringResource(R.string.menu_exit_app),
                        tint = colors.danger,
                        onClick = actions.onExitApp,
                        modifier = Modifier.weight(1f),
                    )
                    MenuFooterAction(
                        icon = YuukaIcons.PanelBottomClose,
                        label = stringResource(R.string.menu_collapse),
                        tint = colors.textSecondary,
                        onClick = ::collapse,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
    }
    }

    MenuCustomizeDialog(
        visible = showCustomizeDialog,
        enabledIds = state.settings.menuActionIds,
        onSaveOrder = { nextIds ->
            actions.onUpdateSettings { it.copy(menuActionIds = nextIds) }
        },
        onDismiss = { showCustomizeDialog = false },
    )
}

@Composable
fun MenuCustomizeDialog(
    visible: Boolean,
    enabledIds: List<String>,
    onSaveOrder: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current
    var draftIds by remember(visible, enabledIds) { mutableStateOf(enabledIds) }
    val disabledIds = remember(draftIds) {
        val activeSet = draftIds.toSet()
        MenuActionCatalog.allIds.filterNot { it in activeSet }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.menu_customize_toolbar),
                color = colors.textPrimary,
                style = YuukaType.headline,
                modifier = Modifier.weight(1f),
            )
            ValueChip(
                text = stringResource(R.string.common_reset_default),
                tint = colors.surfaceElevated,
                textColor = colors.textSecondary,
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .clickable { draftIds = MenuActionCatalog.defaultIds },
            )
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        val scroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 380.dp)
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            if (draftIds.isNotEmpty()) {
                DraggableMenuActions(draftIds, scroll) { draftIds = it }
            }

            if (disabledIds.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.card)
                        .background(colors.surfaceSunken),
                ) {
                    disabledIds.forEachIndexed { index, id ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    draftIds = draftIds + id
                                }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = YuukaSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = menuActionIcon(id),
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(YuukaSpacing.md))
                            Text(
                                text = menuActionLabel(id),
                                color = colors.textSecondary,
                                style = YuukaType.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = YuukaIcons.Plus,
                                contentDescription = stringResource(R.string.common_add),
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (index < disabledIds.lastIndex) {
                            HorizontalDivider(
                                color = colors.divider,
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(horizontal = YuukaSpacing.md),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassButton(
                text = stringResource(R.string.common_cancel),
                tone = GlassButtonTone.Tonal,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = stringResource(R.string.common_save),
                onClick = {
                    onSaveOrder(draftIds)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DraggableMenuActions(ids: List<String>, scroll: ScrollState, onChange: (List<String>) -> Unit) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val rowHeight = 52.dp
    val rowPx = with(LocalDensity.current) { rowHeight.roundToPx().toFloat() }
    var from by remember(ids) { mutableIntStateOf(-1) }
    var viewportY by remember { mutableFloatStateOf(0f) }
    fun draggedTop(): Float {
        val top = viewportY.coerceIn(0f, (scroll.viewportSize - rowPx).coerceAtLeast(0f))
        return (top + scroll.value).coerceAtMost(ids.lastIndex * rowPx)
    }
    fun target() = (draggedTop() / rowPx).roundToInt()

    LaunchedEffect(from, rowPx) {
        if (from < 0) return@LaunchedEffect
        scroll.scroll {
            var last = withFrameMillis { it }
            while (from >= 0) {
                val now = withFrameMillis { it }
                val step = rowPx * (now - last).coerceAtMost(50) / 150f
                last = now
                val edge = minOf(rowPx, scroll.viewportSize / 3f)
                val center = viewportY + rowPx / 2
                val remaining = ids.size * rowPx - scroll.viewportSize - scroll.value
                when {
                    center < edge -> scrollBy(-step)
                    center > scroll.viewportSize - edge && remaining > 0 -> scrollBy(minOf(step, remaining))
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().clip(YuukaShapes.card).background(colors.surfaceElevated)) {
        val to = if (from >= 0) target() else -1
        ids.forEachIndexed { index, id ->
            val moving = index == from
            val shift = when {
                index > from && index <= to -> -rowPx
                index < from && index >= to -> rowPx
                else -> 0f
            }
            val offset = if (from >= 0 && !moving) {
                animateFloatAsState(shift, motion.spatialSpring(), label = "menuOrder")
            } else null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .zIndex(if (moving) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (moving) draggedTop() - index * rowPx else offset?.value ?: 0f
                    }
                    .then(if (moving) Modifier.background(colors.surface).background(colors.accentSoft) else Modifier)
                    .reorderActions(index, ids.lastIndex) { onChange(ids.moved(index, it)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.DragHandle,
                    contentDescription = null,
                    tint = if (moving) colors.accent else colors.textMuted,
                    modifier = Modifier
                        .size(48.dp)
                        .pointerInput(ids, rowPx) {
                            if (ids.size == 1) return@pointerInput
                            detectVerticalDragGestures(
                                onDragStart = {
                                    viewportY = index * rowPx - scroll.value
                                    from = index
                                },
                                onDragCancel = { from = -1 },
                                onDragEnd = {
                                    val end = target()
                                    if (index != end) onChange(ids.moved(index, end))
                                    from = -1
                                },
                            ) { change, delta ->
                                change.consume()
                                viewportY += delta
                            }
                        }
                        .padding(14.dp),
                )
                Icon(menuActionIcon(id), null, Modifier.size(18.dp), tint = colors.accent)
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = menuActionLabel(id),
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val label = menuActionLabel(id)
                Icon(
                    imageVector = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.menu_remove_action, label),
                    tint = colors.danger,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onChange(ids - id) }
                        .padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun menuActionLabel(id: String): String = when (id) {
    MenuActionCatalog.NEW_TAB -> stringResource(R.string.menu_label_full_new_tab)
    MenuActionCatalog.INCOGNITO -> stringResource(R.string.menu_label_full_incognito)
    MenuActionCatalog.BOOKMARK_PAGE -> stringResource(R.string.menu_label_full_bookmark)
    MenuActionCatalog.DESKTOP_UA -> stringResource(R.string.menu_label_full_desktop)
    MenuActionCatalog.FIND_IN_PAGE -> stringResource(R.string.menu_label_full_find)
    MenuActionCatalog.RELOAD -> stringResource(R.string.menu_reload_stop)
    MenuActionCatalog.SHARE -> stringResource(R.string.menu_label_full_share)
    MenuActionCatalog.COPY_URL -> stringResource(R.string.menu_label_full_copy_url)
    MenuActionCatalog.HOME_CUSTOMIZE -> stringResource(R.string.menu_home_customize_full)
    MenuActionCatalog.CLEAR_DATA -> stringResource(R.string.menu_label_full_clear_data)
    else -> id
}

private fun menuActionIcon(id: String): ImageVector = when (id) {
    MenuActionCatalog.NEW_TAB -> YuukaIcons.Plus
    MenuActionCatalog.INCOGNITO -> YuukaIcons.Incognito
    MenuActionCatalog.BOOKMARK_PAGE -> YuukaIcons.Bookmark
    MenuActionCatalog.DESKTOP_UA -> YuukaIcons.Desktop
    MenuActionCatalog.FIND_IN_PAGE -> YuukaIcons.Search
    MenuActionCatalog.RELOAD -> YuukaIcons.Refresh
    MenuActionCatalog.SHARE -> YuukaIcons.Share
    MenuActionCatalog.COPY_URL -> YuukaIcons.Copy
    MenuActionCatalog.HOME_CUSTOMIZE -> YuukaIcons.Image
    MenuActionCatalog.CLEAR_DATA -> YuukaIcons.Trash
    else -> YuukaIcons.Settings
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs),
        color = LocalYuukaColors.current.divider,
        thickness = 0.5.dp,
    )
}

@Composable
private fun MenuFooterAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(YuukaShapes.control)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        Text(label, color = tint, style = YuukaType.label)
    }
}

@Composable
private fun QuickActionTile(action: MenuActionSpec, modifier: Modifier) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = modifier
            .clip(YuukaShapes.control)
            .clickable(enabled = action.enabled, role = Role.Button, onClick = action.onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val tint = when {
            !action.enabled -> colors.textMuted
            action.active -> colors.accent
            else -> colors.textPrimary
        }
        Box(contentAlignment = Alignment.Center) {
            Icon(action.icon, null, tint = tint, modifier = Modifier.size(23.dp))
            if (action.badgeCount > 0) {
                Text(
                    text = action.badgeCount.toString(),
                    color = colors.onAccent,
                    style = YuukaType.caption,
                    modifier = Modifier.offset(x = 14.dp, y = (-8).dp)
                        .background(colors.accent, YuukaShapes.pill).padding(horizontal = 5.dp),
                )
            }
        }
        Text(
            text = action.label,
            color = tint,
            style = YuukaType.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PageAction(icon: ImageVector, label: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier.heightIn(min = 48.dp).clip(YuukaShapes.control)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = YuukaSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Icon(icon, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
        Text(label, color = colors.textPrimary, style = YuukaType.label)
        Text(count.toString(), color = colors.textSecondary, style = YuukaType.label, modifier = Modifier.weight(1f))
        Icon(YuukaIcons.ChevronRight, null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ScriptCommandList(
    title: String,
    rows: List<RegisteredMenuCommand>,
    showNames: Boolean,
    onBack: () -> Unit,
    onSelect: (RegisteredMenuCommand) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(Modifier.fillMaxWidth().padding(YuukaSpacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(YuukaShapes.control)
                .clickable(role = Role.Button, onClick = onBack).padding(horizontal = YuukaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Icon(YuukaIcons.Back, stringResource(R.string.common_back), tint = colors.textPrimary)
            Text(title, color = colors.textPrimary, style = YuukaType.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MenuDivider()
        Column(Modifier.verticalScroll(rememberScrollState())) {
            rows.forEach { command ->
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(YuukaShapes.control)
                        .clickable(role = Role.Button) { onSelect(command) }
                        .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showNames) command.scriptName else command.caption,
                        color = colors.textPrimary,
                        style = YuukaType.body,
                        modifier = Modifier.weight(1f),
                    )
                    if (showNames) Icon(YuukaIcons.ChevronRight, null, tint = colors.textMuted)
                }
            }
        }
    }
}
