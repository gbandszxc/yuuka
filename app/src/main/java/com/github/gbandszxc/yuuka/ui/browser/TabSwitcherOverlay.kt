package com.github.gbandszxc.yuuka.ui.browser

import android.os.Looper
import android.os.MessageQueue
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.TabGroup
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredOverlay
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassToastAction
import com.github.gbandszxc.yuuka.ui.components.GlassToastPill
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.TabFaviconBadge
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaBottomSystemInsets
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import com.github.gbandszxc.yuuka.ui.theme.yuukaGlassLayer
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class TabFilterMode {
    Normal,
    Incognito,
}

private enum class CloseScope { Group, Mode, All }

private data class SwitcherToast(
    val message: String,
    val actions: List<GlassToastAction>,
    val nonce: Long,
)

internal fun tabGridColumnCount(isCompactWidth: Boolean, availableWidthDp: Float): Int = when {
    isCompactWidth -> 2
    availableWidthDp >= 760f -> 4
    else -> 3
}

internal fun tabSwitcherInitialScrollIndex(
    tabs: List<BrowserTabState>,
    activeTabId: String?,
    listMode: Boolean,
): Int {
    if (tabs.isEmpty()) return 0
    val ordered = if (listMode) tabs.asReversed() else tabs
    val activeIndex = ordered.indexOfFirst { it.id == activeTabId }
    return when {
        activeIndex >= 0 -> activeIndex
        listMode -> 0
        else -> ordered.lastIndex
    }
}

@Composable
private fun rememberSwitcherPreparation(accountId: String, retain: Boolean, canPrepare: Boolean): Boolean {
    var prepared by remember(accountId) { mutableStateOf(false) }
    val enabled = retain && (prepared || canPrepare)
    LifecycleResumeEffect(enabled, accountId) {
        val queue = Looper.myQueue()
        val idle = MessageQueue.IdleHandler {
            prepared = true
            false
        }
        if (enabled) queue.addIdleHandler(idle)
        onPauseOrDispose {
            queue.removeIdleHandler(idle)
            prepared = false
        }
    }
    return prepared
}

