package com.github.gbandszxc.yuuka.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiJsonConfig
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderPreset
import com.github.gbandszxc.yuuka.ai.AiProviderPresets
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRoleBinding
import com.github.gbandszxc.yuuka.ai.OkHttpAiLlmClient
import com.github.gbandszxc.yuuka.ai.resolvedSupportsVision
import com.github.gbandszxc.yuuka.data.repository.AiCloudPrepareResult
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.EmptyListCard
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCheckboxRow
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassDialogActions
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.components.GlassPasswordField
import com.github.gbandszxc.yuuka.ui.components.GlassSearchField
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class AiMasterDialogMode { Create, Unlock }

private enum class AiVisionSetting {
    Auto,
    Enabled,
    Disabled,
    ;

    fun toBooleanOrNull(): Boolean? = when (this) {
        Auto -> null
        Enabled -> true
        Disabled -> false
    }

    companion object {
        fun fromBooleanOrNull(value: Boolean?): AiVisionSetting = when (value) {
            null -> Auto
            true -> Enabled
            false -> Disabled
        }
    }
}

@Composable
fun AiModelsScreen(
    state: AiConfigState,
    aiConfigs: AiConfigStore,
    llmClient: OkHttpAiLlmClient,
    aiSyncEnabled: Boolean,
    anyAiPluginEnabled: Boolean = true,
    onOpenPlugins: () -> Unit = {},
    onOpenSyncSettings: () -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()

    var showEditor by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<AiProviderProfile?>(null) }
    var pendingDelete by remember { mutableStateOf<AiProviderProfile?>(null) }
    var masterDialogMode by remember { mutableStateOf<AiMasterDialogMode?>(null) }
    var routingRole by remember { mutableStateOf<AiModelRole?>(null) }
    var syncBusy by remember { mutableStateOf(false) }

    fun openAddEditor() {
        editingProfile = null
        showEditor = true
    }

    fun openEditEditor(profile: AiProviderProfile) {
        editingProfile = profile
        showEditor = true
    }

    fun triggerCloudSync() {
        if (syncBusy) return
        if (state.syncLocked && !aiSyncEnabled) {
            masterDialogMode = AiMasterDialogMode.Unlock
            return
        }
        if (!aiSyncEnabled) {
            onShowToast(context.getString(R.string.ai_models_sync_need_webdav))
            onOpenSyncSettings()
            return
        }
        val account = state.account
        syncBusy = true
        scope.launch {
            val result = aiConfigs.prepareCloudSync(account)
            syncBusy = false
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
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = stringResource(R.string.ai_models_title),
            onBack = onBack,
            actions = {
                GlassCircleButton(
                    icon = YuukaIcons.Plus,
                    contentDescription = stringResource(R.string.ai_models_add),
                    onClick = ::openAddEditor,
                )
            },
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = YuukaSpacing.lg,
                end = YuukaSpacing.lg,
                top = YuukaSpacing.sm,
                bottom = YuukaSpacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
        ) {
            if (!anyAiPluginEnabled) {
                item(key = "no-ai-plugin") {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(YuukaShapes.chip)
                                    .background(colors.surfaceElevated),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = YuukaIcons.Plugin,
                                    contentDescription = null,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = stringResource(R.string.ai_models_no_plugin_enabled),
                                color = colors.textPrimary,
                                style = YuukaType.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            GlassButton(
                                text = stringResource(R.string.ai_models_open_plugins),
                                onClick = onOpenPlugins,
                                tone = GlassButtonTone.Tonal,
                                compact = true,
                            )
                        }
                    }
                }
            }

            item(key = "sync") {
                AiSyncCard(
                    state = state,
                    syncEnabled = aiSyncEnabled,
                    busy = syncBusy,
                    onSyncClick = ::triggerCloudSync,
                )
            }

            if (state.profiles.isEmpty()) {
                item(key = "empty") {
                    EmptyListCard(
                        icon = YuukaIcons.MotionWave,
                        title = stringResource(R.string.ai_models_empty),
                    ) {
                        GlassButton(
                            text = stringResource(R.string.ai_models_add),
                            onClick = ::openAddEditor,
                            leadingIcon = YuukaIcons.Plus,
                        )
                    }
                }
            } else {
                item(key = "profiles") {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        state.profiles.forEachIndexed { index, profile ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = YuukaSpacing.lg),
                                    thickness = 0.5.dp,
                                    color = colors.divider,
                                )
                            }
                            AiProfileRow(
                                profile = profile,
                                isActive = profile.id == state.activeProfile?.id,
                                onSelect = {
                                    if (profile.id == state.activeProfile?.id) return@AiProfileRow
                                    val account = state.account
                                    scope.launch {
                                        val result = aiConfigs.selectActive(account, profile.id)
                                        if (!result.success && result.message.isNotBlank()) {
                                            onShowToast(result.message)
                                        }
                                    }
                                },
                                onEdit = { openEditEditor(profile) },
                                onDelete = { pendingDelete = profile },
                            )
                        }
                    }
                }

                item(key = "routing") {
                    AiRoleRoutingCard(
                        state = state,
                        onSelectRole = { routingRole = it },
                    )
                }
            }
        }
    }

    if (showEditor) {
        AiProfileEditorDialog(
            initial = editingProfile,
            llmClient = llmClient,
            onSave = { profile ->
                val account = state.account
                val selectActive = editingProfile == null && state.profiles.isEmpty()
                val result = aiConfigs.saveProfile(account, profile, selectActive = selectActive)
                if (result.success) {
                    showEditor = false
                    editingProfile = null
                    onShowToast(context.getString(R.string.ai_models_saved))
                }
                result
            },
            onDismiss = {
                showEditor = false
                editingProfile = null
            },
        )
    }

    masterDialogMode?.let { mode ->
        AiMasterPasswordDialog(
            mode = mode,
            onSubmit = { master ->
                val result = aiConfigs.unlockOrCreateCloudSync(
                    id = state.account,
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

    pendingDelete?.let { profile ->
        DeleteConfirmDialog(
            title = stringResource(R.string.ai_models_delete_title),
            name = profile.name,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                val targetId = profile.id
                val account = state.account
                pendingDelete = null
                scope.launch {
                    val result = aiConfigs.deleteProfile(account, targetId)
                    onShowToast(
                        if (result.success) context.getString(R.string.ai_models_deleted)
                        else result.message,
                    )
                }
            },
        )
    }

    routingRole?.let { role ->
        AiRoleBindingDialog(
            role = role,
            profiles = state.profiles,
            initialBinding = when (role) {
                AiModelRole.Fast -> state.fastBinding
                AiModelRole.Smart -> state.smartBinding
                AiModelRole.Default -> null
            },
            llmClient = llmClient,
            onSave = { binding ->
                val account = state.account
                val result = aiConfigs.selectRoleBinding(account, role, binding)
                if (result.success) {
                    routingRole = null
                    onShowToast(context.getString(R.string.ai_routing_saved))
                }
                result
            },
            onDismiss = { routingRole = null },
        )
    }
}

@Composable
private fun AiRoleRoutingCard(
    state: AiConfigState,
    onSelectRole: (AiModelRole) -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(YuukaShapes.chip)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Sliders,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            CardHeading(
                title = stringResource(R.string.ai_routing_title),
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = YuukaSpacing.lg),
            thickness = 0.5.dp,
            color = colors.divider,
        )
        SettingActionRow(
            icon = YuukaIcons.WebViewChip,
            title = stringResource(R.string.ai_routing_fast),
            valueBadge = roleBindingBadge(state, state.fastBinding),
            onClick = { onSelectRole(AiModelRole.Fast) },
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = YuukaSpacing.lg),
            thickness = 0.5.dp,
            color = colors.divider,
        )
        SettingActionRow(
            icon = YuukaIcons.Ai,
            title = stringResource(R.string.ai_routing_smart),
            valueBadge = roleBindingBadge(state, state.smartBinding),
            onClick = { onSelectRole(AiModelRole.Smart) },
        )
    }
}

