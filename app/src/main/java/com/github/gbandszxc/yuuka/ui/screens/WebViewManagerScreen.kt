package com.github.gbandszxc.yuuka.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.StringRes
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.WebViewCandidateInspection
import com.github.gbandszxc.yuuka.browser.WebViewCandidateMetadata
import com.github.gbandszxc.yuuka.browser.WebViewCandidateVerdict
import com.github.gbandszxc.yuuka.browser.WebViewCandidateVerdictInfo
import com.github.gbandszxc.yuuka.browser.WebViewDiagnostics
import com.github.gbandszxc.yuuka.browser.WebViewHealth
import com.github.gbandszxc.yuuka.browser.WebViewInspector
import com.github.gbandszxc.yuuka.browser.WebViewProviderType
import com.github.gbandszxc.yuuka.browser.webViewDownloadSources
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlinx.coroutines.launch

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
                stagedArchivePath = inspection?.stagedArchivePath,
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
                    onShowToast(context.getString(R.string.webview_install_complete))
                },
                onFailure = { err ->
                    onShowToast(context.getString(R.string.webview_install_failed))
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
            onShowToast(context.getString(R.string.webview_install_permission_denied))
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
                    onShowToast(context.getString(R.string.webview_archive_unreadable))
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
                    text = diagnostics.packageName ?: stringResource(R.string.webview_not_detected),
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val (healthText, healthTint, healthTextColor) = when (diagnostics.health) {
                    WebViewHealth.Modern -> Triple(
                        stringResource(R.string.webview_health_modern),
                        colors.success.copy(alpha = 0.16f),
                        colors.success,
                    )
                    WebViewHealth.Aging -> Triple(
                        stringResource(R.string.webview_health_aging),
                        colors.warning.copy(alpha = 0.16f),
                        colors.warning,
                    )
                    WebViewHealth.Outdated -> Triple(
                        stringResource(R.string.webview_health_outdated),
                        colors.dangerSoft,
                        colors.danger,
                    )
                    WebViewHealth.Missing -> Triple(
                        stringResource(R.string.webview_health_missing),
                        colors.dangerSoft,
                        colors.danger,
                    )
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
                ValueChip(text = stringResource(R.string.webview_major_version, diagnostics.majorVersion))
                ValueChip(text = diagnostics.versionName ?: "-")
                ValueChip(text = stringResource(R.string.webview_version_code, diagnostics.versionCode))
                ValueChip(text = diagnostics.primaryAbi ?: "-")
                ValueChip(
                    text = if (diagnostics.isMultiProcessEnabled) {
                        stringResource(R.string.webview_multiprocess)
                    } else {
                        stringResource(R.string.webview_singleprocess)
                    },
                )
                val providerLabel = when (diagnostics.providerType) {
                    WebViewProviderType.Google -> stringResource(R.string.webview_provider_google)
                    WebViewProviderType.Aosp -> stringResource(R.string.webview_provider_aosp)
                    WebViewProviderType.Oem -> stringResource(R.string.webview_provider_oem)
                    WebViewProviderType.Custom -> stringResource(R.string.webview_provider_custom)
                    WebViewProviderType.Unknown ->
                        diagnostics.packageName ?: stringResource(R.string.webview_not_detected)
                }
                ValueChip(
                    text = if (diagnostics.majorVersion > 0) {
                        "$providerLabel v${diagnostics.majorVersion}"
                    } else {
                        providerLabel
                    },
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
                            onShowToast(context.getString(R.string.toast_webview_fingerprint_copied))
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
                        contentDescription = stringResource(R.string.common_copy),
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            CardHeading(stringResource(R.string.webview_capabilities_heading))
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
                        textColor = if (supported) colors.accent else colors.textSecondary,
                    )
                }
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            CardHeading(stringResource(R.string.webview_upgrade_heading))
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
                        text = if (isInspecting) {
                            stringResource(R.string.webview_verifying_archive)
                        } else {
                            stringResource(R.string.webview_installing)
                        },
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
                    text = stringResource(R.string.webview_choose_archive),
                    leadingIcon = YuukaIcons.Download,
                    enabled = !isInspecting && !isInstalling,
                    onClick = { archivePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassButton(
                    text = stringResource(R.string.webview_switch_provider),
                    tone = GlassButtonTone.Tonal,
                    leadingIcon = YuukaIcons.Settings,
                    onClick = {
                        if (!WebViewInspector.openSystemWebViewSettings(context)) {
                            onShowToast(context.getString(R.string.toast_webview_provider_setting_hidden))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
            CardHeading(stringResource(R.string.webview_download_sources_heading))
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
            val verdict = verdictStyle(
                verdict = verdictInfo.verdict,
                accent = colors.accent,
                accentSoft = colors.accentSoft,
                success = colors.success,
                warning = colors.warning,
                danger = colors.danger,
                dangerSoft = colors.dangerSoft,
            )

            Text(
                text = stringResource(R.string.webview_inspection_title),
                color = colors.textPrimary,
                style = YuukaType.headline,
            )
            Spacer(Modifier.height(YuukaSpacing.md))

            ValueChip(
                text = stringResource(verdict.labelRes),
                tint = verdict.tint,
                textColor = verdict.textColor,
            )
            Spacer(Modifier.height(YuukaSpacing.sm))

            Text(
                text = meta.packageName.ifBlank { stringResource(R.string.webview_unknown_package) },
                color = colors.textPrimary,
                style = YuukaType.title,
            )
            Spacer(Modifier.height(YuukaSpacing.xs))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                ValueChip(text = "v${verdictInfo.majorVersion} (${meta.versionName ?: "-"})")
                ValueChip(text = stringResource(R.string.webview_version_code, meta.versionCode))
                if (meta.isBundle) {
                    val bundlePackages = meta.splitNames.size + 1
                    ValueChip(
                        text = pluralStringResource(
                            R.plurals.webview_bundle_splits,
                            bundlePackages,
                            bundlePackages,
                        ),
                    )
                }
                if (meta.supportedAbis.isNotEmpty()) {
                    ValueChip(text = meta.supportedAbis.joinToString(", "))
                }
                val sigMatched = diagnostics.signingSha256 != null &&
                    meta.signingSha256 != null &&
                    diagnostics.signingSha256.equals(meta.signingSha256, ignoreCase = true)
                ValueChip(
                    text = when {
                        meta.signingSha256.isNullOrBlank() -> stringResource(R.string.webview_no_signature)
                        sigMatched -> stringResource(R.string.webview_same_signature)
                        else -> stringResource(R.string.webview_different_signature)
                    },
                )
            }

            Spacer(Modifier.height(YuukaSpacing.md))
            Text(
                text = candidateVerdictDetail(verdictInfo, diagnostics, meta),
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
                    text = stringResource(R.string.common_cancel),
                    tone = GlassButtonTone.Tonal,
                    enabled = !isInstalling,
                    onClick = { inspection = null },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = if (isInstalling) {
                        stringResource(R.string.common_installing_ellipsis)
                    } else {
                        stringResource(R.string.common_install)
                    },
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

private data class WebViewVerdictStyle(
    @get:StringRes val labelRes: Int,
    val tint: Color,
    val textColor: Color,
)

private fun verdictStyle(
    verdict: WebViewCandidateVerdict,
    accent: Color,
    accentSoft: Color,
    success: Color,
    warning: Color,
    danger: Color,
    dangerSoft: Color,
): WebViewVerdictStyle = when (verdict) {
    WebViewCandidateVerdict.CanOverwrite -> WebViewVerdictStyle(
        R.string.webview_verdict_overwrite,
        success.copy(alpha = 0.16f),
        success,
    )
    WebViewCandidateVerdict.CanSwitchProvider -> WebViewVerdictStyle(
        R.string.webview_verdict_switch,
        accentSoft,
        accent,
    )
    WebViewCandidateVerdict.SignatureMismatch -> WebViewVerdictStyle(
        R.string.webview_verdict_signature_mismatch,
        dangerSoft,
        danger,
    )
    WebViewCandidateVerdict.DowngradeOrSame -> WebViewVerdictStyle(
        R.string.webview_verdict_not_newer,
        warning.copy(alpha = 0.16f),
        warning,
    )
    WebViewCandidateVerdict.AbiIncompatible -> WebViewVerdictStyle(
        R.string.webview_verdict_abi_incompatible,
        dangerSoft,
        danger,
    )
    WebViewCandidateVerdict.InvalidArchive -> WebViewVerdictStyle(
        R.string.webview_verdict_invalid_archive,
        dangerSoft,
        danger,
    )
}

@Composable
private fun candidateVerdictDetail(
    verdictInfo: WebViewCandidateVerdictInfo,
    diagnostics: WebViewDiagnostics,
    candidate: WebViewCandidateMetadata,
): String = when (verdictInfo.verdict) {
    WebViewCandidateVerdict.InvalidArchive ->
        stringResource(R.string.webview_verdict_invalid_archive_detail)
    WebViewCandidateVerdict.AbiIncompatible -> stringResource(
        R.string.webview_verdict_abi_detail,
        candidate.supportedAbis.joinToString(", ").ifBlank { "-" },
        diagnostics.primaryAbi ?: "-",
    )
    WebViewCandidateVerdict.SignatureMismatch -> stringResource(
        R.string.webview_verdict_signature_detail,
        diagnostics.packageName ?: "-",
    )
    WebViewCandidateVerdict.DowngradeOrSame -> stringResource(
        R.string.webview_verdict_not_newer_detail,
        candidate.versionCode,
        diagnostics.versionCode,
    )
    WebViewCandidateVerdict.CanOverwrite -> stringResource(
        R.string.webview_verdict_overwrite_detail,
        diagnostics.packageName ?: "-",
        diagnostics.majorVersion,
        verdictInfo.majorVersion,
    )
    WebViewCandidateVerdict.CanSwitchProvider -> {
        val systemMissing = diagnostics.health == WebViewHealth.Missing ||
            diagnostics.packageName.isNullOrBlank()
        if (systemMissing) {
            stringResource(
                R.string.webview_verdict_missing_detail,
                candidate.packageName.ifBlank { "-" },
                verdictInfo.majorVersion,
            )
        } else {
            stringResource(
                R.string.webview_verdict_switch_detail,
                candidate.packageName.ifBlank { "-" },
                verdictInfo.majorVersion,
            )
        }
    }
}
