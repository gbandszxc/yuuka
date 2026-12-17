package com.github.gbandszxc.yuuka.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigEditable
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigSummary
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.WebDavPresets
import com.github.gbandszxc.yuuka.ui.browser.AccountAvatarBadge
import com.github.gbandszxc.yuuka.ui.browser.CreateAccountDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.SettingSwitchRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProfileSyncScreen(
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
    onSwitchAccount: (String) -> Unit,
    onCreateAccount: suspend (nickname: String, bio: String, avatarBytes: ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onLoadEditableConfig: suspend () -> WebDavConfigEditable?,
    onSaveProfile: suspend (nickname: String, bio: String) -> Unit,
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
            title = "账号与同步",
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
    onCreateAccount: suspend (nickname: String, bio: String, avatarBytes: ByteArray?) -> Unit,
    onDeleteAccount: suspend (String) -> Unit,
    onLoadEditableConfig: suspend () -> WebDavConfigEditable?,
    onSaveProfile: suspend (nickname: String, bio: String) -> Unit,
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

    var showCreateAccountDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    var nickname by remember(activeAccount.id) { mutableStateOf(profile.nickname) }
    var bio by remember(activeAccount.id) { mutableStateOf(profile.bio) }
    LaunchedEffect(activeAccount.id, profile.nickname, profile.bio, profile.updatedAt) {
        nickname = profile.nickname
        bio = profile.bio
    }
    val hasUnsavedProfile = nickname.trim() != profile.nickname.trim() || bio.trim() != profile.bio.trim()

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
        val editable = onLoadEditableConfig()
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

    val avatarBitmap = remember(profile.avatarPath, profile.updatedAt) {
        profile.avatarPath?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            decodeAndScaleAvatarPng(stream.readBytes())
                        }
                    }.getOrNull()
                }
                if (bytes != null) {
                    onSaveAvatarBytes(bytes, "avatar.png")
                    onShowToast("头像已更新")
                } else {
                    onShowToast("无法读取图片")
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = YuukaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.Users,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = "账号空间",
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(
                    text = "新建账号",
                    tint = colors.accentSoft,
                    textColor = colors.accent,
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .clickable { showCreateAccountDialog = true },
                )
            }

            GlassCard(contentPadding = PaddingValues(YuukaSpacing.md)) {
                val displayedAccounts = accounts.ifEmpty { listOf(activeAccount) }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    displayedAccounts.forEach { acc ->
                        val selected = acc.id == activeAccount.id
                        Row(
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .background(if (selected) colors.accent else colors.surfaceElevated)
                                .border(
                                    0.75.dp,
                                    if (selected) colors.accent else colors.divider,
                                    YuukaShapes.pill,
                                )
                                .clickable {
                                    if (!selected) {
                                        onSwitchAccount(acc.id)
                                    }
                                }
                                .padding(start = 5.dp, end = YuukaSpacing.md, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AccountAvatarBadge(account = acc, size = 24.dp)
                            Text(
                                text = acc.nickname,
                                color = if (selected) colors.onAccent else colors.textPrimary,
                                style = YuukaType.label,
                            )
                        }
                    }
                }
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            avatarPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                ) {
                    AccountAvatarBadge(
                        account = activeAccount.copy(
                            nickname = profile.nickname,
                            avatarPath = profile.avatarPath,
                            updatedAt = profile.updatedAt,
                        ),
                        size = 64.dp,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Text(
                        text = profile.nickname.ifBlank { "Yuuka" },
                        color = colors.textPrimary,
                        style = YuukaType.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        ValueChip(
                            text = "更换头像",
                            tint = colors.accentSoft,
                            textColor = colors.accent,
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .clickable {
                                    avatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                        )
                        if (avatarBitmap != null) {
                            ValueChip(
                                text = "移除",
                                tint = colors.dangerSoft,
                                textColor = colors.danger,
                                modifier = Modifier
                                    .clip(YuukaShapes.pill)
                                    .clickable {
                                        scope.launch {
                                            onClearAvatar()
                                            onShowToast("已清除头像")
                                        }
                                    },
                            )
                        }
                        if (activeAccount.id != AccountIds.DEFAULT) {
                            ValueChip(
                                text = "删除账号",
                                tint = colors.dangerSoft,
                                textColor = colors.danger,
                                modifier = Modifier
                                    .clip(YuukaShapes.pill)
                                    .clickable { showDeleteAccountDialog = true },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(YuukaSpacing.md))

            GlassTextField(
                value = nickname,
                onValueChange = { nickname = it },
                placeholder = "昵称",
                leadingIcon = YuukaIcons.Profile,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(YuukaSpacing.sm))

            GlassTextField(
                value = bio,
                onValueChange = { bio = it },
                placeholder = "签名",
                leadingIcon = YuukaIcons.Edit,
                singleLine = false,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(YuukaSpacing.md))

            GlassButton(
                text = "保存资料",
                leadingIcon = YuukaIcons.Check,
                tone = if (hasUnsavedProfile) GlassButtonTone.Primary else GlassButtonTone.Tonal,
                enabled = hasUnsavedProfile,
                onClick = {
                    scope.launch {
                        onSaveProfile(nickname, bio)
                        onShowToast("个人资料已保存")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = YuukaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.CloudSync,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = "WebDAV 云同步",
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    modifier = Modifier.weight(1f),
                )
                if (accounts.size > 1) {
                    ValueChip(
                        text = "${accounts.size} 账号",
                        tint = colors.surfaceElevated,
                        textColor = colors.textSecondary,
                    )
                    Spacer(Modifier.width(YuukaSpacing.xs))
                }
                val statusLabel = when {
                    liveResult != null -> if (liveResult!!.success) "同步正常" else "同步异常"
                    webDavSummary?.lastSyncAt != null -> formatSyncTime(webDavSummary.lastSyncAt)
                    webDavSummary != null -> "已配置"
                    else -> "未配置"
                }
                val statusTint = when {
                    liveResult != null && !liveResult!!.success -> colors.dangerSoft
                    liveResult != null && liveResult!!.success -> colors.accentSoft
                    webDavSummary?.lastSyncAt != null -> colors.accentSoft
                    else -> colors.surfaceElevated
                }
                val statusTextColor = when {
                    liveResult != null && !liveResult!!.success -> colors.danger
                    liveResult != null && liveResult!!.success -> colors.accent
                    webDavSummary?.lastSyncAt != null -> colors.accent
                    else -> colors.textSecondary
                }
                ValueChip(
                    text = statusLabel,
                    tint = statusTint,
                    textColor = statusTextColor,
                )
            }

            if (webDavSummary != null) {
                GlassCard(contentPadding = PaddingValues(YuukaSpacing.md)) {
                    val statusMessage = liveResult?.message ?: webDavSummary.lastSyncStatus
                    if (!statusMessage.isNullOrBlank()) {
                        val isError = liveResult?.success == false
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(YuukaShapes.control)
                                .background(if (isError) colors.dangerSoft else colors.surfaceElevated)
                                .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                        ) {
                            Text(
                                text = statusMessage,
                                color = if (isError) colors.danger else colors.textSecondary,
                                style = YuukaType.label,
                            )
                        }
                        Spacer(Modifier.height(YuukaSpacing.sm))
                    }

                    GlassButton(
                        text = if (isBusy) "正在同步..." else "立即同步",
                        tone = GlassButtonTone.Primary,
                        enabled = !isBusy,
                        onClick = {
                            if (hasUnsavedWebDav) {
                                onShowToast("请先保存 WebDAV 配置")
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
                            text = "上传备份",
                            tone = GlassButtonTone.Tonal,
                            enabled = !isBusy,
                            onClick = {
                                if (hasUnsavedWebDav) {
                                    onShowToast("请先保存 WebDAV 配置")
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
                            text = "从云端恢复",
                            tone = GlassButtonTone.Tonal,
                            enabled = !isBusy,
                            onClick = {
                                if (hasUnsavedWebDav) {
                                    onShowToast("请先保存 WebDAV 配置")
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
        }

        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = YuukaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "服务器配置",
                    color = colors.textSecondary,
                    style = YuukaType.label,
                    modifier = Modifier.weight(1f),
                )
                if (hasUnsavedWebDav) {
                    ValueChip(
                        text = "未保存",
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                    )
                }
            }

            GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    WebDavPresets.all.forEach { preset ->
                        val selected = preset.id == presetId
                        Box(
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .background(if (selected) colors.accent else colors.surfaceElevated)
                                .border(
                                    0.75.dp,
                                    if (selected) colors.accent else colors.divider,
                                    YuukaShapes.pill,
                                )
                                .clickable {
                                    draftUrlsByPreset[presetId] = serverUrl
                                    presetId = preset.id
                                    val savedForTarget = savedSnapshot?.takeIf { it.presetId == preset.id }
                                    serverUrl = draftUrlsByPreset[preset.id]
                                        ?: savedForTarget?.serverUrl?.takeIf { it.isNotBlank() }
                                        ?: preset.defaultUrl
                                    if (remotePath.isBlank()) {
                                        remotePath = preset.defaultRemotePath
                                    }
                                }
                                .padding(horizontal = YuukaSpacing.md, vertical = 6.dp),
                        ) {
                            Text(
                                text = preset.displayName,
                                color = if (selected) colors.onAccent else colors.textPrimary,
                                style = YuukaType.label,
                            )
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
                    placeholder = "远程目录 (例如 Yuuka)",
                    leadingIcon = YuukaIcons.Folder,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(YuukaSpacing.sm))

                GlassTextField(
                    value = username,
                    onValueChange = { username = it },
                    placeholder = "用户名",
                    leadingIcon = YuukaIcons.Profile,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(YuukaSpacing.sm))

                PasswordGlassField(
                    value = password,
                    onValueChange = { password = it },
                    placeholder = "应用密码 / 登录密码",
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
                            text = "正在通信...",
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
                        text = "测试连接",
                        tone = GlassButtonTone.Tonal,
                        enabled = !isBusy,
                        onClick = {
                            if (serverUrl.trim().isEmpty()) {
                                onShowToast("请填写 WebDAV 服务器地址")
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
                        text = "保存配置",
                        tone = if (hasUnsavedWebDav || webDavSummary == null) {
                            GlassButtonTone.Primary
                        } else {
                            GlassButtonTone.Tonal
                        },
                        enabled = !isBusy,
                        onClick = {
                            if (serverUrl.trim().isEmpty()) {
                                onShowToast("请填写 WebDAV 服务器地址")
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
                                onShowToast("WebDAV 配置已加密保存")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            Text(
                text = "同步内容",
                color = colors.textSecondary,
                style = YuukaType.label,
                modifier = Modifier.padding(horizontal = YuukaSpacing.xs),
            )
            GlassCard(contentPadding = PaddingValues(0.dp)) {
                SettingSwitchRow(
                    icon = YuukaIcons.Home,
                    title = "主页图标与壁纸",
                    checked = syncHome,
                    onCheckedChange = { syncHome = it },
                )
                HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                SettingSwitchRow(
                    icon = YuukaIcons.Bookmark,
                    title = "书签",
                    checked = syncBookmarks,
                    onCheckedChange = { syncBookmarks = it },
                )
                HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                SettingSwitchRow(
                    icon = YuukaIcons.History,
                    title = "浏览历史",
                    checked = syncHistory,
                    onCheckedChange = { syncHistory = it },
                )
                HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                SettingSwitchRow(
                    icon = YuukaIcons.Settings,
                    title = "浏览器设置",
                    checked = syncSettings,
                    onCheckedChange = { syncSettings = it },
                )
                HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                SettingSwitchRow(
                    icon = YuukaIcons.Profile,
                    title = "个人资料",
                    checked = syncProfile,
                    onCheckedChange = { syncProfile = it },
                )
                HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                SettingSwitchRow(
                    icon = YuukaIcons.Script,
                    title = "油猴脚本",
                    checked = syncUserscripts,
                    onCheckedChange = { syncUserscripts = it },
                )
            }
        }

        if (webDavSummary != null) {
            GlassButton(
                text = "清除服务器配置",
                tone = GlassButtonTone.Danger,
                enabled = !isBusy,
                onClick = {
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
                        onShowToast("已清除 WebDAV 配置")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.navigationBarsPadding())
    }

    CreateAccountDialog(
        visible = showCreateAccountDialog,
        onDismiss = { showCreateAccountDialog = false },
        onCreate = { newName, newBio, avatar ->
            showCreateAccountDialog = false
            scope.launch {
                onCreateAccount(newName, newBio, avatar)
            }
        },
    )

    GlassDialog(
        visible = showDeleteAccountDialog,
        onDismissRequest = { showDeleteAccountDialog = false },
    ) {
        Text("删除当前账号", color = colors.textPrimary, style = YuukaType.headline)
        Spacer(Modifier.height(YuukaSpacing.md))
        Text(
            text = "将清除账号「${activeAccount.nickname}」的本地书签、历史、脚本与登录状态",
            color = colors.textSecondary,
            style = YuukaType.body,
        )
        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            GlassButton(
                text = "取消",
                tone = GlassButtonTone.Tonal,
                onClick = { showDeleteAccountDialog = false },
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "删除",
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
private fun PasswordGlassField(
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
                    color = colors.textMuted,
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
            text = if (showPassword) "隐藏" else "显示",
            modifier = Modifier
                .clip(YuukaShapes.pill)
                .clickable(onClick = onToggleVisible),
        )
    }
}

private fun formatSyncTime(millis: Long): String {
    val formatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(formatter)
}

internal fun decodeAndScaleAvatarPng(rawBytes: ByteArray): ByteArray? {
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
    val maxDim = 512
    val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
        val ratio = minOf(maxDim.toFloat() / decoded.width, maxDim.toFloat() / decoded.height)
        Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * ratio).toInt().coerceAtLeast(1),
            (decoded.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    } else {
        decoded
    }
    return ByteArrayOutputStream().use { out ->
        scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
        out.toByteArray()
    }
}
