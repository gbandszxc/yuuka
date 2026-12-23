package com.github.gbandszxc.yuuka.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.repository.BackupManager
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigSummary
import com.github.gbandszxc.yuuka.data.sync.BackupPart
import com.github.gbandszxc.yuuka.data.sync.BackupPasswordException
import com.github.gbandszxc.yuuka.data.sync.BackupPreview
import com.github.gbandszxc.yuuka.data.sync.BackupSummary
import com.github.gbandszxc.yuuka.data.sync.GenerationChangedException
import com.github.gbandszxc.yuuka.i18n.AppLocale
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassPasswordField
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private sealed class BackupPanel(val title: Int) {
    data object Cloud : BackupPanel(R.string.backup_cloud)
    data object More : BackupPanel(R.string.common_more_actions)
    data object Create : BackupPanel(R.string.backup_create)
    data object Overwrite : BackupPanel(R.string.backup_overwrite)
    data object Export : BackupPanel(R.string.backup_export)
    class Restore(val data: BackupPreview, val cloud: Boolean, val conflict: Boolean = false) : BackupPanel(R.string.backup_preview)
    class Conflict(val change: GenerationChangedException) : BackupPanel(
        if (change.restoredLocally) R.string.snapshot_local_restore else R.string.backup_changed,
    )
}

private class ExportOptions(val tabs: Boolean, val vault: Boolean, val password: String?)
private typealias Operation = suspend (String?) -> Unit

