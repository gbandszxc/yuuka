package com.github.gbandszxc.yuuka.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.github.gbandszxc.yuuka.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.BuildConfig
import com.github.gbandszxc.yuuka.browser.WebViewDiagnostics
import com.github.gbandszxc.yuuka.browser.WebViewHealth
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.data.repository.MotionSpeedPreset
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.data.repository.SearchPreview
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.ThemeMode
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserAgentMode
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigEditable
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigSummary
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.browser.AccountAvatarBadge
import com.github.gbandszxc.yuuka.ui.browser.MenuCustomizeDialog
import com.github.gbandszxc.yuuka.ui.browser.WallpaperControls
import com.github.gbandszxc.yuuka.data.repository.HomeTextColor
import com.github.gbandszxc.yuuka.ui.components.ClearBrowsingDataDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.SettingSwitchRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private enum class SettingsTabletCategory(
    val title: String,
    val icon: ImageVector,
) {
    ProfileSync("个人与同步", YuukaIcons.Profile),
    AppearanceMotion("外观与动效", YuukaIcons.MotionWave),
    BrowsingPrivacy("浏览与隐私", YuukaIcons.Globe),
    WebViewCore("WebView 内核", YuukaIcons.WebViewChip),
    HelpAbout("帮助与关于", YuukaIcons.Help),
}

