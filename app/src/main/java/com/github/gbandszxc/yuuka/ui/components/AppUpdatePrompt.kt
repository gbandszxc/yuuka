package com.github.gbandszxc.yuuka.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.github.gbandszxc.yuuka.BuildConfig
import com.github.gbandszxc.yuuka.data.update.GitHubReleases
import com.github.gbandszxc.yuuka.data.update.ReleaseApk
import com.github.gbandszxc.yuuka.data.update.deviceReleaseAbi
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun rememberAppUpdateChecker(
    checkOnLaunch: Boolean,
    onShowToast: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<ReleaseApk?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var downloadPercent by remember { mutableStateOf<Int?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun check(manual: Boolean) {
        if (checking) return
        checking = true
        if (manual) onShowToast("正在检查更新…")
        scope.launch {
            try {
                val found = GitHubReleases.check(deviceReleaseAbi)
                availableUpdate = found
                if (manual && found == null) {
                    onShowToast("当前已是最新版本")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (manual) {
                    onShowToast("检查更新失败，请检查网络后重试")
                }
            } finally {
                checking = false
            }
        }
    }

    fun startDownload(release: ReleaseApk) {
        if (downloadJob != null) return
        errorMessage = null
        downloadJob = scope.launch {
            try {
                val apk = GitHubReleases.download(context, release) { percent ->
                    withContext(Dispatchers.Main.immediate) {
                        downloadPercent = percent
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },
                )
                availableUpdate = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage = "无法下载或打开安装包，请重试"
            } finally {
                downloadJob = null
                downloadPercent = null
            }
        }
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (context.canInstallUpdates()) {
            availableUpdate?.let(::startDownload)
        } else {
            errorMessage = "请允许此应用安装更新后重试"
        }
    }

    fun requestInstall(release: ReleaseApk) {
        if (downloadJob != null) return
        errorMessage = null
        if (context.canInstallUpdates()) {
            startDownload(release)
        } else {
            runCatching {
                installPermissionLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        "package:${context.packageName}".toUri(),
                    ),
                )
            }.onFailure {
                errorMessage = "无法打开安装权限设置"
            }
        }
    }

    LaunchedEffect(checkOnLaunch) {
        if (checkOnLaunch && !BuildConfig.DEBUG) {
            check(manual = false)
        }
    }

    availableUpdate?.let { release ->
        val statusText = when {
            BuildConfig.DEBUG -> "调试版无法使用正式版安装包覆盖安装"
            errorMessage != null -> errorMessage.orEmpty()
            downloadPercent == 100 -> "正在校验安装包…"
            downloadJob != null -> "正在下载更新…"
            else -> "当前 v${BuildConfig.VERSION_NAME}"
        }
        AppUpdateDialog(
            release = release,
            statusText = statusText,
            progressPercent = downloadPercent,
            isDownloading = downloadJob != null,
            isError = errorMessage != null,
            onDismiss = {
                downloadJob?.cancel()
                availableUpdate = null
                errorMessage = null
            },
            onInstall = if (BuildConfig.DEBUG) null else { { requestInstall(release) } },
        )
    }

    return { check(manual = true) }
}

@Composable
private fun AppUpdateDialog(
    release: ReleaseApk,
    statusText: String,
    progressPercent: Int?,
    isDownloading: Boolean,
    isError: Boolean,
    onDismiss: () -> Unit,
    onInstall: (() -> Unit)?,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Icon(
                imageVector = YuukaIcons.Refresh,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "发现新版本 v${release.version}",
                color = colors.textPrimary,
                style = YuukaType.title,
                modifier = Modifier.weight(1f),
            )
            ValueChip(text = release.abi)
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = statusText,
                color = if (isError) colors.danger else colors.textSecondary,
                style = YuukaType.body,
                modifier = Modifier.weight(1f),
            )
            if (progressPercent != null) {
                ValueChip(text = "$progressPercent%")
            } else if (isDownloading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colors.accent,
                )
            }
        }

        if (progressPercent != null) {
            Spacer(Modifier.height(YuukaSpacing.sm))
            val fraction = (progressPercent / 100f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(YuukaShapes.pill)
                    .background(colors.surfaceSunken),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(YuukaShapes.pill)
                        .background(colors.accent),
                )
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassButton(
                text = if (onInstall == null) "关闭" else "取消",
                onClick = onDismiss,
                tone = GlassButtonTone.Tonal,
                modifier = Modifier.weight(1f),
            )
            if (onInstall != null) {
                GlassButton(
                    text = if (isDownloading) "正在下载" else "下载并安装",
                    onClick = onInstall,
                    enabled = !isDownloading,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun Context.canInstallUpdates(): Boolean =
    packageManager.canRequestPackageInstalls()
