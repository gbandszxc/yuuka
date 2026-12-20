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
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.viewinterop.AndroidView
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.WebJsDialogRequest
import com.github.gbandszxc.yuuka.browser.WebJsDialogType
import com.github.gbandszxc.yuuka.plugin.ReaderArticle
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.ClearBrowsingDataDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCapsule
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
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
    var tabSwitcherVisible by remember { mutableStateOf(false) }
    var siteVisible by remember(activeTab?.id, activeTab?.url) { mutableStateOf(false) }
    var menuSheetVisible by remember { mutableStateOf(false) }
    var menuSheetClosing by remember { mutableStateOf(false) }
    var menuOpenRequest by remember { mutableIntStateOf(0) }
    var findBarVisible by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var readerVisible by remember { mutableStateOf(false) }
    var readerLoading by remember { mutableStateOf(false) }
    var readerArticle by remember { mutableStateOf<ReaderArticle?>(null) }
    var devToolsVisible by remember { mutableStateOf(false) }
    var devToolsInitialTab by remember { mutableIntStateOf(0) }
    var clearDataVisible by remember { mutableStateOf(false) }

    LaunchedEffect(activeTab?.id, isHome) {
        if (findBarVisible) {
            actions.onClearFindInPage()
            findBarVisible = false
            findQuery = ""
        }
        if (isHome && readerVisible) {
            readerVisible = false
        }
    }

    val otherModalOpen = omniboxVisible ||
        tabSwitcherVisible || siteVisible ||
        readerVisible ||
        devToolsVisible ||
        clearDataVisible ||
        state.pendingLinkContext != null ||
        state.pendingJsDialog != null
    val menuBackdropProgress by animateFloatAsState(
        targetValue = if (menuSheetVisible && !menuSheetClosing) 1f else 0f,
        animationSpec = motion.effectsTween(180),
        label = "menu-backdrop",
    )
    val menuModalOpen = menuSheetVisible && !menuSheetClosing
    val anyModalOpen = otherModalOpen || menuModalOpen
    val chromeModalOpen = omniboxVisible ||
        tabSwitcherVisible ||
        menuModalOpen ||
        siteVisible ||
        readerVisible ||
        devToolsVisible ||
        clearDataVisible ||
        state.pendingLinkContext != null ||
        state.pendingJsDialog != null

    BackHandler(
        enabled = state.fullscreenVideoView != null ||
            findBarVisible,
    ) {
        when {
            state.fullscreenVideoView != null -> actions.onExitFullscreenVideo()
            findBarVisible -> {
                actions.onClearFindInPage()
                findBarVisible = false
                findQuery = ""
            }
        }
    }

    val colors = LocalYuukaColors.current
    val wallpaper = if (isHome && state.homeWallpaperPath != null) {
        androidx.compose.runtime.key(state.homeWallpaperPath, state.settings.wallpaper.updatedAt) {
            produceState<Bitmap?>(null) {
                value = decodeHomeImage { ImageDecoder.createSource(File(state.homeWallpaperPath)) }
            }.value
        }
    } else null
    val mode = state.settings.homeTextColor
    val opacity = state.settings.wallpaper.opacity
    val contentColor = remember(wallpaper, mode, opacity, colors.canvas, colors.textPrimary) {
        wallpaper?.homeTextColor(mode, colors.canvas, opacity) ?: mode.onCanvas(colors.textPrimary)
    }
    val webTopClearance = if (state.isCompactWidth) PhoneBarHeight else state.tabletBarHeight
    val webBottomClearance = if (state.isCompactWidth) PhoneBarHeight else 0.dp

    Box(modifier = modifier.fillMaxSize().background(colors.canvas)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .yuukaModalBackdropBlur(if (otherModalOpen) 1f else menuBackdropProgress),
        ) {
            var pullProgress by remember { mutableStateOf(0f) }
            AndroidView(
                factory = { context -> WebRefreshContainer(context) { pullProgress = it } },
                update = { container ->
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
                    .yuukaBrowserInsets()
                    .padding(
                        top = webTopClearance,
                        bottom = webBottomClearance,
                    ),
            )
            WebRefreshIndicator(webTopClearance) { pullProgress }

            if (isHome) {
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
                    modifier = Modifier.fillMaxSize(),
                )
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
                        onOpenTabSwitcher = {
                            actions.onCaptureThumbnail()
                            tabSwitcherVisible = true
                        },
                        onOpenMenu = {
                            menuSheetVisible = true
                            menuOpenRequest++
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
                        onOpenTabSwitcher = {
                            actions.onCaptureThumbnail()
                            tabSwitcherVisible = true
                        },
                        onOpenSite = { siteVisible = true },
                        onOpenMenu = {
                            menuSheetVisible = true
                            menuOpenRequest++
                        },
                    )
                }
            }

            AnimatedVisibility(
                visible = findBarVisible && !isHome && !anyModalOpen,
                enter = fadeIn(motion.effectsTween(160)) + slideInVertically(
                    animationSpec = motion.spatialSpring<IntOffset>(),
                    initialOffsetY = { -it / 2 },
                ),
                exit = fadeOut(motion.effectsTween(120)) + slideOutVertically(
                    animationSpec = motion.spatialSpring<IntOffset>(),
                    targetOffsetY = { -it / 2 },
                ),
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
            scannedText = scannedText,
            state = state,
            actions = actions,
            onDismiss = {
                omniboxVisible = false
                scannedText = ""
            },
        )

        TabSwitcherOverlay(
            visible = tabSwitcherVisible,
            state = state,
            actions = actions,
            onDismiss = { tabSwitcherVisible = false },
        )

        BrowserMenuSheet(
            visible = menuSheetVisible,
            openRequest = menuOpenRequest,
            state = state,
            actions = actions,
            onDismiss = { menuSheetVisible = false },
            onClosingChanged = { menuSheetClosing = it },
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
            onOpenDevTools = { initialTab ->
                devToolsInitialTab = initialTab
                devToolsVisible = true
            },
            onOpenHomeCustomize = actions.onEditHome,
            onOpenClearData = { clearDataVisible = true },
        )

        ReaderOverlay(
            visible = readerVisible,
            loading = readerLoading,
            article = readerArticle,
            onDismiss = { readerVisible = false },
        )

        DevToolsSheet(
            visible = devToolsVisible,
            initialTab = devToolsInitialTab,
            state = state,
            actions = actions,
            onDismiss = { devToolsVisible = false },
        )

        if (siteVisible && !isHome) {
            SiteDialog(state, actions) { siteVisible = false }
        }

        LinkContextDialog(state, actions)

        JsPromptDialog(
            request = state.pendingJsDialog,
            actions = actions,
        )

        val context = LocalContext.current
        ClearBrowsingDataDialog(
            visible = clearDataVisible,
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

private val PhoneBarHeight = 50.dp
internal val BrowserWorkspaceState.tabletBarHeight get() = if (groupTabs.size > 1) 88.dp else 48.dp
private val AddressBarHeight = 40.dp
private val AddressBarShadow = 4.dp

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
private fun PhoneTopAddressBar(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onOpenOmnibox: () -> Unit,
    onOpenSite: () -> Unit,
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
                        Text(
                            text = displayTitle,
                            color = colors.textPrimary,
                            style = YuukaType.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    AddressRefresh(isLoading, actions)
                }

                if (isLoading) {
                    val progressFraction by animateFloatAsState(
                        targetValue = (tab.progress / 100f).coerceIn(0.05f, 1f),
                        animationSpec = motion.effectsTween(180),
                        label = "phone-progress",
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                            .height(2.dp)
                            .background(if (isIncognito) Color(0xFF9D7BFF) else colors.accent),
                    )
                }
            }
        }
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

