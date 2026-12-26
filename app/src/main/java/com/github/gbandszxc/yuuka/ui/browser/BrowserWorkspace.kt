package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.runtime.produceState
import java.io.File

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.first
import androidx.compose.ui.viewinterop.AndroidView
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.translate.TabTranslateState
import com.github.gbandszxc.yuuka.ai.translate.TranslateDisplayMode
import com.github.gbandszxc.yuuka.ai.translate.TranslatePhase
import com.github.gbandszxc.yuuka.ai.userscript.previewActive
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.browser.WebJsDialogRequest
import com.github.gbandszxc.yuuka.browser.WebJsDialogType
import com.github.gbandszxc.yuuka.plugin.ReaderArticle
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserTool
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.DevToolsPanel
import com.github.gbandszxc.yuuka.ui.components.ClearBrowsingDataDialog
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredReveal
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCapsule
import com.github.gbandszxc.yuuka.ui.components.TabFaviconBadge
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaBottomSystemInsets
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import com.github.gbandszxc.yuuka.ui.theme.yuukaModalBackdropBlur
import com.github.gbandszxc.yuuka.ui.theme.yuukaBrowserInsets

internal fun extractDisplayHost(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return ""
    return runCatching {
        Uri.parse(trimmed).host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
    }.getOrNull() ?: trimmed.removePrefix("https://").removePrefix("http://").substringBefore('/')
}

internal fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Yuuka", text))
}

