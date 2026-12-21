package com.github.gbandszxc.yuuka.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.MediaStoreSaver
import com.github.gbandszxc.yuuka.data.repository.DownloadSettings
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.SegmentedSettingBlock
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DownloadSettingsCard(settings: DownloadSettings, actions: SettingsHostActions) {
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val unavailable = stringResource(R.string.download_directory_unavailable)
    val tree = settings.directoryUri.takeIf { it.isNotBlank() }?.let(Uri::parse)
    val path = when {
        tree == null -> MediaStoreSaver.YUUKA_RELATIVE_PATH
        tree.authority == "com.android.externalstorage.documents" ->
            DocumentsContract.getTreeDocumentId(tree).removePrefix("primary:")
        else -> {
            val directoryName by produceState(tree.authority.orEmpty(), tree, unavailable) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                        resolver.query(parent, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    }.getOrNull() ?: unavailable
                }
            }
            directoryName
        }
    }

    fun update(change: (DownloadSettings) -> DownloadSettings) {
        scope.launch { actions.onUpdateSettings { it.copy(downloads = change(it.downloads)) } }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                resolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                update { it.copy(directoryUri = uri.toString()) }
            } catch (_: SecurityException) {
                actions.onShowToast(unavailable)
            }
        }
    }

    GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
        CardHeading(stringResource(R.string.common_downloads))
        Spacer(Modifier.height(YuukaSpacing.lg))
        SegmentedSettingBlock(
            icon = YuukaIcons.Network,
            title = stringResource(R.string.settings_download_threads),
            badgeText = settings.threads.toString(),
            options = DownloadSettings.threadRange.toList(),
            selected = settings.threads,
            labelOf = Int::toString,
            onSelect = { count -> update { it.copy(threads = count) } },
        )
        Spacer(Modifier.height(YuukaSpacing.lg))
        SegmentedSettingBlock(
            icon = YuukaIcons.Database,
            title = stringResource(R.string.settings_download_segment),
            badgeText = "${settings.minSegmentMiB} MiB",
            options = DownloadSettings.segmentSizes,
            selected = settings.minSegmentMiB,
            labelOf = Int::toString,
            onSelect = { size -> update { it.copy(minSegmentMiB = size) } },
        )
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Icon(YuukaIcons.Folder, null, Modifier.size(18.dp), tint = colors.accent)
            Text(
                stringResource(R.string.settings_download_directory),
                Modifier.weight(1f),
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
            )
            if (tree != null) {
                Text(
                    stringResource(R.string.common_reset_default),
                    Modifier.clip(YuukaShapes.control)
                        .clickable(role = Role.Button) { update { it.copy(directoryUri = "") } }
                        .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.md),
                    color = colors.accent,
                    style = YuukaType.label,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(YuukaShapes.control).background(colors.surfaceSunken)
                .clickable(role = Role.Button) {
                    try {
                        picker.launch(tree)
                    } catch (_: ActivityNotFoundException) {
                        actions.onShowToast(unavailable)
                    }
                }.padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                path, Modifier.weight(1f), color = colors.textPrimary, style = YuukaType.body,
                maxLines = 1, overflow = TextOverflow.StartEllipsis,
            )
            Icon(YuukaIcons.ChevronRight, null, Modifier.size(18.dp), tint = colors.textMuted)
        }
    }
}