@Composable
private fun roleBindingBadge(state: AiConfigState, binding: AiRoleBinding?): String {
    val followDefault = stringResource(R.string.ai_routing_follow_default)
    if (binding == null) return followDefault
    val profile = state.profiles.firstOrNull { it.id == binding.profileId } ?: return followDefault
    return binding.modelOverride.trim().ifBlank { profile.model.ifBlank { profile.name } }
}

@Composable
private fun AiRoleBindingDialog(
    role: AiModelRole,
    profiles: List<AiProviderProfile>,
    initialBinding: AiRoleBinding?,
    llmClient: OkHttpAiLlmClient,
    onSave: suspend (AiRoleBinding?) -> SyncResult,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val validInitialId = remember(initialBinding, profiles) {
        initialBinding?.profileId?.takeIf { id -> profiles.any { it.id == id } }
    }
    var selectedProfileId by remember(role, validInitialId) { mutableStateOf(validInitialId) }
    var modelOverride by remember(role, validInitialId, initialBinding) {
        mutableStateOf(if (validInitialId != null) initialBinding?.modelOverride.orEmpty() else "")
    }
    var fetchedModels by remember(role) { mutableStateOf<List<String>>(emptyList()) }
    var showModelPicker by remember(role) { mutableStateOf(false) }
    var fetchingModels by remember(role) { mutableStateOf(false) }
    var saving by remember(role) { mutableStateOf(false) }
    var dialogToast by remember(role) { mutableStateOf<String?>(null) }
    var dialogToastVersion by remember(role) { mutableIntStateOf(0) }
    var dialogToastDurationMs by remember(role) { mutableStateOf(3200L) }

    fun showDialogToast(message: String, isError: Boolean = false) {
        dialogToast = message
        dialogToastDurationMs = if (isError) 4800L else 3200L
        dialogToastVersion++
    }

    LaunchedEffect(dialogToastVersion) {
        if (dialogToastVersion == 0) return@LaunchedEffect
        delay(dialogToastDurationMs)
        dialogToast = null
    }

    val selectedProfile = remember(profiles, selectedProfileId) {
        selectedProfileId?.let { id -> profiles.firstOrNull { it.id == id } }
    }
    val suggestedModels = remember(selectedProfile) {
        selectedProfile?.let { AiProviderPresets.byId(it.presetId).suggestedModels }.orEmpty()
    }
    val quickModels = remember(suggestedModels, fetchedModels) {
        (suggestedModels + fetchedModels).distinct()
    }
    val canFetch = selectedProfile != null && !fetchingModels && !saving && isValidHttpUrl(selectedProfile.baseUrl)

    fun selectProfile(profileId: String?) {
        if (profileId == selectedProfileId) return
        selectedProfileId = profileId
        fetchedModels = emptyList()
        modelOverride = if (profileId != null && profileId == validInitialId) {
            initialBinding?.modelOverride.orEmpty()
        } else {
            ""
        }
    }

    fun fetchAvailableModels() {
        val target = selectedProfile ?: return
        if (!canFetch) return
        fetchingModels = true
        scope.launch {
            val result = llmClient.fetchModels(target)
            fetchingModels = false
            result.onSuccess { list ->
                fetchedModels = list
                if (list.isEmpty()) {
                    showDialogToast(context.getString(R.string.ai_models_no_models_found), isError = true)
                } else {
                    showModelPicker = true
                }
            }.onFailure { err ->
                showDialogToast(err.message ?: context.getString(R.string.ai_models_no_models_found), isError = true)
            }
        }
    }

    fun submitSave() {
        if (saving) return
        saving = true
        val binding = selectedProfile?.let { AiRoleBinding(it.id, modelOverride.trim()) }
        scope.launch {
            val result = onSave(binding)
            saving = false
            if (!result.success && result.message.isNotBlank()) {
                showDialogToast(result.message, isError = true)
            }
        }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = { if (!saving) onDismiss() },
        maxWidth = 480.dp,
        toastMessage = dialogToast,
    ) {
        Text(
            text = stringResource(
                when (role) {
                    AiModelRole.Fast -> R.string.ai_routing_fast
                    AiModelRole.Smart -> R.string.ai_routing_smart
                    AiModelRole.Default -> R.string.ai_routing_title
                },
            ),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val followSelected = selectedProfile == null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(YuukaShapes.control)
                        .clickable(role = Role.RadioButton) { selectProfile(null) }
                        .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Text(
                        text = stringResource(R.string.ai_routing_follow_default),
                        color = if (followSelected) colors.accent else colors.textPrimary,
                        style = YuukaType.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (followSelected) {
                        Icon(
                            imageVector = YuukaIcons.Check,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                profiles.forEach { profile ->
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                    val isSelected = selectedProfile?.id == profile.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clip(YuukaShapes.control)
                            .clickable(role = Role.RadioButton) { selectProfile(profile.id) }
                            .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Text(
                            text = profile.name,
                            color = if (isSelected) colors.accent else colors.textPrimary,
                            style = YuukaType.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (profile.model.isNotBlank()) {
                            ValueChip(text = profile.model)
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = YuukaIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            if (selectedProfile != null) {
                Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        FieldLabel(
                            text = stringResource(R.string.ai_routing_model_override),
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = stringResource(R.string.ai_models_pick_model),
                            onClick = {
                                if (quickModels.isNotEmpty()) {
                                    showModelPicker = true
                                } else {
                                    fetchAvailableModels()
                                }
                            },
                            tone = GlassButtonTone.Tonal,
                            enabled = quickModels.isNotEmpty() || canFetch,
                            leadingIcon = YuukaIcons.Search,
                            compact = true,
                        )
                        if (fetchingModels) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.accent,
                            )
                        }
                        GlassButton(
                            text = stringResource(
                                if (fetchingModels) R.string.ai_models_fetching_models
                                else R.string.ai_models_fetch_models,
                            ),
                            onClick = ::fetchAvailableModels,
                            tone = GlassButtonTone.Tonal,
                            enabled = canFetch,
                            leadingIcon = if (fetchingModels) null else YuukaIcons.Refresh,
                            compact = true,
                        )
                    }
                    GlassTextField(
                        value = modelOverride,
                        onValueChange = { modelOverride = it },
                        placeholder = selectedProfile.model.ifBlank {
                            stringResource(R.string.ai_models_model_placeholder)
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        GlassDialogActions(
            cancelText = stringResource(R.string.common_cancel),
            confirmText = stringResource(if (saving) R.string.password_processing else R.string.common_save),
            onCancel = onDismiss,
            onConfirm = ::submitSave,
            confirmEnabled = !saving,
            cancelEnabled = !saving,
        )
    }

    if (showModelPicker && selectedProfile != null) {
        AiModelPickerDialog(
            models = quickModels,
            selectedModel = modelOverride.trim(),
            fetching = fetchingModels,
            canFetch = canFetch,
            toastMessage = dialogToast,
            onRefresh = ::fetchAvailableModels,
            onSelect = { chosen ->
                modelOverride = chosen
                showModelPicker = false
            },
            onDismiss = { showModelPicker = false },
        )
    }
}

@Composable
private fun AiSyncCard(
    state: AiConfigState,
    syncEnabled: Boolean,
    busy: Boolean,
    onSyncClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val statusText: String
    val statusTint: Color
    val statusTextColor: Color
    val actionText: String
    val actionIcon = when {
        state.syncLocked -> YuukaIcons.Lock
        syncEnabled && state.syncExists -> YuukaIcons.Refresh
        else -> YuukaIcons.CloudSync
    }
    val actionTone: GlassButtonTone

    when {
        state.syncLocked -> {
            statusText = stringResource(R.string.ai_models_sync_locked)
            statusTint = colors.dangerSoft
            statusTextColor = colors.danger
            actionText = stringResource(R.string.ai_models_sync_unlock)
            actionTone = GlassButtonTone.Primary
        }
        syncEnabled && state.syncPending -> {
            statusText = stringResource(R.string.ai_models_sync_pending)
            statusTint = colors.accentSoft
            statusTextColor = colors.warning
            actionText = stringResource(R.string.ai_models_sync_now)
            actionTone = GlassButtonTone.Primary
        }
        syncEnabled && state.syncExists -> {
            statusText = stringResource(R.string.ai_models_sync_synced)
            statusTint = colors.success.copy(alpha = 0.14f)
            statusTextColor = colors.success
            actionText = stringResource(R.string.ai_models_sync_now)
            actionTone = GlassButtonTone.Tonal
        }
        else -> {
            statusText = stringResource(R.string.ai_models_sync_local_only)
            statusTint = colors.surfaceElevated
            statusTextColor = colors.textSecondary
            actionText = stringResource(R.string.ai_models_sync_enable)
            actionTone = GlassButtonTone.Primary
        }
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(YuukaSpacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(YuukaShapes.chip)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (state.syncLocked) YuukaIcons.Lock else YuukaIcons.CloudSync,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            CardHeading(
                title = stringResource(R.string.ai_models_sync_title),
                modifier = Modifier.weight(1f),
            )
            ValueChip(
                text = statusText,
                tint = statusTint,
                textColor = statusTextColor,
            )
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassButton(
                text = if (busy) stringResource(R.string.password_processing) else actionText,
                onClick = onSyncClick,
                tone = actionTone,
                enabled = !busy,
                leadingIcon = if (busy) null else actionIcon,
                modifier = Modifier.weight(1f),
            )
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = colors.accent,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiProfileRow(
    profile: AiProviderProfile,
    isActive: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .padding(start = YuukaSpacing.lg, end = YuukaSpacing.xs, top = YuukaSpacing.md, bottom = YuukaSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(YuukaShapes.chip)
                .background(if (isActive) colors.accentSoft else colors.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isActive) YuukaIcons.Check else YuukaIcons.MotionWave,
                contentDescription = if (isActive) stringResource(R.string.ai_models_active) else null,
                tint = if (isActive) colors.accent else colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }

        Spacer(Modifier.width(YuukaSpacing.md))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            Text(
                text = profile.name,
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                if (isActive) {
                    ValueChip(
                        text = stringResource(R.string.ai_models_active),
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                    )
                }
                ValueChip(text = protocolLabel(profile.protocol))
                if (profile.model.isNotBlank()) {
                    ValueChip(text = profile.model)
                }
                if (profile.resolvedSupportsVision()) {
                    ValueChip(
                        text = stringResource(R.string.ai_models_vision_badge),
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                    )
                }
            }
        }

        GlassIconActionButton(
            icon = YuukaIcons.Edit,
            contentDescription = stringResource(R.string.ai_models_edit),
            onClick = onEdit,
            tint = colors.textSecondary,
        )
        GlassIconActionButton(
            icon = YuukaIcons.Trash,
            contentDescription = stringResource(R.string.common_delete),
            onClick = onDelete,
            tint = colors.danger,
        )
    }
}

@Composable
private fun AiProfileEditorDialog(
    initial: AiProviderProfile?,
    llmClient: OkHttpAiLlmClient,
    onSave: suspend (AiProviderProfile) -> SyncResult,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val customPresetLabel = stringResource(R.string.ai_models_preset_custom)
    val defaultPreset = AiProviderPresets.all.first()
    val draftId = remember(initial) { initial?.id ?: UUID.randomUUID().toString() }
    val isEditing = initial != null
    val hasExistingKey = initial?.apiKey?.isNotBlank() == true

    var presetId by remember(initial) { mutableStateOf(initial?.presetId ?: defaultPreset.id) }
    var name by remember(initial) { mutableStateOf(initial?.name ?: defaultPreset.displayName) }
    var protocol by remember(initial) { mutableStateOf(initial?.protocol ?: defaultPreset.protocol) }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: defaultPreset.baseUrl) }
    var apiKeyInput by remember(initial) { mutableStateOf("") }
    var showApiKey by remember(initial) { mutableStateOf(false) }
    var model by remember(initial) { mutableStateOf(initial?.model ?: defaultPreset.defaultModel) }
    var supportsVision by remember(initial) { mutableStateOf(AiVisionSetting.fromBooleanOrNull(initial?.supportsVision)) }
    var extraParamsJson by remember(initial) { mutableStateOf(initial?.extraParamsJson.orEmpty()) }
    var fetchedModels by remember(initial) { mutableStateOf<List<String>>(emptyList()) }
    var showPresetPicker by remember(initial) { mutableStateOf(false) }
    var showModelPicker by remember(initial) { mutableStateOf(false) }
    var fetchingModels by remember(initial) { mutableStateOf(false) }
    var testing by remember(initial) { mutableStateOf(false) }
    var saving by remember(initial) { mutableStateOf(false) }
    var formError by remember(initial) { mutableStateOf<String?>(null) }
    var dialogToast by remember(initial) { mutableStateOf<String?>(null) }
    var dialogToastVersion by remember(initial) { mutableIntStateOf(0) }
    var dialogToastDurationMs by remember(initial) { mutableStateOf(3200L) }

    fun showDialogToast(message: String, isError: Boolean = false) {
        dialogToast = message
        dialogToastDurationMs = if (isError) 4800L else 3200L
        dialogToastVersion++
    }

    LaunchedEffect(dialogToastVersion) {
        if (dialogToastVersion == 0) return@LaunchedEffect
        delay(dialogToastDurationMs)
        dialogToast = null
    }

    val activePreset = remember(presetId) { AiProviderPresets.byId(presetId) }
    val protocolLabels = mapOf(
        AiApiProtocol.OpenAiChat to stringResource(R.string.ai_models_protocol_chat),
        AiApiProtocol.OpenAiResponses to stringResource(R.string.ai_models_protocol_responses),
        AiApiProtocol.Anthropic to stringResource(R.string.ai_models_protocol_anthropic),
    )
    val effectiveApiKey = apiKeyInput.trim().ifEmpty { initial?.apiKey.orEmpty() }
    val urlValid = remember(baseUrl) { isValidHttpUrl(baseUrl) }
    val extraParamsValid = remember(extraParamsJson) { AiJsonConfig.validateExtraParams(extraParamsJson).isSuccess }
    val quickModels = remember(activePreset, fetchedModels) {
        (activePreset.suggestedModels + fetchedModels).distinct()
    }
    val canFetch = !fetchingModels && !testing && !saving && urlValid
    val canTest = !testing && !saving && !fetchingModels && urlValid && model.isNotBlank() && extraParamsValid
    val canSave = !saving && !testing && urlValid && model.isNotBlank() && extraParamsValid &&
        (effectiveApiKey.isNotEmpty() || isEditing)

    fun buildDraftProfile(): AiProviderProfile = AiProviderProfile(
        id = draftId,
        presetId = presetId,
        name = name.trim().ifBlank {
            if (presetId == "custom") model.trim() else activePreset.displayName
        },
        protocol = protocol,
        baseUrl = baseUrl.trim(),
        apiKey = effectiveApiKey,
        model = model.trim(),
        extraParamsJson = extraParamsJson.trim(),
        supportsVision = supportsVision.toBooleanOrNull(),
    )

    fun applyPreset(preset: AiProviderPreset) {
        val prevPreset = activePreset
        val prevLabel = if (prevPreset.id == "custom") customPresetLabel else prevPreset.displayName
        val currentName = name.trim()
        if (currentName.isEmpty() || currentName == prevPreset.displayName || currentName == prevLabel) {
            name = if (preset.id == "custom") "" else preset.displayName
        }
        val currentUrl = baseUrl.trim()
        if (preset.id != "custom" || currentUrl == prevPreset.baseUrl) {
            baseUrl = preset.baseUrl
        }
        presetId = preset.id
        protocol = preset.protocol
        if (preset.defaultModel.isNotEmpty()) {
            model = preset.defaultModel
        }
        fetchedModels = emptyList()
        formError = null
    }

    fun fetchAvailableModels() {
        if (!canFetch) return
        fetchingModels = true
        formError = null
        val draft = buildDraftProfile()
        scope.launch {
            val result = llmClient.fetchModels(draft)
            fetchingModels = false
            result.onSuccess { list ->
                fetchedModels = list
                if (list.isEmpty()) {
                    val msg = context.getString(R.string.ai_models_no_models_found)
                    formError = msg
                    showDialogToast(msg, isError = true)
                } else {
                    showModelPicker = true
                }
            }.onFailure { err ->
                val msg = err.message ?: context.getString(R.string.ai_models_no_models_found)
                formError = msg
                showDialogToast(msg, isError = true)
            }
        }
    }

    fun runConnectionTest() {
        if (!canTest) return
        testing = true
        formError = null
        val draft = buildDraftProfile()
        scope.launch {
            val result = llmClient.testConnection(draft)
            testing = false
            result.fold(
                onSuccess = { detail ->
                    showDialogToast(context.getString(R.string.ai_models_test_ok, detail))
                },
                onFailure = { err ->
                    showDialogToast(err.message ?: err.javaClass.simpleName, isError = true)
                },
            )
        }
    }

    fun submitSave() {
        if (saving) return
        if (!urlValid) {
            val msg = context.getString(R.string.ai_models_invalid_url)
            formError = msg
            showDialogToast(msg, isError = true)
            return
        }
        if (model.isBlank() || (effectiveApiKey.isEmpty() && !isEditing)) {
            val msg = context.getString(R.string.ai_models_required_fields)
            formError = msg
            showDialogToast(msg, isError = true)
            return
        }
        if (!extraParamsValid) {
            val msg = context.getString(R.string.ai_models_extra_params_invalid)
            formError = msg
            showDialogToast(msg, isError = true)
            return
        }
        saving = true
        formError = null
        val draft = buildDraftProfile()
        scope.launch {
            val result = onSave(draft)
            saving = false
            if (!result.success) {
                formError = result.message
                if (result.message.isNotBlank()) {
                    showDialogToast(result.message, isError = true)
                }
            }
        }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = { if (!saving) onDismiss() },
        secure = true,
        disableAutofill = true,
        maxWidth = 520.dp,
        toastMessage = dialogToast,
    ) {
        Text(
            text = stringResource(if (isEditing) R.string.ai_models_edit else R.string.ai_models_add),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                FieldLabel(stringResource(R.string.ai_models_preset))
                val activePresetLabel = if (activePreset.id == "custom") customPresetLabel else activePreset.displayName
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceSunken)
                        .border(0.75.dp, colors.divider, YuukaShapes.control)
                        .clickable(role = Role.Button) { showPresetPicker = true }
                        .padding(horizontal = YuukaSpacing.md, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Text(
                        text = activePresetLabel,
                        color = colors.textPrimary,
                        style = YuukaType.body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    ValueChip(text = protocolLabel(activePreset.protocol))
                    Icon(
                        imageVector = YuukaIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                FieldLabel(stringResource(R.string.ai_models_name))
                GlassTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        formError = null
                    },
                    placeholder = stringResource(R.string.ai_models_name_placeholder),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                FieldLabel(stringResource(R.string.ai_models_protocol))
                GlassSegmentedPill(
                    options = AiApiProtocol.entries,
                    selected = protocol,
                    labelOf = protocolLabels::getValue,
                    onSelect = {
                        protocol = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                FieldLabel(stringResource(R.string.ai_models_base_url))
                GlassTextField(
                    value = baseUrl,
                    onValueChange = {
                        baseUrl = it
                        formError = null
                    },
                    placeholder = stringResource(R.string.ai_models_base_url_placeholder),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (baseUrl.isNotBlank() && !urlValid) {
                    Text(
                        text = stringResource(R.string.ai_models_invalid_url),
                        color = colors.danger,
                        style = YuukaType.caption,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                FieldLabel(stringResource(R.string.ai_models_api_key))
                GlassPasswordField(
                    value = apiKeyInput,
                    onValueChange = {
                        apiKeyInput = it
                        formError = null
                    },
                    placeholder = stringResource(
                        if (hasExistingKey) R.string.ai_models_api_key_keep
                        else R.string.ai_models_api_key_placeholder,
                    ),
                    showPassword = showApiKey,
                    onToggleVisible = { showApiKey = !showApiKey },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    FieldLabel(
                        text = stringResource(R.string.ai_models_model),
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        text = stringResource(R.string.ai_models_pick_model),
                        onClick = {
                            if (quickModels.isNotEmpty()) {
                                showModelPicker = true
                            } else {
                                fetchAvailableModels()
                            }
                        },
                        tone = GlassButtonTone.Tonal,
                        enabled = quickModels.isNotEmpty() || canFetch,
                        leadingIcon = YuukaIcons.Search,
                        compact = true,
                    )
                    if (fetchingModels) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.accent,
                        )
                    }
                    GlassButton(
                        text = stringResource(
                            if (fetchingModels) R.string.ai_models_fetching_models
                            else R.string.ai_models_fetch_models,
                        ),
                        onClick = ::fetchAvailableModels,
                        tone = GlassButtonTone.Tonal,
                        enabled = canFetch,
                        leadingIcon = if (fetchingModels) null else YuukaIcons.Refresh,
                        compact = true,
                    )
                }
                GlassTextField(
                    value = model,
                    onValueChange = {
                        model = it
                        formError = null
                    },
                    placeholder = stringResource(R.string.ai_models_model_placeholder),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                FieldLabel(stringResource(R.string.ai_models_vision))
                val visionLabels = mapOf(
                    AiVisionSetting.Auto to stringResource(R.string.ai_models_vision_auto),
                    AiVisionSetting.Enabled to stringResource(R.string.ai_models_vision_on),
                    AiVisionSetting.Disabled to stringResource(R.string.ai_models_vision_off),
                )
                GlassSegmentedPill(
                    options = AiVisionSetting.entries,
                    selected = supportsVision,
                    labelOf = visionLabels::getValue,
                    onSelect = { supportsVision = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                FieldLabel(stringResource(R.string.ai_models_extra_params))
                GlassTextField(
                    value = extraParamsJson,
                    onValueChange = {
                        extraParamsJson = it
                        formError = null
                    },
                    placeholder = "{\"temperature\": 0.2}",
                    singleLine = false,
                    maxLines = 5,
                    textStyle = YuukaType.label.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!extraParamsValid) {
                    Text(
                        text = stringResource(R.string.ai_models_extra_params_invalid),
                        color = colors.danger,
                        style = YuukaType.caption,
                    )
                }
            }

            if (!formError.isNullOrBlank()) {
                Text(
                    text = formError.orEmpty(),
                    color = colors.danger,
                    style = YuukaType.caption,
                )
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        GlassButton(
            text = stringResource(if (testing) R.string.ai_models_testing else R.string.ai_models_test_connection),
            onClick = ::runConnectionTest,
            tone = GlassButtonTone.Tonal,
            enabled = canTest,
            leadingIcon = if (testing) null else YuukaIcons.Refresh,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(YuukaSpacing.sm))

        GlassDialogActions(
            cancelText = stringResource(R.string.common_cancel),
            confirmText = stringResource(if (saving) R.string.password_processing else R.string.common_save),
            onCancel = onDismiss,
            onConfirm = ::submitSave,
            confirmEnabled = canSave,
            cancelEnabled = !saving,
        )
    }

    if (showPresetPicker) {
        AiPresetPickerDialog(
            selectedPresetId = presetId,
            customPresetLabel = customPresetLabel,
            onSelect = { chosen ->
                applyPreset(chosen)
                showPresetPicker = false
            },
            onDismiss = { showPresetPicker = false },
        )
    }

    if (showModelPicker) {
        AiModelPickerDialog(
            models = quickModels,
            selectedModel = model.trim(),
            fetching = fetchingModels,
            canFetch = canFetch,
            toastMessage = dialogToast,
            onRefresh = ::fetchAvailableModels,
            onSelect = { chosen ->
                model = chosen
                formError = null
                showModelPicker = false
            },
            onDismiss = { showModelPicker = false },
        )
    }
}

@Composable
private fun AiPresetPickerDialog(
    selectedPresetId: String,
    customPresetLabel: String,
    onSelect: (AiProviderPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
        maxWidth = 480.dp,
    ) {
        Text(
            text = stringResource(R.string.ai_models_preset),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
        ) {
            items(AiProviderPresets.all, key = { it.id }) { preset ->
                val selected = preset.id == selectedPresetId
                val label = if (preset.id == "custom") customPresetLabel else preset.displayName
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(YuukaShapes.control)
                        .clickable(role = Role.RadioButton) { onSelect(preset) }
                        .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.accent else colors.textPrimary,
                        style = YuukaType.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    ValueChip(text = protocolLabel(preset.protocol))
                    if (selected) {
                        Icon(
                            imageVector = YuukaIcons.Check,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        GlassButton(
            text = stringResource(R.string.common_close),
            onClick = onDismiss,
            tone = GlassButtonTone.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AiModelPickerDialog(
    models: List<String>,
    selectedModel: String,
    fetching: Boolean,
    canFetch: Boolean,
    toastMessage: String?,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(models, query) {
        val needle = query.trim()
        if (needle.isEmpty()) models
        else models.filter { it.contains(needle, ignoreCase = true) }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
        maxWidth = 480.dp,
        toastMessage = toastMessage,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.ai_models_pick_model),
                color = colors.textPrimary,
                style = YuukaType.headline,
                modifier = Modifier.weight(1f),
            )
            if (fetching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.accent,
                )
            }
            GlassButton(
                text = stringResource(
                    if (fetching) R.string.ai_models_fetching_models
                    else R.string.ai_models_fetch_models,
                ),
                onClick = onRefresh,
                tone = GlassButtonTone.Tonal,
                enabled = canFetch,
                leadingIcon = if (fetching) null else YuukaIcons.Refresh,
                compact = true,
            )
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassSearchField(
            query = query,
            onQueryChange = { query = it },
            placeholder = stringResource(R.string.ai_models_model_placeholder),
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        if (filtered.isEmpty()) {
            Text(
                text = stringResource(R.string.ai_models_no_models_found),
                color = colors.textSecondary,
                style = YuukaType.body,
                modifier = Modifier.padding(vertical = YuukaSpacing.lg),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
            ) {
                items(filtered, key = { it }) { id ->
                    val selected = id == selectedModel
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(YuukaShapes.control)
                            .clickable { onSelect(id) }
                            .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Text(
                            text = id,
                            color = if (selected) colors.accent else colors.textPrimary,
                            style = YuukaType.label.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = YuukaIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        GlassButton(
            text = stringResource(R.string.common_close),
            onClick = onDismiss,
            tone = GlassButtonTone.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun AiMasterPasswordDialog(
    mode: AiMasterDialogMode,
    onSubmit: suspend (String) -> SyncResult,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val isCreate = mode == AiMasterDialogMode.Create

    var master by remember(mode) { mutableStateOf("") }
    var repeat by remember(mode) { mutableStateOf("") }
    var showMaster by remember(mode) { mutableStateOf(false) }
    var showRepeat by remember(mode) { mutableStateOf(false) }
    var savedConfirmed by remember(mode) { mutableStateOf(false) }
    var busy by remember(mode) { mutableStateOf(false) }
    var error by remember(mode) { mutableStateOf("") }

    val confirmEnabled = !busy && if (isCreate) {
        master.length >= 12 && repeat.isNotEmpty() && savedConfirmed
    } else {
        master.isNotBlank()
    }

    fun submit() {
        if (busy) return
        if (isCreate && (master.length < 12 || master.isBlank())) {
            error = context.getString(R.string.pw_error_master_too_short)
            return
        }
        if (isCreate && master != repeat) {
            error = context.getString(R.string.password_master_mismatch)
            return
        }
        busy = true
        error = ""
        scope.launch {
            val result = onSubmit(master)
            busy = false
            if (!result.success) {
                error = result.message
            }
        }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = { if (!busy) onDismiss() },
        secure = true,
        disableAutofill = true,
    ) {
        Text(
            text = stringResource(
                if (isCreate) R.string.ai_models_create_master
                else R.string.ai_models_unlock_master,
            ),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            if (isCreate) {
                Text(
                    text = stringResource(R.string.password_master_warning),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.dangerSoft, YuukaShapes.control)
                        .padding(14.dp),
                    color = colors.danger,
                    style = YuukaType.bodyMedium,
                )
            }

            GlassPasswordField(
                value = master,
                onValueChange = {
                    master = it
                    error = ""
                    if (isCreate) savedConfirmed = false
                },
                placeholder = stringResource(
                    if (isCreate) R.string.password_master_create_placeholder
                    else R.string.password_master_existing_placeholder,
                ),
                showPassword = showMaster,
                onToggleVisible = { showMaster = !showMaster },
                modifier = Modifier.fillMaxWidth(),
            )

            if (isCreate) {
                GlassPasswordField(
                    value = repeat,
                    onValueChange = {
                        repeat = it
                        error = ""
                    },
                    placeholder = stringResource(R.string.password_master_repeat_placeholder),
                    showPassword = showRepeat,
                    onToggleVisible = { showRepeat = !showRepeat },
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassCheckboxRow(
                    checked = savedConfirmed,
                    label = stringResource(R.string.password_master_saved_confirm),
                    onCheckedChange = { savedConfirmed = it },
                    enabled = !busy,
                )
            }

            if (error.isNotBlank()) {
                Text(
                    text = error,
                    color = colors.danger,
                    style = YuukaType.bodyMedium,
                )
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        GlassDialogActions(
            cancelText = stringResource(R.string.common_cancel),
            confirmText = stringResource(
                when {
                    busy -> R.string.password_processing
                    isCreate -> R.string.password_enable_and_sync
                    else -> R.string.password_unlock
                },
            ),
            onCancel = onDismiss,
            onConfirm = ::submit,
            confirmEnabled = confirmEnabled,
            cancelEnabled = !busy,
        )
    }
}

@Composable
private fun FieldLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = LocalYuukaColors.current.textSecondary,
        style = YuukaType.label,
        modifier = modifier,
    )
}

@Composable
private fun protocolLabel(protocol: AiApiProtocol): String = when (protocol) {
    AiApiProtocol.OpenAiChat -> stringResource(R.string.ai_models_protocol_chat)
    AiApiProtocol.OpenAiResponses -> stringResource(R.string.ai_models_protocol_responses)
    AiApiProtocol.Anthropic -> stringResource(R.string.ai_models_protocol_anthropic)
}

private fun isValidHttpUrl(raw: String): Boolean {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
        return false
    }
    return trimmed.toHttpUrlOrNull() != null
}
