package com.github.gbandszxc.yuuka.ui.screens

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import com.github.gbandszxc.yuuka.ui.components.GlassSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.github.gbandszxc.yuuka.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import com.github.gbandszxc.yuuka.BuildConfig
import com.github.gbandszxc.yuuka.browser.WebViewDiagnostics
import com.github.gbandszxc.yuuka.browser.WebViewHealth
import com.github.gbandszxc.yuuka.data.repository.AppLanguage
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.data.repository.MotionSpeedPreset
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.data.repository.StartupMode
import com.github.gbandszxc.yuuka.data.repository.QuickDialSite
import com.github.gbandszxc.yuuka.data.repository.SearchPreview
import com.github.gbandszxc.yuuka.data.repository.BackupManager
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.ThemeMode
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserAgentMode
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigSummary
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.SettingsCategory
import com.github.gbandszxc.yuuka.ui.browser.AccountAvatarBadge
import com.github.gbandszxc.yuuka.ui.browser.MenuCustomizeDialog
import com.github.gbandszxc.yuuka.ui.components.ClearBrowsingDataDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.SettingSwitchRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@get:StringRes
private val SettingsCategory.titleRes: Int
    get() = when (this) {
        SettingsCategory.ProfileSync -> R.string.common_account_sync
        SettingsCategory.Appearance -> R.string.settings_category_appearance
        SettingsCategory.Browsing -> R.string.settings_category_browsing
        SettingsCategory.Privacy -> R.string.settings_category_privacy
        SettingsCategory.Notifications -> R.string.notify_settings
        SettingsCategory.Extensions -> R.string.settings_category_extensions
        SettingsCategory.Library -> R.string.settings_category_library
        SettingsCategory.WebViewCore -> R.string.settings_category_webview_core
    }

private val SettingsCategory.icon: ImageVector
    get() = when (this) {
        SettingsCategory.ProfileSync -> YuukaIcons.Profile
        SettingsCategory.Appearance -> YuukaIcons.SunMoon
        SettingsCategory.Browsing -> YuukaIcons.Globe
        SettingsCategory.Privacy -> YuukaIcons.Shield
        SettingsCategory.Notifications -> YuukaIcons.Bell
        SettingsCategory.Extensions -> YuukaIcons.Plugin
        SettingsCategory.Library -> YuukaIcons.Archive
        SettingsCategory.WebViewCore -> YuukaIcons.WebViewChip
    }