@Composable
internal fun BackupControls(
    backups: BackupManager,
    config: WebDavConfigSummary?,
    onConfigure: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var cloud by remember(config?.serverUrl, config?.username, config?.remotePath) {
        mutableStateOf<List<BackupSummary>?>(null)
    }
    var liveResult by remember(config?.serverUrl, config?.username, config?.remotePath) {
        mutableStateOf<SyncResult?>(null)
    }
    var panel by remember { mutableStateOf<BackupPanel?>(null) }
    var working by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf<Operation?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var export by remember { mutableStateOf<ExportOptions?>(null) }
    val previewId = (panel as? BackupPanel.Restore)?.data?.summary?.id
    DisposableEffect(previewId) {
        onDispose { previewId?.let(backups::discardPreview) }
    }

    fun perform(password: String? = null, operation: Operation) {
        if (working) return
        working = true
        error = null
        retry = null
        scope.launch {
            try {
                operation(password)
            } catch (e: CancellationException) {
                throw e
            } catch (_: BackupPasswordException) {
                retry = operation
                if (password != null) error = context.getString(R.string.backup_wrong_password)
            } catch (e: GenerationChangedException) {
                panel = BackupPanel.Conflict(e)
            } catch (e: Exception) {
                error = e.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.backup_failed)
            } finally {
                working = false
            }
        }
    }

    fun finish(result: SyncResult, remote: Boolean = true) {
        if (remote) liveResult = result
        if (result.success) {
            if (remote) cloud = null
            panel = null
            onShowToast(result.message)
        } else {
            error = result.message
        }
    }

    fun listCloud() = perform {
        cloud = backups.list()
        panel = BackupPanel.Cloud
    }

    fun openCloud(item: BackupSummary, conflict: Boolean = false) = perform { password ->
        panel = BackupPanel.Restore(backups.preview(item.id, password), cloud = true, conflict = conflict)
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform { password ->
            panel = BackupPanel.Restore(backups.previewLocal(uri, password), cloud = false)
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val options = export
        export = null
        if (uri != null) {
            if (options == null) onShowToast(context.getString(R.string.backup_export_retry))
            else perform {
                finish(backups.export(uri, options.tabs, options.vault, options.password), remote = false)
            }
        }
    }
    val canSync = config != null && !working
    GlassCard {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.lg).padding(top = YuukaSpacing.md, bottom = YuukaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CardHeading(stringResource(R.string.backup_heading), Modifier.weight(1f))
            GlassButton(
                stringResource(if (working) R.string.sync_in_progress else R.string.sync_now),
                { perform { finish(backups.sync(it)) } },
                enabled = canSync, leadingIcon = YuukaIcons.Refresh,
                tone = if (canSync) GlassButtonTone.Primary else GlassButtonTone.Tonal,
                compact = true,
            )
        }
        config?.lastSyncAt?.let { time ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.lg).padding(bottom = YuukaSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    liveResult?.message ?: config.lastSyncStatus ?: stringResource(R.string.sync_last_sync),
                    Modifier.weight(1f), color = if (liveResult?.success == false) colors.danger else colors.textSecondary,
                    style = YuukaType.label,
                )
                Text(formatSyncTime(time, AppLocale.activeLocale(context)), color = colors.textSecondary, style = YuukaType.label)
            }
        }
        Box {
            Spacer(
                Modifier.matchParentSize().padding(horizontal = YuukaSpacing.sm)
                    .background(colors.accentSoft, YuukaShapes.control),
            )
            SettingActionRow(
                YuukaIcons.Sliders, stringResource(R.string.sync_server_config), onConfigure,
                valueBadge = stringResource(config?.let { AppLocale.webDavPresetNameRes(it.presetId) } ?: R.string.sync_not_configured),
                enabled = !working,
            )
        }
        SettingActionRow(
            YuukaIcons.CloudSync, stringResource(R.string.backup_cloud), ::listCloud,
            valueBadge = cloud?.let { "${it.size}/3" }, enabled = canSync,
        )
        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        SettingActionRow(YuukaIcons.Download, stringResource(R.string.backup_export), { panel = BackupPanel.Export })
        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        SettingActionRow(YuukaIcons.Archive, stringResource(R.string.backup_import), {
            runCatching { pick.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }
                .onFailure { onShowToast(context.getString(R.string.toast_file_picker_failed)) }
        })
    }

    val current = panel
    val challenge = retry
    if (current == null && !working && challenge == null && error == null) return
    fun back() {
        when {
            working -> return
            challenge != null -> { retry = null; error = null }
            error != null -> error = null
            current == BackupPanel.Create || current == BackupPanel.More || current == BackupPanel.Overwrite -> panel = BackupPanel.Cloud
            current is BackupPanel.Restore && current.cloud && !current.conflict -> panel = BackupPanel.Cloud
            else -> panel = null
        }
    }
    val privateInput = challenge != null || current == BackupPanel.Export || current == BackupPanel.Create || current == BackupPanel.Overwrite
    GlassDialog(true, ::back, secure = privateInput, disableAutofill = true) {
        val title = when {
            working -> R.string.common_loading_ellipsis
            challenge != null -> R.string.backup_unlock
            error != null -> R.string.backup_failed
            else -> current?.title ?: R.string.backup_heading
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardHeading(stringResource(title), Modifier.weight(1f))
            if (!working) {
                if (current == BackupPanel.Cloud && challenge == null && error == null) {
                    ValueChip("${cloud.orEmpty().size}/3")
                    GlassCircleButton(YuukaIcons.MenuDots, stringResource(R.string.common_more_actions), { panel = BackupPanel.More }, size = 36.dp)
                }
                GlassCircleButton(YuukaIcons.Close, stringResource(R.string.common_close), ::back, size = 36.dp)
            }
        }
        key(current, challenge, working, error) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                when {
                    working -> Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(28.dp))
                    }
                    challenge != null -> {
                        var password by remember { mutableStateOf("") }
                        GlassPasswordField(password, { password = it }, stringResource(R.string.backup_password), false, null)
                        error?.let { Text(it, color = colors.danger, style = YuukaType.body) }
                        GlassButton(stringResource(R.string.common_ok), { perform(password, challenge) },
                            Modifier.fillMaxWidth(), enabled = password.isNotEmpty())
                    }
                    error != null -> Text(error.orEmpty(), style = YuukaType.body, color = colors.danger)
                    current == BackupPanel.Cloud -> {
                        val items = cloud.orEmpty()
                        if (items.isEmpty()) Text(stringResource(R.string.backup_empty), color = colors.textSecondary)
                        items.forEachIndexed { index, entry ->
                            SummaryCard(entry, current = index == 0, onClick = { openCloud(entry) })
                        }
                        GlassButton(stringResource(R.string.backup_create), { panel = BackupPanel.Create },
                            Modifier.fillMaxWidth(), leadingIcon = YuukaIcons.Plus)
                    }
                    current == BackupPanel.More -> SettingActionRow(
                        YuukaIcons.CloudSync, stringResource(R.string.backup_overwrite),
                        { panel = BackupPanel.Overwrite }, iconTint = colors.danger,
                    )
                    current is BackupPanel.Conflict -> {
                        val remote = current.change.current
                        SummaryCard(remote, current = true)
                        Comparison(current.change.localCounts, remote.counts)
                        GlassButton(stringResource(R.string.backup_use_cloud), { openCloud(remote, conflict = true) }, Modifier.fillMaxWidth())
                        GlassButton(stringResource(R.string.backup_history), ::listCloud, Modifier.fillMaxWidth(), GlassButtonTone.Tonal)
                        GlassButton(stringResource(R.string.backup_keep_merge), {
                            perform { finish(backups.sync(it, acceptGeneration = remote.id)) }
                        }, Modifier.fillMaxWidth(), GlassButtonTone.Tonal)
                        if (current.change.restoredLocally) {
                            GlassButton(stringResource(R.string.backup_overwrite), {
                                perform {
                                    cloud = backups.list()
                                    panel = BackupPanel.Overwrite
                                }
                            }, Modifier.fillMaxWidth(), GlassButtonTone.Danger)
                        }
                    }
                    current is BackupPanel.Restore -> RestoreForm(current) { ids, parts, replace, publish ->
                        perform { password ->
                            finish(backups.restore(current.data.summary.id, ids, parts, replace, publish, password), remote = current.cloud)
                        }
                    }
                    current != null -> ExportForm(current, cloud?.firstOrNull()?.encrypted == true) { options ->
                        if (current == BackupPanel.Export) {
                            export = options
                            runCatching { save.launch("Yuuka-${LocalDate.now()}.zip") }.onFailure {
                                export = null
                                error = context.getString(R.string.toast_file_picker_failed)
                            }
                        } else perform { password ->
                            finish(backups.create(options.password, options.tabs, current == BackupPanel.Overwrite, password))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(entry: BackupSummary, current: Boolean = false, onClick: (() -> Unit)? = null) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    GlassCard(
        Modifier.fillMaxWidth(), onClick = onClick,
        backgroundColor = if (current) colors.accentSoft else colors.surface,
        contentPadding = PaddingValues(YuukaSpacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (entry.encrypted) Icon(YuukaIcons.Lock, stringResource(R.string.backup_encrypted), Modifier.size(16.dp), colors.accent)
            Text(entry.device, Modifier.weight(1f), color = colors.textPrimary, style = YuukaType.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (current) ValueChip(stringResource(R.string.backup_current), tint = colors.accent, textColor = colors.onAccent)
            if (onClick != null) Icon(YuukaIcons.ChevronRight, null, Modifier.size(18.dp), colors.textSecondary)
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
            Text(formatSyncTime(entry.createdAt, AppLocale.activeLocale(context)), Modifier.weight(1f),
                color = colors.textSecondary, style = YuukaType.label)
            Text(formatBytes(entry.size), color = colors.textPrimary, style = YuukaType.label)
        }
        if (onClick != null) {
            Spacer(Modifier.height(YuukaSpacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                val totals = buildList {
                    add(Triple(YuukaIcons.Users, R.string.backup_accounts, entry.accounts))
                    entry.counts[BackupPart.Bookmarks]?.let { add(Triple(YuukaIcons.Bookmark, R.string.common_bookmarks, it)) }
                    entry.counts[BackupPart.Userscripts]?.let { add(Triple(YuukaIcons.Script, R.string.common_scripts, it)) }
                }
                for ((icon, label, total) in totals) {
                    Icon(icon, stringResource(label), Modifier.size(16.dp), colors.accent)
                    Text(total.toString(), color = colors.textSecondary, style = YuukaType.caption)
                }
            }
        }
    }
}

@Composable
private fun Choice(
    title: String,
    checked: Boolean,
    badge: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(YuukaShapes.control)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = YuukaSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, enabled = enabled, onCheckedChange = null)
        Text(title, Modifier.weight(1f), style = YuukaType.bodyMedium, color = LocalYuukaColors.current.textPrimary,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (badge != null) ValueChip(badge)
    }
}

@Composable
private fun ExportForm(panel: BackupPanel, encryptedCloud: Boolean, submit: (ExportOptions) -> Unit) {
    var tabs by remember { mutableStateOf(false) }
    var vault by remember { mutableStateOf(false) }
    var encrypt by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    val local = panel == BackupPanel.Export
    val overwrite = panel == BackupPanel.Overwrite
    val colors = LocalYuukaColors.current
    val needsPassword = encrypt || vault
    val valid = !needsPassword || (password.length >= 8 && password.isNotBlank() && password == confirm)
    if (confirmed) {
        Text(stringResource(R.string.backup_overwrite_warning), color = colors.danger, style = YuukaType.bodyMedium)
        GlassButton(stringResource(R.string.backup_overwrite), {
            submit(ExportOptions(tabs, false, password.takeIf { needsPassword }))
        }, Modifier.fillMaxWidth(), GlassButtonTone.Danger)
        GlassButton(stringResource(R.string.common_cancel), { confirmed = false }, Modifier.fillMaxWidth(), GlassButtonTone.Tonal)
        return
    }
    GlassCard {
        Choice(stringResource(R.string.tabs_normal_desc), tabs) { tabs = it }
        if (local) Choice(stringResource(R.string.backup_vault), vault) { vault = it }
        if (local || !encryptedCloud) {
            Choice(stringResource(R.string.backup_encrypt), needsPassword, enabled = !vault) { encrypt = it }
        } else ValueChip(stringResource(R.string.backup_encrypted), Modifier.padding(YuukaSpacing.md))
    }
    if (needsPassword) {
        GlassPasswordField(password, { password = it }, stringResource(R.string.backup_new_password), false, null)
        GlassPasswordField(confirm, { confirm = it }, stringResource(R.string.backup_repeat_password), false, null)
        if (confirm.isNotEmpty() && password != confirm) {
            Text(stringResource(R.string.backup_mismatch), style = YuukaType.body, color = colors.danger)
        }
    }
    GlassButton(
        stringResource(if (overwrite) R.string.backup_continue else panel.title),
        {
            if (overwrite) confirmed = true
            else submit(ExportOptions(tabs, vault, password.takeIf { needsPassword }))
        },
        Modifier.fillMaxWidth(), enabled = valid,
    )
}

private fun BackupPart.title() = when (this) {
    BackupPart.Settings -> R.string.sync_browser_settings
    BackupPart.Bookmarks -> R.string.common_bookmarks
    BackupPart.Profile -> R.string.sync_profile
    BackupPart.Userscripts -> R.string.quick_dial_userscripts
    BackupPart.Home -> R.string.sync_home
    BackupPart.History -> R.string.common_history
    BackupPart.Tabs -> R.string.tabs_normal_desc
    BackupPart.Vault -> R.string.backup_vault
    BackupPart.AiVault -> R.string.backup_ai_vault
    BackupPart.ProfileVault -> R.string.backup_profile_vault
}

@Composable
private fun Comparison(
    local: Map<BackupPart, Int>,
    remote: Map<BackupPart, Int>,
    checked: Set<BackupPart>? = null,
    onChange: (BackupPart, Boolean) -> Unit = { _, _ -> },
) {
    val colors = LocalYuukaColors.current
    GlassCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(YuukaSpacing.md), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.backup_content), style = YuukaType.label, color = colors.textSecondary)
            Text(stringResource(R.string.backup_comparison), style = YuukaType.label, color = colors.textSecondary)
        }
        for ((part, count) in remote) {
            val title = stringResource(part.title())
            val change = "${local[part] ?: 0} → $count"
            if (checked != null) {
                Choice(title, part in checked, change) { onChange(part, it) }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = YuukaType.body, color = colors.textPrimary)
                    ValueChip(change)
                }
            }
        }
    }
}