@Composable
fun BrowserWorkspace(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    modifier: Modifier = Modifier,
) {
    val motion = LocalYuukaMotion.current
    val activeTab = state.activeTab
    val isHome = activeTab?.isHome != false
    var scannedText by remember { mutableStateOf("") }
    var omniboxVisible by remember { mutableStateOf(false) }
    val omniboxProgress = remember { Animatable(0f) }
    val tabSwitcherVisible = remember { mutableStateOf(false) }
    val tabSwitcherProgress = remember { Animatable(0f) }
    val revealHomeChrome by remember { derivedStateOf { tabSwitcherProgress.value < HomeCardHandoff } }
    var siteVisible by remember(activeTab?.id, activeTab?.url) { mutableStateOf(false) }
    var menuSheetVisible by remember { mutableStateOf(false) }
    val menuSheetProgress = remember { Animatable(0f) }
    var findBarVisible by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var readerVisible by remember { mutableStateOf(false) }
    val readerProgress = remember { Animatable(0f) }
    var readerLoading by remember { mutableStateOf(false) }
    var readerArticle by remember { mutableStateOf<ReaderArticle?>(null) }
    var activeTool by remember { mutableStateOf<BrowserTool?>(null) }
    val devToolsProgress = remember { Animatable(0f) }
    val mediaSnifferProgress = remember { Animatable(0f) }
    val translateProgress = remember { Animatable(0f) }
    val summaryProgress = remember { Animatable(0f) }
    val autofillProgress = remember { Animatable(0f) }
    val aiUserscriptProgress = remember { Animatable(0f) }
    var elementPickerActive by remember { mutableStateOf(false) }
    var pickerReturnTool by remember { mutableStateOf<BrowserTool>(BrowserTool.DevTools(DevToolsPanel.Elements)) }
    var pickedElementJson by remember { mutableStateOf<String?>(null) }
    var clearDataVisible by remember { mutableStateOf(false) }
    var lastTranslatePhase by remember(activeTab?.id) { mutableStateOf(state.tabTranslateState?.phase) }
    var showTranslateDoneFlash by remember(activeTab?.id) { mutableStateOf(false) }

    LaunchedEffect(activeTab?.id, state.tabTranslateState?.phase) {
        val translate = state.tabTranslateState
        val phase = translate?.phase
        val prev = lastTranslatePhase
        lastTranslatePhase = phase
        if ((prev == TranslatePhase.Pass1 || prev == TranslatePhase.Pass2) &&
            phase == TranslatePhase.Ready &&
            translate.translatedCount > 0
        ) {
            showTranslateDoneFlash = true
            kotlinx.coroutines.delay(1400L)
            showTranslateDoneFlash = false
        } else if (phase != TranslatePhase.Ready || translate.translatedCount <= 0) {
            showTranslateDoneFlash = false
        }
    }

    LaunchedEffect(activeTab?.id, isHome) {
        if (findBarVisible) {
            actions.onClearFindInPage()
            findBarVisible = false
            findQuery = ""
        }
        if (isHome && readerVisible) {
            readerVisible = false
        }
        if (elementPickerActive) {
            elementPickerActive = false
            actions.onStopElementPicker()
        }
    }

    LaunchedEffect(state.pickedElement?.nonce, activeTab?.id) {
        val picked = state.pickedElement ?: return@LaunchedEffect
        if (picked.tabId == activeTab?.id) {
            elementPickerActive = false
            actions.onConsumePickedElement()
            val target = pickerReturnTool
            if (target is BrowserTool.AiUserscript) {
                parsePickedElementRef(picked.payloadJson)?.let { (label, selector) ->
                    actions.onAiUserscriptAttachElement(label, selector)
                }
            } else {
                pickedElementJson = picked.payloadJson
            }
            activeTool = target
        }
    }

    LaunchedEffect(state.pendingBrowserTool?.first) {
        val pending = state.pendingBrowserTool ?: return@LaunchedEffect
        val (token, tool) = pending
        actions.onConsumePendingBrowserTool(token)
        if (tool is BrowserTool.AiUserscript && tool.repairScriptId != null) {
            actions.onAiUserscriptOpenForRepair(tool.repairScriptId)
        }
        activeTool = tool
    }

    val imageProgress = remember { Animatable(0f) }
    val previewImage = state.pendingLinkContext?.imagePreview
    val dialogModalOpen = siteVisible ||
        clearDataVisible ||
        (state.pendingLinkContext != null && previewImage == null) ||
        state.pendingJsDialog != null
    fun anyModalOpen() = dialogModalOpen || previewImage != null || menuSheetVisible || tabSwitcherVisible.value ||
        omniboxVisible || activeTool != null || readerVisible
    val chromeModalOpen = dialogModalOpen

    BackHandler(
        enabled = state.fullscreenVideoView != null ||
            elementPickerActive ||
            findBarVisible,
    ) {
        when {
            state.fullscreenVideoView != null -> actions.onExitFullscreenVideo()
            elementPickerActive -> {
                elementPickerActive = false
                actions.onStopElementPicker()
            }
            findBarVisible -> {
                actions.onClearFindInPage()
                findBarVisible = false
                findQuery = ""
            }
        }
    }

    val colors = LocalYuukaColors.current
    var webBounds by remember { mutableStateOf(Rect.Zero) }
    var workspaceBounds by remember { mutableStateOf(Rect.Zero) }
    var selectedCard by remember(state.activeAccount.id, state.isCompactWidth) { mutableStateOf<TabCardOrigin?>(null) }
    val expansion = selectedCard?.takeIf { it.tabId == activeTab?.id && !tabSwitcherVisible.value }
    val expandingLayer = if (expansion != null) rememberGraphicsLayer() else null
    LaunchedEffect(selectedCard, expansion) {
        if (selectedCard == null) return@LaunchedEffect
        if (expansion != null) snapshotFlow { tabSwitcherProgress.value }.first { it <= 0.001f }
        selectedCard = null
    }
    val pageMotion = rememberBrowserPageMotion(state, webBounds, expansion) {
        tabSwitcherVisible.value || tabSwitcherProgress.value > 0f
    }
    val openTabSwitcher = {
        if (pageMotion == null && expansion == null && tabSwitcherProgress.value == 0f) {
            actions.onCaptureThumbnail()
        }
        tabSwitcherVisible.value = true
    }
    val showHome = isHome || pageMotion?.fromHome == true && pageMotion.change != PageChange.Select
    val wallpaperMaxEdge = remember {
        val dm = android.content.res.Resources.getSystem().displayMetrics
        maxOf(dm.widthPixels, dm.heightPixels).coerceIn(720, 1440)
    }
    val wallpaper by androidx.compose.runtime.produceState<Bitmap?>(
        initialValue = null,
        key1 = state.homeWallpaperPath,
        key2 = state.settings.wallpaper.updatedAt,
    ) {
        value = if (state.homeWallpaperPath != null) {
            BitmapCaches.loadWallpaper(state.homeWallpaperPath, state.settings.wallpaper.updatedAt, wallpaperMaxEdge)
        } else null
    }
    val mode = state.settings.homeTextColor
    val opacity = state.settings.wallpaper.opacity
    val contentColor = remember(isHome, wallpaper, mode, opacity, colors.canvas, colors.textPrimary) {
        if (!isHome) return@remember mode.onCanvas(colors.textPrimary)
        wallpaper?.homeTextColor(mode, colors.canvas, opacity) ?: mode.onCanvas(colors.textPrimary)
    }
    val webTopClearance = if (state.isCompactWidth) PhoneBarHeight else state.tabletBarHeight
    val webBottomClearance = if (state.isCompactWidth) PhoneBarHeight else 0.dp

    Box(modifier = modifier.fillMaxSize().background(colors.canvas).onGloballyPositioned {
        workspaceBounds = it.boundsInWindow()
    }) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .yuukaModalBackdropBlur {
                    if (dialogModalOpen) {
                        1f
                    } else {
                        maxOf(
                            imageProgress.value,
                            maxOf(menuSheetProgress.value, tabSwitcherProgress.value),
                            maxOf(omniboxProgress.value, readerProgress.value),
                            maxOf(devToolsProgress.value, mediaSnifferProgress.value),
                            maxOf(translateProgress.value, summaryProgress.value),
                            maxOf(autofillProgress.value, aiUserscriptProgress.value),
                        ).coerceIn(0f, 1f)
                    }
                },
        ) {
            val refresh = if (!isHome && state.settings.webPullToRefresh && state.activeWebView != null) {
                rememberPullFeedback(state.activeWebView)
            } else null
            val viewport = Modifier.fillMaxSize().yuukaBrowserInsets()
                .padding(top = webTopClearance, bottom = webBottomClearance)
            if (expansion?.backdrop != null) {
                PagePreview(expansion.backdrop, viewport.graphicsLayer {
                    alpha = tabSwitcherProgress.value.coerceIn(0f, 1f)
                })
            }
            if (showHome) {
                HomePage(
                    wallpaper = wallpaper,
                    contentColor = contentColor,
                    state = state,
                    onOpenOmnibox = {
                        scannedText = it
                        omniboxVisible = true
                    },
                    onOpenHomeCustomize = actions.onEditHome,
                    actions = actions,
                    modifier = Modifier.fillMaxSize().pageTransform(pageMotion, entering = isHome, home = true)
                        .recordTabContent(if (isHome) expandingLayer else null) { revealHomeChrome },
                    depth = { pageMotion?.depth ?: 0f },
                )
            }
            Box(
                viewport.zIndex(if (isHome) -1f else 0f).onGloballyPositioned { webBounds = it.boundsInWindow() }
                    .pageTransform(pageMotion, entering = true, home = false)
                    .then(if (pageMotion?.change == PageChange.Web) Modifier.pageFrame(pageMotion) else Modifier)
                    .recordTabContent(if (isHome) null else expandingLayer),
            ) {
                AndroidView(
                    factory = ::WebRefreshContainer,
                    update = { container ->
                        container.feedback = refresh
                        val webView = state.activeWebView
                        if (webView == null) {
                            container.removeAllViews()
                        } else {
                            if (container.getChildAt(0) !== webView) {
                                // Detach from any prior ViewGroup container before re-parenting so live WebView state survives recomposition.
                                (webView.parent as? ViewGroup)?.removeView(webView)
                                container.removeAllViews()
                                container.addView(
                                    webView,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                            }
                            container.visibility = if (isHome) View.INVISIBLE else View.VISIBLE
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (refresh == null) Modifier else Modifier.clipToBounds().drawWithContent {
                            translate(top = refresh.distance.toPx() * refresh.progress) {
                                this@drawWithContent.drawContent()
                            }
                        }),
                )
                if (!isHome && pageMotion != null && pageMotion.change != PageChange.Web) {
                    PagePreview(pageMotion.preview, Modifier.fillMaxSize().graphicsLayer {
                        alpha = 1f - pageMotion.reveal.value
                    })
                }
            }
            if (pageMotion?.needsCapture == true) {
                Spacer(viewport.pageTransform(pageMotion, entering = false, home = false).pageFrame(pageMotion))
            }
            if (refresh != null) {
                PullIndicator(refresh, YuukaIcons.Refresh, webTopClearance, Modifier.yuukaBrowserInsets())
            }

            if (state.isCompactWidth) {
                AnimatedVisibility(
                    visible = !isHome && !chromeModalOpen && !findBarVisible,
                    enter = fadeIn(motion.effectsTween(160)) + slideInVertically(
                        animationSpec = motion.effectsTween(200),
                        initialOffsetY = { -it / 2 },
                    ),
                    exit = fadeOut(motion.effectsTween(140)) + slideOutVertically(
                        animationSpec = motion.effectsTween(160),
                        targetOffsetY = { -it / 2 },
                    ),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    PhoneTopAddressBar(
                        state = state,
                        actions = actions,
                        onOpenOmnibox = { omniboxVisible = true },
                        onOpenSite = { siteVisible = true },
                        translateState = state.tabTranslateState,
                    )
                }

                AnimatedVisibility(
                    visible = !chromeModalOpen && !findBarVisible,
                    enter = motion.dockRevealEnter(),
                    exit = motion.dockHideExit(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    PhoneBottomDock(
                        iconTint = contentColor,
                        state = state,
                        actions = actions,
                        onOpenTabSwitcher = openTabSwitcher,
                        onOpenMenu = {
                            menuSheetVisible = true
                        },
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = !chromeModalOpen,
                    enter = fadeIn(motion.effectsTween(180)) + slideInVertically(
                        animationSpec = motion.spatialSpring<IntOffset>(),
                        initialOffsetY = { -it / 2 },
                    ),
                    exit = fadeOut(motion.effectsTween(140)) + slideOutVertically(
                        animationSpec = motion.spatialSpring<IntOffset>(),
                        targetOffsetY = { -it / 2 },
                    ),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    TabletTopChrome(
                        state = state,
                        actions = actions,
                        onOpenOmnibox = { omniboxVisible = true },
                        onOpenTabSwitcher = openTabSwitcher,
                        onOpenSite = { siteVisible = true },
                        onOpenMenu = {
                            menuSheetVisible = true
                        },
                        translateState = state.tabTranslateState,
                    )
                }
            }

            GlassAnchoredReveal(
                visible = findBarVisible && !isHome && !anyModalOpen(),
                origin = TransformOrigin(0.5f, 0f),
                slideOffsetRatioY = -0.35f,
                collapsedScale = 0.92f,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .yuukaBrowserInsets(topOnly = true)
                    .padding(
                        top = if (state.isCompactWidth) YuukaSpacing.sm else webTopClearance,
                        start = YuukaSpacing.md,
                        end = YuukaSpacing.md,
                    ),
            ) {
                FindInPageBar(
                    query = findQuery,
                    matchIndex = activeTab?.findMatchIndex ?: 0,
                    matchCount = activeTab?.findMatchCount ?: 0,
                    onQueryChange = { next ->
                        findQuery = next
                        actions.onFindInPage(next)
                    },
                    onPrevious = { actions.onFindNext(false) },
                    onNext = { actions.onFindNext(true) },
                    onClose = {
                        actions.onClearFindInPage()
                        findBarVisible = false
                        findQuery = ""
                    },
                )
            }
        }

        OmniboxOverlay(
            visible = omniboxVisible,
            progress = omniboxProgress,
            scannedText = scannedText,
            state = state,
            actions = actions,
            onDismiss = {
                omniboxVisible = false
                scannedText = ""
            },
        )

        TabSwitcherOverlay(
            visibility = tabSwitcherVisible,
            progress = tabSwitcherProgress,
            state = state,
            actions = actions,
            onDismiss = { tabSwitcherVisible.value = false },
            expanding = expansion != null,
            pageChanging = pageMotion != null,
            onExpand = { id, bounds ->
                val target = state.tabs.firstOrNull { it.id == id }
                val backdrop = activeTab?.takeIf { !it.isHome && it.isIncognito == target?.isIncognito }
                    ?.let { state.thumbnailProvider(it.id) }
                selectedCard = TabCardOrigin(id, bounds, tabSwitcherProgress.value, backdrop)
            },
        )
        if (expansion != null && expandingLayer != null) {
            ExpandingTabCard(
                origin = expansion,
                workspace = workspaceBounds,
                destination = if (isHome) workspaceBounds else webBounds,
                layer = expandingLayer,
                remaining = { tabSwitcherProgress.value },
            )
        }

        BrowserMenuSheet(
            visible = menuSheetVisible,
            progress = menuSheetProgress,
            state = state,
            actions = actions,
            onDismiss = { menuSheetVisible = false },
            onOpenFindInPage = { findBarVisible = true },
            onOpenReader = {
                readerVisible = true
                readerLoading = true
                readerArticle = null
                actions.onExtractReaderArticle { article ->
                    readerArticle = article
                    readerLoading = false
                }
            },
            onOpenDevTools = { activeTool = BrowserTool.DevTools() },
            onOpenMediaSniffer = { activeTool = BrowserTool.MediaSniffer },
            onOpenHomeCustomize = actions.onEditHome,
            onOpenClearData = { clearDataVisible = true },
        )

        ReaderOverlay(
            visible = readerVisible,
            progress = readerProgress,
            loading = readerLoading,
            article = readerArticle,
            showAiSummary = state.pluginStates[PluginIds.AI_SUMMARY]?.enabled == true,
            summaryState = state.tabSummaryState,
            hasConfiguredAiModel = state.aiConfigState.activeProfile != null,
            onSummarize = { actions.onSummaryGenerate(false) },
            onCancelSummary = actions.onSummaryCancel,
            onOpenFullSummary = {
                readerVisible = false
                activeTool = BrowserTool.PageSummary
            },
            onOpenAiModels = { actions.onOpenRoute(AppRoute.AiModels) },
            onDismiss = { readerVisible = false },
        )

        DevToolsSheet(
            panel = (activeTool as? BrowserTool.DevTools)?.panel,
            onSelectPanel = { activeTool = BrowserTool.DevTools(it) },
            progress = devToolsProgress,
            pickedElementJson = pickedElementJson,
            onClearPickedElementJson = { pickedElementJson = null },
            onStartElementPickerFor = { targetPanel ->
                pickerReturnTool = BrowserTool.DevTools(targetPanel)
                activeTool = null
                elementPickerActive = true
                actions.onStartElementPicker()
            },
            state = state,
            actions = actions,
            onDismiss = { activeTool = null },
        )

        MediaSnifferSheet(
            visible = activeTool == BrowserTool.MediaSniffer,
            progress = mediaSnifferProgress,
            state = state,
            actions = actions,
            onDismiss = { activeTool = null },
        )

        val translateContext = LocalContext.current
        TranslateSheet(
            visible = activeTool == BrowserTool.Translate,
            progress = translateProgress,
            isCompactWidth = state.isCompactWidth,
            isRouteInteractive = state.isRouteInteractive,
            hasAiProfile = state.aiConfigState.activeProfile != null,
            state = state.tabTranslateState ?: TabTranslateState(tabId = activeTab?.id.orEmpty(), url = activeTab?.url.orEmpty()),
            onStartOrResume = actions.onTranslateStartOrResume,
            onRetranslate = actions.onTranslateRetranslate,
            onClear = actions.onTranslateClear,
            onSelectDisplayMode = actions.onTranslateDisplayMode,
            onSelectStylePreset = actions.onTranslateStylePreset,
            onSelectColorTheme = actions.onTranslateColorTheme,
            onSelectScope = actions.onTranslateScope,
            onToggleGlossaryPass = actions.onTranslateGlossaryPass,
            onSelectTargetLang = actions.onTranslateTargetLang,
            onStop = actions.onTranslateStop,
            onAddGlossaryTerm = actions.onTranslateAddGlossary,
            onDeleteGlossaryTerm = actions.onTranslateDeleteGlossary,
            onOpenAiModels = { actions.onOpenRoute(AppRoute.AiModels) },
            onDismiss = { activeTool = null },
        )

        PageSummarySheet(
            visible = activeTool == BrowserTool.PageSummary,
            progress = summaryProgress,
            state = state.tabSummaryState,
            hasConfiguredModel = state.aiConfigState.activeProfile != null,
            isRouteInteractive = state.isRouteInteractive,
            onSelectMode = actions.onSummarySelectMode,
            onGenerate = { actions.onSummaryGenerate(true) },
            onCancel = actions.onSummaryCancel,
            onCopy = { text ->
                copyToClipboard(translateContext, text)
                actions.onShowToast(translateContext.getString(R.string.devtools_ai_copied))
            },
            onJumpToCitation = { anchorId ->
                actions.onSummaryJumpCitation(anchorId)
                activeTool = null
            },
            onAskFollowUp = actions.onSummaryAskFollowUp,
            onOpenAiModels = { actions.onOpenRoute(AppRoute.AiModels) },
            onOpenLink = { url ->
                activeTool = null
                actions.onOpenUrlInNewTab(url)
            },
            onDismiss = { activeTool = null },
        )

        AutofillSheet(
            visible = activeTool == BrowserTool.Autofill,
            progress = autofillProgress,
            isRouteInteractive = state.isRouteInteractive,
            isCompactWidth = state.isCompactWidth,
            state = state.tabAutofillState,
            aiState = state.aiConfigState,
            profileState = state.profileVaultState,
            onSelectProfile = actions.onAutofillSelectProfile,
            onSetPrivacyMode = actions.onAutofillPrivacyMode,
            onScan = actions.onAutofillScan,
            onToggleProposal = actions.onAutofillToggleProposal,
            onUpdateProposalValue = actions.onAutofillUpdateProposal,
            onApplySelected = actions.onAutofillApplySelected,
            onOpenProfiles = { actions.onOpenRoute(AppRoute.AutofillProfiles) },
            onOpenAiModels = { actions.onOpenRoute(AppRoute.AiModels) },
            onDismiss = { activeTool = null },
        )

        AiUserscriptSheet(
            visible = activeTool is BrowserTool.AiUserscript,
            progress = aiUserscriptProgress,
            isCompactWidth = state.isCompactWidth,
            isRouteInteractive = state.isRouteInteractive,
            tabId = activeTab?.id.orEmpty(),
            pageUrl = activeTab?.url.orEmpty(),
            aiConfigState = state.aiConfigState,
            tabState = state.tabAiUserscriptState,
            installedScripts = state.installedUserscripts,
            onSendMessage = actions.onAiUserscriptSendMessage,
            onCancel = actions.onAiUserscriptCancel,
            onSelectRepairScript = actions.onAiUserscriptSelectRepair,
            onEditableCodeChange = actions.onAiUserscriptEditableCode,
            onStartPreview = { actions.onAiUserscriptStartPreview { activeTool = null } },
            onRevertPreview = actions.onAiUserscriptRevertPreview,
            onInstall = actions.onAiUserscriptInstall,
            onClearDraft = actions.onAiUserscriptClearDraft,
            onClearAttachedElement = actions.onAiUserscriptClearAttachedElement,
            onAttachImage = actions.onAiUserscriptAttachImage,
            onAttachScreenshot = actions.onAiUserscriptAttachScreenshot,
            onRemovePendingImage = actions.onAiUserscriptRemovePendingImage,
            onStartElementPicker = {
                pickerReturnTool = BrowserTool.AiUserscript()
                activeTool = null
                elementPickerActive = true
                actions.onStartElementPicker()
            },
            onNewSession = actions.onAiUserscriptNewSession,
            onSelectSession = actions.onAiUserscriptSelectSession,
            onDeleteSession = actions.onAiUserscriptDeleteSession,
            onSelectModel = actions.onAiUserscriptSelectModel,
            onFetchModels = actions.onFetchAiModels,
            onOpenAiModels = { actions.onOpenRoute(AppRoute.AiModels) },
            onOpenUrl = { url ->
                activeTool = null
                actions.onOpenUrlInNewTab(url)
            },
            onShowToast = actions.onShowToast,
            onDismiss = { activeTool = null },
        )

        GlassAnchoredReveal(
            visible = elementPickerActive && !isHome,
            origin = TransformOrigin(0.5f, 0f),
            slideOffsetRatioY = -0.35f,
            collapsedScale = 0.9f,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .yuukaBrowserInsets(topOnly = true)
                .padding(top = YuukaSpacing.sm, start = YuukaSpacing.md, end = YuukaSpacing.md),
        ) {
            GlassCapsule(tint = colors.glassStrong, shadowElevation = 14.dp, opticalSheen = true) {
                Row(
                    modifier = Modifier.padding(start = YuukaSpacing.md, end = YuukaSpacing.xs, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Icon(YuukaIcons.Crosshair, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.devtools_picker_active),
                        color = colors.textPrimary,
                        style = YuukaType.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    GlassCircleButton(
                        icon = YuukaIcons.Close,
                        contentDescription = stringResource(R.string.common_cancel),
                        onClick = {
                            elementPickerActive = false
                            actions.onStopElementPicker()
                        },
                        size = 34.dp,
                        shadowElevation = 2.dp,
                    )
                }
            }
        }

        val translateState = state.tabTranslateState
        GlassAnchoredReveal(
            visible = !isHome && !findBarVisible && !elementPickerActive &&
                (translateState?.isTranslating == true || showTranslateDoneFlash) && !anyModalOpen(),
            origin = TransformOrigin(0.5f, 0f),
            slideOffsetRatioY = -0.35f,
            collapsedScale = 0.9f,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .yuukaBrowserInsets(topOnly = true)
                .padding(
                    top = webTopClearance + YuukaSpacing.xs,
                    start = YuukaSpacing.md,
                    end = YuukaSpacing.md,
                ),
        ) {
            val isTranslating = translateState?.isTranslating == true
            val pillText = when {
                translateState == null ->
                    stringResource(R.string.ai_translate_status_done_short)
                translateState.phase == TranslatePhase.Pass1 ->
                    stringResource(R.string.ai_translate_status_brief)
                translateState.isTranslating && translateState.totalCount > 0 ->
                    stringResource(
                        R.string.ai_translate_status_translating,
                        translateState.translatedCount,
                        translateState.totalCount,
                    )
                translateState.isTranslating ->
                    stringResource(R.string.ai_translate_status_translating_init)
                translateState.totalCount > 0 ->
                    stringResource(
                        R.string.ai_translate_status_done,
                        translateState.translatedCount,
                        translateState.totalCount,
                    )
                else ->
                    stringResource(R.string.ai_translate_status_done_short)
            }
            GlassCapsule(
                tint = colors.glassStrong,
                shadowElevation = 10.dp,
                opticalSheen = true,
            ) {
                Row(
                    modifier = Modifier
                        .clickable(role = Role.Button) { activeTool = BrowserTool.Translate }
                        .padding(
                            start = YuukaSpacing.md,
                            end = if (isTranslating) 4.dp else YuukaSpacing.md,
                            top = 5.dp,
                            bottom = 5.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    if (isTranslating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp,
                            color = colors.accent,
                        )
                    } else {
                        Icon(
                            imageVector = YuukaIcons.Check,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(
                        text = pillText,
                        color = colors.textPrimary,
                        style = YuukaType.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isTranslating) {
                        GlassIconActionButton(
                            icon = YuukaIcons.Close,
                            contentDescription = stringResource(R.string.ai_translate_action_stop),
                            onClick = actions.onTranslateStop,
                            iconSize = 15.dp,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
        }

        AiUserscriptPreviewBubble(
            visible = !isHome && !findBarVisible && !elementPickerActive &&
                state.tabAiUserscriptState?.previewActive == true && !anyModalOpen(),
            topClearance = webTopClearance,
            bottomClearance = webBottomClearance,
            onExpand = { activeTool = BrowserTool.AiUserscript() },
        )

        if (siteVisible && !isHome) {
            SiteDialog(
                state = state,
                actions = actions,
                dismiss = { siteVisible = false },
                onOpenTranslate = { activeTool = BrowserTool.Translate },
                onOpenSummary = {
                    activeTool = BrowserTool.PageSummary
                    if (state.tabSummaryState == null ||
                        state.tabSummaryState.url != activeTab.url ||
                        state.tabSummaryState.summaryMarkdown.isBlank() && !state.tabSummaryState.isStreaming
                    ) {
                        actions.onSummaryGenerate(false)
                    }
                },
                onOpenAutofill = { activeTool = BrowserTool.Autofill },
                onOpenAiUserscript = { activeTool = BrowserTool.AiUserscript() },
            )
        }

        LinkContextDialog(state, actions, imageProgress)

        JsPromptDialog(
            request = state.pendingJsDialog,
            actions = actions,
        )

        val context = LocalContext.current
        ClearBrowsingDataDialog(
            visible = clearDataVisible,
            aiCacheEnabled = PluginIds.AI_CACHE_PLUGIN_IDS.any { state.pluginStates[it]?.enabled == true },
            onDismiss = { clearDataVisible = false },
            onConfirm = { selection ->
                actions.onClearBrowsingData(selection)
                actions.onShowToast(context.getString(R.string.toast_browsing_data_cleared))
            },
        )

        val fullscreenView = state.fullscreenVideoView
        if (fullscreenView != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                AndroidView(
                    factory = { context -> FrameLayout(context) },
                    update = { container ->
                        if (container.getChildAt(0) !== fullscreenView) {
                            (fullscreenView.parent as? ViewGroup)?.removeView(fullscreenView)
                            container.removeAllViews()
                            container.addView(
                                fullscreenView,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
internal fun Modifier.browserToolSheetBounds(compact: Boolean): Modifier =
    widthIn(max = 760.dp)
        .fillMaxWidth()
        .yuukaBottomSystemInsets()
        .imePadding()
        .padding(
            horizontal = if (compact) YuukaSpacing.md else YuukaSpacing.xl,
            vertical = if (compact) YuukaSpacing.sm else YuukaSpacing.md,
        )

private val PhoneBarHeight = 50.dp
internal val BrowserWorkspaceState.tabletBarHeight get() = if (groupTabs.size > 1) 88.dp else 48.dp
private val AddressBarHeight = 40.dp
private val AddressBarShadow = 4.dp

@Composable
private fun BoxScope.AddressLoadingBar(progress: Int, isIncognito: Boolean) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val progressFraction by animateFloatAsState(
        targetValue = (progress / 100f).coerceIn(0.05f, 1f),
        animationSpec = motion.effectsTween(180),
        label = "address-progress",
    )
    Box(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = progressFraction.coerceIn(0f, 1f)
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            }
            .height(2.dp)
            .background(if (isIncognito) Color(0xFF9D7BFF) else colors.accent),
    )
}

@Composable
private fun AddressRefresh(loading: Boolean, actions: BrowserWorkspaceActions) {
    DockIconButton(
        icon = if (loading) YuukaIcons.Close else YuukaIcons.Refresh,
        contentDescription = stringResource(if (loading) R.string.common_stop else R.string.common_refresh),
        enabled = true,
        onClick = if (loading) actions.onStopLoading else actions.onReload,
        iconSize = 18.dp,
    )
}

@Composable
private fun BoxScope.AddressTranslateBar(translateState: TabTranslateState) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    if (translateState.totalCount > 0) {
        val fraction by animateFloatAsState(
            targetValue = (translateState.translatedCount.toFloat() / translateState.totalCount).coerceIn(0.05f, 1f),
            animationSpec = motion.effectsTween(220),
            label = "address-translate-progress",
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = fraction
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .height(2.dp)
                .background(colors.accent),
        )
    } else {
        val infinite = rememberInfiniteTransition(label = "address-translate-pulse")
        val pulseAlpha by infinite.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 720),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "address-translate-alpha",
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(2.dp)
                .graphicsLayer { alpha = pulseAlpha }
                .background(colors.accent),
        )
    }
}

@Composable
private fun SiteMenuButtonWithTranslateBadge(
    translateState: TabTranslateState?,
    buttonSize: Dp,
    content: @Composable () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val dotColor = when {
        translateState != null &&
            translateState.phase == TranslatePhase.Ready &&
            translateState.translatedCount > 0 &&
            translateState.displayMode != TranslateDisplayMode.Original -> colors.accent
        translateState?.phase == TranslatePhase.Error -> colors.danger
        else -> null
    }
    Box(contentAlignment = Alignment.Center) {
        content()
        if (translateState?.isTranslating == true) {
            CircularProgressIndicator(
                modifier = Modifier.size(buttonSize + 2.dp),
                strokeWidth = 2.dp,
                color = colors.accent,
                trackColor = Color.Transparent,
            )
        } else if (dotColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-2).dp, y = 2.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(1.5.dp, colors.canvas, CircleShape),
            )
        }
    }
}

@Composable
private fun PhoneTopAddressBar(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onOpenOmnibox: () -> Unit,
    onOpenSite: () -> Unit,
    translateState: TabTranslateState? = null,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val tab = state.activeTab ?: return
    val isIncognito = tab.isIncognito
    val isLoading = tab.isLoading
    val isHttps = tab.url.startsWith("https://", ignoreCase = true)
    val displayTitle = when {
        tab.title.isNotBlank() -> tab.title
        else -> extractDisplayHost(tab.url).ifBlank { stringResource(R.string.browser_loading) }
    }
    val capsuleTint = if (isIncognito) colors.incognitoTint else colors.glassTint

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .yuukaBrowserInsets(topOnly = true)
            .height(PhoneBarHeight)
            .padding(start = YuukaSpacing.md, end = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassCapsule(
            modifier = Modifier.weight(1f).height(AddressBarHeight),
            tint = capsuleTint,
            shadowElevation = AddressBarShadow,
            opticalSheen = true,
        ) {
            Box(modifier = Modifier.fillMaxSize().clickable(role = Role.Button, onClick = onOpenOmnibox)) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = YuukaSpacing.md, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = when {
                                isIncognito -> YuukaIcons.Incognito
                                isHttps -> YuukaIcons.Lock
                                else -> YuukaIcons.Globe
                            },
                            contentDescription = null,
                            tint = when {
                                isHttps -> colors.success
                                isIncognito -> Color(0xFFA78BFA)
                                else -> colors.textMuted
                            },
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        AddressLabel(displayTitle, colors.textPrimary, Modifier.weight(1f))
                    }

                    AddressRefresh(isLoading, actions)
                }

                if (isLoading) {
                    AddressLoadingBar(tab.progress, isIncognito)
                } else if (translateState != null && translateState.isTranslating) {
                    AddressTranslateBar(translateState)
                }
            }
        }
        SiteMenuButtonWithTranslateBadge(
            translateState = translateState,
            buttonSize = AddressBarHeight,
        ) {
            GlassCircleButton(
                icon = YuukaIcons.MenuDots,
                contentDescription = stringResource(R.string.browser_site_info_desc),
                onClick = onOpenSite,
                size = AddressBarHeight,
                tint = capsuleTint,
                shadowElevation = AddressBarShadow,
            )
        }
    }
}

@Composable
private fun AddressLabel(title: String, color: Color, modifier: Modifier) {
    Crossfade(title, modifier, LocalYuukaMotion.current.effectsTween(160), label = "address") {
        Text(it, color = color, style = YuukaType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun BrowserWorkspaceState.hasBackTarget(): Boolean {
    val tab = activeTab ?: return false
    return tab.canGoBack || tab.hasOpener(tabs)
}

private fun BrowserWorkspaceState.hasForwardTarget(): Boolean =
    activeTab?.canGoForward == true

@Composable
internal fun PhoneBottomDock(
    iconTint: Color,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onOpenTabSwitcher: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val tab = state.activeTab
    val isHome = tab?.isHome != false
    val isIncognito = tab?.isIncognito == true
    val homeFraction by animateFloatAsState(
        if (isHome) 1f else 0f, LocalYuukaMotion.current.effectsTween(250), label = "dock-home",
    )
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        if (homeFraction < 1f) {
            Box(
                Modifier.fillMaxWidth().graphicsLayer { alpha = 1f - homeFraction }
                    .background(if (isIncognito) colors.incognitoTint else colors.surface)
                    .yuukaBottomSystemInsets().height(PhoneBarHeight),
            ) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
            }
        }
        val panel = Modifier.yuukaBottomSystemInsets()
            .widthIn(max = 600.dp - 180.dp * homeFraction)
            .fillMaxWidth()
            .padding(horizontal = YuukaSpacing.lg * homeFraction, vertical = YuukaSpacing.sm * homeFraction)
            .height(PhoneBarHeight + (48.dp - PhoneBarHeight) * homeFraction)
        if (homeFraction > 0f) {
            Spacer(
                panel.graphicsLayer { alpha = homeFraction }
                    .yuukaLiquidGlass(
                        shape = YuukaShapes.pill,
                        tint = Color.Transparent,
                        shadowElevation = 8.dp,
                        opticalSheen = true,
                    ),
            )
        }
        Row(
            modifier = panel.padding(horizontal = YuukaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val button = Modifier.weight(1f).fillMaxSize()
            DockIconButton(YuukaIcons.Back, stringResource(R.string.browser_back), state.hasBackTarget(), actions.onGoBack, 22.dp, button, iconTint)
            DockIconButton(YuukaIcons.Forward, stringResource(R.string.browser_forward), state.hasForwardTarget(), actions.onGoForward, 22.dp, button, iconTint)
            DockIconButton(
                icon = YuukaIcons.Home,
                contentDescription = stringResource(R.string.common_home),
                enabled = true,
                onClick = { if (!isHome || state.settings.homeUrl.isNotEmpty()) actions.onGoHome() },
                iconSize = 22.dp,
                modifier = button,
                tint = if (isHome && state.homeWallpaperPath == null) colors.accent else iconTint,
            )
            TabCountButton(state.groupTabs.size, isIncognito, onOpenTabSwitcher, button, iconTint)
            Box(button) {
                DockIconButton(YuukaIcons.MenuLines, stringResource(R.string.browser_menu), true, onOpenMenu, 22.dp, Modifier.fillMaxSize(), iconTint)
                if (state.scriptUpdates > 0) {
                    Box(
                        Modifier.align(Alignment.Center).offset(x = 11.dp, y = (-10).dp)
                            .size(6.dp).clip(CircleShape).background(colors.accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun TabletTopChrome(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onOpenOmnibox: () -> Unit,
    onOpenTabSwitcher: () -> Unit,
    onOpenSite: () -> Unit,
    onOpenMenu: () -> Unit,
    translateState: TabTranslateState? = null,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val activeTab = state.activeTab
    val isHome = activeTab?.isHome != false
    val isIncognito = activeTab?.isIncognito == true
    val isLoading = activeTab?.isLoading == true
    val barTint = if (isIncognito) colors.incognitoTint else colors.glassStrong
    val tabs = state.groupTabs
    val scroll = rememberLazyListState()
    LaunchedEffect(activeTab?.id, tabs.size) {
        val index = tabs.indexOfFirst { it.id == activeTab?.id }
        val layout = scroll.layoutInfo
        val visible = layout.visibleItemsInfo.any {
            it.index == index && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset
        }
        if (tabs.size > 1 && index >= 0 && !visible) scroll.scrollToItem(index)
    }

    Column(
        modifier = Modifier.fillMaxWidth().yuukaBrowserInsets(topOnly = true)
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassCapsule(tint = barTint, shadowElevation = 4.dp) {
                Row(Modifier.height(40.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    DockIconButton(
                        icon = YuukaIcons.Back,
                        contentDescription = stringResource(R.string.browser_back),
                        enabled = state.hasBackTarget(),
                        onClick = actions.onGoBack,
                    )
                    DockIconButton(
                        icon = YuukaIcons.Forward,
                        contentDescription = stringResource(R.string.browser_forward),
                        enabled = state.hasForwardTarget(),
                        onClick = actions.onGoForward,
                    )
                    DockIconButton(
                        icon = YuukaIcons.Home,
                        contentDescription = stringResource(R.string.common_home),
                        enabled = !isHome || state.settings.homeUrl.isNotEmpty(),
                        onClick = actions.onGoHome,
                    )
                    val accountSyncLabel = stringResource(R.string.common_account_sync)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = accountSyncLabel) { actions.onOpenRoute(AppRoute.ProfileSync) },
                    ) {
                        AccountAvatarBadge(
                            account = state.activeAccount,
                            size = 30.dp,
                        )
                    }
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                GlassCapsule(Modifier.widthIn(max = 600.dp).fillMaxWidth().height(40.dp), barTint, 4.dp) {
                    val isHttps = !isHome && activeTab.url.startsWith("https://", ignoreCase = true)
                    val omniboxLabel = when {
                        isHome -> stringResource(R.string.browser_search_placeholder)
                        else -> extractDisplayHost(activeTab.url).ifBlank { activeTab.title }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(role = Role.Button, onClick = onOpenOmnibox)
                            .padding(start = YuukaSpacing.md, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isIncognito) {
                            Icon(YuukaIcons.Incognito, stringResource(R.string.common_incognito), Modifier.size(18.dp), tint = colors.textPrimary)
                        } else if (isHome) {
                            SearchEngineLogo(state.settings.searchEngine)
                        } else {
                            Icon(
                                imageVector = if (isHttps) YuukaIcons.Lock else YuukaIcons.Globe,
                                contentDescription = null,
                                tint = if (isHttps) colors.success else colors.textMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        AddressLabel(omniboxLabel, if (isHome) colors.textMuted else colors.textPrimary, Modifier.weight(1f))
                        if (!isHome) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(YuukaShapes.pill)
                                    .clickable(role = Role.Button, onClick = actions.onToggleBookmark),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (state.isCurrentPageBookmarked) {
                                        YuukaIcons.BookmarkFilled
                                    } else {
                                        YuukaIcons.Bookmark
                                    },
                                    contentDescription = stringResource(R.string.menu_bookmark_page),
                                    tint = if (state.isCurrentPageBookmarked) colors.accent else colors.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(YuukaShapes.pill)
                                .clickable(role = Role.Button, onClick = actions.onToggleDesktopUa),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Desktop,
                                contentDescription = stringResource(R.string.browser_desktop_ua_desc),
                                tint = if (activeTab?.isDesktopUa == true) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        if (!isHome) AddressRefresh(isLoading, actions)
                    }
                    if (isLoading) {
                        AddressLoadingBar(activeTab.progress, isIncognito)
                    } else if (!isHome && translateState != null && translateState.isTranslating) {
                        AddressTranslateBar(translateState)
                    }
                }
            }
            GlassCapsule(tint = barTint, shadowElevation = 4.dp) {
                Row(Modifier.height(40.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SiteMenuButtonWithTranslateBadge(
                        translateState = if (isHome) null else translateState,
                        buttonSize = 38.dp,
                    ) {
                        DockIconButton(YuukaIcons.MenuDots, stringResource(R.string.browser_site_info_desc), !isHome, onOpenSite)
                    }
                    DockIconButton(YuukaIcons.Plus, stringResource(R.string.common_new_tab), true, {
                        actions.onCreateTab(null, isIncognito)
                    })
                    TabCountButton(
                        count = state.groupTabs.size,
                        isIncognito = isIncognito,
                        onClick = onOpenTabSwitcher,
                    )
                    DockIconButton(
                        icon = YuukaIcons.MenuLines,
                        contentDescription = stringResource(R.string.browser_menu),
                        enabled = true,
                        onClick = onOpenMenu,
                    )
                }
            }
        }
        if (tabs.size <= 1) return@Column
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(36.dp).clip(YuukaShapes.pill)
                .background(if (isIncognito) colors.incognitoTint else colors.surfaceSunken)
                .padding(2.dp),
        ) {
            val width = (maxWidth / tabs.size.coerceAtLeast(1)).coerceAtLeast(144.dp)
            LazyRow(state = scroll) {
                items(tabs, key = { it.id }) { tab ->
                    TabletTabPill(
                        tab = tab,
                        width = width,
                        selected = tab.id == activeTab?.id,
                        onSelect = { actions.onSelectTab(tab.id) },
                        onClose = { actions.onCloseTab(tab.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TabletTabPill(
    tab: BrowserTabState,
    width: Dp,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val host = remember(tab.url) { extractDisplayHost(tab.url) }
    val title = tab.title.ifBlank {
        when {
            tab.isHome -> stringResource(R.string.common_home)
            host.isNotBlank() -> host
            else -> stringResource(R.string.common_new_tab)
        }
    }
    Box(
        Modifier.width(width).fillMaxHeight().clip(YuukaShapes.pill)
            .background(if (selected) colors.glassSelected else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onSelect),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxHeight().padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            TabFaviconBadge(tab = tab, isActive = selected, activeAccent = colors.accent, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                text = title,
                color = if (selected) colors.textPrimary else colors.textSecondary,
                style = YuukaType.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Box(
            modifier = Modifier.align(Alignment.CenterEnd).size(32.dp)
                .clip(YuukaShapes.pill).clickable(role = Role.Button, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YuukaIcons.Close,
                contentDescription = stringResource(R.string.browser_close_tab),
                tint = colors.textSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun DockIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    iconSize: Dp = 20.dp,
    modifier: Modifier = Modifier,
    tint: Color = LocalYuukaColors.current.textPrimary,
) {
    Box(
        modifier = modifier
            .size(38.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.34f }
            .clip(YuukaShapes.pill)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun TabCountButton(
    count: Int,
    isIncognito: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalYuukaColors.current.textPrimary,
) {
    val borderColor = if (isIncognito) Color(0xFF9D7BFF) else tint
    val label = if (count > 99) "99+" else count.toString()

    Box(
        modifier = modifier
            .size(40.dp)
            .clip(YuukaShapes.pill)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .border(1.85.dp, borderColor, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = borderColor,
                fontSize = if (count > 99) 8.sp else 10.5.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FindInPageBar(
    query: String,
    matchIndex: Int,
    matchCount: Int,
    onQueryChange: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    GlassCapsule(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(50.dp),
        tint = colors.glassStrong,
        shadowElevation = 16.dp,
        opticalSheen = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = YuukaSpacing.md, end = YuukaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = YuukaIcons.Search,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(YuukaSpacing.sm))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.common_find_in_page),
                        color = colors.textMuted,
                        style = YuukaType.label,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = YuukaType.body.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onNext() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (query.isNotEmpty()) {
                ValueChip(
                    text = "$matchIndex/$matchCount",
                    modifier = Modifier.padding(horizontal = YuukaSpacing.xs),
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(enabled = matchCount > 0, role = Role.Button, onClick = onPrevious),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.ChevronRight,
                    contentDescription = stringResource(R.string.browser_find_prev),
                    tint = if (matchCount > 0) colors.textPrimary else colors.textMuted,
                    modifier = Modifier
                        .size(17.dp)
                        .graphicsLayer { rotationZ = -90f },
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(enabled = matchCount > 0, role = Role.Button, onClick = onNext),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.ChevronRight,
                    contentDescription = stringResource(R.string.browser_find_next),
                    tint = if (matchCount > 0) colors.textPrimary else colors.textMuted,
                    modifier = Modifier
                        .size(17.dp)
                        .graphicsLayer { rotationZ = 90f },
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.browser_find_close),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun JsPromptDialog(
    request: WebJsDialogRequest?,
    actions: BrowserWorkspaceActions,
) {
    val colors = LocalYuukaColors.current
    val req = request ?: return
    var promptValue by remember(req) { mutableStateOf(req.defaultValue) }
    val host = remember(req.url) { extractDisplayHost(req.url) }

    val cancel = {
        req.onCancel()
        actions.onDismissJsDialog()
    }
    val confirm = {
        req.onConfirm(if (req.type == WebJsDialogType.Prompt) promptValue else null)
        actions.onDismissJsDialog()
    }

    GlassDialog(
        visible = true,
        onDismissRequest = cancel,
    ) {
        if (host.isNotBlank()) {
            ValueChip(text = host)
            Spacer(Modifier.height(YuukaSpacing.sm))
        }
        Text(
            text = req.message,
            color = colors.textPrimary,
            style = YuukaType.body,
        )
        if (req.type == WebJsDialogType.Prompt) {
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassTextField(
                value = promptValue,
                onValueChange = { promptValue = it },
                placeholder = "",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { confirm() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(YuukaSpacing.lg))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            if (req.type != WebJsDialogType.Alert) {
                GlassButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = cancel,
                    tone = GlassButtonTone.Tonal,
                    modifier = Modifier.weight(1f),
                )
            }
            GlassButton(
                text = stringResource(R.string.common_ok),
                onClick = confirm,
                tone = GlassButtonTone.Primary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
