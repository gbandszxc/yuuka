package com.github.gbandszxc.yuuka.ui.browser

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.WebJsDialogRequest
import com.github.gbandszxc.yuuka.browser.WebJsDialogType
import com.github.gbandszxc.yuuka.browser.WebLinkContextTarget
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
import com.github.gbandszxc.yuuka.ui.theme.yuukaModalBackdropBlur
import com.github.gbandszxc.yuuka.ui.theme.yuukaSystemBarCutoutInsets
import com.github.gbandszxc.yuuka.ui.theme.yuukaTopSystemInsets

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
    val isIncognito = activeTab?.isIncognito == true

    var omniboxVisible by remember { mutableStateOf(false) }
    var tabSwitcherVisible by remember { mutableStateOf(false) }
    var menuSheetVisible by remember { mutableStateOf(false) }
    var findBarVisible by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var readerVisible by remember { mutableStateOf(false) }
    var readerLoading by remember { mutableStateOf(false) }
    var readerArticle by remember { mutableStateOf<ReaderArticle?>(null) }
    var devToolsVisible by remember { mutableStateOf(false) }
    var devToolsInitialTab by remember { mutableIntStateOf(0) }
    var homeCustomizeVisible by remember { mutableStateOf(false) }
    var clearDataVisible by remember { mutableStateOf(false) }
    var accountSwitcherVisible by remember { mutableStateOf(false) }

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

    val anyModalOpen = omniboxVisible ||
        tabSwitcherVisible ||
        menuSheetVisible ||
        readerVisible ||
        devToolsVisible ||
        homeCustomizeVisible ||
        clearDataVisible ||
        accountSwitcherVisible ||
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
    val webTopClearance by androidx.compose.animation.core.animateDpAsState(
        targetValue = when {
            !state.isCompactWidth && state.toolbarVisible && !isHome -> 108.dp
            state.isCompactWidth && state.toolbarVisible && !isHome -> 56.dp
            else -> 0.dp
        },
        animationSpec = motion.effectsTween(220),
        label = "web-top-clearance",
    )
    val webBottomClearance by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (state.isCompactWidth && state.toolbarVisible && !isHome) 52.5.dp else 0.dp,
        animationSpec = motion.effectsTween(220),
        label = "web-bottom-clearance",
    )

    Box(modifier = modifier.fillMaxSize().background(colors.canvas)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .yuukaModalBackdropBlur(anyModalOpen),
        ) {
            AndroidView(
                factory = { context -> FrameLayout(context) },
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
                    .yuukaSystemBarCutoutInsets()
                    .padding(
                        top = webTopClearance.coerceAtLeast(0.dp),
                        bottom = webBottomClearance.coerceAtLeast(0.dp),
                    ),
            )

            if (isHome) {
                HomePage(
                    state = state,
                    onOpenOmnibox = { omniboxVisible = true },
                    onOpenHomeCustomize = { homeCustomizeVisible = true },
                    onOpenAccountSwitcher = { accountSwitcherVisible = true },
                    actions = actions,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (state.isCompactWidth) {
                AnimatedVisibility(
                    visible = !isHome && state.toolbarVisible && !anyModalOpen && !findBarVisible,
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
                        onOpenMenu = { menuSheetVisible = true },
                    )
                }

                AnimatedVisibility(
                    visible = (state.toolbarVisible || isHome) && !anyModalOpen && !findBarVisible,
                    enter = motion.dockRevealEnter(),
                    exit = motion.dockHideExit(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    PhoneBottomDock(
                        state = state,
                        actions = actions,
                        onOpenTabSwitcher = {
                            actions.onCaptureThumbnail()
                            tabSwitcherVisible = true
                        },
                        onOpenMenu = { menuSheetVisible = true },
                    )
                }

                AnimatedVisibility(
                    visible = !state.toolbarVisible && !isHome && !anyModalOpen && !findBarVisible,
                    enter = fadeIn(motion.effectsTween(160)),
                    exit = fadeOut(motion.effectsTween(120)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 8.dp),
                ) {
                    ToolbarRevealHandle(
                        pointUp = true,
                        onClick = { actions.onToggleToolbar(true) },
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = (state.toolbarVisible || isHome) && !anyModalOpen,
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
                        onOpenMenu = { menuSheetVisible = true },
                        onOpenAccountSwitcher = { accountSwitcherVisible = true },
                    )
                }

                AnimatedVisibility(
                    visible = !state.toolbarVisible && !isHome && !anyModalOpen && !findBarVisible,
                    enter = fadeIn(motion.effectsTween(160)),
                    exit = fadeOut(motion.effectsTween(120)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .yuukaTopSystemInsets()
                        .padding(top = 6.dp),
                ) {
                    ToolbarRevealHandle(
                        pointUp = false,
                        onClick = { actions.onToggleToolbar(true) },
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
                    .yuukaTopSystemInsets()
                    .padding(
                        top = if (state.isCompactWidth) YuukaSpacing.sm else 108.dp,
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
            state = state,
            actions = actions,
            onDismiss = { omniboxVisible = false },
        )

        TabSwitcherOverlay(
            visible = tabSwitcherVisible,
            state = state,
            actions = actions,
            onDismiss = { tabSwitcherVisible = false },
        )

        BrowserMenuSheet(
            visible = menuSheetVisible,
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
            onOpenDevTools = { initialTab ->
                devToolsInitialTab = initialTab
                devToolsVisible = true
            },
            onOpenHomeCustomize = { homeCustomizeVisible = true },
            onOpenClearData = { clearDataVisible = true },
            onOpenAccountSwitcher = { accountSwitcherVisible = true },
        )

        AccountSwitcherSheet(
            visible = accountSwitcherVisible,
            accounts = state.accounts,
            activeAccount = state.activeAccount,
            isCompactWidth = state.isCompactWidth,
            onSelectAccount = actions.onSwitchAccount,
            onCreateAccount = actions.onCreateAccount,
            onManageAccounts = { actions.onOpenRoute(AppRoute.ProfileSync) },
            onDismiss = { accountSwitcherVisible = false },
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

        LinkContextDialog(
            target = state.pendingLinkContext,
            isIncognito = isIncognito,
            actions = actions,
        )

        JsPromptDialog(
            request = state.pendingJsDialog,
            actions = actions,
        )

        HomeCustomizationDialog(
            visible = homeCustomizeVisible,
            settings = state.settings,
            hasWallpaper = !state.homeWallpaperPath.isNullOrBlank(),
            onSaveWallpaperBytes = actions.onSaveHomeWallpaper,
            onClearWallpaper = actions.onClearHomeWallpaper,
            onUpdateSettings = actions.onUpdateSettings,
            onShowToast = actions.onShowToast,
            onDismiss = { homeCustomizeVisible = false },
        )

        ClearBrowsingDataDialog(
            visible = clearDataVisible,
            onDismiss = { clearDataVisible = false },
            onConfirm = { selection ->
                actions.onClearBrowsingData(selection)
                actions.onShowToast("已清除所选浏览数据")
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
private fun PhoneTopAddressBar(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onOpenOmnibox: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val tab = state.activeTab ?: return
    val isIncognito = tab.isIncognito
    val isLoading = tab.isLoading
    val isHttps = tab.url.startsWith("https://", ignoreCase = true)
    val displayTitle = when {
        tab.title.isNotBlank() -> tab.title
        else -> extractDisplayHost(tab.url).ifBlank { "正在加载" }
    }
    val scriptBadgeCount = state.menuCommands.size
    val capsuleTint = if (isIncognito) colors.incognitoTint else colors.glassStrong

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .yuukaTopSystemInsets()
            .padding(horizontal = YuukaSpacing.md, vertical = 4.dp),
    ) {
        GlassCapsule(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            tint = capsuleTint,
            shadowElevation = 10.dp,
            opticalSheen = true,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = YuukaSpacing.md, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(YuukaShapes.pill)
                            .clickable(role = Role.Button, onClick = onOpenOmnibox),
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

                    if (state.enabledUserscripts.isNotEmpty() || scriptBadgeCount > 0) {
                        Spacer(Modifier.width(4.dp))
                        Row(
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .background(colors.accentSoft)
                                .clickable(role = Role.Button, onClick = onOpenMenu)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Script,
                                contentDescription = "油猴脚本",
                                tint = colors.accent,
                                modifier = Modifier.size(12.dp),
                            )
                            if (scriptBadgeCount > 0) {
                                Text(
                                    text = "$scriptBadgeCount",
                                    color = colors.accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 12.sp,
                                )
                            }
                        }
                    }

                    DockIconButton(
                        icon = if (isLoading) YuukaIcons.Close else YuukaIcons.Refresh,
                        contentDescription = if (isLoading) "停止" else "刷新",
                        enabled = true,
                        onClick = { if (isLoading) actions.onStopLoading() else actions.onReload() },
                    )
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
    }
}

private fun BrowserWorkspaceState.hasBackTarget(): Boolean {
    val tab = activeTab ?: return false
    return tab.canGoBack || (tab.openerTabId != null && tabs.any { it.id == tab.openerTabId })
}

@Composable
private fun PhoneBottomDock(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onOpenTabSwitcher: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val tab = state.activeTab
    val isHome = tab?.isHome != false
    val isIncognito = tab?.isIncognito == true
    val dockColor = when {
        isIncognito -> colors.incognitoTint.copy(alpha = 0.92f)
        isHome && !state.homeWallpaperPath.isNullOrBlank() -> colors.glassTint.copy(alpha = 0.72f)
        else -> colors.glassStrong
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(dockColor),
    ) {
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .height(52.dp)
                .padding(horizontal = YuukaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                DockIconButton(
                    icon = YuukaIcons.Back,
                    contentDescription = "后退",
                    enabled = state.hasBackTarget(),
                    onClick = actions.onGoBack,
                    iconSize = 22.dp,
                )
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                DockIconButton(
                    icon = YuukaIcons.Forward,
                    contentDescription = "前进",
                    enabled = tab?.canGoForward == true,
                    onClick = actions.onGoForward,
                    iconSize = 22.dp,
                )
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(YuukaShapes.pill)
                        .clickable(
                            enabled = !isHome,
                            role = Role.Button,
                            onClick = actions.onGoHome,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Home,
                        contentDescription = "主页",
                        tint = if (isHome) colors.accent else colors.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                TabCountButton(
                    count = state.tabs.size,
                    isIncognito = isIncognito,
                    onClick = onOpenTabSwitcher,
                )
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(YuukaShapes.pill)
                        .clickable(role = Role.Button, onClick = onOpenMenu),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.MenuLines,
                        contentDescription = "菜单",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                    if (state.menuCommands.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 7.dp, end = 6.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.accent),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun TabletTopChrome(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onOpenOmnibox: () -> Unit,
    onOpenTabSwitcher: () -> Unit,
    onOpenMenu: () -> Unit,
    onOpenAccountSwitcher: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val activeTab = state.activeTab
    val isHome = activeTab?.isHome != false
    val isIncognito = activeTab?.isIncognito == true
    val isLoading = activeTab?.isLoading == true
    val barTint = if (isIncognito) colors.incognitoTint else colors.glassStrong

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .yuukaTopSystemInsets()
            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            if (isIncognito) {
                ValueChip(
                    text = "无痕",
                    tint = colors.incognitoTint,
                    textColor = colors.textPrimary,
                )
            }
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                items(state.tabs, key = { it.id }) { tab ->
                    TabletTabPill(
                        tab = tab,
                        selected = tab.id == activeTab?.id,
                        onSelect = { actions.onSelectTab(tab.id) },
                        onClose = { actions.onCloseTab(tab.id) },
                    )
                }
            }
            GlassCircleButton(
                icon = YuukaIcons.Plus,
                contentDescription = "新建标签页",
                onClick = { actions.onCreateTab(null, isIncognito) },
                size = 36.dp,
                tint = barTint,
                shadowElevation = 8.dp,
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenAccountSwitcher),
            ) {
                AccountAvatarBadge(
                    account = state.activeAccount,
                    size = 34.dp,
                )
            }
        }

        GlassCapsule(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            tint = barTint,
            shadowElevation = 14.dp,
            opticalSheen = true,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    DockIconButton(
                        icon = YuukaIcons.Back,
                        contentDescription = "后退",
                        enabled = state.hasBackTarget(),
                        onClick = actions.onGoBack,
                    )
                    DockIconButton(
                        icon = YuukaIcons.Forward,
                        contentDescription = "前进",
                        enabled = activeTab?.canGoForward == true,
                        onClick = actions.onGoForward,
                    )
                    DockIconButton(
                        icon = if (isLoading) YuukaIcons.Close else YuukaIcons.Refresh,
                        contentDescription = if (isLoading) "停止" else "刷新",
                        enabled = !isHome,
                        onClick = { if (isLoading) actions.onStopLoading() else actions.onReload() },
                    )
                    DockIconButton(
                        icon = YuukaIcons.Home,
                        contentDescription = "主页",
                        enabled = !isHome,
                        onClick = actions.onGoHome,
                    )

                    val isHttps = !isHome && activeTab.url.startsWith("https://", ignoreCase = true)
                    val omniboxLabel = when {
                        isHome -> "搜索或输入网址"
                        activeTab.url.isNotBlank() -> activeTab.url
                        else -> activeTab.title
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .padding(horizontal = YuukaSpacing.xs)
                            .clip(YuukaShapes.pill)
                            .background(colors.surfaceSunken.copy(alpha = 0.65f))
                            .clickable(role = Role.Button, onClick = onOpenOmnibox)
                            .padding(start = YuukaSpacing.md, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = when {
                                isHome -> YuukaIcons.Search
                                isHttps -> YuukaIcons.Lock
                                else -> YuukaIcons.Globe
                            },
                            contentDescription = null,
                            tint = if (isHttps) colors.success else colors.textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        Text(
                            text = omniboxLabel,
                            color = if (isHome) colors.textMuted else colors.textPrimary,
                            style = YuukaType.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.enabledUserscripts.isNotEmpty() || state.menuCommands.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(YuukaShapes.pill)
                                    .background(colors.accentSoft)
                                    .clickable(role = Role.Button, onClick = onOpenMenu)
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = YuukaIcons.Script,
                                    contentDescription = "油猴脚本",
                                    tint = colors.accent,
                                    modifier = Modifier.size(13.dp),
                                )
                                if (state.menuCommands.isNotEmpty()) {
                                    Text(
                                        text = "${state.menuCommands.size}",
                                        color = colors.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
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
                                    contentDescription = "收藏",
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
                                contentDescription = "桌面版 UA",
                                tint = if (activeTab?.isDesktopUa == true) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    TabCountButton(
                        count = state.tabs.size,
                        isIncognito = isIncognito,
                        onClick = onOpenTabSwitcher,
                    )
                    DockIconButton(
                        icon = YuukaIcons.MenuLines,
                        contentDescription = "菜单",
                        enabled = true,
                        onClick = onOpenMenu,
                    )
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
    }
}

@Composable
private fun TabletTabPill(
    tab: BrowserTabState,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val host = remember(tab.url) { extractDisplayHost(tab.url) }
    val title = tab.title.ifBlank {
        when {
            tab.isHome -> "主页"
            host.isNotBlank() -> host
            else -> "新标签页"
        }
    }
    val borderColor = when {
        selected && tab.isIncognito -> Color(0xFF8B5CF6)
        selected -> colors.accent
        else -> colors.divider
    }

    GlassCapsule(
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 124.dp, max = 216.dp)
            .border(
                width = if (selected) 1.25.dp else 0.75.dp,
                color = borderColor,
                shape = YuukaShapes.pill,
            ),
        tint = if (selected) colors.glassSelected else colors.glassTint,
        shadowElevation = if (selected) 8.dp else 4.dp,
        opticalSheen = selected,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .clickable(role = Role.Tab, onClick = onSelect)
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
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
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Close,
                    contentDescription = "关闭标签页",
                    tint = colors.textMuted,
                    modifier = Modifier.size(12.dp),
                )
            }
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
) {
    val colors = LocalYuukaColors.current
    Box(
        modifier = Modifier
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
            tint = colors.textPrimary,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun TabCountButton(
    count: Int,
    isIncognito: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val borderColor = if (isIncognito) Color(0xFF9D7BFF) else colors.textPrimary
    val label = if (count > 99) "99+" else count.toString()

    Box(
        modifier = Modifier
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
private fun ToolbarRevealHandle(
    pointUp: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCapsule(
        modifier = Modifier
            .width(68.dp)
            .height(26.dp),
        tint = colors.glassTint.copy(alpha = 0.82f),
        shadowElevation = 6.dp,
        opticalSheen = false,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YuukaIcons.ChevronRight,
                contentDescription = "显示工具栏",
                tint = colors.textSecondary,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = if (pointUp) -90f else 90f },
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
                        text = "页内查找",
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
                    contentDescription = "上一个",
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
                    contentDescription = "下一个",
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
                    contentDescription = "关闭页内查找",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun LinkContextDialog(
    target: WebLinkContextTarget?,
    isIncognito: Boolean,
    actions: BrowserWorkspaceActions,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    val currentTarget = target ?: return
    val linkUrl = currentTarget.linkUrl?.takeIf { it.isNotBlank() }
    val imageUrl = currentTarget.imageUrl?.takeIf { it.isNotBlank() }
    val headerText = currentTarget.title.ifBlank { linkUrl ?: imageUrl.orEmpty() }

    GlassDialog(
        visible = true,
        onDismissRequest = actions.onDismissLinkContext,
    ) {
        Text(
            text = headerText,
            color = colors.textPrimary,
            style = YuukaType.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(YuukaSpacing.md))
        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
            if (linkUrl != null) {
                ContextActionRow(
                    icon = YuukaIcons.Plus,
                    label = "新标签页打开",
                    onClick = {
                        actions.onCreateTab(linkUrl, isIncognito)
                        actions.onDismissLinkContext()
                    },
                )
                ContextActionRow(
                    icon = YuukaIcons.Incognito,
                    label = "无痕标签页打开",
                    onClick = {
                        actions.onCreateTab(linkUrl, true)
                        actions.onDismissLinkContext()
                    },
                )
                ContextActionRow(
                    icon = YuukaIcons.Copy,
                    label = "复制链接",
                    onClick = {
                        copyToClipboard(context, linkUrl)
                        actions.onShowToast("已复制链接")
                        actions.onDismissLinkContext()
                    },
                )
                ContextActionRow(
                    icon = YuukaIcons.Share,
                    label = "分享链接",
                    onClick = {
                        actions.onShareUrl(currentTarget.title, linkUrl)
                        actions.onDismissLinkContext()
                    },
                )
            }
            if (imageUrl != null) {
                ContextActionRow(
                    icon = YuukaIcons.Download,
                    label = "保存图片",
                    onClick = {
                        actions.onDownloadMedia(
                            imageUrl,
                            currentTarget.title.ifBlank { "image" },
                        )
                        actions.onDismissLinkContext()
                    },
                )
                ContextActionRow(
                    icon = YuukaIcons.Copy,
                    label = "复制图片链接",
                    onClick = {
                        copyToClipboard(context, imageUrl)
                        actions.onShowToast("已复制图片链接")
                        actions.onDismissLinkContext()
                    },
                )
            }
        }
        Spacer(Modifier.height(YuukaSpacing.lg))
        GlassButton(
            text = "取消",
            onClick = actions.onDismissLinkContext,
            tone = GlassButtonTone.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ContextActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.control)
            .background(colors.surfaceElevated)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = YuukaSpacing.md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            color = colors.textPrimary,
            style = YuukaType.bodyMedium,
        )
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
                    text = "取消",
                    onClick = cancel,
                    tone = GlassButtonTone.Tonal,
                    modifier = Modifier.weight(1f),
                )
            }
            GlassButton(
                text = "确定",
                onClick = confirm,
                tone = GlassButtonTone.Primary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
