package com.github.gbandszxc.yuuka.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.browser.WebViewCandidateInspection
import com.github.gbandszxc.yuuka.browser.WebViewCandidateVerdict
import com.github.gbandszxc.yuuka.browser.WebViewDiagnostics
import com.github.gbandszxc.yuuka.browser.WebViewHealth
import com.github.gbandszxc.yuuka.browser.WebViewInspector
import com.github.gbandszxc.yuuka.browser.webViewDownloadSources
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import kotlinx.coroutines.launch

@Composable
fun WebViewManagerScreen(
    diagnostics: WebViewDiagnostics,
    onRefreshDiagnostics: () -> Unit,
    onOpenUrl: (String) -> Unit,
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
            title = "WebView 内核",
            onBack = onBack,
            actions = {
                GlassCircleButton(
                    icon = YuukaIcons.Refresh,
                    contentDescription = "刷新",
                    onClick = onRefreshDiagnostics,
                )
            },
        )
        WebViewManagerContent(
            diagnostics = diagnostics,
            onRefreshDiagnostics = onRefreshDiagnostics,
            onOpenUrl = onOpenUrl,
            onShowToast = onShowToast,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebViewManagerContent(
    diagnostics: WebViewDiagnostics,
    onRefreshDiagnostics: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var isInspecting by remember { mutableStateOf(false) }
    var isInstalling by remember { mutableStateOf(false) }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var inspection by remember { mutableStateOf<WebViewCandidateInspection?>(null) }
    var pendingInstallUri by remember { mutableStateOf<Uri?>(null) }

    val confirmInstallLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { }

    fun startInstall(uri: Uri) {
        scope.launch {
            isInstalling = true
            val result = WebViewInspector.installWebViewArchive(
                context = context,
                uri = uri,
                onUserConfirmIntent = { confirmIntent ->
                    mainHandler.post {
                        confirmInstallLauncher.launch(confirmIntent)
                    }
                },
            )
            isInstalling = false
            result.fold(
                onSuccess = {
                    inspection = null
                    selectedUri = null
                    onRefreshDiagnostics()
                    onShowToast("WebView 安装完成")
                },
                onFailure = { err ->
                    onShowToast(err.message ?: "安装失败")
                },
            )
        }
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val pending = pendingInstallUri
        pendingInstallUri = null
        if (pending != null && WebViewInspector.canRequestPackageInstalls(context)) {
            startInstall(pending)
        } else if (pending != null) {
            onShowToast("未授予安装未知应用权限")
        }
    }

    val archivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            selectedUri = uri
            scope.launch {
                isInspecting = true
                val result = runCatching {
                    WebViewInspector.inspectCandidateArchive(context, uri)
                }.getOrNull()
                isInspecting = false
                if (result != null) {
                    inspection = result
                } else {
                    onShowToast("安装包解析失败")
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
    ) {
        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.WebViewChip,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = diagnostics.packageName ?: "未检测到 WebView",
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val (healthText, healthTint, healthTextColor) = when (diagnostics.health) {
                    WebViewHealth.Modern -> Triple("现代内核", colors.success.copy(alpha = 0.16f), colors.success)
                    WebViewHealth.Aging -> Triple("版本偏旧", colors.warning.copy(alpha = 0.16f), colors.warning)
                    WebViewHealth.Outdated -> Triple("亟需升级", colors.dangerSoft, colors.danger)
                    WebViewHealth.Missing -> Triple("缺失", colors.dangerSoft, colors.danger)
                }
                ValueChip(
                    text = healthText,
                    tint = healthTint,
                    textColor = healthTextColor,
                )
            }

            Spacer(Modifier.height(YuukaSpacing.md))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                ValueChip(text = "主版本 v${diagnostics.majorVersion}")
                ValueChip(text = diagnostics.versionName ?: "-")
                ValueChip(text = "Code ${diagnostics.versionCode}")
                ValueChip(text = diagnostics.primaryAbi ?: "-")
                ValueChip(text = if (diagnostics.isMultiProcessEnabled) "多进程隔离" else "单进程")
                ValueChip(
                    text = diagnostics.upgradabilitySummary,
                    tint = colors.accentSoft,
                    textColor = colors.accent,
                )
            }

            if (!diagnostics.signingSha256.isNullOrBlank()) {
                Spacer(Modifier.height(YuukaSpacing.md))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceSunken)
                        .clickable {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("WebView SHA-256", diagnostics.signingSha256))
                            onShowToast("已复制 SHA-256 指纹")
                        }
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "SHA-256  ${diagnostics.signingSha256}",
                        color = colors.textSecondary,
                        style = YuukaType.caption.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(YuukaSpacing.sm))
                    Icon(
                        imageVector = YuukaIcons.Copy,
                        contentDescription = "复制",
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            Text(
                text = "内核能力特性",
                color = colors.textPrimary,
                style = YuukaType.title,
            )
            Spacer(Modifier.height(YuukaSpacing.md))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                diagnostics.features.forEach { (feature, supported) ->
                    ValueChip(
                        text = "${if (supported) "✓" else "✗"} $feature",
                        tint = if (supported) colors.accentSoft else colors.surfaceSunken,
                        textColor = if (supported) colors.accent else colors.textMuted,
                    )
                }
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            Text(
                text = "内核升级与切换",
                color = colors.textPrimary,
                style = YuukaType.title,
            )
            Spacer(Modifier.height(YuukaSpacing.md))
            if (isInspecting || isInstalling) {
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
                        text = if (isInspecting) "正在校验安装包..." else "正在安装 WebView...",
                        color = colors.textSecondary,
                        style = YuukaType.label,
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                GlassButton(
                    text = "选择安装包升级 (.apk/.apks/.xapk)",
                    leadingIcon = YuukaIcons.Download,
                    enabled = !isInspecting && !isInstalling,
                    onClick = { archivePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassButton(
                    text = "切换系统 WebView 实现",
                    tone = GlassButtonTone.Tonal,
                    leadingIcon = YuukaIcons.Settings,
                    onClick = {
                        if (!WebViewInspector.openSystemWebViewSettings(context)) {
                            onShowToast("当前系统隐藏了 WebView 实现切换入口")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            Text(
                text = "内核下载源",
                color = colors.textPrimary,
                style = YuukaType.title,
            )
            Spacer(Modifier.height(YuukaSpacing.md))
            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                webViewDownloadSources.forEach { source ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .background(colors.surfaceElevated)
                            .border(0.75.dp, colors.divider, YuukaShapes.control)
                            .clickable { onOpenUrl(source.url) }
                            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = source.title,
                            color = colors.textPrimary,
                            style = YuukaType.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        ValueChip(
                            text = source.tag,
                            tint = colors.accentSoft,
                            textColor = colors.accent,
                        )
                        Spacer(Modifier.width(YuukaSpacing.xs))
                        Icon(
                            imageVector = YuukaIcons.ChevronRight,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.navigationBarsPadding())
    }

    val currentInspection = inspection
    GlassDialog(
        visible = currentInspection != null,
        onDismissRequest = { if (!isInstalling) inspection = null },
    ) {
        if (currentInspection != null) {
            val meta = currentInspection.metadata
            val verdictInfo = currentInspection.verdictInfo
            val (verdictLabel, verdictTint, verdictTextColor) = verdictStyle(
                verdict = verdictInfo.verdict,
                accent = colors.accent,
                accentSoft = colors.accentSoft,
                success = colors.success,
                warning = colors.warning,
                danger = colors.danger,
                dangerSoft = colors.dangerSoft,
            )

            Text(
                text = "安装包校验结果",
                color = colors.textPrimary,
                style = YuukaType.headline,
            )
            Spacer(Modifier.height(YuukaSpacing.md))

            ValueChip(
                text = verdictLabel,
                tint = verdictTint,
                textColor = verdictTextColor,
            )
            Spacer(Modifier.height(YuukaSpacing.sm))

            Text(
                text = meta.packageName.ifBlank { "未知包名" },
                color = colors.textPrimary,
                style = YuukaType.title,
            )
            Spacer(Modifier.height(YuukaSpacing.xs))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                ValueChip(text = "v${verdictInfo.majorVersion} (${meta.versionName ?: "-"})")
                ValueChip(text = "Code ${meta.versionCode}")
                if (meta.isBundle) {
                    ValueChip(text = "分包 (${meta.splitNames.size + 1})")
                }
                if (meta.supportedAbis.isNotEmpty()) {
                    ValueChip(text = meta.supportedAbis.joinToString(", "))
                }
                val sigMatched = diagnostics.signingSha256 != null &&
                    meta.signingSha256 != null &&
                    diagnostics.signingSha256.equals(meta.signingSha256, ignoreCase = true)
                ValueChip(
                    text = when {
                        meta.signingSha256.isNullOrBlank() -> "无签名"
                        sigMatched -> "同签名"
                        else -> "跨签名"
                    },
                )
            }

            Spacer(Modifier.height(YuukaSpacing.md))
            Text(
                text = verdictInfo.summary,
                color = colors.textSecondary,
                style = YuukaType.label,
            )

            Spacer(Modifier.height(YuukaSpacing.xl))
            val canInstall = verdictInfo.verdict == WebViewCandidateVerdict.CanOverwrite ||
                verdictInfo.verdict == WebViewCandidateVerdict.CanSwitchProvider

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    enabled = !isInstalling,
                    onClick = { inspection = null },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = if (isInstalling) "安装中..." else "安装",
                    tone = GlassButtonTone.Primary,
                    enabled = canInstall && !isInstalling,
                    onClick = {
                        val uri = selectedUri ?: return@GlassButton
                        if (!WebViewInspector.canRequestPackageInstalls(context)) {
                            pendingInstallUri = uri
                            unknownSourcesLauncher.launch(
                                WebViewInspector.createUnknownSourcesSettingsIntent(context),
                            )
                        } else {
                            startInstall(uri)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun verdictStyle(
    verdict: WebViewCandidateVerdict,
    accent: Color,
    accentSoft: Color,
    success: Color,
    warning: Color,
    danger: Color,
    dangerSoft: Color,
): Triple<String, Color, Color> = when (verdict) {
    WebViewCandidateVerdict.CanOverwrite -> Triple("可同签名覆盖升级", success.copy(alpha = 0.16f), success)
    WebViewCandidateVerdict.CanSwitchProvider -> Triple("可安装并切换实现", accentSoft, accent)
    WebViewCandidateVerdict.SignatureMismatch -> Triple("签名不一致", dangerSoft, danger)
    WebViewCandidateVerdict.DowngradeOrSame -> Triple("版本未高于当前", warning.copy(alpha = 0.16f), warning)
    WebViewCandidateVerdict.AbiIncompatible -> Triple("ABI 架构不兼容", dangerSoft, danger)
    WebViewCandidateVerdict.InvalidArchive -> Triple("无效安装包", dangerSoft, danger)
}
