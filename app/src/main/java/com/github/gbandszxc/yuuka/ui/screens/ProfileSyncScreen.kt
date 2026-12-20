package com.github.gbandszxc.yuuka.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.repository.BackupManager
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigSummary
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.WebDavPresets
import com.github.gbandszxc.yuuka.i18n.AppLocale
import com.github.gbandszxc.yuuka.ui.browser.AccountAvatarBadge
import com.github.gbandszxc.yuuka.ui.browser.AccountSwitcherDialog
import com.github.gbandszxc.yuuka.ui.browser.CreateAccountDialog
import com.github.gbandszxc.yuuka.ui.browser.rememberAvatarPicker
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.SettingSwitchRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun ProfileSyncScreen(
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
    onSwitchAccount: (String) -> Unit,
    onCreateAccount: suspend (nickname: String, avatarBytes: ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onSaveProfile: suspend (nickname: String) -> Unit,
    onSaveAvatarBytes: suspend (ByteArray, String) -> Unit,
    onClearAvatar: suspend () -> Unit,
    onSaveWebDavConfig: suspend (
        presetId: String,
        serverUrl: String,
        remotePath: String,
        username: String,
        password: String?,
        syncSettings: Boolean,
        syncBookmarks: Boolean,
        syncProfile: Boolean,
        syncUserscripts: Boolean,
        syncHome: Boolean,
        syncHistory: Boolean,
    ) -> Unit,
    onClearWebDavConfig: suspend () -> Unit,
    onTestWebDav: suspend (ResolvedWebDavCredentials) -> SyncResult,
    backups: BackupManager,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = stringResource(R.string.common_account_sync),
            onBack = onBack,
        )
        ProfileSyncContent(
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
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSyncContent(
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
    onSwitchAccount: (String) -> Unit,
    onCreateAccount: suspend (nickname: String, avatarBytes: ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onSaveProfile: suspend (nickname: String) -> Unit,
    onSaveAvatarBytes: suspend (ByteArray, String) -> Unit,
    onClearAvatar: suspend () -> Unit,
    onSaveWebDavConfig: suspend (
        presetId: String,
        serverUrl: String,
        remotePath: String,
        username: String,
        password: String?,
        syncSettings: Boolean,
        syncBookmarks: Boolean,
        syncProfile: Boolean,
        syncUserscripts: Boolean,
        syncHome: Boolean,
        syncHistory: Boolean,
    ) -> Unit,
    onClearWebDavConfig: suspend () -> Unit,
    onTestWebDav: suspend (ResolvedWebDavCredentials) -> SyncResult,
    backups: BackupManager,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()

    var switchingAccount by remember(activeAccount.id) { mutableStateOf(false) }
    var showCreateAccountDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    var editing by remember(activeAccount.id) { mutableStateOf(false) }
    var configuring by remember { mutableStateOf(false) }

    val avatarPicker = rememberAvatarPicker { bytes ->
        onSaveAvatarBytes(bytes, "avatar.webp")
        onShowToast(context.getString(R.string.profile_avatar_updated))
    }
    var removingAvatar by remember(activeAccount.id) { mutableStateOf(false) }
    if (removingAvatar) {
        DeleteConfirmDialog(
            title = stringResource(R.string.profile_remove_avatar_title),
            name = profile.nickname,
            onDismiss = { removingAvatar = false },
            onConfirm = {
                removingAvatar = false
                scope.launch {
                    onClearAvatar()
                    onShowToast(context.getString(R.string.profile_avatar_cleared))
                }
            },
            confirmLabel = stringResource(R.string.common_remove),
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
    ) {
        GlassCard {
            Row(
                modifier = Modifier.fillMaxWidth().padding(YuukaSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                AccountAvatarBadge(
                    account = activeAccount.copy(
                        nickname = profile.nickname,
                        avatarPath = profile.avatarPath,
                        updatedAt = profile.updatedAt,
                    ),
                    size = 52.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.profile_change_avatar),
                            onClick = avatarPicker,
                        ),
                )
                Row(
                    Modifier.weight(1f).height(48.dp).clip(YuukaShapes.control)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.profile_edit),
                        ) { editing = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Text(
                        text = profile.nickname.ifBlank { "Yuuka" },
                        color = colors.textPrimary,
                        style = YuukaType.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        YuukaIcons.Edit,
                        stringResource(R.string.profile_edit),
                        Modifier.size(16.dp),
                        tint = colors.textSecondary,
                    )
                }
                GlassButton(
                    stringResource(R.string.account_switch_title),
                    { switchingAccount = true },
                    tone = GlassButtonTone.Tonal,
                    compact = true,
                )
            }
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            androidx.compose.runtime.key(activeAccount.id) {
                PasswordManagerSetting(
                    account = activeAccount.id,
                    configured = webDavSummary != null,
                    onShowToast = onShowToast,
                )
            }
        }

        if (editing) {
            var nickname by remember { mutableStateOf(profile.nickname) }
            GlassDialog(visible = true, onDismissRequest = { editing = false }) {
                Text(stringResource(R.string.profile_edit), color = colors.textPrimary, style = YuukaType.title)
                Spacer(Modifier.height(YuukaSpacing.lg))
                GlassTextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    placeholder = stringResource(R.string.profile_nickname_placeholder),
                    leadingIcon = YuukaIcons.Profile,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(YuukaSpacing.md))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    ValueChip(
                        text = stringResource(R.string.profile_change_avatar),
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                        modifier = Modifier.clip(YuukaShapes.pill).clickable(onClick = avatarPicker),
                    )
                    if (profile.avatarPath != null) {
                        ValueChip(
                            text = stringResource(R.string.profile_remove_avatar),
                            tint = colors.dangerSoft,
                            textColor = colors.danger,
                            modifier = Modifier.clip(YuukaShapes.pill).clickable { editing = false; removingAvatar = true },
                        )
                    }
                    if (activeAccount.id != AccountIds.DEFAULT) {
                        ValueChip(
                            text = stringResource(R.string.profile_delete_account),
                            tint = colors.dangerSoft,
                            textColor = colors.danger,
                            modifier = Modifier.clip(YuukaShapes.pill).clickable { editing = false; showDeleteAccountDialog = true },
                        )
                    }
                }
                Spacer(Modifier.height(YuukaSpacing.lg))
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    GlassButton(
                        stringResource(R.string.common_cancel),
                        { editing = false },
                        Modifier.weight(1f),
                        tone = GlassButtonTone.Tonal,
                    )
                    GlassButton(stringResource(R.string.common_save), {
                        scope.launch {
                            onSaveProfile(nickname)
                            editing = false
                            onShowToast(context.getString(R.string.profile_saved))
                        }
                    }, Modifier.weight(1f), enabled = nickname.isNotBlank())
                }
            }
        }

        BackupControls(
            backups = backups,
            config = webDavSummary,
            onConfigure = { configuring = true },
            onShowToast = onShowToast,
        )
        if (configuring) {
            WebDavConfigDialog(
                webDavSummary, onSaveWebDavConfig, onClearWebDavConfig, onTestWebDav, onShowToast,
                onDismiss = { configuring = false },
            )
        }

        Spacer(Modifier.navigationBarsPadding())
    }

    if (switchingAccount) {
        AccountSwitcherDialog(
            accounts = accounts,
            activeAccount = activeAccount,
            onSelectAccount = onSwitchAccount,
            onCreateAccount = { showCreateAccountDialog = true },
            onDismiss = { switchingAccount = false },
        )
    }

    CreateAccountDialog(
        visible = showCreateAccountDialog,
        onDismiss = { showCreateAccountDialog = false },
        onCreate = { newName, avatar ->
            showCreateAccountDialog = false
            scope.launch {
                onCreateAccount(newName, avatar)
            }
        },
    )

    GlassDialog(
        visible = showDeleteAccountDialog,
        onDismissRequest = { showDeleteAccountDialog = false },
    ) {
        Text(
            stringResource(R.string.profile_delete_account_title),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )
        Spacer(Modifier.height(YuukaSpacing.md))
        Text(
            text = stringResource(R.string.profile_delete_account_body, activeAccount.nickname),
            color = colors.textSecondary,
            style = YuukaType.body,
        )
        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            GlassButton(
                text = stringResource(R.string.common_cancel),
                tone = GlassButtonTone.Tonal,
                onClick = { showDeleteAccountDialog = false },
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = stringResource(R.string.common_delete),
                tone = GlassButtonTone.Danger,
                onClick = {
                    val targetId = activeAccount.id
                    showDeleteAccountDialog = false
                    scope.launch {
                        onDeleteAccount(targetId)
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebDavConfigDialog(
    webDavSummary: WebDavConfigSummary?,
    onSaveWebDavConfig: suspend (
        presetId: String,
        serverUrl: String,
        remotePath: String,
        username: String,
        password: String?,
        syncSettings: Boolean,
        syncBookmarks: Boolean,
        syncProfile: Boolean,
        syncUserscripts: Boolean,
        syncHome: Boolean,
        syncHistory: Boolean,
    ) -> Unit,
    onClearWebDavConfig: suspend () -> Unit,
    onTestWebDav: suspend (ResolvedWebDavCredentials) -> SyncResult,
    onShowToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val defaultPreset = WebDavPresets.all.first()
    val draftUrlsByPreset = remember { mutableStateMapOf<String, String>() }
    val savedSnapshot = remember(webDavSummary) {
        webDavSummary?.copy(presetId = WebDavPresets.byId(webDavSummary.presetId).id)
    }
    var presetId by remember { mutableStateOf(savedSnapshot?.presetId ?: defaultPreset.id) }
    var serverUrl by remember { mutableStateOf(savedSnapshot?.serverUrl ?: defaultPreset.defaultUrl) }
    var remotePath by remember { mutableStateOf(savedSnapshot?.remotePath ?: defaultPreset.defaultRemotePath) }
    var username by remember { mutableStateOf(savedSnapshot?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember(password.isEmpty()) { mutableStateOf(false) }
    var syncSettings by remember { mutableStateOf(savedSnapshot?.syncSettings ?: true) }
    var syncBookmarks by remember { mutableStateOf(savedSnapshot?.syncBookmarks ?: true) }
    var syncProfile by remember { mutableStateOf(savedSnapshot?.syncProfile ?: true) }
    var syncUserscripts by remember { mutableStateOf(savedSnapshot?.syncUserscripts ?: true) }
    var syncHome by remember { mutableStateOf(savedSnapshot?.syncHome ?: true) }
    var syncHistory by remember { mutableStateOf(savedSnapshot?.syncHistory ?: true) }
    var isBusy by remember { mutableStateOf(false) }
    var testResult by remember(serverUrl, remotePath, username, password) { mutableStateOf<SyncResult?>(null) }

    val hasSavedPassword = savedSnapshot?.hasPassword == true &&
        savedSnapshot.serverUrl == serverUrl.trim() && savedSnapshot.username == username.trim()

    val selectedPreset = remember(presetId) { WebDavPresets.byId(presetId) }
    val normalizedRemotePath = remotePath.trim().ifEmpty { "Yuuka" }

    GlassDialog(true, { if (!isBusy) onDismiss() }, secure = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardHeading(stringResource(R.string.sync_server_config), Modifier.weight(1f))
            if (isBusy) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                GlassCircleButton(YuukaIcons.Close, stringResource(R.string.common_close), onDismiss, size = 36.dp)
            }
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 400.dp) 4 else 2
                FlowRow(maxItemsInEachRow = columns) {
                    WebDavPresets.all.forEach { preset ->
                        val selected = preset.id == presetId
                        Box(
                            modifier = Modifier.weight(1f).padding(2.dp).clip(YuukaShapes.control)
                                .background(if (selected) colors.accentSoft else colors.surfaceSunken)
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    draftUrlsByPreset[presetId] = serverUrl
                                    presetId = preset.id
                                    val savedForTarget = savedSnapshot?.takeIf { it.presetId == preset.id }
                                    serverUrl = draftUrlsByPreset[preset.id]
                                        ?: savedForTarget?.serverUrl?.takeIf { it.isNotBlank() }
                                        ?: preset.defaultUrl
                                    if (remotePath.isBlank()) {
                                        remotePath = preset.defaultRemotePath
                                    }
                                }.heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(AppLocale.webDavPresetNameRes(preset.id)),
                                color = if (selected) colors.accent else colors.textSecondary,
                                style = YuukaType.label,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(YuukaSpacing.md))

            GlassTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                placeholder = selectedPreset.urlPlaceholder,
                leadingIcon = YuukaIcons.Globe,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(YuukaSpacing.sm))

            GlassTextField(
                value = remotePath,
                onValueChange = { remotePath = it },
                placeholder = stringResource(R.string.sync_remote_path_placeholder),
                leadingIcon = YuukaIcons.Folder,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(YuukaSpacing.sm))

            GlassTextField(
                value = username,
                onValueChange = { username = it },
                placeholder = stringResource(R.string.sync_username_placeholder),
                leadingIcon = YuukaIcons.Profile,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(YuukaSpacing.sm))

            PasswordGlassField(
                value = password,
                onValueChange = { password = it },
                placeholder = stringResource(
                    if (hasSavedPassword) R.string.sync_password_saved else R.string.sync_password_placeholder,
                ),
                showPassword = showPassword,
                onToggleVisible = if (password.isEmpty()) null else ({ showPassword = !showPassword }),
                modifier = Modifier.fillMaxWidth(),
            )

            CardHeading(
                stringResource(R.string.sync_content_heading),
                Modifier.padding(start = YuukaSpacing.lg, top = YuukaSpacing.lg, bottom = YuukaSpacing.xs),
            )
            SettingSwitchRow(
                icon = YuukaIcons.Home,
                title = stringResource(R.string.sync_home),
                checked = syncHome,
                onCheckedChange = { syncHome = it },
            )
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingSwitchRow(
                icon = YuukaIcons.Bookmark,
                title = stringResource(R.string.common_bookmarks),
                checked = syncBookmarks,
                onCheckedChange = { syncBookmarks = it },
            )
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingSwitchRow(
                icon = YuukaIcons.History,
                title = stringResource(R.string.settings_browsing_history),
                checked = syncHistory,
                onCheckedChange = { syncHistory = it },
            )
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingSwitchRow(
                icon = YuukaIcons.Settings,
                title = stringResource(R.string.sync_browser_settings),
                checked = syncSettings,
                onCheckedChange = { syncSettings = it },
            )
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingSwitchRow(
                icon = YuukaIcons.Profile,
                title = stringResource(R.string.sync_profile),
                checked = syncProfile,
                onCheckedChange = { syncProfile = it },
            )
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingSwitchRow(
                icon = YuukaIcons.Script,
                title = stringResource(R.string.quick_dial_userscripts),
                checked = syncUserscripts,
                onCheckedChange = { syncUserscripts = it },
            )
            if (webDavSummary != null) {
                var confirmingClear by remember { mutableStateOf(false) }
                GlassButton(
                    text = stringResource(R.string.sync_clear_config),
                    tone = GlassButtonTone.Danger,
                    enabled = !isBusy,
                    onClick = { confirmingClear = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirmingClear) {
                    DeleteConfirmDialog(
                        title = stringResource(R.string.sync_clear_config_title),
                        name = webDavSummary.serverUrl,
                        confirmLabel = stringResource(R.string.common_clear),
                        onDismiss = { confirmingClear = false },
                        onConfirm = {
                            confirmingClear = false
                            isBusy = true
                            scope.launch {
                                onClearWebDavConfig()
                                onDismiss()
                                onShowToast(context.getString(R.string.sync_config_cleared))
                            }
                        },
                    )
                }
            }
        }
        testResult?.let {
            Text(
                it.message, Modifier.padding(top = YuukaSpacing.sm), style = YuukaType.label,
                color = if (it.success) colors.accent else colors.danger,
            )
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        val ready = !isBusy && serverUrl.isNotBlank()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            GlassButton(
                stringResource(R.string.sync_test_connection),
                {
                    isBusy = true
                    scope.launch {
                        testResult = onTestWebDav(
                            ResolvedWebDavCredentials(serverUrl.trim(), normalizedRemotePath, username.trim(), password),
                        )
                        isBusy = false
                    }
                },
                Modifier.weight(1f), tone = GlassButtonTone.Tonal, enabled = ready,
            )
            GlassButton(
                stringResource(R.string.sync_save_config),
                {
                    isBusy = true
                    scope.launch {
                        onSaveWebDavConfig(
                            presetId,
                            serverUrl.trim(),
                            normalizedRemotePath,
                            username.trim(),
                            password.ifEmpty { null },
                            syncSettings,
                            syncBookmarks,
                            syncProfile,
                            syncUserscripts,
                            syncHome,
                            syncHistory,
                        )
                        onShowToast(context.getString(R.string.sync_config_saved))
                        onDismiss()
                    }
                },
                Modifier.weight(1f), enabled = ready,
            )
        }
    }
}

@Composable
internal fun PasswordGlassField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    showPassword: Boolean,
    onToggleVisible: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 46.dp)
            .clip(YuukaShapes.control)
            .background(colors.surfaceSunken)
            .border(0.75.dp, colors.divider, YuukaShapes.control)
            .padding(horizontal = YuukaSpacing.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = YuukaIcons.Lock,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(YuukaSpacing.sm))
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = colors.textSecondary,
                    style = YuukaType.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = YuukaType.body.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (onToggleVisible != null) {
            Spacer(Modifier.width(YuukaSpacing.xs))
            ValueChip(
                text = stringResource(if (showPassword) R.string.common_hide else R.string.common_show),
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .clickable(onClick = onToggleVisible),
            )
        }
    }
}

private val SyncTimeFormatterCache = java.util.concurrent.ConcurrentHashMap<Locale, DateTimeFormatter>()

internal fun formatSyncTime(millis: Long, locale: Locale): String {
    val formatter = SyncTimeFormatterCache.getOrPut(locale) {
        val pattern = DateFormat.getBestDateTimePattern(locale, "yMMMdHHmmss")
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(formatter)
}