@Composable
fun SettingsHubScreen(
    settings: BrowserSettings,
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
    webViewDiagnostics: WebViewDiagnostics,
    scriptUpdates: Int,
    enabledPluginsCount: Int,
    homeWallpaperPath: String?,
    isCompactWidth: Boolean,
    onSwitchAccount: (String) -> Unit,
    onCreateAccount: suspend (String, String, ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onUpdateSettings: suspend ((BrowserSettings) -> BrowserSettings) -> Unit,
    onSaveHomeWallpaper: suspend (ByteArray?, Int, HomeTextColor) -> Unit,
    onClearHomeWallpaper: suspend () -> Unit,
    onClearBrowsingData: (ClearDataSelection) -> Unit,
    onOpenRoute: (AppRoute) -> Unit,
    onOpenUrl: (String) -> Unit,
    onRefreshWebViewDiagnostics: () -> Unit,
    onLoadEditableWebDav: suspend () -> WebDavConfigEditable?,
    onSaveProfile: suspend (String, String) -> Unit,
    onSaveAvatarBytes: suspend (ByteArray, String) -> Unit,
    onClearAvatar: suspend () -> Unit,
    onSaveWebDavConfig: suspend (
        String,
        String,
        String,
        String,
        String?,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
    ) -> Unit,
    onClearWebDavConfig: suspend () -> Unit,
    onTestWebDav: suspend (ResolvedWebDavCredentials?) -> SyncResult,
    onSyncBidirectional: suspend () -> SyncResult,
    onUploadBackup: suspend () -> SyncResult,
    onRestoreBackup: suspend () -> SyncResult,
    onCheckAppUpdate: () -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()

    var showCredits by rememberSaveable { mutableStateOf(false) }
    if (showCredits) {
        androidx.activity.compose.BackHandler { showCredits = false }
        OpenSourceCredits(onBack = { showCredits = false }, onOpenUrl = onOpenUrl)
        return
    }
    var showSearchEngineDialog by remember { mutableStateOf(false) }
    var showCustomUaDialog by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var showMenuCustomizeDialog by remember { mutableStateOf(false) }
    var selectedTabletCategory by rememberSaveable {
        mutableStateOf(SettingsTabletCategory.ProfileSync)
    }

    val wallpaperControls: @Composable () -> Unit = {
        WallpaperControls(homeWallpaperPath, settings, onSaveHomeWallpaper, onClearHomeWallpaper, onShowToast)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = "设置",
            onBack = onBack,
            actions = {
                ValueChip(text = "v${BuildConfig.VERSION_NAME}")
            },
        )

        if (isCompactWidth) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
            ) {
                ProfileHeaderCard(
                    activeAccount = activeAccount.copy(
                        nickname = profile.nickname.ifBlank { activeAccount.nickname },
                        avatarPath = profile.avatarPath ?: activeAccount.avatarPath,
                        updatedAt = maxOf(profile.updatedAt, activeAccount.updatedAt),
                    ),
                    accountsCount = accounts.size,
                    webDavSummary = webDavSummary,
                    onClick = { onOpenRoute(AppRoute.ProfileSync) },
                )

                AppearanceMotionCard(
                    settings = settings,
                    onThemeChange = { mode ->
                        scope.launch { onUpdateSettings { it.copy(themeMode = mode) } }
                    },
                    onMotionChange = { preset ->
                        scope.launch { onUpdateSettings { it.copy(motionPreset = preset) } }
                    },
                )

                HomeCustomizationCard(
                    settings = settings,
                    wallpaperControls = wallpaperControls,
                    onShowLogoChange = { showLogo ->
                        scope.launch { onUpdateSettings { it.copy(homeShowLogo = showLogo) } }
                    },
                    onColumnsChange = { cols ->
                        scope.launch { onUpdateSettings { it.copy(homeGridColumns = cols) } }
                    },
                    onRowsChange = { rows ->
                        scope.launch { onUpdateSettings { it.copy(homeGridRows = rows) } }
                    },
                    onOpenMenuCustomize = { showMenuCustomizeDialog = true },
                )

                BrowsingSettingsCard(
                    settings = settings,
                    onSearchPreview = { mode -> scope.launch { onUpdateSettings { it.copy(searchPreview = mode) } } },
                    onOpenSearchEngineDialog = { showSearchEngineDialog = true },
                    onSelectUaMode = { mode ->
                        scope.launch { onUpdateSettings { it.copy(defaultUaMode = mode) } }
                        if (mode == UserAgentMode.Custom && settings.customUa.isBlank()) {
                            showCustomUaDialog = true
                        }
                    },
                    onOpenCustomUaDialog = { showCustomUaDialog = true },
                    onTextZoomChange = { zoom ->
                        scope.launch { onUpdateSettings { it.copy(textZoomPercent = zoom) } }
                    },
                    onJavaScriptChange = { enabled ->
                        scope.launch { onUpdateSettings { it.copy(javaScriptEnabled = enabled) } }
                    },
                    onAcceptCookiesChange = { enabled ->
                        scope.launch { onUpdateSettings { it.copy(acceptCookies = enabled) } }
                    },
                    onBlockThirdPartyCookiesChange = { enabled ->
                        scope.launch { onUpdateSettings { it.copy(blockThirdPartyCookies = enabled) } }
                    },
                    onRequestClearData = { showClearDataDialog = true },
                )

                ExtensionsToolsCard(
                    webViewDiagnostics = webViewDiagnostics,
                    scriptUpdates = scriptUpdates,
                    enabledPluginsCount = enabledPluginsCount,
                    onOpenRoute = onOpenRoute,
                )

                HelpAboutCard(
                    onCheckUpdate = onCheckAppUpdate,
                    onOpenUrl = onOpenUrl,
                    onCredits = { showCredits = true },
                    onOpenHelp = { onOpenRoute(AppRoute.HelpFaq) },
                )

                Spacer(Modifier.navigationBarsPadding())
            }
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
            ) {
                TabletCategorySidebar(
                    selected = selectedTabletCategory,
                    onSelect = { selectedTabletCategory = it },
                    scriptUpdates = scriptUpdates,
                    enabledPluginsCount = enabledPluginsCount,
                    onOpenRoute = onOpenRoute,
                    modifier = Modifier
                        .width(280.dp)
                        .fillMaxHeight()
                        .navigationBarsPadding(),
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    when (selectedTabletCategory) {
                        SettingsTabletCategory.ProfileSync -> {
                            ProfileSyncContent(
                                accounts = accounts,
                                activeAccount = activeAccount,
                                profile = profile,
                                webDavSummary = webDavSummary,
                                onSwitchAccount = onSwitchAccount,
                                onCreateAccount = onCreateAccount,
                                onDeleteAccount = onDeleteAccount,
                                onLoadEditableConfig = onLoadEditableWebDav,
                                onSaveProfile = onSaveProfile,
                                onSaveAvatarBytes = onSaveAvatarBytes,
                                onClearAvatar = onClearAvatar,
                                onSaveWebDavConfig = onSaveWebDavConfig,
                                onClearWebDavConfig = onClearWebDavConfig,
                                onTestWebDav = onTestWebDav,
                                onSyncBidirectional = onSyncBidirectional,
                                onUploadBackup = onUploadBackup,
                                onRestoreBackup = onRestoreBackup,
                                onShowToast = onShowToast,
                            )
                        }

                        SettingsTabletCategory.AppearanceMotion -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
                            ) {
                                AppearanceMotionCard(
                                    settings = settings,
                                    onThemeChange = { mode ->
                                        scope.launch { onUpdateSettings { it.copy(themeMode = mode) } }
                                    },
                                    onMotionChange = { preset ->
                                        scope.launch { onUpdateSettings { it.copy(motionPreset = preset) } }
                                    },
                                )
                                HomeCustomizationCard(
                                    settings = settings,
                                    wallpaperControls = wallpaperControls,
                                    onShowLogoChange = { showLogo ->
                                        scope.launch { onUpdateSettings { it.copy(homeShowLogo = showLogo) } }
                                    },
                                    onColumnsChange = { cols ->
                                        scope.launch { onUpdateSettings { it.copy(homeGridColumns = cols) } }
                                    },
                                    onRowsChange = { rows ->
                                        scope.launch { onUpdateSettings { it.copy(homeGridRows = rows) } }
                                    },
                                    onOpenMenuCustomize = { showMenuCustomizeDialog = true },
                                )
                                Spacer(Modifier.navigationBarsPadding())
                            }
                        }

                        SettingsTabletCategory.BrowsingPrivacy -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
                            ) {
                                BrowsingSettingsCard(
                                    settings = settings,
                                    onSearchPreview = { mode -> scope.launch { onUpdateSettings { it.copy(searchPreview = mode) } } },
                                    onOpenSearchEngineDialog = { showSearchEngineDialog = true },
                                    onSelectUaMode = { mode ->
                                        scope.launch { onUpdateSettings { it.copy(defaultUaMode = mode) } }
                                        if (mode == UserAgentMode.Custom && settings.customUa.isBlank()) {
                                            showCustomUaDialog = true
                                        }
                                    },
                                    onOpenCustomUaDialog = { showCustomUaDialog = true },
                                    onTextZoomChange = { zoom ->
                                        scope.launch { onUpdateSettings { it.copy(textZoomPercent = zoom) } }
                                    },
                                    onJavaScriptChange = { enabled ->
                                        scope.launch { onUpdateSettings { it.copy(javaScriptEnabled = enabled) } }
                                    },
                                    onAcceptCookiesChange = { enabled ->
                                        scope.launch { onUpdateSettings { it.copy(acceptCookies = enabled) } }
                                    },
                                    onBlockThirdPartyCookiesChange = { enabled ->
                                        scope.launch { onUpdateSettings { it.copy(blockThirdPartyCookies = enabled) } }
                                    },
                                    onRequestClearData = { showClearDataDialog = true },
                                )
                                ExtensionsToolsCard(
                                    webViewDiagnostics = webViewDiagnostics,
                                    scriptUpdates = scriptUpdates,
                                    enabledPluginsCount = enabledPluginsCount,
                                    onOpenRoute = onOpenRoute,
                                )
                                Spacer(Modifier.navigationBarsPadding())
                            }
                        }

                        SettingsTabletCategory.WebViewCore -> {
                            WebViewManagerContent(
                                diagnostics = webViewDiagnostics,
                                onRefreshDiagnostics = onRefreshWebViewDiagnostics,
                                onOpenUrl = onOpenUrl,
                                onShowToast = onShowToast,
                            )
                        }

                        SettingsTabletCategory.HelpAbout -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                            ) {
                                HelpAboutCard(
                                    onCheckUpdate = onCheckAppUpdate,
                                    onOpenUrl = onOpenUrl,
                                    onCredits = { showCredits = true },
                                )
                                HelpFaqContent(
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearchEngineDialog) {
        var selectedEngine by remember(settings.searchEngine) { mutableStateOf(settings.searchEngine) }
        var customUrl by remember(settings.customSearchUrl) { mutableStateOf(settings.customSearchUrl) }

        GlassDialog(
            visible = true,
            onDismissRequest = { showSearchEngineDialog = false },
        ) {
            Text("搜索引擎", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                SearchEngine.entries.forEach { engine ->
                    val isSelected = engine == selectedEngine
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .background(if (isSelected) colors.accentSoft else colors.surfaceSunken)
                            .border(
                                0.75.dp,
                                if (isSelected) colors.accent else colors.divider,
                                YuukaShapes.control,
                            )
                            .clickable { selectedEngine = engine }
                            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = searchEngineLabel(engine),
                            color = if (isSelected) colors.accent else colors.textPrimary,
                            style = YuukaType.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = YuukaIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            if (selectedEngine == SearchEngine.Custom) {
                Spacer(Modifier.height(YuukaSpacing.md))
                GlassTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    placeholder = "https://example.com/search?q=%s",
                    leadingIcon = YuukaIcons.Globe,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    onClick = { showSearchEngineDialog = false },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "确定",
                    onClick = {
                        showSearchEngineDialog = false
                        scope.launch {
                            onUpdateSettings {
                                it.copy(
                                    searchEngine = selectedEngine,
                                    customSearchUrl = customUrl.trim(),
                                )
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showCustomUaDialog) {
        var uaInput by remember(settings.customUa) { mutableStateOf(settings.customUa) }
        GlassDialog(
            visible = true,
            onDismissRequest = { showCustomUaDialog = false },
        ) {
            Text("自定义 User-Agent", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassTextField(
                value = uaInput,
                onValueChange = { uaInput = it },
                placeholder = "Mozilla/5.0 ...",
                singleLine = false,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    onClick = { showCustomUaDialog = false },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "保存",
                    onClick = {
                        showCustomUaDialog = false
                        scope.launch {
                            onUpdateSettings {
                                it.copy(
                                    defaultUaMode = UserAgentMode.Custom,
                                    customUa = uaInput.trim(),
                                )
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    ClearBrowsingDataDialog(
        visible = showClearDataDialog,
        onDismiss = { showClearDataDialog = false },
        onConfirm = { selection ->
            showClearDataDialog = false
            onClearBrowsingData(selection)
            onShowToast("已清除所选浏览数据")
        },
    )

    MenuCustomizeDialog(
        visible = showMenuCustomizeDialog,
        enabledIds = settings.menuActionIds,
        onSaveOrder = { nextIds ->
            scope.launch { onUpdateSettings { it.copy(menuActionIds = nextIds) } }
            onShowToast("已更新工具菜单")
        },
        onDismiss = { showMenuCustomizeDialog = false },
    )
}

@Composable
private fun HomeCustomizationCard(
    settings: BrowserSettings,
    wallpaperControls: @Composable () -> Unit,
    onShowLogoChange: (Boolean) -> Unit,
    onColumnsChange: (Int) -> Unit,
    onRowsChange: (Int) -> Unit,
    onOpenMenuCustomize: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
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
                text = "主页与菜单",
                color = colors.textPrimary,
                style = YuukaType.title,
                modifier = Modifier.weight(1f),
            )
        }
        wallpaperControls()
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingSwitchRow(
            icon = YuukaIcons.Home,
            title = "显示主页 Logo",
            checked = settings.homeShowLogo,
            onCheckedChange = onShowLogoChange,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.MenuLines,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = "每行图标数",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(text = "${settings.homeGridColumns} 列")
            }
            GlassSegmentedPill(
                options = listOf(4, 5, 6),
                selected = settings.homeGridColumns,
                labelOf = { "${it} 列" },
                onSelect = onColumnsChange,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(YuukaSpacing.xs))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.Archive,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = "每页行数",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(text = "${settings.homeGridRows} 行")
            }
            GlassSegmentedPill(
                options = listOf(3, 4),
                selected = settings.homeGridRows,
                labelOf = { "${it} 行" },
                onSelect = onRowsChange,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingActionRow(
            icon = YuukaIcons.Sliders,
            title = "自定义工具菜单",
            valueBadge = "${settings.menuActionIds.size} 项",
            onClick = onOpenMenuCustomize,
        )
    }
}

@Composable
private fun ProfileHeaderCard(
    activeAccount: UserAccount,
    accountsCount: Int,
    webDavSummary: WebDavConfigSummary?,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard(
        onClick = onClick,
        contentPadding = PaddingValues(YuukaSpacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountAvatarBadge(account = activeAccount, size = 50.dp)
            Spacer(Modifier.width(YuukaSpacing.md))
            Text(
                text = activeAccount.nickname.ifBlank { "Yuuka" },
                color = colors.textPrimary,
                style = YuukaType.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (accountsCount > 1) {
                ValueChip(
                    text = "${accountsCount} 账号",
                    tint = colors.surfaceElevated,
                    textColor = colors.textSecondary,
                )
                Spacer(Modifier.width(YuukaSpacing.xs))
            }
            val syncChipText = when {
                webDavSummary == null -> "未配置同步"
                webDavSummary.lastSyncAt != null -> "已同步"
                else -> "WebDAV 已配置"
            }
            ValueChip(
                text = syncChipText,
                tint = if (webDavSummary != null) colors.accentSoft else colors.surfaceElevated,
                textColor = if (webDavSummary != null) colors.accent else colors.textSecondary,
            )
            Spacer(Modifier.width(YuukaSpacing.xs))
            Icon(
                imageVector = YuukaIcons.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AppearanceMotionCard(
    settings: BrowserSettings,
    onThemeChange: (ThemeMode) -> Unit,
    onMotionChange: (MotionSpeedPreset) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    var motionTestPulse by remember { mutableIntStateOf(0) }
    val activeTestState = motionTestPulse % 2 == 1

    val orbOffset by animateDpAsState(
        targetValue = if (activeTestState) 16.dp else 0.dp,
        animationSpec = motion.spatialSpring(),
        label = "motion-test-orb",
    )
    val chipScale by animateFloatAsState(
        targetValue = if (activeTestState) 1.04f else 1f,
        animationSpec = motion.spatialSpring(),
        label = "motion-test-scale",
    )

    GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "外观与动效",
                color = colors.textPrimary,
                style = YuukaType.title,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = chipScale
                        scaleY = chipScale
                    }
                    .clip(YuukaShapes.pill)
                    .background(colors.accentSoft)
                    .clickable { motionTestPulse++ }
                    .padding(horizontal = YuukaSpacing.md, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                Box(
                    modifier = Modifier
                        .width(26.dp)
                        .height(10.dp)
                        .clip(YuukaShapes.pill)
                        .background(colors.surface),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = orbOffset)
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                }
                Text(
                    text = "测试动效",
                    color = colors.accent,
                    style = YuukaType.caption,
                )
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = YuukaIcons.SunMoon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(YuukaSpacing.sm))
            Text(
                text = "主题模式",
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            ValueChip(text = themeLabel(settings.themeMode))
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        GlassSegmentedPill(
            options = listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark),
            selected = settings.themeMode,
            labelOf = {
                when (it) {
                    ThemeMode.System -> "跟随"
                    ThemeMode.Light -> "浅色"
                    ThemeMode.Dark -> "深色"
                }
            },
            onSelect = onThemeChange,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(YuukaSpacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = YuukaIcons.MotionWave,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(YuukaSpacing.sm))
            Text(
                text = "动效速度",
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            ValueChip(text = motionLabel(settings.motionPreset))
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        GlassSegmentedPill(
            options = listOf(
                MotionSpeedPreset.Snappy,
                MotionSpeedPreset.Balanced,
                MotionSpeedPreset.Gentle,
            ),
            selected = settings.motionPreset,
            labelOf = ::motionLabel,
            onSelect = onMotionChange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BrowsingSettingsCard(
    settings: BrowserSettings,
    onSearchPreview: (SearchPreview) -> Unit,
    onOpenSearchEngineDialog: () -> Unit,
    onSelectUaMode: (UserAgentMode) -> Unit,
    onOpenCustomUaDialog: () -> Unit,
    onTextZoomChange: (Int) -> Unit,
    onJavaScriptChange: (Boolean) -> Unit,
    onAcceptCookiesChange: (Boolean) -> Unit,
    onBlockThirdPartyCookiesChange: (Boolean) -> Unit,
    onRequestClearData: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard {
        SettingActionRow(
            icon = YuukaIcons.Search,
            title = "搜索引擎",
            valueBadge = searchEngineLabel(settings.searchEngine),
            onClick = onOpenSearchEngineDialog,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        Column(Modifier.fillMaxWidth().padding(YuukaSpacing.lg), verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            Text("打开搜索框时显示", color = colors.textPrimary, style = YuukaType.bodyMedium)
            GlassSegmentedPill(
                options = SearchPreview.entries,
                selected = settings.searchPreview,
                labelOf = { it.label },
                onSelect = onSearchPreview,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.Desktop,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.md))
                Text(
                    text = "默认 UA",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(text = uaLabel(settings.defaultUaMode))
            }
            GlassSegmentedPill(
                options = listOf(UserAgentMode.Mobile, UserAgentMode.Desktop, UserAgentMode.Custom),
                selected = settings.defaultUaMode,
                labelOf = ::uaLabel,
                onSelect = onSelectUaMode,
                modifier = Modifier.fillMaxWidth(),
            )
            if (settings.defaultUaMode == UserAgentMode.Custom) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceSunken)
                        .clickable(onClick = onOpenCustomUaDialog)
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = settings.customUa.ifBlank { "点击填写自定义 User-Agent" },
                        color = if (settings.customUa.isBlank()) colors.textMuted else colors.textSecondary,
                        style = YuukaType.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = YuukaIcons.Edit,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.Reader,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.md))
                Text(
                    text = "文字缩放",
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(text = "${settings.textZoomPercent}%")
            }
            Slider(
                value = settings.textZoomPercent.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(50, 200)
                    onTextZoomChange(snapped)
                },
                valueRange = 50f..200f,
                colors = SliderDefaults.colors(
                    thumbColor = colors.accent,
                    activeTrackColor = colors.accent,
                    inactiveTrackColor = colors.surfaceSunken,
                ),
            )
        }
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingSwitchRow(
            icon = YuukaIcons.Script,
            title = "JavaScript",
            checked = settings.javaScriptEnabled,
            onCheckedChange = onJavaScriptChange,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingSwitchRow(
            icon = YuukaIcons.Lock,
            title = "允许 Cookie",
            checked = settings.acceptCookies,
            onCheckedChange = onAcceptCookiesChange,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingSwitchRow(
            icon = YuukaIcons.Shield,
            title = "拦截第三方 Cookie",
            checked = settings.blockThirdPartyCookies,
            onCheckedChange = onBlockThirdPartyCookiesChange,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingActionRow(
            icon = YuukaIcons.Trash,
            title = "清除浏览数据",
            iconTint = colors.danger,
            onClick = onRequestClearData,
        )
    }
}

@Composable
private fun ExtensionsToolsCard(
    webViewDiagnostics: WebViewDiagnostics,
    scriptUpdates: Int,
    enabledPluginsCount: Int,
    onOpenRoute: (AppRoute) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val webViewBadge = if (webViewDiagnostics.majorVersion > 0) {
        val h = when (webViewDiagnostics.health) {
            WebViewHealth.Modern -> "现代"
            WebViewHealth.Aging -> "偏旧"
            WebViewHealth.Outdated -> "过旧"
            WebViewHealth.Missing -> "缺失"
        }
        "v${webViewDiagnostics.majorVersion} · $h"
    } else {
        "未检测到"
    }
    GlassCard {
        SettingActionRow(
            icon = YuukaIcons.WebViewChip,
            title = "WebView 内核",
            valueBadge = webViewBadge,
            onClick = { onOpenRoute(AppRoute.WebViewManager) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Script,
            title = "油猴脚本",
            valueBadge = if (scriptUpdates > 0) "$scriptUpdates 个可更新" else null,
            onClick = { onOpenRoute(AppRoute.Userscripts) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Plugin,
            title = "插件中心",
            valueBadge = "$enabledPluginsCount 个已启用",
            onClick = { onOpenRoute(AppRoute.Plugins) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Bookmark,
            title = "书签管理",
            onClick = { onOpenRoute(AppRoute.Bookmarks()) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.History,
            title = "历史记录",
            onClick = { onOpenRoute(AppRoute.History) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Download,
            title = "下载管理",
            onClick = { onOpenRoute(AppRoute.Downloads) },
        )
    }
}

@Composable
private fun HelpAboutCard(
    onCheckUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCredits: () -> Unit,
    onOpenHelp: (() -> Unit)? = null,
) {
    val colors = LocalYuukaColors.current
    GlassCard {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_github),
                contentDescription = "GitHub 项目主页",
                tint = colors.textPrimary,
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .clickable { onOpenUrl("https://github.com/gbandszxc/yuuka") }.padding(11.dp),
            )
            Row(
                Modifier.weight(1f).clip(YuukaShapes.control).clickable(onClick = onCheckUpdate)
                    .height(52.dp).padding(horizontal = YuukaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("检查更新", style = YuukaType.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
                ValueChip("v${BuildConfig.VERSION_NAME}", tint = colors.accentSoft, textColor = colors.accent)
                Spacer(Modifier.width(YuukaSpacing.xs))
                Icon(YuukaIcons.Refresh, null, tint = colors.accent, modifier = Modifier.size(16.dp))
            }
        }
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(YuukaIcons.Script, "开源致谢", onCredits)
        if (onOpenHelp != null) {
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(YuukaIcons.Help, "帮助与常见问题", onOpenHelp)
        }
    }
}

private data class Library(val name: String, val project: String, val license: String = "Apache 2.0")

private val libraries = listOf(
    Library("Kotlin", "JetBrains/kotlin"),
    Library("Kotlin 协程", "Kotlin/kotlinx.coroutines"),
    Library("Jetpack Compose", "androidx/androidx"),
    Library("Room · WebKit", "androidx/androidx"),
    Library("WorkManager", "androidx/androidx"),
    Library("OkHttp", "square/okhttp"),
    Library("Okio", "square/okio"),
    Library("ZXing", "zxing/zxing"),
    Library("ZXing Android Embedded", "journeyapps/zxing-android-embedded"),
    Library("Compose Icons", "composablehorizons/composeicons", "MIT"),
    Library("GitHub Octicons", "primer/octicons", "MIT"),
    Library("Lucide", "lucide-icons/lucide", "ISC / MIT"),
)

@Composable
private fun OpenSourceCredits(onBack: () -> Unit, onOpenUrl: (String) -> Unit) {
    val colors = LocalYuukaColors.current
    Column(Modifier.fillMaxSize().yuukaCanvasBackdrop()) {
        GlassTopBar("开源致谢", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(YuukaSpacing.lg)) {
            GlassCard {
                libraries.forEachIndexed { index, library ->
                    if (index != 0) HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                    SettingActionRow(
                        icon = YuukaIcons.Script,
                        title = library.name,
                        valueBadge = library.license,
                        onClick = { onOpenUrl("https://github.com/${library.project}") },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabletCategorySidebar(
    selected: SettingsTabletCategory,
    onSelect: (SettingsTabletCategory) -> Unit,
    scriptUpdates: Int,
    enabledPluginsCount: Int,
    onOpenRoute: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    GlassCard(
        modifier = modifier,
        contentPadding = PaddingValues(YuukaSpacing.md),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            SettingsTabletCategory.entries.forEach { cat ->
                val isSelected = cat == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(if (isSelected) colors.accentSoft else colors.surface)
                        .clickable { onSelect(cat) }
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = cat.icon,
                        contentDescription = null,
                        tint = if (isSelected) colors.accent else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(YuukaSpacing.md))
                    Text(
                        text = cat.title,
                        color = if (isSelected) colors.accent else colors.textPrimary,
                        style = YuukaType.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(YuukaSpacing.md))
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            Spacer(Modifier.height(YuukaSpacing.md))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                QuickJumpChip(
                    icon = YuukaIcons.Bookmark,
                    label = "书签",
                    onClick = { onOpenRoute(AppRoute.Bookmarks()) },
                )
                QuickJumpChip(
                    icon = YuukaIcons.History,
                    label = "历史",
                    onClick = { onOpenRoute(AppRoute.History) },
                )
                QuickJumpChip(
                    icon = YuukaIcons.Download,
                    label = "下载",
                    onClick = { onOpenRoute(AppRoute.Downloads) },
                )
                QuickJumpChip(
                    icon = YuukaIcons.Script,
                    label = if (scriptUpdates > 0) "脚本 ($scriptUpdates)" else "脚本",
                    onClick = { onOpenRoute(AppRoute.Userscripts) },
                )
                QuickJumpChip(
                    icon = YuukaIcons.Plugin,
                    label = "插件 ($enabledPluginsCount)",
                    onClick = { onOpenRoute(AppRoute.Plugins) },
                )
            }
        }
    }
}

@Composable
private fun QuickJumpChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .clip(YuukaShapes.pill)
            .background(colors.surfaceElevated)
            .border(0.75.dp, colors.divider, YuukaShapes.pill)
            .clickable(onClick = onClick)
            .padding(horizontal = YuukaSpacing.md, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = colors.textPrimary,
            style = YuukaType.caption,
        )
    }
}

private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.System -> "跟随系统"
    ThemeMode.Light -> "浅色"
    ThemeMode.Dark -> "深色"
}

private fun motionLabel(preset: MotionSpeedPreset): String = when (preset) {
    MotionSpeedPreset.Snappy -> "迅捷"
    MotionSpeedPreset.Balanced -> "均衡"
    MotionSpeedPreset.Gentle -> "舒缓"
}

private fun uaLabel(mode: UserAgentMode): String = when (mode) {
    UserAgentMode.Mobile -> "移动"
    UserAgentMode.Desktop -> "桌面"
    UserAgentMode.Custom -> "自定义"
}

private fun searchEngineLabel(engine: SearchEngine): String = when (engine) {
    SearchEngine.Custom -> "自定义"
    else -> engine.displayName
}
