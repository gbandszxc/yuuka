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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigEditable
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigSummary
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.WebDavPresets
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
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
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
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
            title = "个人资料与同步",
            onBack = onBack,
        )
        ProfileSyncContent(
            profile = profile,
            webDavSummary = webDavSummary,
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
    profile: UserProfile,
    webDavSummary: WebDavConfigSummary?,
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

    var nickname by rememberSaveable { mutableStateOf(profile.nickname) }
    var bio by rememberSaveable { mutableStateOf(profile.bio) }
    LaunchedEffect(profile.nickname, profile.bio, profile.updatedAt) {
        nickname = profile.nickname
        bio = profile.bio
    }

    var presetId by rememberSaveable { mutableStateOf(WebDavPresets.all.first().id) }
    var serverUrl by rememberSaveable { mutableStateOf(WebDavPresets.all.first().defaultUrl) }
    var remotePath by rememberSaveable { mutableStateOf(WebDavPresets.all.first().defaultRemotePath) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var syncSettings by rememberSaveable { mutableStateOf(true) }
    var syncBookmarks by rememberSaveable { mutableStateOf(true) }
    var syncProfile by rememberSaveable { mutableStateOf(true) }
    var syncUserscripts by rememberSaveable { mutableStateOf(true) }
    var loadedInitialWebDav by rememberSaveable { mutableStateOf(false) }

    var isBusy by remember { mutableStateOf(false) }
    var liveResult by remember { mutableStateOf<SyncResult?>(null) }

    LaunchedEffect(Unit) {
        if (!loadedInitialWebDav) {
            val editable = onLoadEditableConfig()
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
            }
            loadedInitialWebDav = true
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

    suspend fun persistCurrentWebDav(): Boolean {
        if (serverUrl.trim().isEmpty()) {
            onShowToast("请填写 WebDAV 服务器地址")
            return false
        }
        onSaveWebDavConfig(
            presetId,
            serverUrl,
            remotePath,
            username,
            password,
            syncSettings,
            syncBookmarks,
            syncProfile,
            syncUserscripts,
        )
        return true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
    ) {
        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.outline, CircleShape)
                        .clickable {
                            avatarPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatarBitmap != null) {
                        Image(
                            bitmap = avatarBitmap,
                            contentDescription = "头像",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        YuukaLogo(modifier = Modifier.size(52.dp))
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Text(
                        text = "个人资料",
                        color = colors.textPrimary,
                        style = YuukaType.title,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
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
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(YuukaSpacing.md))

            GlassButton(
                text = "保存资料",
                leadingIcon = YuukaIcons.Check,
                onClick = {
                    scope.launch {
                        onSaveProfile(nickname, bio)
                        onShowToast("个人资料已保存")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.CloudSync,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = "WebDAV 云同步",
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    modifier = Modifier.weight(1f),
                )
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

            val statusMessage = liveResult?.message ?: webDavSummary?.lastSyncStatus
            if (!statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(YuukaSpacing.sm))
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
            }

            Spacer(Modifier.height(YuukaSpacing.md))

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
                                presetId = preset.id
                                if (preset.defaultUrl.isNotBlank()) {
                                    serverUrl = preset.defaultUrl
                                }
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
                placeholder = "服务器地址 (https://...)",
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

            Spacer(Modifier.height(YuukaSpacing.md))

            SettingSwitchRow(
                icon = YuukaIcons.Settings,
                title = "同步设置",
                checked = syncSettings,
                onCheckedChange = { syncSettings = it },
            )
            SettingSwitchRow(
                icon = YuukaIcons.Bookmark,
                title = "同步书签",
                checked = syncBookmarks,
                onCheckedChange = { syncBookmarks = it },
            )
            SettingSwitchRow(
                icon = YuukaIcons.Profile,
                title = "同步资料",
                checked = syncProfile,
                onCheckedChange = { syncProfile = it },
            )
            SettingSwitchRow(
                icon = YuukaIcons.Script,
                title = "同步脚本",
                checked = syncUserscripts,
                onCheckedChange = { syncUserscripts = it },
            )

            Spacer(Modifier.height(YuukaSpacing.md))

            if (isBusy) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = YuukaSpacing.sm),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(YuukaSpacing.sm))
                    Text(
                        text = "正在通信...",
                        color = colors.textSecondary,
                        style = YuukaType.label,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                GlassButton(
                    text = "保存配置",
                    tone = GlassButtonTone.Tonal,
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            if (persistCurrentWebDav()) {
                                onShowToast("WebDAV 配置已加密保存")
                            }
                        }
                    },
                )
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
                                    remotePath = remotePath.trim().ifEmpty { "Yuuka" },
                                    username = username.trim(),
                                    password = password,
                                ),
                            )
                            liveResult = result
                            isBusy = false
                            onShowToast(result.message)
                        }
                    },
                )
                GlassButton(
                    text = "双向同步",
                    tone = GlassButtonTone.Primary,
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            if (!persistCurrentWebDav()) return@launch
                            isBusy = true
                            val result = onSyncBidirectional()
                            liveResult = result
                            isBusy = false
                            onShowToast(result.message)
                        }
                    },
                )
                GlassButton(
                    text = "上传备份",
                    tone = GlassButtonTone.Tonal,
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            if (!persistCurrentWebDav()) return@launch
                            isBusy = true
                            val result = onUploadBackup()
                            liveResult = result
                            isBusy = false
                            onShowToast(result.message)
                        }
                    },
                )
                GlassButton(
                    text = "从云端恢复",
                    tone = GlassButtonTone.Tonal,
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            if (!persistCurrentWebDav()) return@launch
                            isBusy = true
                            val result = onRestoreBackup()
                            liveResult = result
                            isBusy = false
                            onShowToast(result.message)
                        }
                    },
                )
                if (webDavSummary != null) {
                    GlassButton(
                        text = "清除配置",
                        tone = GlassButtonTone.Danger,
                        enabled = !isBusy,
                        onClick = {
                            scope.launch {
                                onClearWebDavConfig()
                                username = ""
                                password = ""
                                liveResult = null
                                onShowToast("已清除 WebDAV 配置")
                            }
                        },
                    )
                }
            }
        }

        Spacer(Modifier.navigationBarsPadding())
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

private fun decodeAndScaleAvatarPng(rawBytes: ByteArray): ByteArray? {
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
