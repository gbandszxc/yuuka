package com.github.gbandszxc.yuuka.ui.screens

import android.content.Context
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.i18n.AppLocale
import com.github.gbandszxc.yuuka.i18n.currentUserscriptLocaleTag
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSwitch
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.EmptyListCard
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.UserscriptError
import com.github.gbandszxc.yuuka.userscript.UserscriptException
import com.github.gbandszxc.yuuka.userscript.UserscriptInstaller
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser
import com.github.gbandszxc.yuuka.userscript.UserscriptPreview
import com.github.gbandszxc.yuuka.data.repository.ScriptCheckInterval
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserscriptsScreen(
    scripts: List<InstalledUserscript>,
    available: Map<String, String>,
    interval: ScriptCheckInterval,
    onInterval: (ScriptCheckInterval) -> Unit,
    onCheck: suspend (String?) -> Int,
    installer: UserscriptInstaller,
    onLoadSource: suspend (scriptId: String) -> String? = { null },
    onToggleEnabled: suspend (scriptId: String, enabled: Boolean) -> Unit,
    onOpenSource: (String) -> Unit,
    onDeleteScript: suspend (scriptId: String) -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val localeTag = currentUserscriptLocaleTag()
    val scope = rememberCoroutineScope()
    val intervalLabels = ScriptCheckInterval.entries.associateWith { item ->
        stringResource(AppLocale.scriptCheckIntervalLabelRes(item))
    }

    var showAddDialog by remember { mutableStateOf(false) }
    var installDialogUrl by remember { mutableStateOf<String?>(null) }
    var localInstallPreview by remember { mutableStateOf<UserscriptPreview?>(null) }
    var pendingDelete by remember { mutableStateOf<InstalledUserscript?>(null) }
    var editingScript by remember { mutableStateOf<InstalledUserscript?>(null) }
    var isCheckingAll by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(available) }
    var applying by remember { mutableStateOf(false) }
    fun checkUpdates(id: String?) {
        scope.launch {
            isCheckingAll = true
            val failures = onCheck(id)
            isCheckingAll = false
            onShowToast(
                if (failures > 0) {
                    context.resources.getQuantityString(
                        R.plurals.toast_userscripts_check_failed,
                        failures,
                        failures,
                    )
                } else {
                    context.getString(R.string.toast_userscript_check_complete)
                },
            )
        }
    }

    val localFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val source = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (source.isNullOrBlank()) {
                    onShowToast(context.getString(R.string.userscript_file_unreadable))
                    return@launch
                }
                val meta = UserscriptMetadataParser.parse(source)
                if (meta == null) {
                    onShowToast(context.getString(R.string.userscript_metadata_missing))
                    return@launch
                }
                showAddDialog = false
                localInstallPreview = UserscriptPreview(
                    metadata = meta,
                    sourceCode = source,
                    resolvedDownloadUrl = meta.downloadUrl.orEmpty(),
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = stringResource(R.string.quick_dial_userscripts),
            onBack = onBack,
            actions = {
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, colors.divider, YuukaShapes.pill)
                        .clickable(enabled = !isCheckingAll && scripts.isNotEmpty()) { checkUpdates(null) }
                        .padding(horizontal = YuukaSpacing.md, vertical = 8.dp),
                ) {
                    Text(
                        text = if (isCheckingAll) {
                            stringResource(R.string.userscripts_checking)
                        } else {
                            stringResource(R.string.settings_check_updates)
                        },
                        color = if (scripts.isNotEmpty() && !isCheckingAll) colors.accent else colors.textMuted,
                        style = YuukaType.label,
                    )
                }
                GlassCircleButton(
                    icon = YuukaIcons.Plus,
                    contentDescription = stringResource(R.string.userscript_install),
                    onClick = { showAddDialog = true },
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
        ) {
            item {
                GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
                    CardHeading(stringResource(R.string.userscript_auto_check_updates))
                    Spacer(Modifier.height(YuukaSpacing.md))
                    GlassSegmentedPill(
                        options = ScriptCheckInterval.entries,
                        selected = interval,
                        labelOf = intervalLabels::getValue,
                        onSelect = onInterval,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (available.isNotEmpty()) {
                        Spacer(Modifier.height(YuukaSpacing.md))
                        GlassButton(
                            pluralStringResource(
                                R.plurals.userscripts_update_available,
                                available.size,
                                available.size,
                            ),
                            { confirming = available },
                            Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(YuukaSpacing.lg))
            }
            if (scripts.isEmpty()) {
                item {
                    EmptyListCard(YuukaIcons.Script, stringResource(R.string.userscript_empty)) {
                        GlassButton(
                            stringResource(R.string.userscript_install),
                            { showAddDialog = true },
                            leadingIcon = YuukaIcons.Plus,
                        )
                    }
                }
            }
            itemsIndexed(scripts, key = { _, item -> item.id }) { index, script ->
                val meta = script.metadata
                val matchPreview = meta.matches.firstOrNull()
                    ?: meta.includes.firstOrNull()
                    ?: "*://*/*"
                val version = available[script.id]

                GroupedListRow(index, scripts.size, contentPadding = PaddingValues(YuukaSpacing.lg)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(YuukaShapes.chip)
                                .background(if (script.enabled) colors.accentSoft else colors.surfaceElevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Script,
                                contentDescription = null,
                                tint = if (script.enabled) colors.accent else colors.textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(YuukaSpacing.md))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        ) {
                            Text(
                                text = meta.displayName(localeTag),
                                color = colors.textPrimary,
                                style = YuukaType.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                            ) {
                                ValueChip(text = "v${meta.version}")
                                if (meta.author.isNotBlank()) {
                                    ValueChip(text = meta.author)
                                }
                                ValueChip(text = matchPreview)
                            }
                        }
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        GlassSwitch(
                            checked = script.enabled,
                            onCheckedChange = { next ->
                                scope.launch { onToggleEnabled(script.id, next) }
                            },
                        )
                    }

                    Spacer(Modifier.height(YuukaSpacing.md))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        ScriptActionChip(
                            icon = YuukaIcons.Edit,
                            label = stringResource(R.string.common_edit),
                            onClick = { editingScript = script },
                        )
                        remember(meta, localeTag) { meta.introductionUrl(localeTag) }?.let { source ->
                            ScriptActionChip(
                                icon = YuukaIcons.Globe,
                                label = stringResource(R.string.userscript_source),
                                onClick = { onOpenSource(source) },
                            )
                        }
                        if (meta.checkUrl != null) {
                            ScriptActionChip(
                                icon = YuukaIcons.Refresh,
                                label = if (version != null) {
                                    stringResource(R.string.userscript_update_to, version)
                                } else {
                                    stringResource(R.string.userscript_check)
                                },
                                enabled = !isCheckingAll,
                                onClick = {
                                    if (version == null) checkUpdates(script.id)
                                    else confirming = mapOf(script.id to version)
                                },
                            )
                        }
                        ScriptActionChip(
                            icon = YuukaIcons.Trash,
                            label = stringResource(R.string.common_delete),
                            isDanger = true,
                            onClick = { pendingDelete = script },
                        )
                    }
                }
            }
            item {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }

    val targets = scripts.filter { it.id in confirming && confirming[it.id] == available[it.id] }
    if (targets.isNotEmpty() || applying) {
        val cancel = { if (!applying) confirming = emptyMap() }
        GlassDialog(visible = true, onDismissRequest = cancel) {
            Text(
                stringResource(R.string.userscript_confirm_updates),
                color = colors.textPrimary,
                style = YuukaType.headline,
            )
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                targets.forEach { script ->
                    Text(script.metadata.displayName(localeTag), color = colors.textPrimary, style = YuukaType.bodyMedium,
                        modifier = Modifier.padding(top = YuukaSpacing.md))
                    Text("v${script.metadata.version} → v${confirming[script.id]}", color = colors.accent, style = YuukaType.label)
                }
            }
            Spacer(Modifier.height(YuukaSpacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                GlassButton(
                    stringResource(R.string.common_cancel),
                    cancel,
                    Modifier.weight(1f),
                    GlassButtonTone.Tonal,
                    enabled = !applying,
                )
                GlassButton(if (applying) {
                    stringResource(R.string.userscript_updating)
                } else {
                    stringResource(R.string.userscript_update)
                }, modifier = Modifier.weight(1f), enabled = !applying, onClick = {
                    applying = true
                    scope.launch {
                        val successes = targets.count { script ->
                            installer.applyUpdate(script, confirming.getValue(script.id)).isSuccess
                        }
                        applying = false
                        confirming = emptyMap()
                        onShowToast(
                            if (successes == targets.size) {
                                context.resources.getQuantityString(
                                    R.plurals.toast_userscripts_updated,
                                    successes,
                                    successes,
                                )
                            } else {
                                context.getString(
                                    R.string.toast_userscripts_update_partial,
                                    successes,
                                    targets.size - successes,
                                )
                            },
                        )
                    }
                })
            }
        }
    }

    pendingDelete?.let { script ->
        DeleteConfirmDialog(
            title = stringResource(R.string.userscript_delete_title),
            name = script.metadata.displayName(localeTag),
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    onDeleteScript(script.id)
                    onShowToast(context.getString(R.string.toast_userscript_deleted))
                }
            },
        )
    }

    if (showAddDialog) {
        var urlInput by remember { mutableStateOf("") }
        GlassDialog(
            visible = true,
            onDismissRequest = { showAddDialog = false },
        ) {
            Text(stringResource(R.string.userscript_install_title), color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                placeholder = stringResource(R.string.userscript_url_placeholder),
                leadingIcon = YuukaIcons.Globe,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassButton(
                text = stringResource(R.string.userscript_import_local),
                tone = GlassButtonTone.Tonal,
                leadingIcon = YuukaIcons.Folder,
                onClick = {
                    localFileLauncher.launch(
                        arrayOf("application/javascript", "text/javascript", "text/plain", "*/*"),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = stringResource(R.string.common_cancel),
                    tone = GlassButtonTone.Tonal,
                    onClick = { showAddDialog = false },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = stringResource(R.string.userscript_review_install),
                    enabled = urlInput.trim().isNotEmpty(),
                    onClick = {
                        val target = urlInput.trim()
                        showAddDialog = false
                        installDialogUrl = target
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    UserscriptInstallDialog(
        url = installDialogUrl,
        initialPreview = localInstallPreview,
        installer = installer,
        onDismiss = {
            installDialogUrl = null
            localInstallPreview = null
        },
        onInstalled = { installed ->
            installDialogUrl = null
            localInstallPreview = null
            onShowToast(
                context.getString(
                    R.string.toast_userscript_installed,
                    installed.metadata.displayName(localeTag),
                ),
            )
        },
        onShowToast = onShowToast,
    )

    val scriptToEdit = editingScript
    if (scriptToEdit != null) {
        UserscriptEditorDialog(
            script = scriptToEdit,
            installer = installer,
            onLoadSource = onLoadSource,
            onDismiss = { editingScript = null },
            onSaved = {
                editingScript = null
                onShowToast(context.getString(R.string.toast_userscript_saved))
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserscriptInstallDialog(
    url: String?,
    installer: UserscriptInstaller,
    onDismiss: () -> Unit,
    onInstalled: (InstalledUserscript) -> Unit,
    onShowToast: (String) -> Unit,
    initialPreview: UserscriptPreview? = null,
) {
    val active = url != null || initialPreview != null
    if (!active) return

    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val localeTag = currentUserscriptLocaleTag()
    val scope = rememberCoroutineScope()
    var preview by remember(url, initialPreview) { mutableStateOf(initialPreview) }
    var isLoading by remember(url, initialPreview) { mutableStateOf(initialPreview == null && url != null) }
    var isInstalling by remember { mutableStateOf(false) }
    var errorMsg by remember(url, initialPreview) { mutableStateOf<String?>(null) }
    var retryCounter by remember { mutableStateOf(0) }

    LaunchedEffect(url, initialPreview, retryCounter) {
        if (initialPreview != null) {
            preview = initialPreview
            isLoading = false
            errorMsg = null
            return@LaunchedEffect
        }
        val targetUrl = url ?: return@LaunchedEffect
        isLoading = true
        errorMsg = null
        val result = installer.previewFromUrl(targetUrl)
        isLoading = false
        result.fold(
            onSuccess = { preview = it },
            onFailure = { err ->
                errorMsg = userscriptErrorText(
                    context,
                    err,
                    R.string.userscript_parse_failed,
                )
            },
        )
    }

    GlassDialog(
        visible = true,
        onDismissRequest = { if (!isInstalling) onDismiss() },
    ) {
        Text(
            text = stringResource(R.string.userscript_confirm_install),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )
        Spacer(Modifier.height(YuukaSpacing.md))

        when {
            isLoading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = YuukaSpacing.xl),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(YuukaSpacing.md))
                    Text(
                        stringResource(R.string.userscript_fetching_metadata),
                        color = colors.textSecondary,
                        style = YuukaType.body,
                    )
                }
                if (!url.isNullOrBlank()) {
                    Text(
                        text = url,
                        color = colors.textSecondary,
                        style = YuukaType.label,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(YuukaSpacing.lg))
                GlassButton(
                    text = stringResource(R.string.common_cancel),
                    tone = GlassButtonTone.Tonal,
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            errorMsg != null -> {
                Text(
                    text = errorMsg.orEmpty(),
                    color = colors.danger,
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
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    if (url != null) {
                        GlassButton(
                            text = stringResource(R.string.common_retry),
                            onClick = { retryCounter++ },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            preview != null -> {
                val p = preview!!
                val meta = p.metadata
                Text(
                    text = meta.displayName(localeTag),
                    color = colors.textPrimary,
                    style = YuukaType.title,
                )
                Spacer(Modifier.height(YuukaSpacing.sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    ValueChip(text = "v${meta.version}", tint = colors.accentSoft, textColor = colors.accent)
                    if (meta.author.isNotBlank()) {
                        ValueChip(text = meta.author)
                    }
                    ValueChip(text = meta.runAt.wire)
                }

                val matchRules = (meta.matches + meta.includes).distinct()
                if (matchRules.isNotEmpty()) {
                    Spacer(Modifier.height(YuukaSpacing.md))
                    Text(
                        stringResource(R.string.userscript_match_patterns),
                        color = colors.textSecondary,
                        style = YuukaType.label,
                    )
                    Spacer(Modifier.height(YuukaSpacing.xs))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 110.dp)
                            .clip(YuukaShapes.control)
                            .background(colors.surfaceSunken)
                            .verticalScroll(rememberScrollState())
                            .padding(YuukaSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        matchRules.forEach { rule ->
                            Text(
                                text = rule,
                                color = colors.textPrimary,
                                style = YuukaType.caption.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                    }
                }

                if (meta.grants.isNotEmpty()) {
                    Spacer(Modifier.height(YuukaSpacing.md))
                    Text(
                        stringResource(R.string.userscript_permissions),
                        color = colors.textSecondary,
                        style = YuukaType.label,
                    )
                    Spacer(Modifier.height(YuukaSpacing.xs))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        meta.grants.distinct().forEach { grant ->
                            ValueChip(text = grant)
                        }
                    }
                }

                Spacer(Modifier.height(YuukaSpacing.xl))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                ) {
                    GlassButton(
                        text = stringResource(R.string.common_cancel),
                        tone = GlassButtonTone.Tonal,
                        enabled = !isInstalling,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        text = if (isInstalling) {
                            stringResource(R.string.common_installing_ellipsis)
                        } else {
                            stringResource(R.string.common_install)
                        },
                        enabled = !isInstalling,
                        onClick = {
                            scope.launch {
                                isInstalling = true
                                val res = installer.installFromSource(
                                    sourceCode = p.sourceCode,
                                    downloadUrl = p.resolvedDownloadUrl.takeIf { it.isNotBlank() },
                                )
                                isInstalling = false
                                res.fold(
                                    onSuccess = { onInstalled(it) },
                                    onFailure = { err ->
                                        onShowToast(
                                            userscriptErrorText(
                                                context,
                                                err,
                                                R.string.userscript_install_failed,
                                            ),
                                        )
                                    },
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun UserscriptEditorDialog(
    script: InstalledUserscript,
    installer: UserscriptInstaller,
    onLoadSource: suspend (scriptId: String) -> String?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val localeTag = currentUserscriptLocaleTag()
    val scope = rememberCoroutineScope()
    var code by remember(script.id) { mutableStateOf(script.sourceCode) }
    var isLoadingCode by remember(script.id) { mutableStateOf(script.sourceCode.isEmpty()) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(script.id) {
        if (code.isEmpty()) {
            code = onLoadSource(script.id).orEmpty()
            isLoadingCode = false
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.scrim)
                .padding(YuukaSpacing.lg)
                .imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 700.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(0.86f)
                    .yuukaLiquidGlass(
                        shape = YuukaShapes.dialog,
                        tint = colors.glassStrong,
                        shadowElevation = 24.dp,
                        opticalSheen = true,
                    )
                    .clip(YuukaShapes.dialog)
                    .padding(YuukaSpacing.lg),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = script.metadata.displayName(localeTag),
                        color = colors.textPrimary,
                        style = YuukaType.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    ValueChip(text = "v${script.metadata.version}")
                }

                if (!errorMsg.isNullOrBlank()) {
                    Spacer(Modifier.height(YuukaSpacing.sm))
                    Text(
                        text = errorMsg.orEmpty(),
                        color = colors.danger,
                        style = YuukaType.label,
                    )
                }

                Spacer(Modifier.height(YuukaSpacing.md))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceSunken)
                        .border(0.75.dp, colors.divider, YuukaShapes.control)
                        .verticalScroll(rememberScrollState())
                        .padding(YuukaSpacing.md),
                ) {
                    BasicTextField(
                        value = code,
                        onValueChange = { code = it },
                        textStyle = YuukaType.caption.copy(
                            color = colors.textPrimary,
                            fontFamily = FontFamily.Monospace,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 320.dp),
                    )
                }

                Spacer(Modifier.height(YuukaSpacing.md))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                ) {
                    GlassButton(
                        text = stringResource(R.string.common_cancel),
                        tone = GlassButtonTone.Tonal,
                        enabled = !isSaving,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        text = if (isSaving) {
                            stringResource(R.string.common_saving_ellipsis)
                        } else {
                            stringResource(R.string.common_save)
                        },
                        enabled = !isSaving,
                        onClick = {
                            scope.launch {
                                isSaving = true
                                errorMsg = null
                                val res = installer.installFromSource(
                                    sourceCode = code,
                                    downloadUrl = script.metadata.downloadUrl,
                                )
                                isSaving = false
                                res.fold(
                                    onSuccess = { onSaved() },
                                    onFailure = { err ->
                                        errorMsg = userscriptErrorText(
                                            context,
                                            err,
                                            R.string.userscript_save_failed,
                                        )
                                    },
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private fun userscriptErrorText(
    context: Context,
    throwable: Throwable,
    @StringRes fallbackRes: Int,
): String {
    val res = when ((throwable as? UserscriptException)?.error) {
        UserscriptError.EmptyUrl -> R.string.userscript_error_empty_url
        UserscriptError.MissingHeader -> R.string.userscript_metadata_missing
        UserscriptError.StateChanged -> R.string.userscript_error_state_changed
        UserscriptError.IdMismatch -> R.string.userscript_error_id_mismatch
        UserscriptError.MissingUpdateUrl -> R.string.userscript_error_missing_update_url
        UserscriptError.VersionChanged -> R.string.userscript_error_version_changed
        UserscriptError.ContentMismatch -> R.string.userscript_error_content_mismatch
        null -> fallbackRes
    }
    return context.getString(res)
}

@Composable
private fun ScriptActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    isDanger: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val tint = if (isDanger) colors.dangerSoft else colors.surfaceElevated
    val contentColor = if (isDanger) colors.danger else colors.textPrimary
    Row(
        modifier = Modifier
            .clip(YuukaShapes.pill)
            .background(tint)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = YuukaSpacing.sm, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = contentColor,
            style = YuukaType.caption,
        )
    }
}
