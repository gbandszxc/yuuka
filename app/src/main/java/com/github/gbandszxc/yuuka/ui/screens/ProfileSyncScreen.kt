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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.LaunchedEffect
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
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigEditable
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
    onLoadEditableConfig: suspend () -> WebDavConfigEditable?,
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
    onTestWebDav: suspend (ResolvedWebDavCredentials?) -> SyncResult,
    onSyncBidirectional: suspend () -> SyncResult,
    onUploadBackup: suspend () -> SyncResult,
    onRestoreBackup: suspend () -> SyncResult,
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
            onLoadEditableConfig = onLoadEditableConfig,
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
    onLoadEditableConfig: suspend () -> WebDavConfigEditable?,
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
    onTestWebDav: suspend (ResolvedWebDavCredentials?) -> SyncResult,
    onSyncBidirectional: suspend () -> SyncResult,
    onUploadBackup: suspend () -> SyncResult,
    onRestoreBackup: suspend () -> SyncResult,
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
    val defaultPreset = WebDavPresets.all.first()
    val draftUrlsByPreset = remember { mutableStateMapOf<String, String>() }
    var savedSnapshot by remember { mutableStateOf<WebDavConfigEditable?>(null) }
    var presetId by remember { mutableStateOf(defaultPreset.id) }
    var serverUrl by remember { mutableStateOf(defaultPreset.defaultUrl) }
    var remotePath by remember { mutableStateOf(defaultPreset.defaultRemotePath) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var syncSettings by remember { mutableStateOf(true) }
    var syncBookmarks by remember { mutableStateOf(true) }
    var syncProfile by remember { mutableStateOf(true) }
    var syncUserscripts by remember { mutableStateOf(true) }
    var syncHome by remember { mutableStateOf(true) }
    var syncHistory by remember { mutableStateOf(true) }
    var isBusy by remember { mutableStateOf(false) }
    var liveResult by remember { mutableStateOf<SyncResult?>(null) }

    LaunchedEffect(Unit) {
        val editable = onLoadEditableConfig()?.let { it.copy(presetId = WebDavPresets.byId(it.presetId).id) }
        savedSnapshot = editable
        if (editable != null) {
            presetId = editable.presetId
            serverUrl = editable.serverUrl
            remotePath = editable.remotePath
            username = editable.username
            password = editable.password
            syncSettings = editable.syncSettings
            syncBookmarks = editable.syncBookmarks
            syncProfile = editable.syncProfile
            syncUserscripts = editable.syncUserscripts
            syncHome = editable.syncHome
            syncHistory = editable.syncHistory
        }
    }

    val selectedPreset = remember(presetId) { WebDavPresets.byId(presetId) }
    val normalizedRemotePath = remotePath.trim().ifEmpty { "Yuuka" }
    val hasUnsavedWebDav = remember(
        savedSnapshot,
        presetId,
        serverUrl,
        normalizedRemotePath,
        username,
        password,
        syncSettings,
        syncBookmarks,
        syncProfile,
        syncUserscripts,
        syncHome,
        syncHistory,
    ) {
        val base = savedSnapshot
        if (base == null) {
            presetId != defaultPreset.id ||
                serverUrl.trim() != defaultPreset.defaultUrl ||
                normalizedRemotePath != defaultPreset.defaultRemotePath ||
                username.trim().isNotEmpty() ||
                password.isNotEmpty() ||
                !syncSettings ||
                !syncBookmarks ||
                !syncProfile ||
                !syncUserscripts ||
                !syncHome ||
                !syncHistory
        } else {
            base.presetId != presetId ||
                base.serverUrl.trim() != serverUrl.trim() ||
                base.remotePath.trim().ifEmpty { "Yuuka" } != normalizedRemotePath ||
                base.username.trim() != username.trim() ||
                base.password != password ||
                base.syncSettings != syncSettings ||
                base.syncBookmarks != syncBookmarks ||
                base.syncProfile != syncProfile ||
                base.syncUserscripts != syncUserscripts ||
                base.syncHome != syncHome ||
                base.syncHistory != syncHistory
        }
    }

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
                )
            }
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            androidx.compose.runtime.key(activeAccount.id) {
                PasswordManagerSetting(
                    account = activeAccount.id,
                    configured = webDavSummary != null && !hasUnsavedWebDav,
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

        val syncTitle: @Composable () -> Unit = {
            val error = liveResult?.success == false
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                CardHeading(
                    stringResource(R.string.sync_webdav_heading),
                    Modifier.align(Alignment.CenterVertically).padding(end = YuukaSpacing.sm),
                )
                ValueChip(
                    text = when {
                        hasUnsavedWebDav -> stringResource(R.string.sync_unsaved)
                        error -> stringResource(R.string.sync_error)
                        webDavSummary == null -> stringResource(R.string.sync_not_configured)
                        else -> stringResource(AppLocale.webDavPresetNameRes(selectedPreset.id))
                    },
                    tint = if (error) colors.dangerSoft else colors.accentSoft,
                    textColor = if (error) colors.danger else colors.accent,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }

        if (webDavSummary != null) {
            GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
                syncTitle()
                webDavSummary.lastSyncAt?.let { time ->
                    Spacer(Modifier.height(YuukaSpacing.sm))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            stringResource(R.string.sync_last_sync),
                            color = colors.textSecondary,
                            style = YuukaType.label,
                        )
                        Text(
                            formatSyncTime(time, AppLocale.activeLocale(context)),
                            color = colors.textSecondary,
                            style = YuukaType.label,
                        )
                    }
                }
                val message = liveResult?.message ?: webDavSummary.lastSyncStatus
                if (!message.isNullOrBlank()) {
                    Spacer(Modifier.height(YuukaSpacing.xs))
                    Text(
                        text = message,
                        color = if (liveResult?.success == false) colors.danger else colors.textPrimary,
                        style = YuukaType.body,
                    )
                }
                Spacer(Modifier.height(YuukaSpacing.md))
                GlassButton(
                    text = if (isBusy) {
                        stringResource(R.string.sync_in_progress)
                    } else {
                        stringResource(R.string.sync_now)
                    },
                    tone = GlassButtonTone.Primary,
                    enabled = !isBusy,
                    onClick = {
                        if (hasUnsavedWebDav) {
                            onShowToast(context.getString(R.string.sync_error_save_config_first))
                            return@GlassButton
                        }
                        scope.launch {
                            isBusy = true
                            val result = onSyncBidirectional()
                            liveResult = result
                            isBusy = false
                            onShowToast(result.message)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(YuukaSpacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    GlassButton(
                        text = stringResource(R.string.sync_upload_backup),
                        tone = GlassButtonTone.Tonal,
                        enabled = !isBusy,
                        onClick = {
                            if (hasUnsavedWebDav) {
                                onShowToast(context.getString(R.string.sync_error_save_config_first))
                                return@GlassButton
                            }
                            scope.launch {
                                isBusy = true
                                val result = onUploadBackup()
                                liveResult = result
                                isBusy = false
                                onShowToast(result.message)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        text = stringResource(R.string.sync_restore_backup),
                        tone = GlassButtonTone.Tonal,
                        enabled = !isBusy,
                        onClick = {
                            if (hasUnsavedWebDav) {
                                onShowToast(context.getString(R.string.sync_error_save_config_first))
                                return@GlassButton
                            }
                            scope.launch {
                                isBusy = true
                                val result = onRestoreBackup()
                                liveResult = result
                                isBusy = false
                                onShowToast(result.message)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            if (webDavSummary == null) syncTitle() else CardHeading(stringResource(R.string.sync_server_config))
            Spacer(Modifier.height(YuukaSpacing.md))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 440.dp) 4 else 2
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
                placeholder = stringResource(R.string.sync_password_placeholder),
                showPassword = showPassword,
                onToggleVisible = { showPassword = !showPassword },
                modifier = Modifier.fillMaxWidth(),
            )

            if (isBusy) {
                Spacer(Modifier.height(YuukaSpacing.sm))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = YuukaSpacing.xs),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(YuukaSpacing.sm))
                    Text(
                        text = stringResource(R.string.sync_communicating),
                        color = colors.textSecondary,
                        style = YuukaType.label,
                    )
                }
            }

            Spacer(Modifier.height(YuukaSpacing.md))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                GlassButton(
                    text = stringResource(R.string.sync_test_connection),
                    tone = GlassButtonTone.Tonal,
                    enabled = !isBusy,
                    onClick = {
                        if (serverUrl.trim().isEmpty()) {
                            onShowToast(context.getString(R.string.sync_error_server_url_required))
                            return@GlassButton
                        }
                        scope.launch {
                            isBusy = true
                            val result = onTestWebDav(
                                ResolvedWebDavCredentials(
                                    serverUrl = serverUrl.trim(),
                                    remotePath = normalizedRemotePath,
                                    username = username.trim(),
                                    password = password,
                                ),
                            )
                            liveResult = result
                            isBusy = false
                            onShowToast(result.message)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = stringResource(R.string.sync_save_config),
                    tone = if (hasUnsavedWebDav || webDavSummary == null) {
                        GlassButtonTone.Primary
                    } else {
                        GlassButtonTone.Tonal
                    },
                    enabled = !isBusy,
                    onClick = {
                        if (serverUrl.trim().isEmpty()) {
                            onShowToast(context.getString(R.string.sync_error_server_url_required))
                            return@GlassButton
                        }
                        scope.launch {
                            onSaveWebDavConfig(
                                presetId,
                                serverUrl.trim(),
                                normalizedRemotePath,
                                username.trim(),
                                password,
                                syncSettings,
                                syncBookmarks,
                                syncProfile,
                                syncUserscripts,
                                syncHome,
                                syncHistory,
                            )
                            savedSnapshot = onLoadEditableConfig()
                            draftUrlsByPreset.clear()
                            onShowToast(context.getString(R.string.sync_config_saved))
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        GlassCard {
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
        }

        if (webDavSummary != null) {
            var confirmingClear by remember(activeAccount.id) { mutableStateOf(false) }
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
                        scope.launch {
                            onClearWebDavConfig()
                            savedSnapshot = null
                            draftUrlsByPreset.clear()
                            presetId = defaultPreset.id
                            serverUrl = defaultPreset.defaultUrl
                            remotePath = defaultPreset.defaultRemotePath
                            username = ""
                            password = ""
                            syncSettings = true
                            syncBookmarks = true
                            syncProfile = true
                            syncUserscripts = true
                            syncHome = true
                            syncHistory = true
                            liveResult = null
                            onShowToast(context.getString(R.string.sync_config_cleared))
                        }
                    },
                )
            }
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

@Composable
internal fun PasswordGlassField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    showPassword: Boolean,
    onToggleVisible: () -> Unit,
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
        Spacer(Modifier.width(YuukaSpacing.xs))
        ValueChip(
            text = if (showPassword) {
                stringResource(R.string.common_hide)
            } else {
                stringResource(R.string.common_show)
            },
            modifier = Modifier
                .clip(YuukaShapes.pill)
                .clickable(onClick = onToggleVisible),
        )
    }
}

private fun formatSyncTime(millis: Long, locale: Locale): String {
    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMdHHmm")
    val formatter = DateTimeFormatter.ofPattern(pattern, locale)
    return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(formatter)
}