@Composable
fun SettingsHubScreen(
    notificationSettings: @Composable () -> Unit,
    settings: BrowserSettings,
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
    webViewDiagnostics: WebViewDiagnostics,
    scriptUpdates: Int,
    enabledPluginsCount: Int,
    onEditHome: () -> Unit,
    isCompactWidth: Boolean,
    selectedTabletCategory: SettingsCategory,
    onSelectTabletCategory: (SettingsCategory) -> Unit,
    onOpenCategory: (SettingsCategory) -> Unit,
    onOpenCredits: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onCreateAccount: suspend (String, ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onUpdateSettings: suspend ((BrowserSettings) -> BrowserSettings) -> Unit,
    onClearBrowsingData: (ClearDataSelection) -> Unit,
    onOpenRoute: (AppRoute) -> Unit,
    onOpenUrl: (String) -> Unit,
    onRefreshWebViewDiagnostics: () -> Unit,
    onSaveProfile: suspend (String) -> Unit,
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
    onTestWebDav: suspend (ResolvedWebDavCredentials) -> SyncResult,
    backups: BackupManager,
    onCheckAppUpdate: () -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalYuukaMotion.current
    val menuScroll = rememberScrollState()

    Column(
        modifier = modifier.fillMaxSize().yuukaCanvasBackdrop(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlassTopBar(
            title = stringResource(R.string.settings_title),
            onBack = onBack,
            actions = {
                if (!isCompactWidth && selectedTabletCategory == SettingsCategory.WebViewCore) {
                    GlassCircleButton(
                        YuukaIcons.Refresh,
                        stringResource(R.string.common_refresh),
                        onRefreshWebViewDiagnostics,
                    )
                } else {
                    Box(
                        Modifier.clip(YuukaShapes.pill).clickable(onClick = onCheckAppUpdate).height(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ValueChip(text = "v${BuildConfig.VERSION_NAME}")
                    }
                }
            },
        )

        BoxWithConstraints(Modifier.weight(1f).widthIn(max = 1080.dp).fillMaxWidth()) {
            val sidebarWidth = (maxWidth * 0.31f).coerceIn(192.dp, 280.dp)
            if (isCompactWidth) {
                SettingsSidebar(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(menuScroll)
                        .navigationBarsPadding()
                        .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                    content = {
                        ProfileHeaderCard(
                            activeAccount = activeAccount.copy(
                                nickname = profile.nickname.ifBlank { activeAccount.nickname },
                                avatarPath = profile.avatarPath ?: activeAccount.avatarPath,
                                updatedAt = maxOf(profile.updatedAt, activeAccount.updatedAt),
                            ),
                            accountsCount = accounts.size,
                            webDavSummary = webDavSummary,
                            onClick = { onOpenCategory(SettingsCategory.ProfileSync) },
                        )
                        SettingsIndex(
                            settings = settings,
                            webViewDiagnostics = webViewDiagnostics,
                            scriptUpdates = scriptUpdates,
                            onSelect = onOpenCategory,
                        )
                        HelpAboutCard(
                            onCheckUpdate = onCheckAppUpdate,
                            onOpenUrl = onOpenUrl,
                            onCredits = onOpenCredits,
                            onOpenHelp = { onOpenRoute(AppRoute.HelpFaq) },
                        )
                    },
                )
            } else {
                Row(Modifier.fillMaxSize()) {
                    SettingsSidebar(
                        modifier = Modifier
                            .width(sidebarWidth)
                            .verticalScroll(menuScroll)
                            .navigationBarsPadding()
                            .padding(start = YuukaSpacing.lg, top = YuukaSpacing.sm, bottom = YuukaSpacing.sm),
                        content = {
                            TabletCategorySidebar(selectedTabletCategory, onSelectTabletCategory)
                            HelpAboutCard(
                                onCheckUpdate = onCheckAppUpdate,
                                onOpenUrl = onOpenUrl,
                                onCredits = onOpenCredits,
                                onOpenHelp = { onOpenRoute(AppRoute.HelpFaq) },
                            )
                        },
                    )
                    AnimatedContent(
                        targetState = selectedTabletCategory,
                        transitionSpec = {
                            val enterFrom = SettingsCategory.entries.indexOf(targetState)
                                .compareTo(SettingsCategory.entries.indexOf(initialState))
                                .let { if (it >= 0) 1 else -1 }
                            (fadeIn(motion.effectsTween(160)) + slideInHorizontally(
                                animationSpec = motion.pageSlideSpring<IntOffset>(),
                                initialOffsetX = { enterFrom * it / 3 },
                            )) togetherWith (fadeOut(motion.effectsTween(140)) + slideOutHorizontally(
                                animationSpec = motion.pageSlideSpring<IntOffset>(),
                                targetOffsetX = { -enterFrom * it / 3 },
                            ))
                        },
                        modifier = Modifier.weight(1f),
                        label = "settings-tablet-pane",
                    ) { category ->
                        SettingsCategoryBody(
                            category = category,
                            notificationSettings = notificationSettings,
                            settings = settings,
                            accounts = accounts,
                            activeAccount = activeAccount,
                            profile = profile,
                            webDavSummary = webDavSummary,
                            webViewDiagnostics = webViewDiagnostics,
                            scriptUpdates = scriptUpdates,
                            enabledPluginsCount = enabledPluginsCount,
                            onEditHome = onEditHome,
                            onSwitchAccount = onSwitchAccount,
                            onCreateAccount = onCreateAccount,
                            onDeleteAccount = onDeleteAccount,
                            onUpdateSettings = onUpdateSettings,
                            onClearBrowsingData = onClearBrowsingData,
                            onOpenRoute = onOpenRoute,
                            onOpenUrl = onOpenUrl,
                            onRefreshWebViewDiagnostics = onRefreshWebViewDiagnostics,
                            onSaveProfile = onSaveProfile,
                            onSaveAvatarBytes = onSaveAvatarBytes,
                            onClearAvatar = onClearAvatar,
                            onSaveWebDavConfig = onSaveWebDavConfig,
                            onClearWebDavConfig = onClearWebDavConfig,
                            onTestWebDav = onTestWebDav,
                            backups = backups,
                            onShowToast = onShowToast,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsCategoryScreen(
    category: SettingsCategory,
    notificationSettings: @Composable () -> Unit,
    settings: BrowserSettings,
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
    webViewDiagnostics: WebViewDiagnostics,
    scriptUpdates: Int,
    enabledPluginsCount: Int,
    onEditHome: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onCreateAccount: suspend (String, ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onUpdateSettings: suspend ((BrowserSettings) -> BrowserSettings) -> Unit,
    onClearBrowsingData: (ClearDataSelection) -> Unit,
    onOpenRoute: (AppRoute) -> Unit,
    onOpenUrl: (String) -> Unit,
    onRefreshWebViewDiagnostics: () -> Unit,
    onSaveProfile: suspend (String) -> Unit,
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
    onTestWebDav: suspend (ResolvedWebDavCredentials) -> SyncResult,
    backups: BackupManager,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().yuukaCanvasBackdrop(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlassTopBar(
            title = stringResource(category.titleRes),
            onBack = onBack,
            actions = {
                if (category == SettingsCategory.WebViewCore) {
                    GlassCircleButton(
                        YuukaIcons.Refresh,
                        stringResource(R.string.common_refresh),
                        onRefreshWebViewDiagnostics,
                    )
                }
            },
        )
        SettingsCategoryBody(
            category = category,
            notificationSettings = notificationSettings,
            settings = settings,
            accounts = accounts,
            activeAccount = activeAccount,
            profile = profile,
            webDavSummary = webDavSummary,
            webViewDiagnostics = webViewDiagnostics,
            scriptUpdates = scriptUpdates,
            enabledPluginsCount = enabledPluginsCount,
            onEditHome = onEditHome,
            onSwitchAccount = onSwitchAccount,
            onCreateAccount = onCreateAccount,
            onDeleteAccount = onDeleteAccount,
            onUpdateSettings = onUpdateSettings,
            onClearBrowsingData = onClearBrowsingData,
            onOpenRoute = onOpenRoute,
            onOpenUrl = onOpenUrl,
            onRefreshWebViewDiagnostics = onRefreshWebViewDiagnostics,
            onSaveProfile = onSaveProfile,
            onSaveAvatarBytes = onSaveAvatarBytes,
            onClearAvatar = onClearAvatar,
            onSaveWebDavConfig = onSaveWebDavConfig,
            onClearWebDavConfig = onClearWebDavConfig,
            onTestWebDav = onTestWebDav,
            backups = backups,
            onShowToast = onShowToast,
            modifier = Modifier.weight(1f).widthIn(max = 1080.dp).fillMaxWidth(),
        )
    }
}

@Composable
private fun SettingsCategoryBody(
    category: SettingsCategory,
    notificationSettings: @Composable () -> Unit,
    settings: BrowserSettings,
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
    webViewDiagnostics: WebViewDiagnostics,
    scriptUpdates: Int,
    enabledPluginsCount: Int,
    onEditHome: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onCreateAccount: suspend (String, ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onUpdateSettings: suspend ((BrowserSettings) -> BrowserSettings) -> Unit,
    onClearBrowsingData: (ClearDataSelection) -> Unit,
    onOpenRoute: (AppRoute) -> Unit,
    onOpenUrl: (String) -> Unit,
    onRefreshWebViewDiagnostics: () -> Unit,
    onSaveProfile: suspend (String) -> Unit,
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
    onTestWebDav: suspend (ResolvedWebDavCredentials) -> SyncResult,
    backups: BackupManager,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var showSearchEngineDialog by remember { mutableStateOf(false) }
    var showCustomUaDialog by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var showMenuCustomizeDialog by remember { mutableStateOf(false) }
    val browsingDataClearedMessage = stringResource(R.string.toast_browsing_data_cleared)
    val toolbarMenuUpdatedMessage = stringResource(R.string.toast_toolbar_menu_updated)

    Box(modifier = modifier) {
        SettingsCategoryPane(category) { current ->
            when (current) {
                SettingsCategory.ProfileSync -> ProfileSyncContent(
                    accounts = accounts,
                    activeAccount = activeAccount,
                    profile = profile,
                    webDavSummary = webDavSummary,
                    onSwitchAccount = onSwitchAccount,
                    onCreateAccount = onCreateAccount,
                    onDeleteAccount = onDeleteAccount,
                    onSaveProfile = onSaveProfile,
                    onSaveAvatarBytes = onSaveAvatarBytes,
                    onClearAvatar = onClearAvatar,
                    onSaveWebDavConfig = onSaveWebDavConfig,
                    onClearWebDavConfig = onClearWebDavConfig,
                    onTestWebDav = onTestWebDav,
                    backups = backups,
                    onShowToast = onShowToast,
                )
                SettingsCategory.WebViewCore -> WebViewManagerContent(
                    diagnostics = webViewDiagnostics,
                    onRefreshDiagnostics = onRefreshWebViewDiagnostics,
                    onOpenUrl = onOpenUrl,
                    onShowToast = onShowToast,
                )
                SettingsCategory.Appearance -> {
                    AppearanceMotionCard(
                        settings = settings,
                        onThemeChange = { mode ->
                            scope.launch { onUpdateSettings { it.copy(themeMode = mode) } }
                        },
                        onMotionChange = { preset ->
                            scope.launch { onUpdateSettings { it.copy(motionPreset = preset) } }
                        },
                    )

                    LanguageCard(
                        language = settings.appLanguage,
                        onLanguageChange = { lang ->
                            scope.launch { onUpdateSettings { it.copy(appLanguage = lang) } }
                        },
                    )

                    HomeCustomizationCard(
                        settings = settings,
                        onEditHome = onEditHome,
                        onOpenMenuCustomize = { showMenuCustomizeDialog = true },
                    )
                }
                SettingsCategory.Browsing -> BrowsingSettingsCard(
                    settings = settings,
                    onStartupChange = { mode, url ->
                        scope.launch { onUpdateSettings { it.copy(startupMode = mode, homeUrl = url) } }
                    },
                    onSearchPreview = { change -> scope.launch { onUpdateSettings { it.copy(searchPreview = change(it.searchPreview)) } } },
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
                )
                SettingsCategory.Notifications -> notificationSettings()
                SettingsCategory.Privacy -> PrivacySettingsCard(
                    settings = settings,
                    onJavaScriptChange = { enabled ->
                        scope.launch { onUpdateSettings { it.copy(javaScriptEnabled = enabled) } }
                    },
                    onAcceptCookiesChange = { enabled ->
                        scope.launch { onUpdateSettings { it.copy(acceptCookies = enabled) } }
                    },
                    onBlockThirdPartyCookiesChange = { enabled ->
                        scope.launch { onUpdateSettings { it.copy(blockThirdPartyCookies = enabled) } }
                    },
                )
                SettingsCategory.Extensions -> ExtensionsCard(scriptUpdates, enabledPluginsCount, onOpenRoute)
                SettingsCategory.Library -> LibraryCard(onOpenRoute) { showClearDataDialog = true }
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
            Text(stringResource(R.string.settings_search_engine), color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))

            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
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
                            .selectable(selected = isSelected, role = Role.RadioButton) { selectedEngine = engine }
                            .heightIn(min = 48.dp)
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
                    text = stringResource(R.string.common_cancel),
                    tone = GlassButtonTone.Tonal,
                    onClick = { showSearchEngineDialog = false },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = stringResource(R.string.common_ok),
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
            Text(stringResource(R.string.settings_custom_ua_title), color = colors.textPrimary, style = YuukaType.headline)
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
                    text = stringResource(R.string.common_cancel),
                    tone = GlassButtonTone.Tonal,
                    onClick = { showCustomUaDialog = false },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = stringResource(R.string.common_save),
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
            onShowToast(browsingDataClearedMessage)
        },
    )

    MenuCustomizeDialog(
        visible = showMenuCustomizeDialog,
        enabledIds = settings.menuActionIds,
        onSaveOrder = { nextIds ->
            scope.launch { onUpdateSettings { it.copy(menuActionIds = nextIds) } }
            onShowToast(toolbarMenuUpdatedMessage)
        },
        onDismiss = { showMenuCustomizeDialog = false },
    )
}

@Composable
private fun HomeCustomizationCard(
    settings: BrowserSettings,
    onEditHome: () -> Unit,
    onOpenMenuCustomize: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard {
        CardHeading(
            stringResource(R.string.settings_home_menu),
            Modifier.padding(start = YuukaSpacing.lg, top = YuukaSpacing.lg, bottom = YuukaSpacing.xs),
        )
        SettingActionRow(
            icon = YuukaIcons.Home,
            title = stringResource(R.string.settings_home_layout),
            valueBadge = "${settings.homeGridColumns} × ${settings.homeGridRows}",
            onClick = onEditHome,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Sliders,
            title = stringResource(R.string.menu_customize_toolbar),
            valueBadge = pluralStringResource(
                R.plurals.settings_menu_items_count,
                settings.menuActionIds.size,
                settings.menuActionIds.size,
            ),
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
    val profileSyncDescription = stringResource(R.string.common_account_sync)
    GlassCard(
        modifier = Modifier.semantics { contentDescription = profileSyncDescription },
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
                    text = pluralStringResource(
                        R.plurals.settings_accounts_count,
                        accountsCount,
                        accountsCount,
                    ),
                    tint = colors.surfaceElevated,
                    textColor = colors.textSecondary,
                )
                Spacer(Modifier.width(YuukaSpacing.xs))
            }
            val syncChipText = when {
                webDavSummary == null -> stringResource(R.string.settings_sync_not_configured)
                webDavSummary.lastSyncAt != null -> stringResource(R.string.settings_sync_synced)
                else -> stringResource(R.string.settings_webdav_configured)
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
private fun LanguageCard(
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = YuukaIcons.Language,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(YuukaSpacing.sm))
            Text(
                text = stringResource(R.string.settings_language),
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            ValueChip(text = languageBadgeLabel(language))
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        val autoLabel = stringResource(R.string.language_auto)
        GlassSegmentedPill(
            options = listOf(AppLanguage.Auto, AppLanguage.Chinese, AppLanguage.English),
            selected = language,
            labelOf = {
                when (it) {
                    AppLanguage.Auto -> autoLabel
                    AppLanguage.Chinese -> "中文"
                    AppLanguage.English -> "English"
                }
            },
            onSelect = onLanguageChange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun languageBadgeLabel(language: AppLanguage): String = when (language) {
    AppLanguage.Auto -> stringResource(R.string.language_auto_badge)
    AppLanguage.Chinese -> "中文"
    AppLanguage.English -> "English"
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
    val themeLabels = ThemeMode.entries.associateWith { mode ->
        stringResource(themeRes(mode))
    }
    val motionLabels = MotionSpeedPreset.entries.associateWith { preset ->
        stringResource(motionRes(preset))
    }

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

    GlassCard(
        contentPadding = PaddingValues(
            start = YuukaSpacing.lg,
            top = YuukaSpacing.sm,
            end = YuukaSpacing.lg,
            bottom = YuukaSpacing.lg,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CardHeading(stringResource(R.string.settings_appearance_motion), Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = chipScale
                        scaleY = chipScale
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { motionTestPulse++ }
                    .heightIn(min = 48.dp)
                    .padding(vertical = YuukaSpacing.sm)
                    .clip(YuukaShapes.pill)
                    .background(colors.accentSoft)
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
                    text = stringResource(R.string.settings_test_motion),
                    color = colors.accent,
                    style = YuukaType.caption,
                )
            }
        }

        Spacer(Modifier.height(YuukaSpacing.sm))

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
                text = stringResource(R.string.settings_theme_mode),
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            ValueChip(text = themeLabels.getValue(settings.themeMode))
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        GlassSegmentedPill(
            options = listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark),
            selected = settings.themeMode,
            labelOf = themeLabels::getValue,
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
                text = stringResource(R.string.settings_motion_speed),
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            ValueChip(text = motionLabels.getValue(settings.motionPreset))
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        GlassSegmentedPill(
            options = listOf(
                MotionSpeedPreset.Snappy,
                MotionSpeedPreset.Balanced,
                MotionSpeedPreset.Gentle,
            ),
            selected = settings.motionPreset,
            labelOf = motionLabels::getValue,
            onSelect = onMotionChange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BrowsingSettingsCard(
    settings: BrowserSettings,
    onStartupChange: (StartupMode, String) -> Unit,
    onSearchPreview: ((SearchPreview) -> SearchPreview) -> Unit,
    onOpenSearchEngineDialog: () -> Unit,
    onSelectUaMode: (UserAgentMode) -> Unit,
    onOpenCustomUaDialog: () -> Unit,
    onTextZoomChange: (Int) -> Unit,
) {
    var zoom by remember(settings.textZoomPercent) { mutableIntStateOf(settings.textZoomPercent) }
    val colors = LocalYuukaColors.current
    val uaLabels = UserAgentMode.entries.associateWith { mode ->
        stringResource(uaRes(mode))
    }
    val customUaPlaceholder = stringResource(R.string.settings_custom_ua_placeholder)
    val textZoomLabel = stringResource(R.string.settings_text_zoom)
    GlassCard {
        StartupSettings(settings, onStartupChange)
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Search,
            title = stringResource(R.string.settings_search_engine),
            valueBadge = searchEngineLabel(settings.searchEngine),
            onClick = onOpenSearchEngineDialog,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        Text(
            stringResource(R.string.settings_search_preview_show),
            color = colors.textSecondary,
            style = YuukaType.label,
            modifier = Modifier.padding(start = YuukaSpacing.lg, top = YuukaSpacing.md),
        )
        SettingSwitchRow(
            YuukaIcons.Bookmark,
            stringResource(R.string.common_bookmarks),
            settings.searchPreview.bookmarks,
            { checked ->
            onSearchPreview { it.withSources(bookmarks = checked) }
            },
        )
        SettingSwitchRow(
            YuukaIcons.History,
            stringResource(R.string.settings_browsing_history),
            settings.searchPreview.history,
            { checked ->
            onSearchPreview { it.withSources(history = checked) }
            },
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
                    imageVector = YuukaIcons.Desktop,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.md))
                Text(
                    text = stringResource(R.string.settings_default_ua),
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(text = uaLabels.getValue(settings.defaultUaMode))
            }
            GlassSegmentedPill(
                options = listOf(UserAgentMode.Mobile, UserAgentMode.Desktop, UserAgentMode.Custom),
                selected = settings.defaultUaMode,
                labelOf = uaLabels::getValue,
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
                        .heightIn(min = 48.dp)
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = settings.customUa.ifBlank { customUaPlaceholder },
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
                    text = textZoomLabel,
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(text = "$zoom%")
            }
            GlassSlider(
                value = zoom.toFloat(),
                modifier = Modifier.semantics { contentDescription = textZoomLabel },
                onValueChange = { zoom = ((it / 5f).roundToInt() * 5).coerceIn(50, 200) },
                valueRange = 50f..200f,
                onValueChangeFinished = { onTextZoomChange(zoom) },
            )
        }
    }
}

@Composable
private fun StartupSettings(settings: BrowserSettings, onSave: (StartupMode, String) -> Unit) {
    val colors = LocalYuukaColors.current
    var open by remember { mutableStateOf(false) }
    val labels = mapOf(
        StartupMode.Restore to stringResource(R.string.settings_restore_tabs),
        StartupMode.Clear to stringResource(R.string.settings_clear_tabs),
        StartupMode.Homepage to stringResource(R.string.settings_open_home),
    )
    SettingActionRow(
        YuukaIcons.ReopenTab, stringResource(R.string.settings_startup), { open = true },
        valueBadge = labels.getValue(settings.startupMode),
    )
    HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
    SettingActionRow(
        YuukaIcons.Home, stringResource(R.string.common_home), { open = true },
        valueBadge = QuickDialSite.address(settings.homeUrl)?.host?.take(24) ?: stringResource(R.string.settings_builtin_home),
    )
    if (!open) return
    var mode by remember { mutableStateOf(settings.startupMode) }
    var input by remember { mutableStateOf(settings.homeUrl) }
    val address = QuickDialSite.address(input)
    val valid = address != null || input.isBlank() && mode != StartupMode.Homepage
    GlassDialog(true, { open = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            Text(stringResource(R.string.settings_startup), color = colors.textPrimary, style = YuukaType.title)
            labels.forEach { (option, label) ->
                val selected = option == mode
                Row(
                    Modifier.fillMaxWidth().clip(YuukaShapes.control)
                        .background(if (selected) colors.accentSoft else colors.surfaceSunken)
                        .selectable(selected, role = Role.RadioButton) { mode = option }
                        .heightIn(min = 48.dp).padding(horizontal = YuukaSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, Modifier.weight(1f), color = if (selected) colors.accent else colors.textPrimary, style = YuukaType.bodyMedium)
                    if (selected) Icon(YuukaIcons.Check, null, Modifier.size(18.dp), colors.accent)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.common_home), Modifier.weight(1f), color = colors.textPrimary, style = YuukaType.title)
                Text(
                    stringResource(R.string.common_reset_default), color = colors.accent, style = YuukaType.label,
                    modifier = Modifier.clickable {
                        input = ""
                        if (mode == StartupMode.Homepage) mode = StartupMode.Clear
                    }.padding(YuukaSpacing.sm),
                )
            }
            GlassTextField(
                input, { input = it }, if (mode == StartupMode.Homepage) "https://example.com" else stringResource(R.string.settings_builtin_home),
                leadingIcon = YuukaIcons.Globe,
            )
            if (!valid && input.isNotBlank()) {
                Text(stringResource(R.string.settings_invalid_home), color = colors.danger, style = YuukaType.label)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                GlassButton(stringResource(R.string.common_cancel), { open = false }, Modifier.weight(1f), GlassButtonTone.Tonal)
                GlassButton(stringResource(R.string.common_save), {
                    onSave(mode, address?.toString().orEmpty())
                    open = false
                }, Modifier.weight(1f), enabled = valid)
            }
        }
    }
}

@Composable
private fun PrivacySettingsCard(
    settings: BrowserSettings,
    onJavaScriptChange: (Boolean) -> Unit,
    onAcceptCookiesChange: (Boolean) -> Unit,
    onBlockThirdPartyCookiesChange: (Boolean) -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard {
        SettingSwitchRow(
            icon = YuukaIcons.Script,
            title = "JavaScript",
            checked = settings.javaScriptEnabled,
            onCheckedChange = onJavaScriptChange,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingSwitchRow(
            icon = YuukaIcons.Lock,
            title = stringResource(R.string.settings_allow_cookies),
            checked = settings.acceptCookies,
            onCheckedChange = onAcceptCookiesChange,
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingSwitchRow(
            icon = YuukaIcons.Shield,
            title = stringResource(R.string.settings_block_third_party_cookies),
            checked = settings.blockThirdPartyCookies,
            onCheckedChange = onBlockThirdPartyCookiesChange,
        )

    }
}

@Composable
private fun ExtensionsCard(
    scriptUpdates: Int,
    enabledPluginsCount: Int,
    onOpenRoute: (AppRoute) -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard {
        SettingActionRow(
            icon = YuukaIcons.Script,
            title = stringResource(R.string.quick_dial_userscripts),
            valueBadge = scriptUpdatesBadge(scriptUpdates),
            onClick = { onOpenRoute(AppRoute.Userscripts) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Plugin,
            title = stringResource(R.string.settings_plugin_center),
            valueBadge = stringResource(R.string.settings_plugins_enabled_count, enabledPluginsCount),
            onClick = { onOpenRoute(AppRoute.Plugins) },
        )
    }
}

@Composable
private fun LibraryCard(onOpenRoute: (AppRoute) -> Unit, onRequestClearData: () -> Unit) {
    val colors = LocalYuukaColors.current
    GlassCard {
        SettingActionRow(
            icon = YuukaIcons.Bookmark,
            title = stringResource(R.string.settings_manage_bookmarks),
            onClick = { onOpenRoute(AppRoute.Bookmarks()) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.History,
            title = stringResource(R.string.settings_browsing_history),
            onClick = { onOpenRoute(AppRoute.History) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(
            icon = YuukaIcons.Download,
            title = stringResource(R.string.settings_manage_downloads),
            onClick = { onOpenRoute(AppRoute.Downloads) },
        )
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)

        SettingActionRow(
            icon = YuukaIcons.Trash,
            title = stringResource(R.string.clear_data_title),
            iconTint = colors.danger,
            onClick = onRequestClearData,
        )
    }
}

@Composable
private fun HelpAboutCard(
    onCheckUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCredits: () -> Unit,
    onOpenHelp: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard {
        Row(
            Modifier.fillMaxWidth().padding(start = 9.dp, end = YuukaSpacing.sm, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_github),
                contentDescription = stringResource(R.string.settings_github_repository),
                tint = colors.textPrimary,
                modifier = Modifier.size(48.dp).clip(YuukaShapes.control)
                    .clickable { onOpenUrl("https://github.com/gbandszxc/yuuka") }
                    .padding(7.dp)
                    .clip(YuukaShapes.chip)
                    .background(colors.textPrimary.copy(alpha = 0.08f))
                    .padding(7.dp),
            )
            Row(
                Modifier.weight(1f).clip(YuukaShapes.control).clickable(onClick = onCheckUpdate)
                    .height(52.dp).padding(start = 5.dp, end = YuukaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.settings_check_updates),
                    style = YuukaType.bodyMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Icon(YuukaIcons.Refresh, null, tint = colors.accent, modifier = Modifier.size(16.dp))
            }
        }
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(YuukaIcons.Script, stringResource(R.string.settings_open_source_licenses), onCredits)
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        SettingActionRow(YuukaIcons.Help, stringResource(R.string.settings_help_faq), onOpenHelp)
    }
}

private data class Library(val name: String, val project: String, val license: String = "Apache 2.0")

private val libraries = listOf(
    Library("Kotlin", "JetBrains/kotlin"),
    Library("Kotlin Coroutines", "Kotlin/kotlinx.coroutines"),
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
fun OpenSourceCreditsScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Column(modifier.fillMaxSize().yuukaCanvasBackdrop()) {
        GlassTopBar(stringResource(R.string.settings_open_source_licenses), onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(YuukaSpacing.lg)) {
            GlassCard {
                libraries.forEachIndexed { index, library ->
                    if (index != 0) HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                    val libraryName = if (library.name == "Kotlin Coroutines") {
                        stringResource(R.string.library_kotlin_coroutines)
                    } else {
                        library.name
                    }
                    SettingActionRow(
                        icon = YuukaIcons.Script,
                        title = libraryName,
                        valueBadge = library.license,
                        onClick = { onOpenUrl("https://github.com/${library.project}") },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSidebar(
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
        content = content,
    )
}

@Composable
private fun SettingsCategoryPane(
    category: SettingsCategory,
    content: @Composable (SettingsCategory) -> Unit,
) {
    key(category) {
        if (category == SettingsCategory.ProfileSync || category == SettingsCategory.WebViewCore) {
            content(category)
        } else {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
            ) {
                content(category)
            }
        }
    }
}

@Composable
private fun SettingsIndex(
    settings: BrowserSettings,
    webViewDiagnostics: WebViewDiagnostics,
    scriptUpdates: Int,
    onSelect: (SettingsCategory) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val webViewBadge = if (webViewDiagnostics.majorVersion > 0) {
        val health = when (webViewDiagnostics.health) {
            WebViewHealth.Modern -> stringResource(R.string.webview_health_modern)
            WebViewHealth.Aging -> stringResource(R.string.webview_health_aging)
            WebViewHealth.Outdated -> stringResource(R.string.webview_health_outdated)
            WebViewHealth.Missing -> stringResource(R.string.webview_health_missing)
        }
        "v${webViewDiagnostics.majorVersion} · $health"
    } else {
        stringResource(R.string.webview_not_detected)
    }

    @Composable
    fun CategoryRow(category: SettingsCategory, badge: String? = null) {
        SettingActionRow(
            category.icon,
            stringResource(category.titleRes),
            { onSelect(category) },
            valueBadge = badge,
        )
    }

    @Composable
    fun Divider() {
        HorizontalDivider(Modifier.padding(start = 62.dp), color = colors.divider, thickness = 0.5.dp)
    }

    GlassCard {
        CategoryRow(SettingsCategory.Appearance, themeLabel(settings.themeMode))
        Divider()
        CategoryRow(SettingsCategory.Browsing, searchEngineLabel(settings.searchEngine))
        Divider()
        CategoryRow(SettingsCategory.Privacy)
        Divider()
        CategoryRow(SettingsCategory.Notifications)
    }
    GlassCard {
        CategoryRow(SettingsCategory.Extensions, scriptUpdatesBadge(scriptUpdates))
        Divider()
        CategoryRow(SettingsCategory.Library)
        Divider()
        CategoryRow(SettingsCategory.WebViewCore, webViewBadge)
    }
}

@Composable
private fun TabletCategorySidebar(
    selected: SettingsCategory,
    onSelect: (SettingsCategory) -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard(contentPadding = PaddingValues(YuukaSpacing.sm)) {
        SettingsCategory.entries.forEach { category ->
            val active = category == selected
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clip(YuukaShapes.control)
                    .background(if (active) colors.accentSoft else colors.surface)
                    .selectable(selected = active, role = Role.Tab) { onSelect(category) }
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    tint = if (active) colors.accent else colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(category.titleRes),
                    color = if (active) colors.accent else colors.textPrimary,
                    style = YuukaType.bodyMedium,
                )
            }
        }
    }
}

@StringRes
private fun themeRes(mode: ThemeMode): Int = when (mode) {
    ThemeMode.System -> R.string.theme_system
    ThemeMode.Light -> R.string.theme_light
    ThemeMode.Dark -> R.string.theme_dark
}

@StringRes
private fun motionRes(preset: MotionSpeedPreset): Int = when (preset) {
    MotionSpeedPreset.Snappy -> R.string.motion_snappy
    MotionSpeedPreset.Balanced -> R.string.motion_balanced
    MotionSpeedPreset.Gentle -> R.string.motion_gentle
}

@StringRes
private fun uaRes(mode: UserAgentMode): Int = when (mode) {
    UserAgentMode.Mobile -> R.string.ua_mobile
    UserAgentMode.Desktop -> R.string.ua_desktop
    UserAgentMode.Custom -> R.string.common_custom
}

@Composable
private fun searchEngineLabel(engine: SearchEngine): String = when (engine) {
    SearchEngine.Custom -> stringResource(R.string.common_custom)
    else -> engine.displayName
}

@Composable
private fun themeLabel(mode: ThemeMode): String = stringResource(themeRes(mode))

@Composable
private fun scriptUpdatesBadge(count: Int): String? =
    if (count > 0) {
        pluralStringResource(R.plurals.settings_script_updates_available, count, count)
    } else {
        null
    }
