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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.YuukaApp
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.repository.AiCloudPrepareResult
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigInput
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
import com.github.gbandszxc.yuuka.ui.components.GlassDialogActions
import com.github.gbandszxc.yuuka.ui.components.GlassPasswordField
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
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
    hostState: SettingsHostState,
    hostActions: SettingsHostActions,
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
            hostState = hostState,
            hostActions = hostActions,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSyncContent(
    hostState: SettingsHostState,
    hostActions: SettingsHostActions,
    modifier: Modifier = Modifier,
) {
    val accounts = hostState.accounts
    val activeAccount = hostState.activeAccount
    val profile = hostState.profile
    val webDavSummary = hostState.webDavSummary
    val backups = hostState.backups
    val onSwitchAccount = hostActions.onSwitchAccount
    val onCreateAccount = hostActions.onCreateAccount
    val onDeleteAccount = hostActions.onDeleteAccount
    val onSaveProfile = hostActions.onSaveProfile
    val onSaveAvatarBytes = hostActions.onSaveAvatarBytes
    val onClearAvatar = hostActions.onClearAvatar
    val onSaveWebDavConfig = hostActions.onSaveWebDavConfig
    val onClearWebDavConfig = hostActions.onClearWebDavConfig
    val onTestWebDav = hostActions.onTestWebDav
    val onShowToast = hostActions.onShowToast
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
                HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                AiKeySyncSetting(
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
                GlassDialogActions(
                    confirmText = stringResource(R.string.common_save),
                    onCancel = { editing = false },
                    onConfirm = {
                        scope.launch {
                            onSaveProfile(nickname)
                            editing = false
                            onShowToast(context.getString(R.string.profile_saved))
                        }
                    },
                    confirmEnabled = nickname.isNotBlank(),
                )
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

    if (showDeleteAccountDialog) {
        DeleteConfirmDialog(
            title = stringResource(R.string.profile_delete_account_title),
            name = stringResource(R.string.profile_delete_account_body, activeAccount.nickname),
            onDismiss = { showDeleteAccountDialog = false },
            onConfirm = {
                val targetId = activeAccount.id
                showDeleteAccountDialog = false
                scope.launch { onDeleteAccount(targetId) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebDavConfigDialog(
    webDavSummary: WebDavConfigSummary?,
    onSaveWebDavConfig: suspend (WebDavConfigInput) -> Unit,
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

            GlassPasswordField(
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
            listOf(
                Triple(YuukaIcons.Home, R.string.sync_home, syncHome to { v: Boolean -> syncHome = v }),
                Triple(YuukaIcons.Bookmark, R.string.common_bookmarks, syncBookmarks to { v: Boolean -> syncBookmarks = v }),
                Triple(YuukaIcons.History, R.string.settings_browsing_history, syncHistory to { v: Boolean -> syncHistory = v }),
                Triple(YuukaIcons.Settings, R.string.sync_browser_settings, syncSettings to { v: Boolean -> syncSettings = v }),
                Triple(YuukaIcons.Profile, R.string.sync_profile, syncProfile to { v: Boolean -> syncProfile = v }),
                Triple(YuukaIcons.Script, R.string.quick_dial_userscripts, syncUserscripts to { v: Boolean -> syncUserscripts = v }),
            ).forEachIndexed { index, (icon, labelRes, state) ->
                if (index > 0) HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                SettingSwitchRow(icon, stringResource(labelRes), state.first, state.second)
            }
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
        GlassDialogActions(
            cancelText = stringResource(R.string.sync_test_connection),
            confirmText = stringResource(R.string.sync_save_config),
            onCancel = {
                isBusy = true
                scope.launch {
                    testResult = onTestWebDav(
                        ResolvedWebDavCredentials(serverUrl.trim(), normalizedRemotePath, username.trim(), password),
                    )
                    isBusy = false
                }
            },
            onConfirm = {
                isBusy = true
                scope.launch {
                    onSaveWebDavConfig(
                        WebDavConfigInput(
                            presetId, serverUrl.trim(), normalizedRemotePath, username.trim(),
                            password.ifEmpty { null }, syncSettings, syncBookmarks, syncProfile,
                            syncUserscripts, syncHome, syncHistory,
                        ),
                    )
                    onShowToast(context.getString(R.string.sync_config_saved))
                    onDismiss()
                }
            },
            cancelEnabled = ready,
            confirmEnabled = ready,
        )
    }
}

@Composable
private fun AiKeySyncSetting(
    account: String,
    configured: Boolean,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val aiConfigs = (context.applicationContext as YuukaApp).repository.aiConfigs
    val state by aiConfigs.states.collectAsStateWithLifecycle()
    if (state.account != account) return
    val scope = rememberCoroutineScope()
    var masterDialogMode by remember { mutableStateOf<AiMasterDialogMode?>(null) }
    var busy by remember { mutableStateOf(false) }

    val badge = when {
        state.syncLocked -> stringResource(R.string.ai_models_sync_locked)
        state.syncPending -> stringResource(R.string.ai_models_sync_pending)
        state.syncExists -> stringResource(R.string.ai_models_sync_synced)
        else -> stringResource(R.string.ai_models_sync_local_only)
    }

    SettingActionRow(
        icon = YuukaIcons.Ai,
        title = stringResource(R.string.backup_ai_vault),
        valueBadge = badge,
        enabled = !busy,
        onClick = {
            if (state.syncLocked && !configured) {
                masterDialogMode = AiMasterDialogMode.Unlock
                return@SettingActionRow
            }
            if (!configured) {
                onShowToast(context.getString(R.string.ai_models_sync_need_webdav))
                return@SettingActionRow
            }
            busy = true
            scope.launch {
                val result = aiConfigs.prepareCloudSync(account)
                busy = false
                when (result) {
                    AiCloudPrepareResult.AutoSynced ->
                        onShowToast(context.getString(R.string.ai_models_sync_synced_toast))
                    AiCloudPrepareResult.NeedsCreate ->
                        masterDialogMode = AiMasterDialogMode.Create
                    AiCloudPrepareResult.NeedsUnlock ->
                        masterDialogMode = AiMasterDialogMode.Unlock
                    is AiCloudPrepareResult.Error ->
                        onShowToast(result.message)
                }
            }
        },
    )

    masterDialogMode?.let { mode ->
        AiMasterPasswordDialog(
            mode = mode,
            onSubmit = { master ->
                val result = aiConfigs.unlockOrCreateCloudSync(
                    id = account,
                    master = master,
                    create = mode == AiMasterDialogMode.Create,
                )
                if (result.success) {
                    masterDialogMode = null
                    val toastRes = if (mode == AiMasterDialogMode.Create) {
                        R.string.ai_models_sync_enabled_toast
                    } else {
                        R.string.ai_models_sync_unlocked_toast
                    }
                    onShowToast(context.getString(toastRes))
                }
                result
            },
            onDismiss = { masterDialogMode = null },
        )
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