@Composable
private fun RestoreForm(panel: BackupPanel.Restore, submit: (Set<String>, Set<BackupPart>, Boolean, Boolean) -> Unit) {
    val colors = LocalYuukaColors.current
    val accounts = panel.data.accounts
    var ids by remember { mutableStateOf(accounts.map { it.id }.toSet()) }
    var parts by remember { mutableStateOf(panel.data.summary.counts.keys - BackupPart.Vault - BackupPart.AiVault - BackupPart.ProfileVault - BackupPart.Tabs) }
    var replace by remember { mutableStateOf(panel.conflict) }
    var publish by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val selected = remember(accounts, ids) { accounts.filter { it.id in ids } }
    val remote = remember(selected) {
        BackupPart.entries.filter { part -> selected.any { part in it.counts } }
            .associateWith { part -> selected.sumOf { it.counts[part] ?: 0 } }
    }
    val local = remember(selected, remote) {
        remote.keys.associateWith { part -> selected.sumOf { if (part in it.counts) it.localCounts[part] ?: 0 else 0 } }
    }
    val active = remember(parts, remote) { parts.intersect(remote.keys) }
    if (confirming) {
        Text(stringResource(if (replace) R.string.backup_replace_warning else R.string.backup_merge_warning),
            style = YuukaType.bodyMedium, color = if (replace) colors.danger else colors.textPrimary)
        Text(selected.joinToString { it.name }, color = colors.textSecondary, style = YuukaType.body)
        Comparison(local.filterKeys { it in active }, remote.filterKeys { it in active })
        if (publish) Text(stringResource(R.string.backup_publish_warning), color = colors.danger)
        if (BackupPart.Vault in active || BackupPart.AiVault in active || BackupPart.ProfileVault in active) Text(stringResource(R.string.backup_vault_warning), color = colors.danger)
        if (BackupPart.Userscripts in active && (remote[BackupPart.Userscripts] ?: 0) > 0) {
            Text(stringResource(if (panel.cloud) R.string.backup_cloud_scripts else R.string.backup_local_scripts), color = colors.warning)
        }
        GlassButton(stringResource(R.string.backup_restore), { submit(ids, active, replace, publish) }, Modifier.fillMaxWidth(),
            tone = if (replace || publish) GlassButtonTone.Danger else GlassButtonTone.Primary)
        GlassButton(stringResource(R.string.common_back), { confirming = false }, Modifier.fillMaxWidth(), GlassButtonTone.Tonal)
        return
    }
    SummaryCard(panel.data.summary)
    CardHeading(stringResource(R.string.backup_accounts))
    GlassCard(Modifier.fillMaxWidth()) {
        for (account in accounts) {
            Choice(account.name, account.id in ids) { ids = if (it) ids + account.id else ids - account.id }
        }
    }
    Comparison(local, remote, parts) { part, enabled ->
        parts = if (enabled) parts + part else parts - part
    }
    val mergeLabel = stringResource(R.string.backup_merge)
    val replaceLabel = stringResource(R.string.backup_replace)
    GlassSegmentedPill(listOf(false, true), replace, { if (it) replaceLabel else mergeLabel }, { replace = it }, Modifier.fillMaxWidth())
    val vaultNeedsReplace = (BackupPart.Vault in active || BackupPart.AiVault in active || BackupPart.ProfileVault in active) && !replace
    if (vaultNeedsReplace) Text(stringResource(R.string.backup_vault_replace), style = YuukaType.body, color = colors.danger)
    if (panel.cloud && !panel.conflict) Choice(stringResource(R.string.backup_publish), publish) { publish = it }
    GlassButton(stringResource(R.string.backup_continue), { confirming = true }, Modifier.fillMaxWidth(),
        enabled = ids.isNotEmpty() && active.isNotEmpty() && !vaultNeedsReplace)
}