@Composable
fun TabSwitcherOverlay(
    visibility: State<Boolean>,
    progress: Animatable<Float, AnimationVector1D>,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
    expanding: Boolean,
    pageChanging: Boolean,
    onExpand: (String, Rect) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val listMode by state.tabListMode
    val visible by visibility
    val activeTab = state.activeTab
    val prepared = rememberSwitcherPreparation(
        accountId = state.activeAccount.id,
        retain = activeTab != null && state.isRouteInteractive && state.fullscreenVideoView == null,
        canPrepare = !pageChanging && !expanding && activeTab?.isLoading == false,
    )
    val backgroundTabId = if (visible) null else activeTab?.id
    var filterMode by remember(visible, state.activeAccount.id, backgroundTabId) {
        mutableStateOf(
            if (state.activeTab?.isIncognito == true) {
                TabFilterMode.Incognito
            } else {
                TabFilterMode.Normal
            },
        )
    }

    var switcherToast by remember(visible, state.activeAccount.id) { mutableStateOf<SwitcherToast?>(null) }
    var toastNonce by remember { mutableLongStateOf(0L) }
    LaunchedEffect(switcherToast?.nonce) {
        if (switcherToast != null) {
            delay(4500L)
            switcherToast = null
        }
    }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val tabs = if (visible || prepared) state.tabs else emptyList()
    val normalTabs = remember(tabs) {
        tabs.filterNot { it.isIncognito }
    }
    val incognitoTabs = remember(tabs) {
        tabs.filter { it.isIncognito }
    }
    val incognito = filterMode == TabFilterMode.Incognito
    val modeTabs = if (incognito) incognitoTabs else normalTabs
    val groups = remember(modeTabs) {
        modeTabs.groupBy { it.group }
    }
    val ungrouped = TabGroup(incognito)
    var selected by remember(visible, state.activeAccount.id, backgroundTabId, filterMode) {
        mutableStateOf(state.activeTab?.group)
    }
    val group = selected?.takeIf { it in groups }
        ?: state.activeTab?.group?.takeIf { it in groups }
        ?: modeTabs.firstOrNull()?.group ?: ungrouped
    val groupTabs = groups[group].orEmpty()
    val listTabs = remember(groupTabs) { groupTabs.asReversed() }

    var dialog by remember(visible, state.activeAccount.id, filterMode) { mutableStateOf<GroupDialog?>(null) }
    var pulsingGroup by remember(visible, state.activeAccount.id) { mutableStateOf<TabGroup?>(null) }
    LaunchedEffect(pulsingGroup) {
        if (pulsingGroup != null) {
            delay(460L)
            pulsingGroup = null
        }
    }

    dialog?.let { request ->
        TabGroupDialog(
            request = request,
            current = group,
            groups = groups.keys,
            onDismiss = { dialog = null },
            onConfirm = { target ->
                dialog = null
                when (request) {
                    GroupDialog.Create -> {
                        actions.onCreateTabInGroup(target)
                        onDismiss()
                    }
                    is GroupDialog.Edit -> {
                        actions.onRenameGroup(request.target, target.name)
                        if (group == request.target) selected = target
                        if (target.name.isNotEmpty()) pulsingGroup = target
                    }
                    is GroupDialog.Move -> {
                        actions.onMoveTab(request.tabId, target)
                        selected = target
                    }
                }
            },
        )
    }
    var chooseClose by remember(visible, state.activeAccount.id, group) { mutableStateOf(false) }
    var closeScope by remember(visible, state.activeAccount.id, group) { mutableStateOf<CloseScope?>(null) }
    val allTitle = if (incognito) R.string.tabs_close_all_incognito_desc else R.string.tabs_close_all_normal
    if (chooseClose && closeScope == null) {
        GlassDialog(true, { chooseClose = false }) {
            SettingActionRow(
                YuukaIcons.Folder, stringResource(R.string.tabs_close_group), { closeScope = CloseScope.Group },
                valueBadge = groupTabs.size.toString(),
            )
            SettingActionRow(
                if (incognito) YuukaIcons.Incognito else YuukaIcons.Globe,
                stringResource(allTitle), { closeScope = CloseScope.Mode },
                valueBadge = modeTabs.size.toString(), iconTint = colors.danger,
            )
            if (normalTabs.isNotEmpty() && incognitoTabs.isNotEmpty()) {
                SettingActionRow(
                    YuukaIcons.Trash, stringResource(R.string.tabs_close_both), { closeScope = CloseScope.All },
                    valueBadge = state.tabs.size.toString(), iconTint = colors.danger,
                )
            }
        }
    }

    val autoGroupPrefix = stringResource(R.string.tabs_auto_group_prefix)
    val defaultGroupLabel = stringResource(R.string.tabs_default_group)
    val ungroupedLabel = stringResource(R.string.tabs_ungrouped)
    val renameLabel = stringResource(R.string.tabs_toast_rename)
    val viewLabel = stringResource(R.string.tabs_toast_view)
    val undoLabel = stringResource(R.string.common_undo)

    val layoutDirection = LocalLayoutDirection.current
    val containerSize = LocalWindowInfo.current.containerSize
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val availableWidth = with(density) {
        (containerSize.width - safeInsets.getLeft(this, layoutDirection) - safeInsets.getRight(this, layoutDirection))
            .coerceAtLeast(0)
            .toDp()
    }
    val availableHeight = with(density) {
        (containerSize.height - safeInsets.getTop(this) - safeInsets.getBottom(this))
            .coerceAtLeast(0)
            .toDp()
    }
    val panelMaxWidth = if (state.isCompactWidth) 620.dp else 760.dp
    val gridColumns = tabGridColumnCount(state.isCompactWidth, availableWidth.value)
    val panelHeight = (availableHeight * 0.62f + 52.dp).coerceAtLeast(320.dp).coerceAtMost(availableHeight)

    val gridState = remember(state.activeAccount.id, group, groupTabs.isEmpty()) {
        LazyGridState(tabSwitcherInitialScrollIndex(groupTabs, state.activeTab?.id, listMode = false))
    }
    val listState = remember(state.activeAccount.id, group, groupTabs.isEmpty()) {
        LazyListState(tabSwitcherInitialScrollIndex(groupTabs, state.activeTab?.id, listMode = true))
    }
    val groupBarScrollState = rememberLazyListState()
    val collapsed by remember(visibility, progress) {
        derivedStateOf { !visibility.value && progress.value <= 0.001f }
    }
    LaunchedEffect(collapsed, gridState, listState, activeTab?.id) {
        if (!collapsed || groupTabs.isEmpty()) return@LaunchedEffect
        val activeId = activeTab?.id
        val gridIndex = tabSwitcherInitialScrollIndex(groupTabs, activeId, listMode = false)
        val listIndex = tabSwitcherInitialScrollIndex(groupTabs, activeId, listMode = true)
        if (gridState.layoutInfo.visibleItemsInfo.none { it.index == gridIndex }) gridState.scrollToItem(gridIndex)
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == listIndex }) listState.scrollToItem(listIndex)
    }

    var sheetRootOrigin by remember { mutableStateOf(Offset.Zero) }
    var listContainerOrigin by remember { mutableStateOf(Offset.Zero) }
    var listViewportSize by remember { mutableStateOf(IntSize.Zero) }
    var groupBarBounds by remember { mutableStateOf(Rect.Zero) }
    val groupChipBounds = remember(filterMode, state.activeAccount.id) { mutableStateMapOf<TabGroup, Rect>() }
    val newGroupBounds = remember { mutableStateMapOf<String, Rect>() }

    var draggedTabId by remember(group, filterMode) { mutableStateOf<String?>(null) }
    var draggedTabSnapshot by remember(group, filterMode) { mutableStateOf<BrowserTabState?>(null) }
    val dragPointerState = remember { mutableStateOf(Offset.Zero) }
    var dragCardSize by remember { mutableStateOf(IntSize.Zero) }
    var previewOrderIds by remember(group, filterMode) { mutableStateOf<List<String>?>(null) }
    var dragIntent by remember(group, filterMode) { mutableStateOf<TabDragIntent>(TabDragIntent.None) }
    var mergePendingTargetId by remember(group, filterMode) { mutableStateOf<String?>(null) }
    var mergeArmedTargetId by remember(group, filterMode) { mutableStateOf<String?>(null) }
    var reorderPendingTargetIndex by remember(group, filterMode) { mutableStateOf<Int?>(null) }
    var settlingGhost by remember(visible, state.activeAccount.id) { mutableStateOf<SettlingGhost?>(null) }
    var hiddenSettlingTabId by remember(visible, state.activeAccount.id) { mutableStateOf<String?>(null) }

    val previewTabs = remember(groupTabs, previewOrderIds) {
        val order = previewOrderIds ?: return@remember null
        val remaining = groupTabs.associateByTo(linkedMapOf()) { it.id }
        buildList<BrowserTabState>(groupTabs.size) {
            for (id in order) remaining.remove(id)?.let { add(it) }
            addAll(remaining.values)
        }
    }
    val gridItems = if (previewTabs != null && !listMode) previewTabs else groupTabs
    val listItems = if (previewTabs != null && listMode) previewTabs else listTabs
    val latestGridItems by rememberUpdatedState(gridItems)
    val latestListItems by rememberUpdatedState(listItems)
    val latestGroupTabs by rememberUpdatedState(groupTabs)
    val latestGroup by rememberUpdatedState(group)
    val latestGroups by rememberUpdatedState(groups)
    val latestMotion by rememberUpdatedState(motion)
    val latestActions by rememberUpdatedState(actions)
    val latestThumbnailProvider by rememberUpdatedState(state.thumbnailProvider)
    val latestActiveId by rememberUpdatedState(activeTab?.id)
    val latestExpand by rememberUpdatedState(onExpand)
    val latestListMode by rememberUpdatedState(listMode)
    val thumbnailVersion = state.thumbnailVersion
    val scope = rememberCoroutineScope()
    var activeBatchClose by remember(state.activeAccount.id) { mutableStateOf<BatchCloseState?>(null) }
    var batchCloseJob by remember(state.activeAccount.id) { mutableStateOf<Job?>(null) }
    val singleClosings = remember(state.activeAccount.id) { mutableStateMapOf<String, SingleCloseState>() }
    val singleCloseJobs = remember(state.activeAccount.id) { HashMap<String, Job>() }
    val revealProgress = remember(state.activeAccount.id) { Animatable(1f) }
    var revealJob by remember(state.activeAccount.id) { mutableStateOf<Job?>(null) }
    var heightAnimationReady by remember { mutableStateOf(false) }

    fun flushPendingCloses() {
        val pending = LinkedHashSet<String>()
        activeBatchClose?.let { pending.addAll(it.targetIds) }
        pending.addAll(singleClosings.keys)
        batchCloseJob?.cancel()
        batchCloseJob = null
        activeBatchClose = null
        singleCloseJobs.values.forEach { it.cancel() }
        singleCloseJobs.clear()
        singleClosings.clear()
        if (pending.isNotEmpty()) {
            latestActions.onCloseTabs(pending)
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            withFrameNanos { }
            heightAnimationReady = true
        } else {
            heightAnimationReady = false
            flushPendingCloses()
            revealJob?.cancel()
            revealJob = null
            revealProgress.snapTo(1f)
        }
    }

    DisposableEffect(state.activeAccount.id) {
        onDispose { flushPendingCloses() }
    }

    fun startBatchClose(targets: Set<String>) {
        if (targets.isEmpty() || activeBatchClose != null) return
        val allTargets = LinkedHashSet(targets)
        allTargets.addAll(singleClosings.keys)
        singleCloseJobs.values.forEach { it.cancel() }
        singleCloseJobs.clear()
        singleClosings.clear()
        switcherToast = null
        settlingGhost = null
        hiddenSettlingTabId = null
        if (!latestMotion.systemAnimationsEnabled || latestGroupTabs.isEmpty()) {
            latestActions.onCloseTabs(allTargets)
            return
        }
        val inList = latestListMode
        val visiblePairs = if (inList) {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                (info.key as? String)?.let { it to info.index }
            }
        } else {
            gridState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                (info.key as? String)?.let { it to info.index }
            }
        }
        val visibleOrder = orderedVisibleClosingIds(visiblePairs, allTargets, inList, latestGroupTabs)
        val durationMs = batchCloseDurationMs(visibleOrder.size.coerceAtLeast(1), latestMotion)
        if (durationMs <= 0) {
            latestActions.onCloseTabs(allTargets)
            return
        }
        val batch = BatchCloseState(allTargets, visibleOrder, inList)
        activeBatchClose = batch
        batchCloseJob = scope.launch {
            batch.progress.animateTo(1f, tween(durationMillis = durationMs, easing = LinearEasing))
            revealJob?.cancel()
            if (latestMotion.systemAnimationsEnabled) revealProgress.snapTo(0f)
            latestActions.onCloseTabs(allTargets)
            activeBatchClose = null
            batchCloseJob = null
            if (latestMotion.systemAnimationsEnabled) {
                revealJob = scope.launch {
                    revealProgress.animateTo(1f, latestMotion.effectsTween(200))
                }
            }
        }
    }

    fun startSingleClose(
        tabId: String,
        initialSwipeOffsetPx: Float = 0f,
        itemWidthPx: Float = 0f,
    ) {
        if (activeBatchClose != null || tabId in singleClosings) return
        if (!latestMotion.systemAnimationsEnabled) {
            latestActions.onCloseTab(tabId)
            return
        }
        val remainingInGroup = latestGroupTabs.count { it.id != tabId && it.id !in singleClosings }
        val isLastInGroup = remainingInGroup == 0
        val inList = latestListMode
        val fromSwipe = abs(initialSwipeOffsetPx) > 0.5f
        if (!inList && !isLastInGroup && !fromSwipe) {
            latestActions.onCloseTab(tabId)
            return
        }
        val collapseHeight = inList && !isLastInGroup
        val width = itemWidthPx.takeIf { it > 0f } ?: listViewportSize.width.toFloat().coerceAtLeast(1f)
        val swipeDir = if (fromSwipe) (if (initialSwipeOffsetPx < 0f) -1f else 1f) else 1f
        val remainingFraction = if (fromSwipe) (1f - abs(initialSwipeOffsetPx) / width).coerceIn(0.25f, 1f) else 1f
        val durationMs = singleCloseDurationMs(inList, fromSwipe, remainingFraction, latestMotion)
        if (durationMs <= 0) {
            latestActions.onCloseTab(tabId)
            return
        }
        val entry = SingleCloseState(tabId, inList, collapseHeight, initialSwipeOffsetPx, swipeDir, width)
        singleClosings[tabId] = entry
        singleCloseJobs[tabId] = scope.launch {
            val easing = if (collapseHeight) LinearEasing else latestMotion.ExpoOut
            entry.progress.animateTo(1f, tween(durationMillis = durationMs, easing = easing))
            val willEmptyGroup = latestGroupTabs.all { it.id == tabId }
            if (willEmptyGroup && latestMotion.systemAnimationsEnabled) {
                revealJob?.cancel()
                revealProgress.snapTo(0f)
            }
            latestActions.onCloseTab(tabId)
            singleClosings.remove(tabId)
            singleCloseJobs.remove(tabId)
            if (willEmptyGroup && latestMotion.systemAnimationsEnabled) {
                revealJob = scope.launch {
                    revealProgress.animateTo(1f, latestMotion.effectsTween(200))
                }
            }
        }
    }

    closeScope?.let { targetScope ->
        val targets = when (targetScope) {
            CloseScope.Group -> groupTabs
            CloseScope.Mode -> modeTabs
            CloseScope.All -> state.tabs
        }
        val title = when {
            targetScope == CloseScope.All -> stringResource(R.string.tabs_close_both_title)
            targetScope == CloseScope.Group -> stringResource(
                R.string.tabs_close_group_title,
                group.name.ifEmpty {
                    stringResource(if (groups.size > 1) R.string.tabs_default_group else R.string.tabs_ungrouped)
                },
            )
            incognito -> stringResource(R.string.tabs_close_all_incognito_title)
            else -> stringResource(R.string.tabs_close_normal_title)
        }
        DeleteConfirmDialog(
            title = title,
            name = if (targetScope == CloseScope.All) {
                stringResource(R.string.tabs_close_both_body, normalTabs.size, incognitoTabs.size)
            } else pluralStringResource(
                if (incognito) R.plurals.tabs_close_all_incognito_body else R.plurals.tabs_close_body,
                targets.size, targets.size,
            ),
            onDismiss = {
                chooseClose = false
                closeScope = null
            },
            onConfirm = {
                chooseClose = false
                closeScope = null
                startBatchClose(targets.mapTo(mutableSetOf()) { it.id })
            },
            confirmLabel = stringResource(R.string.tabs_close_all),
        )
    }

    fun currentSlotRects(): Map<String, Rect> {
        val map = HashMap<String, Rect>()
        val origin = listContainerOrigin
        if (listMode) {
            val layout = listState.layoutInfo
            val viewportHeight = layout.viewportSize.height
            val width = layout.viewportSize.width.toFloat()
            val left = origin.x + (listViewportSize.width - width) / 2f
            for (item in layout.visibleItemsInfo) {
                val id = item.key as? String ?: continue
                val top = origin.y + listItemTopInContainer(
                    itemOffset = item.offset,
                    itemSize = item.size,
                    viewportHeight = viewportHeight,
                    reverseLayout = true,
                )
                map[id] = Rect(left, top, left + width, top + item.size.toFloat())
            }
        } else {
            val layout = gridState.layoutInfo
            val beforePadding = layout.beforeContentPadding.toFloat()
            for (item in layout.visibleItemsInfo) {
                val id = item.key as? String ?: continue
                val left = origin.x + item.offset.x.toFloat()
                val top = origin.y + item.offset.y.toFloat() + beforePadding
                map[id] = Rect(left, top, left + item.size.width.toFloat(), top + item.size.height.toFloat())
            }
        }
        return map
    }

    val slotRects by remember(gridState, listState, state.tabListMode) {
        derivedStateOf { currentSlotRects() }
    }

    fun currentGroupTargets(): List<TabGroupDropTarget> = buildList {
        groupChipBounds.forEach { (targetGroup, rect) ->
            add(TabGroupDropTarget(targetGroup, rect))
        }
        newGroupBounds.values.forEach { rect ->
            add(TabGroupDropTarget(null, rect))
        }
    }

    val groupTargets by remember(groupChipBounds) { derivedStateOf { currentGroupTargets() } }

    LaunchedEffect(mergePendingTargetId, draggedTabId, motion.systemAnimationsEnabled) {
        val pendingId = mergePendingTargetId ?: return@LaunchedEffect
        if (draggedTabId == null) return@LaunchedEffect
        delay(mergeDwellDurationMs(motion))
        if (mergePendingTargetId == pendingId && draggedTabId != null) {
            mergeArmedTargetId = pendingId
            mergePendingTargetId = null
            dragIntent = TabDragIntent.MergeArmed(pendingId)
            view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
        }
    }

    LaunchedEffect(reorderPendingTargetIndex, draggedTabId, motion.systemAnimationsEnabled) {
        val pendingIndex = reorderPendingTargetIndex ?: return@LaunchedEffect
        val activeId = draggedTabId ?: return@LaunchedEffect
        delay(reorderDwellDurationMs(motion))
        if (reorderPendingTargetIndex == pendingIndex && draggedTabId == activeId) {
            val order = previewOrderIds
            val currentIdx = order?.indexOf(activeId) ?: -1
            if (order != null && currentIdx >= 0 && pendingIndex in order.indices && pendingIndex != currentIdx) {
                previewOrderIds = order.moved(currentIdx, pendingIndex)
                dragIntent = TabDragIntent.Reorder(pendingIndex)
                view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
            }
            reorderPendingTargetIndex = null
        }
    }

    LaunchedEffect(draggedTabId != null, group) {
        if (draggedTabId == null) return@LaunchedEffect
        var topEdgeEnteredNanos = 0L
        var lastFrameNanos = 0L
        val vertEdgeBandPx = with(density) { 40.dp.toPx() }
        val vertMaxStepPx = with(density) { 14.dp.toPx() }
        val horizEdgeBandPx = with(density) { 36.dp.toPx() }
        val horizMaxStepPx = with(density) { 12.dp.toPx() }
        val barSlackPx = with(density) { 16.dp.toPx() }
        while (isActive && draggedTabId != null) {
            val frameNanos = withFrameNanos { it }
            val dtScale = if (lastFrameNanos == 0L) 1f else ((frameNanos - lastFrameNanos) / 16_666_667f).coerceIn(0.5f, 2.5f)
            lastFrameNanos = frameNanos
            val pointer = dragPointerState.value
            val bar = groupBarBounds
            val inBar = bar != Rect.Zero && pointer.y <= bar.bottom + barSlackPx
            if (inBar) {
                topEdgeEnteredNanos = 0L
                val hStep = computeHorizontalEdgeScrollPx(
                    pointerX = pointer.x,
                    barLeft = bar.left,
                    barRight = bar.right,
                    edgeBandPx = horizEdgeBandPx,
                    maxStepPx = horizMaxStepPx,
                ) * dtScale
                if (hStep != 0f) groupBarScrollState.scrollBy(hStep)
            } else if (listViewportSize.height > 0) {
                val vpTop = listContainerOrigin.y
                val vpBottom = vpTop + listViewportSize.height
                val rawVStep = computeVerticalEdgeScrollPx(
                    pointerY = pointer.y,
                    viewportTop = vpTop,
                    viewportBottom = vpBottom,
                    edgeBandPx = vertEdgeBandPx,
                    maxStepPx = vertMaxStepPx,
                    inGroupBar = false,
                )
                if (rawVStep < 0f) {
                    if (topEdgeEnteredNanos == 0L) topEdgeEnteredNanos = frameNanos
                    if (frameNanos - topEdgeEnteredNanos >= 120_000_000L) {
                        val delta = rawVStep * dtScale
                        if (listMode) listState.scrollBy(-delta) else gridState.scrollBy(delta)
                    }
                } else {
                    topEdgeEnteredNanos = 0L
                    if (rawVStep > 0f) {
                        val delta = rawVStep * dtScale
                        if (listMode) listState.scrollBy(-delta) else gridState.scrollBy(delta)
                    }
                }
            }
        }
    }

    val origin = if (state.isCompactWidth) {
        TransformOrigin(0.70f, 1.0f)
    } else {
        TransformOrigin(0.5f, 1.0f)
    }

    val inGroupBarHover = dragIntent is TabDragIntent.DropToGroup || dragIntent is TabDragIntent.DropToNewGroup
    val closeButtonHitPx = with(density) { 44.dp.toPx() }
    val magneticMarginPx = with(density) { 18.dp.toPx() }
    val isDragging = draggedTabId != null
    val hoveredGroup = (dragIntent as? TabDragIntent.DropToGroup)?.group
    val hoveredNewGroup = dragIntent is TabDragIntent.DropToNewGroup

    Box(modifier = Modifier.fillMaxSize()) {
        GlassAnchoredOverlay(
            visible = visible,
            modifier = Modifier.graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = if (expanding) ((progress.value - 0.18f) / 0.82f).coerceIn(0f, 1f) else 1f
            },
            prepareContent = prepared,
            onDismiss = onDismiss,
            origin = origin,
            alignment = Alignment.BottomCenter,
            slideOffsetRatioY = if (expanding) 0f else 0.14f,
            collapsedScale = if (expanding) 1f else if (state.isCompactWidth) 0.62f else 0.68f,
            slideOffsetRatioX = if (!expanding && state.isCompactWidth) 0.03f else 0f,
            progress = progress,
        ) {
            Box(
                modifier = Modifier
                    .yuukaBottomSystemInsets()
                    .widthIn(max = panelMaxWidth)
                    .fillMaxWidth()
                    .heightIn(max = panelHeight)
                    .onGloballyPositioned { sheetRootOrigin = it.positionInWindow() }
                    .pointerInput(visible, group) {
                        if (!visible) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startedInList = listMode
                            val initialSlots = slotRects
                            val downWindow = sheetRootOrigin + down.position
                            val hitEntry = initialSlots.entries.firstOrNull { (_, rect) ->
                                val inCloseCorner = downWindow.x >= rect.right - closeButtonHitPx &&
                                    downWindow.y <= rect.top + closeButtonHitPx
                                rect.contains(downWindow) && !inCloseCorner
                            } ?: return@awaitEachGesture
                            if (activeBatchClose != null || hitEntry.key in singleClosings) return@awaitEachGesture
                            val startTabId = hitEntry.key
                            val startRect = hitEntry.value
                            val startTab = latestGroupTabs.firstOrNull { it.id == startTabId } ?: return@awaitEachGesture
                            val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture

                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            var moved = false
                            var lastHoverTargetKey: String? = null
                            val pressWindow = sheetRootOrigin + press.position

                            fun resetDrag() {
                                draggedTabId = null
                                draggedTabSnapshot = null
                                previewOrderIds = null
                                dragIntent = TabDragIntent.None
                                mergePendingTargetId = null
                                mergeArmedTargetId = null
                                reorderPendingTargetIndex = null
                            }

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == press.id } ?: break
                                    if (event.changes.size > 1 || startedInList != listMode) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    val pointerWindow = sheetRootOrigin + change.position

                                    if (!change.pressed) {
                                        if (!moved) {
                                            dialog = GroupDialog.Move(startTabId)
                                        } else {
                                            val finalIntent = dragIntent
                                            val currentGroupNow = latestGroup
                                            val currentOrder = previewOrderIds
                                            val startGhostCenter = dragPointerState.value - sheetRootOrigin
                                            val startPillProgress = if (finalIntent is TabDragIntent.DropToGroup || finalIntent is TabDragIntent.DropToNewGroup) 1f else 0f
                                            val startScale = when {
                                                finalIntent is TabDragIntent.DropToGroup || finalIntent is TabDragIntent.DropToNewGroup -> 1f
                                                finalIntent is TabDragIntent.MergeArmed -> 0.94f
                                                listMode -> 1.02f
                                                else -> 1.06f
                                            }
                                            val startRotation = if (finalIntent is TabDragIntent.MergeArmed && startPillProgress < 0.5f) -4f else 0f
                                            val thumb = if (!listMode) latestThumbnailProvider(startTabId) else null

                                            when (finalIntent) {
                                                is TabDragIntent.MergeArmed -> {
                                                    val targetTab = latestGroupTabs.firstOrNull { it.id == finalIntent.targetTabId }
                                                    if (targetTab != null) {
                                                        val existingNames = latestGroups.keys.mapNotNull { it.name.ifBlank { null } }.toSet()
                                                        val name = suggestAutoTabGroupName(
                                                            tabs = listOf(targetTab, startTab),
                                                            existingNames = existingNames,
                                                            defaultPrefix = autoGroupPrefix,
                                                            reservedLabels = setOf(defaultGroupLabel, ungroupedLabel),
                                                        )
                                                        val targetGroup = TabGroup(currentGroupNow.isIncognito, name)
                                                        val snapshot = latestActions.onGroupTabs(listOf(targetTab.id, startTabId), targetGroup)
                                                        if (snapshot != null) {
                                                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                                            val targetRect = slotRects[targetTab.id]
                                                            val targetCenter = if (targetRect != null) {
                                                                targetRect.center - sheetRootOrigin
                                                            } else {
                                                                Offset(startGhostCenter.x, 48f)
                                                            }
                                                            settlingGhost = SettlingGhost(
                                                                tab = startTab,
                                                                thumbnail = thumb,
                                                                listMode = listMode,
                                                                startCenter = startGhostCenter,
                                                                targetCenter = targetCenter,
                                                                cardSize = dragCardSize,
                                                                startPillProgress = startPillProgress,
                                                                startScale = startScale,
                                                                startRotation = startRotation,
                                                                fadeIntoTarget = true,
                                                            )
                                                            pulsingGroup = targetGroup
                                                            switcherToast = SwitcherToast(
                                                                message = context.getString(R.string.tabs_group_created_toast, name),
                                                                actions = listOf(
                                                                    GlassToastAction(
                                                                        label = renameLabel,
                                                                        onClick = {
                                                                            switcherToast = null
                                                                            dialog = GroupDialog.Edit(targetGroup)
                                                                        },
                                                                        emphasized = true,
                                                                    ),
                                                                    GlassToastAction(
                                                                        label = undoLabel,
                                                                        onClick = {
                                                                            switcherToast = null
                                                                            latestActions.onRestoreTabLayout(snapshot)
                                                                            selected = currentGroupNow
                                                                        },
                                                                        emphasized = false,
                                                                    ),
                                                                ),
                                                                nonce = ++toastNonce,
                                                            )
                                                        }
                                                    }
                                                }
                                                TabDragIntent.DropToNewGroup -> {
                                                    val existingNames = latestGroups.keys.mapNotNull { it.name.ifBlank { null } }.toSet()
                                                    val name = suggestAutoTabGroupName(
                                                        tabs = listOf(startTab),
                                                        existingNames = existingNames,
                                                        defaultPrefix = autoGroupPrefix,
                                                        reservedLabels = setOf(defaultGroupLabel, ungroupedLabel),
                                                    )
                                                    val targetGroup = TabGroup(currentGroupNow.isIncognito, name)
                                                    val snapshot = latestActions.onGroupTabs(listOf(startTabId), targetGroup)
                                                    if (snapshot != null) {
                                                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                                        val targetRect = newGroupBounds["pill"] ?: newGroupBounds["button"] ?: groupBarBounds
                                                        val targetCenter = if (targetRect != Rect.Zero) {
                                                            targetRect.center - sheetRootOrigin
                                                        } else {
                                                            Offset(startGhostCenter.x, 48f)
                                                        }
                                                        settlingGhost = SettlingGhost(
                                                            tab = startTab,
                                                            thumbnail = thumb,
                                                            listMode = listMode,
                                                            startCenter = startGhostCenter,
                                                            targetCenter = targetCenter,
                                                            cardSize = dragCardSize,
                                                            startPillProgress = startPillProgress,
                                                            startScale = startScale,
                                                            startRotation = startRotation,
                                                            fadeIntoTarget = true,
                                                        )
                                                        pulsingGroup = targetGroup
                                                        switcherToast = SwitcherToast(
                                                            message = context.getString(R.string.tabs_group_created_toast, name),
                                                            actions = listOf(
                                                                GlassToastAction(
                                                                    label = renameLabel,
                                                                    onClick = {
                                                                        switcherToast = null
                                                                        dialog = GroupDialog.Edit(targetGroup)
                                                                    },
                                                                    emphasized = true,
                                                                ),
                                                                GlassToastAction(
                                                                    label = undoLabel,
                                                                    onClick = {
                                                                        switcherToast = null
                                                                        latestActions.onRestoreTabLayout(snapshot)
                                                                        selected = currentGroupNow
                                                                    },
                                                                    emphasized = false,
                                                                ),
                                                            ),
                                                            nonce = ++toastNonce,
                                                        )
                                                    }
                                                }
                                                is TabDragIntent.DropToGroup -> {
                                                    val targetGroup = finalIntent.group
                                                    val snapshot = latestActions.onMoveTabWithUndo(startTabId, targetGroup)
                                                    if (snapshot != null) {
                                                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                                        val targetRect = groupChipBounds[targetGroup] ?: groupBarBounds
                                                        val targetCenter = if (targetRect != Rect.Zero) {
                                                            targetRect.center - sheetRootOrigin
                                                        } else {
                                                            Offset(startGhostCenter.x, 48f)
                                                        }
                                                        settlingGhost = SettlingGhost(
                                                            tab = startTab,
                                                            thumbnail = thumb,
                                                            listMode = listMode,
                                                            startCenter = startGhostCenter,
                                                            targetCenter = targetCenter,
                                                            cardSize = dragCardSize,
                                                            startPillProgress = startPillProgress,
                                                            startScale = startScale,
                                                            startRotation = startRotation,
                                                            fadeIntoTarget = true,
                                                        )
                                                        pulsingGroup = targetGroup
                                                        val displayName = targetGroup.name.ifEmpty { defaultGroupLabel }
                                                        switcherToast = SwitcherToast(
                                                            message = context.getString(R.string.tabs_tab_moved_toast, displayName),
                                                            actions = listOf(
                                                                GlassToastAction(
                                                                    label = viewLabel,
                                                                    onClick = {
                                                                        switcherToast = null
                                                                        selected = targetGroup
                                                                    },
                                                                    emphasized = true,
                                                                ),
                                                                GlassToastAction(
                                                                    label = undoLabel,
                                                                    onClick = {
                                                                        switcherToast = null
                                                                        latestActions.onRestoreTabLayout(snapshot)
                                                                        selected = currentGroupNow
                                                                    },
                                                                    emphasized = false,
                                                                ),
                                                            ),
                                                            nonce = ++toastNonce,
                                                        )
                                                    }
                                                }
                                                else -> {
                                                    val originalIds = (if (listMode) latestGroupTabs.asReversed() else latestGroupTabs).map { it.id }
                                                    val slotsNow = slotRects
                                                    val targetSlotId = when (finalIntent) {
                                                        is TabDragIntent.ReorderPending -> currentOrder?.getOrNull(finalIntent.targetIndex) ?: startTabId
                                                        is TabDragIntent.MergePending -> finalIntent.targetTabId
                                                        else -> startTabId
                                                    }
                                                    val finalOrder = when {
                                                        currentOrder == null -> null
                                                        finalIntent is TabDragIntent.ReorderPending -> {
                                                            val currentIdx = currentOrder.indexOf(startTabId)
                                                            if (currentIdx >= 0 && finalIntent.targetIndex in currentOrder.indices && finalIntent.targetIndex != currentIdx) {
                                                                currentOrder.moved(currentIdx, finalIntent.targetIndex)
                                                            } else {
                                                                currentOrder
                                                            }
                                                        }
                                                        finalIntent is TabDragIntent.MergePending -> {
                                                            val currentIdx = currentOrder.indexOf(startTabId)
                                                            val targetIdx = currentOrder.indexOf(finalIntent.targetTabId)
                                                            if (currentIdx >= 0 && targetIdx >= 0 && targetIdx != currentIdx) {
                                                                currentOrder.moved(currentIdx, targetIdx)
                                                            } else {
                                                                currentOrder
                                                            }
                                                        }
                                                        else -> currentOrder
                                                    }
                                                    if (finalOrder != null && finalOrder != originalIds) {
                                                        val creationOrder = if (listMode) finalOrder.asReversed() else finalOrder
                                                        latestActions.onReorderGroupTabs(currentGroupNow, creationOrder)
                                                    }
                                                    view.performHapticFeedback(HapticFeedbackConstants.GESTURE_END)
                                                    val landedRect = slotsNow[targetSlotId] ?: slotsNow[startTabId]
                                                    if (landedRect != null) {
                                                        hiddenSettlingTabId = startTabId
                                                        settlingGhost = SettlingGhost(
                                                            tab = startTab,
                                                            thumbnail = thumb,
                                                            listMode = listMode,
                                                            startCenter = startGhostCenter,
                                                            targetCenter = landedRect.center - sheetRootOrigin,
                                                            cardSize = dragCardSize,
                                                            startPillProgress = startPillProgress,
                                                            startScale = startScale,
                                                            startRotation = startRotation,
                                                            fadeIntoTarget = false,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        break
                                    }

                                    if (!moved) {
                                        if ((pointerWindow - pressWindow).getDistance() < viewConfiguration.touchSlop) {
                                            continue
                                        }
                                        moved = true
                                        switcherToast = null
                                        hiddenSettlingTabId = null
                                        settlingGhost = null
                                        draggedTabId = startTabId
                                        draggedTabSnapshot = startTab
                                        dragCardSize = IntSize(startRect.width.toInt(), startRect.height.toInt())
                                        previewOrderIds = (if (listMode) latestGroupTabs.asReversed() else latestGroupTabs).map { it.id }
                                    }

                                    dragPointerState.value = pointerWindow
                                    val bar = groupBarBounds
                                    val barBottom = if (bar == Rect.Zero) Float.NEGATIVE_INFINITY else bar.bottom + magneticMarginPx * 0.5f
                                    val nextIntent = resolveTabDragIntent(
                                        pointer = pointerWindow,
                                        draggedTabId = startTabId,
                                        visualTabs = if (listMode) latestListItems else latestGridItems,
                                        slotRects = slotRects,
                                        groupTargets = groupTargets,
                                        groupBarBandBottom = barBottom,
                                        currentGroup = latestGroup,
                                        allowStackMerge = !listMode && latestGroup.name.isEmpty(),
                                        armedMergeTargetId = mergeArmedTargetId,
                                        magneticMarginPx = magneticMarginPx,
                                        allowListRowFallback = listMode,
                                    )

                                    when (nextIntent) {
                                        is TabDragIntent.DropToGroup -> {
                                            mergePendingTargetId = null
                                            mergeArmedTargetId = null
                                            reorderPendingTargetIndex = null
                                            val key = "g:${nextIntent.group.name}"
                                            if (key != lastHoverTargetKey) {
                                                lastHoverTargetKey = key
                                                view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
                                            }
                                            dragIntent = nextIntent
                                        }
                                        TabDragIntent.DropToNewGroup -> {
                                            mergePendingTargetId = null
                                            mergeArmedTargetId = null
                                            reorderPendingTargetIndex = null
                                            if (lastHoverTargetKey != "new") {
                                                lastHoverTargetKey = "new"
                                                view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
                                            }
                                            dragIntent = nextIntent
                                        }
                                        is TabDragIntent.MergeArmed -> {
                                            lastHoverTargetKey = null
                                            mergePendingTargetId = null
                                            reorderPendingTargetIndex = null
                                            dragIntent = nextIntent
                                        }
                                        is TabDragIntent.MergePending -> {
                                            lastHoverTargetKey = null
                                            reorderPendingTargetIndex = null
                                            if (mergeArmedTargetId != nextIntent.targetTabId) {
                                                mergeArmedTargetId = null
                                                mergePendingTargetId = nextIntent.targetTabId
                                                dragIntent = nextIntent
                                            } else {
                                                dragIntent = TabDragIntent.MergeArmed(nextIntent.targetTabId)
                                            }
                                        }
                                        is TabDragIntent.ReorderPending -> {
                                            lastHoverTargetKey = null
                                            mergePendingTargetId = null
                                            mergeArmedTargetId = null
                                            reorderPendingTargetIndex = nextIntent.targetIndex
                                            dragIntent = nextIntent
                                        }
                                        is TabDragIntent.Reorder -> {
                                            lastHoverTargetKey = null
                                            mergePendingTargetId = null
                                            mergeArmedTargetId = null
                                            reorderPendingTargetIndex = null
                                            val order = previewOrderIds
                                            val currentIdx = order?.indexOf(startTabId) ?: -1
                                            if (order != null && currentIdx >= 0 && nextIntent.targetIndex in order.indices && nextIntent.targetIndex != currentIdx) {
                                                previewOrderIds = order.moved(currentIdx, nextIntent.targetIndex)
                                                view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
                                            }
                                            dragIntent = nextIntent
                                        }
                                        TabDragIntent.None -> {
                                            lastHoverTargetKey = null
                                            mergePendingTargetId = null
                                            mergeArmedTargetId = null
                                            reorderPendingTargetIndex = null
                                            dragIntent = TabDragIntent.None
                                        }
                                    }
                                }
                            } finally {
                                resetDrag()
                            }
                        }
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(colors.canvas)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .widthIn(max = 400.dp)
                            .fillMaxWidth()
                            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        GlassSegmentedPill(
                            options = TabFilterMode.entries,
                            selected = filterMode,
                            onSelect = {
                                flushPendingCloses()
                                filterMode = it
                            },
                            modifier = Modifier.weight(1f),
                        ) { mode, selectedMode ->
                            val normal = mode == TabFilterMode.Normal
                            val count = if (normal) normalTabs.size else incognitoTabs.size
                            val tint = if (selectedMode) colors.accent else colors.textSecondary
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (normal) YuukaIcons.Globe else YuukaIcons.Incognito,
                                    contentDescription = stringResource(if (normal) R.string.tabs_normal_desc else R.string.tabs_incognito_desc),
                                    tint = tint,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (count > 99) "99+" else count.toString(),
                                    color = tint,
                                    style = YuukaType.label,
                                    maxLines = 1,
                                )
                            }
                        }
                        TabViewSelector(
                            listMode = state.tabListMode,
                            onSelectMode = { mode ->
                                flushPendingCloses()
                                actions.onUpdateSettings { it.copy(tabListMode = mode) }
                            },
                        )
                        if (filterMode == TabFilterMode.Normal) {
                            GlassCircleButton(
                                icon = YuukaIcons.ReopenTab,
                                enabled = state.canReopenClosedTab,
                                contentDescription = stringResource(R.string.tabs_reopen_closed),
                                onClick = {
                                    flushPendingCloses()
                                    actions.onReopenClosedTab()
                                    onDismiss()
                                },
                                size = 40.dp,
                                iconTint = colors.accent,
                            )
                        }
                        GlassCircleButton(
                            icon = YuukaIcons.Close,
                            contentDescription = stringResource(R.string.tabs_close_switcher),
                            onClick = onDismiss,
                            size = 40.dp,
                        )
                    }
                    TabGroupBar(
                        groups = groups,
                        current = group,
                        onSelect = {
                            flushPendingCloses()
                            selected = it
                        },
                        onCreate = {
                            flushPendingCloses()
                            dialog = GroupDialog.Create
                        },
                        onEdit = { dialog = GroupDialog.Edit(group) },
                        onCloseTabs = {
                            if (groups.size == 1) {
                                closeScope = CloseScope.Mode
                            } else {
                                chooseClose = true
                            }
                        },
                        closeEnabled = activeBatchClose == null,
                        isDragging = isDragging,
                        hoveredGroup = hoveredGroup,
                        hoveredNewGroup = hoveredNewGroup,
                        pulsingGroup = pulsingGroup,
                        scrollState = groupBarScrollState,
                        onBarBounds = { groupBarBounds = it },
                        onGroupChipBounds = { chipGroup, rect ->
                            if (rect == null) groupChipBounds.remove(chipGroup) else groupChipBounds[chipGroup] = rect
                        },
                        onNewGroupBounds = { key, rect ->
                            if (rect == null) newGroupBounds.remove(key) else newGroupBounds[key] = rect
                        },
                    )
                    val hasCollapsingListRow by remember {
                        derivedStateOf { singleClosings.values.any { it.collapseHeight } }
                    }
                    val heightController = remember(state.activeAccount.id) {
                        AnimatedHeightController(scope) { latestMotion }
                    }
                    val highFrameRate by remember {
                        derivedStateOf {
                            activeBatchClose != null ||
                                singleClosings.isNotEmpty() ||
                                revealProgress.isRunning ||
                                heightController.isAnimating
                        }
                    }
                    val cell: @Composable (Boolean, Int, Modifier) -> Unit = { row, visualIndex, itemModifier ->
                        val tabs = if (row) listItems else gridItems
                        val tab = tabs[visualIndex]
                        val active by remember(tab.id) { derivedStateOf { tab.id == latestActiveId } }
                        val isPlaceholder = tab.id == draggedTabId || tab.id == hiddenSettlingTabId
                        val isMergePending = !row && mergePendingTargetId == tab.id
                        val isMergeArmed = !row && mergeArmedTargetId == tab.id
                        val batch = activeBatchClose
                        val batchOrderIndex = batch?.orderIndexOf(tab.id) ?: -1
                        val singleClose = singleClosings[tab.id]
                        TabThumbnailCard(
                            tab = tab,
                            thumbnail = if (!row) {
                                remember(tab.id, thumbnailVersion) { latestThumbnailProvider(tab.id) }
                            } else null,
                            listMode = row,
                            isActive = active,
                            dragSessionActive = isDragging,
                            isDraggedPlaceholder = isPlaceholder,
                            isMergePending = isMergePending,
                            isMergeArmed = isMergeArmed,
                            batchClose = batch,
                            batchOrderIndex = batchOrderIndex,
                            singleClose = singleClose,
                            revealProgress = revealProgress,
                            modifier = itemModifier.reorderActions(visualIndex, tabs.lastIndex) { targetIndex ->
                                val nextVisual = tabs.map { it.id }.moved(visualIndex, targetIndex)
                                val creationOrder = if (row) nextVisual.asReversed() else nextVisual
                                latestActions.onReorderGroupTabs(group, creationOrder)
                            },
                            onSelect = {
                                if (!row && !active && motion.systemAnimationsEnabled) {
                                    slotRects[tab.id]?.let { latestExpand(tab.id, it) }
                                }
                                latestActions.onSelectTab(tab.id)
                                onDismiss()
                            },
                            onClose = { startSingleClose(tab.id) },
                            onSwipeClose = { offsetPx, widthPx -> startSingleClose(tab.id, offsetPx, widthPx) },
                        )
                    }
                    val content = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .preferredFrameRate(if (highFrameRate) FrameRateCategory.High else FrameRateCategory.Default)
                        .onGloballyPositioned {
                            listContainerOrigin = it.positionInWindow()
                            listViewportSize = it.size
                        }
                    TabSwitcherLayouts(
                        listMode = state.tabListMode,
                        isEmpty = groupTabs.isEmpty(),
                        emptyText = stringResource(
                            if (filterMode == TabFilterMode.Incognito) R.string.tabs_empty_incognito else R.string.tabs_empty_normal,
                        ),
                        listItems = listItems,
                        gridItems = gridItems,
                        listState = listState,
                        gridState = gridState,
                        gridColumns = gridColumns,
                        isDragging = isDragging,
                        prepareBoth = prepared && !isDragging,
                        hasCollapsingListRow = hasCollapsingListRow,
                        heightAnimationReady = heightAnimationReady,
                        heightController = heightController,
                        revealProgress = revealProgress,
                        modifier = content,
                        cell = cell,
                    )
                    GlassCircleButton(
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = YuukaSpacing.sm),
                        icon = YuukaIcons.Plus,
                        contentDescription = stringResource(R.string.common_new_tab),
                        onClick = {
                            flushPendingCloses()
                            actions.onCreateTabInGroup(group)
                            onDismiss()
                        },
                        size = 48.dp,
                        tint = if (filterMode == TabFilterMode.Incognito) {
                            Color(0xFF7C3AED)
                        } else {
                            colors.accent
                        },
                        iconTint = Color.White,
                        shadowElevation = 6.dp,
                    )
                }

                val currentGhostTab = draggedTabSnapshot
                if (currentGhostTab != null && dragCardSize.width > 0 && dragCardSize.height > 0) {
                    val ghostThumb = if (!listMode) {
                        remember(currentGhostTab.id, state.thumbnailVersion) { state.thumbnailProvider(currentGhostTab.id) }
                    } else null
                    TabDragGhost(
                        tab = currentGhostTab,
                        thumbnail = ghostThumb,
                        listMode = listMode,
                        centerProvider = { dragPointerState.value - sheetRootOrigin },
                        cardSize = dragCardSize,
                        inGroupBar = inGroupBarHover,
                        mergeArmed = dragIntent is TabDragIntent.MergeArmed,
                    )
                }

                settlingGhost?.let { ghost ->
                    SettlingTabGhost(
                        ghost = ghost,
                        onFinished = {
                            if (settlingGhost === ghost) {
                                settlingGhost = null
                                hiddenSettlingTabId = null
                            }
                        },
                    )
                }
            }
        }

        if (visible) {
            GlassToastPill(
                message = switcherToast?.message,
                actions = switcherToast?.actions.orEmpty(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private enum class TabContentSlot { List, Grid, Empty }

@Composable
private fun TabSwitcherLayouts(
    listMode: State<Boolean>,
    isEmpty: Boolean,
    emptyText: String,
    listItems: List<BrowserTabState>,
    gridItems: List<BrowserTabState>,
    listState: LazyListState,
    gridState: LazyGridState,
    gridColumns: Int,
    isDragging: Boolean,
    prepareBoth: Boolean,
    hasCollapsingListRow: Boolean,
    heightAnimationReady: Boolean,
    heightController: AnimatedHeightController,
    revealProgress: Animatable<Float, AnimationVector1D>,
    modifier: Modifier,
    cell: @Composable (listMode: Boolean, index: Int, modifier: Modifier) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val density = LocalDensity.current
    val cardHeightPx = with(density) { TAB_GRID_CARD_HEIGHT.roundToPx() }
    val verticalSpacingPx = with(density) { YuukaSpacing.sm.roundToPx() }
    val verticalPaddingPx = with(density) { YuukaSpacing.xs.roundToPx() }
    val measuredModes = remember(gridItems, listItems, isDragging) { mutableSetOf<Boolean>() }
    Layout(
        modifier = modifier.clipToBounds(),
        content = {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.layoutId(TabContentSlot.List).fillMaxWidth()
                    .padding(horizontal = YuukaSpacing.md)
                    .clip(YuukaShapes.control),
            ) {
                items(listItems.size, key = { listItems[it].id }) { index ->
                    cell(true, index, Modifier.animateItem(
                        fadeInSpec = motion.effectsTween(160),
                        placementSpec = if (hasCollapsingListRow) null else motion.spatialSpring(IntOffset.VisibilityThreshold),
                        fadeOutSpec = motion.effectsTween(140),
                    ))
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                state = gridState,
                modifier = Modifier.layoutId(TabContentSlot.Grid).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                items(gridItems.size, key = { gridItems[it].id }) { index ->
                    cell(false, index, Modifier.animateItem(
                        fadeInSpec = motion.effectsTween(160),
                        placementSpec = motion.spatialSpring(IntOffset.VisibilityThreshold),
                        fadeOutSpec = motion.effectsTween(160),
                    ))
                }
            }
            Box(
                modifier = Modifier
                    .layoutId(TabContentSlot.Empty)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val r = revealProgress.value.coerceIn(0f, 1f)
                        alpha = r
                        val s = 0.94f + 0.06f * r
                        scaleX = s
                        scaleY = s
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyText,
                    color = colors.textSecondary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.padding(YuukaSpacing.lg),
                )
            }
        },
    ) { children, constraints ->
        heightController.heightAnim.value
        val activeSlot = when {
            isEmpty -> TabContentSlot.Empty
            listMode.value -> TabContentSlot.List
            else -> TabContentSlot.Grid
        }
        val baseConstraints = constraints.copy(minHeight = 0)
        when (activeSlot) {
            TabContentSlot.Grid -> {
                val targetHeightPx = expectedGridHeightPx(
                    itemCount = gridItems.size,
                    columns = gridColumns,
                    cardHeightPx = cardHeightPx,
                    verticalSpacingPx = verticalSpacingPx,
                    verticalPaddingPx = verticalPaddingPx,
                    maxHeightPx = constraints.maxHeight,
                )
                val displayHeight = heightController.resolveHeight(
                    targetPx = targetHeightPx,
                    maxHeightPx = constraints.maxHeight,
                    animate = heightAnimationReady,
                )
                val gridMinHeight = if (displayHeight > targetHeightPx) {
                    displayHeight.coerceAtMost(constraints.maxHeight)
                } else {
                    0
                }
                measuredModes.add(false)
                if (prepareBoth) measuredModes.add(true)
                val active = children.first { it.layoutId == TabContentSlot.Grid }
                    .measure(constraints.copy(minHeight = gridMinHeight))
                val inactive = if (measuredModes.size == 2) {
                    children.first { it.layoutId == TabContentSlot.List }.measure(baseConstraints)
                } else null
                layout(active.width, displayHeight) {
                    inactive?.placeRelativeWithLayer(-active.width, 0) { alpha = 0f }
                    active.placeRelativeWithLayer(0, 0)
                }
            }
            TabContentSlot.List -> {
                measuredModes.add(true)
                if (prepareBoth) measuredModes.add(false)
                val active = children.first { it.layoutId == TabContentSlot.List }.measure(baseConstraints)
                val displayHeight = heightController.resolveHeight(
                    targetPx = active.height,
                    maxHeightPx = constraints.maxHeight,
                    animate = heightAnimationReady && !hasCollapsingListRow,
                )
                val inactive = if (measuredModes.size == 2) {
                    children.first { it.layoutId == TabContentSlot.Grid }.measure(baseConstraints)
                } else null
                layout(active.width, displayHeight) {
                    inactive?.placeRelativeWithLayer(-active.width, 0) { alpha = 0f }
                    active.placeRelativeWithLayer(0, displayHeight - active.height)
                }
            }
            TabContentSlot.Empty -> {
                val active = children.first { it.layoutId == TabContentSlot.Empty }.measure(baseConstraints)
                val displayHeight = heightController.resolveHeight(
                    targetPx = active.height,
                    maxHeightPx = constraints.maxHeight,
                    animate = heightAnimationReady,
                )
                layout(active.width, displayHeight) {
                    active.placeRelativeWithLayer(0, (displayHeight - active.height) / 2)
                }
            }
        }
    }
}

@Composable
private fun TabViewSelector(listMode: State<Boolean>, onSelectMode: (Boolean) -> Unit) {
    val colors = LocalYuukaColors.current
    GlassSegmentedPill(
        options = listOf(false, true),
        selected = listMode.value,
        onSelect = onSelectMode,
        modifier = Modifier.width(92.dp),
    ) { list, selectedView ->
        Icon(
            imageVector = if (list) YuukaIcons.TabList else YuukaIcons.TabGrid,
            contentDescription = stringResource(if (list) R.string.tabs_list_view else R.string.tabs_grid_view),
            tint = if (selectedView) colors.accent else colors.textSecondary,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun TabThumbnailCard(
    tab: BrowserTabState,
    thumbnail: android.graphics.Bitmap?,
    listMode: Boolean,
    isActive: Boolean,
    dragSessionActive: Boolean,
    isDraggedPlaceholder: Boolean,
    isMergePending: Boolean,
    isMergeArmed: Boolean,
    batchClose: BatchCloseState?,
    batchOrderIndex: Int,
    singleClose: SingleCloseState?,
    revealProgress: Animatable<Float, AnimationVector1D>,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onSwipeClose: (Float, Float) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val currentOnSwipeClose by rememberUpdatedState(onSwipeClose)
    val isBatchClosing = batchClose != null && tab.id in batchClose.targetIds
    val isClosing = isBatchClosing || singleClose != null
    val host = remember(tab.url) { extractDisplayHost(tab.url) }
    val displayTitle = tab.title.ifBlank {
        when {
            tab.isHome -> stringResource(R.string.common_home)
            host.isNotBlank() -> host
            else -> stringResource(R.string.common_new_tab)
        }
    }
    val activeAccent = if (tab.isIncognito) Color(0xFF8B5CF6) else colors.accent
    val cardShape = YuukaShapes.control
    val cardElevation = if (listMode) 0.dp else 3.dp
    var swipeOffset by remember(tab.id) { mutableFloatStateOf(0f) }
    val mergeScaleState = animateFloatAsState(
        targetValue = when {
            isMergeArmed -> 1.04f
            isMergePending -> 1.015f
            else -> 1f
        },
        animationSpec = motion.spatialSpring(),
        label = "merge-scale",
    )
    val mergeRotationState = animateFloatAsState(
        targetValue = if (isMergeArmed) 3f else 0f,
        animationSpec = motion.spatialSpring(),
        label = "merge-rotation",
    )
    val mergeGlowState = animateFloatAsState(
        targetValue = when {
            isMergeArmed -> 1f
            isMergePending -> 0.45f
            else -> 0f
        },
        animationSpec = motion.effectsTween(160),
        label = "merge-glow",
    )
    val swiping by remember(tab.id) { derivedStateOf { abs(swipeOffset) > 0.5f } }
    val showMergeGlow by remember { derivedStateOf { mergeGlowState.value > 0.02f } }
    val layout = if (listMode) {
        Modifier.fillMaxWidth()
    } else {
        Modifier.fillMaxWidth().height(TAB_GRID_CARD_HEIGHT)
    }

    if (isDraggedPlaceholder) {
        Box(
            modifier = modifier
                .then(layout)
                .then(
                    if (listMode) {
                        Modifier.height(56.dp).background(colors.surfaceSunken.copy(alpha = 0.55f))
                    } else {
                        Modifier
                            .clip(cardShape)
                            .background(colors.surfaceSunken.copy(alpha = 0.45f))
                            .border(1.dp, colors.outline, cardShape)
                    },
                ),
        )
        return
    }

    val collapseModifier = if (singleClose?.collapseHeight == true) {
        Modifier.clipToBounds().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val fraction = computeListRowHeightFraction(singleClose.progress.value, motion.ExpoOut)
            val h = (placeable.height * fraction).roundToInt().coerceAtLeast(0)
            layout(placeable.width, h) {
                placeable.placeRelative(0, (h - placeable.height) / 2)
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(collapseModifier)
            .zIndex(if (swiping || isMergeArmed) 1f else 0f)
            .then(layout),
    ) {
        if (!listMode && showMergeGlow) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val glow = mergeGlowState.value
                        translationX = (-3).dp.toPx() * glow
                        translationY = 3.dp.toPx() * glow
                        rotationZ = -4f * glow
                        alpha = 0.65f * glow
                    }
                    .clip(cardShape)
                    .background(if (tab.isIncognito) colors.incognitoTint else colors.surfaceElevated)
                    .border(1.dp, activeAccent.copy(alpha = 0.7f), cardShape),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .yuukaGlassLayer(cardElevation) { cardSize ->
                    if (isBatchClosing) {
                        val t = computeBatchCloseItemTransform(
                            progress = batchClose.progress.value,
                            orderIndex = batchOrderIndex,
                            visibleCount = batchClose.visibleOrder.size.coerceAtLeast(1),
                            listMode = listMode,
                            easing = motion.ExpoOut,
                        )
                        translationX = cardSize.width * t.translationXFraction
                        translationY = t.translationYDp.dp.toPx()
                        scaleX = t.scale
                        scaleY = t.scale
                        alpha = t.alpha
                    } else if (singleClose != null) {
                        val t = computeSingleCloseTransform(
                            progress = singleClose.progress.value,
                            listMode = listMode,
                            collapseHeight = singleClose.collapseHeight,
                            initialSwipeOffsetPx = singleClose.initialSwipeOffsetPx,
                            swipeDirection = singleClose.swipeDirection,
                            itemWidthPx = cardSize.width,
                            easing = motion.ExpoOut,
                        )
                        translationX = t.translationXPx
                        translationY = t.translationYDp.dp.toPx()
                        scaleX = t.scale
                        scaleY = t.scale
                        alpha = t.alpha
                    } else {
                        val offset = swipeOffset
                        val reveal = revealProgress.value.coerceIn(0f, 1f)
                        val revealScale = if (listMode) 0.96f + 0.04f * reveal else 0.90f + 0.10f * reveal
                        val s = mergeScaleState.value * revealScale
                        translationX = offset
                        scaleX = s
                        scaleY = s
                        rotationZ = mergeRotationState.value
                        alpha = ((1f - abs(offset) / cardSize.width.coerceAtLeast(1f)).coerceIn(0.25f, 1f)) * reveal
                    }
                }
                .then(
                    if (dragSessionActive || isClosing) {
                        Modifier
                    } else {
                        Modifier.pointerInput(tab.id, motion) {
                            coroutineScope {
                                var rebound: Job? = null
                                fun resetSwipe() {
                                    rebound = launch {
                                        animate(swipeOffset, 0f, animationSpec = motion.pillSlideSpring()) { value, _ ->
                                            swipeOffset = value
                                        }
                                    }
                                }
                                try {
                                    detectHorizontalDragGestures(
                                        onDragStart = { rebound?.cancel() },
                                        onDragCancel = { resetSwipe() },
                                        onDragEnd = {
                                            if (abs(swipeOffset) >= minOf(size.width * 0.3f, 120.dp.toPx())) {
                                                currentOnSwipeClose(swipeOffset, size.width.toFloat())
                                            } else {
                                                resetSwipe()
                                            }
                                        },
                                    ) { change, delta ->
                                        change.consume()
                                        swipeOffset += delta
                                    }
                                } finally {
                                    swipeOffset = 0f
                                }
                            }
                        }
                    },
                )
                .then(
                    if (listMode) {
                        Modifier
                            .background(colors.surface)
                            .then(if (isActive) Modifier.background(activeAccent.copy(alpha = 0.12f)) else Modifier)
                    } else {
                        Modifier
                            .yuukaLiquidGlass(
                                shape = cardShape,
                                tint = if (tab.isIncognito) colors.incognitoTint else colors.glassStrong,
                                shadowElevation = cardElevation,
                                opticalSheen = false,
                            )
                            .clip(cardShape)
                            .border(
                                width = if (isActive || isMergeArmed) 2.dp else if (isMergePending) 1.5.dp else 0.75.dp,
                                color = when {
                                    isMergeArmed -> activeAccent
                                    isMergePending -> activeAccent.copy(alpha = 0.7f)
                                    isActive -> activeAccent
                                    else -> colors.divider
                                },
                                shape = cardShape,
                            )
                    },
                )
                .then(if (isClosing) Modifier else Modifier.clickable(role = Role.Button, onClick = onSelect)),
        ) {
            if (!listMode) Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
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
                            modifier = Modifier
                                .fillMaxSize()
                                .yuukaCanvasBackdrop(),
                            contentAlignment = Alignment.Center,
                        ) {
                            YuukaLogo(modifier = Modifier.size(40.dp))
                        }
                    }
                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                            modifier = Modifier.padding(YuukaSpacing.md),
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
            val cardOverlayBrush = remember(colors.surface) {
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
                    .then(if (listMode) Modifier else Modifier.background(cardOverlayBrush))
                    .padding(
                        start = YuukaSpacing.md, end = YuukaSpacing.xs,
                        top = if (listMode) 6.dp else 0.dp, bottom = if (listMode) 6.dp else 12.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TabFaviconBadge(tab = tab, isActive = isActive, activeAccent = activeAccent)
                Spacer(Modifier.width(YuukaSpacing.xs))
                Text(
                    text = displayTitle,
                    color = colors.textPrimary,
                    style = if (listMode) YuukaType.bodyMedium else YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(if (listMode) 44.dp else 36.dp)
                        .clip(YuukaShapes.pill)
                        .then(if (isClosing) Modifier else Modifier.clickable(role = Role.Button, onClick = onClose)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = stringResource(R.string.browser_close_tab),
                        tint = colors.textSecondary,
                        modifier = if (listMode) Modifier.size(14.dp) else Modifier
                            .size(22.dp).background(colors.textPrimary.copy(alpha = 0.08f), CircleShape).padding(4.dp),
                    )
                }
            }
            if (!listMode && showMergeGlow) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(YuukaSpacing.sm)
                        .graphicsLayer {
                            val glow = mergeGlowState.value
                            alpha = glow
                            scaleX = 0.8f + 0.2f * glow
                            scaleY = 0.8f + 0.2f * glow
                        }
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(activeAccent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.NewGroup,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