private fun BrowserWorkspaceState.hasBackTarget(): Boolean {
    val tab = activeTab ?: return false
    return !tab.isHome && (tab.canGoBack || tab.hasOpener(tabs) || tab.url.isNotBlank())
}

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
    val panel = if (isHome) {
        Modifier
            .yuukaBottomSystemInsets()
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm)
            .height(48.dp)
            .yuukaLiquidGlass(
                shape = YuukaShapes.pill,
                tint = Color.Transparent,
                shadowElevation = 8.dp,
                opticalSheen = true,
            )
            .clip(YuukaShapes.pill)
    } else {
        Modifier
            .fillMaxWidth()
            .background(if (isIncognito) colors.incognitoTint else colors.surface)
            .yuukaBottomSystemInsets()
            .height(PhoneBarHeight)
    }

    Box(modifier = panel) {
        if (!isHome) HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = YuukaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val button = Modifier.weight(1f).fillMaxSize()
            DockIconButton(YuukaIcons.Back, stringResource(R.string.browser_back), state.hasBackTarget(), actions.onGoBack, 22.dp, button, iconTint)
            DockIconButton(YuukaIcons.Forward, stringResource(R.string.browser_forward), tab?.canGoForward == true, actions.onGoForward, 22.dp, button, iconTint)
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
                        enabled = activeTab?.canGoForward == true,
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
                        Text(
                            text = omniboxLabel,
                            color = if (isHome) colors.textMuted else colors.textPrimary,
                            style = YuukaType.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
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
                        val progressFraction by animateFloatAsState(
                            targetValue = (activeTab.progress / 100f).coerceIn(0.05f, 1f),
                            animationSpec = motion.effectsTween(180),
                            label = "tablet-progress",
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                                .height(2.dp)
                                .background(if (isIncognito) Color(0xFF9D7BFF) else colors.accent),
                        )
                    }
                }
            }
            GlassCapsule(tint = barTint, shadowElevation = 4.dp) {
                Row(Modifier.height(40.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    DockIconButton(YuukaIcons.MenuDots, stringResource(R.string.browser_site_info_desc), !isHome, onOpenSite)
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
            val faviconBitmap = remember(tab.favicon) { tab.favicon?.asImageBitmap() }
            if (faviconBitmap != null && !tab.isHome) {
                Image(
                    bitmap = faviconBitmap,
                    contentDescription = null,
                    modifier = Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            } else {
                Icon(
                    imageVector = when {
                        tab.isHome -> YuukaIcons.Home
                        tab.isIncognito -> YuukaIcons.Incognito
                        else -> YuukaIcons.Globe
                    },
                    contentDescription = null,
                    tint = if (selected) colors.accent else colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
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
