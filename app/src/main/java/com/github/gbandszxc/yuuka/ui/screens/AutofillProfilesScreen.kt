package com.github.gbandszxc.yuuka.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfile
import com.github.gbandszxc.yuuka.data.repository.ProfileCloudPrepareResult
import com.github.gbandszxc.yuuka.data.repository.ProfileVaultState
import com.github.gbandszxc.yuuka.data.repository.ProfileVaultStore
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
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import java.util.UUID
import kotlinx.coroutines.launch

private enum class ProfileMasterDialogMode { Create, Unlock }

private class CustomFieldDraft(
    val id: Int,
    key: String,
    value: String,
) {
    var key by mutableStateOf(key)
    var value by mutableStateOf(value)
}

@Composable
fun AutofillProfilesScreen(
    profileVault: ProfileVaultStore,
    profileSyncEnabled: Boolean,
    onOpenSyncSettings: () -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by profileVault.states.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()

    var showEditor by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<AutofillProfile?>(null) }
    var pendingDelete by remember { mutableStateOf<AutofillProfile?>(null) }
    var masterDialogMode by remember { mutableStateOf<ProfileMasterDialogMode?>(null) }
    var syncBusy by remember { mutableStateOf(false) }

    fun openAddEditor() {
        editingProfile = null
        showEditor = true
    }

    fun openEditEditor(profile: AutofillProfile) {
        editingProfile = profile
        showEditor = true
    }

    fun triggerCloudSync() {
        if (syncBusy) return
        if (state.syncLocked && !profileSyncEnabled) {
            masterDialogMode = ProfileMasterDialogMode.Unlock
            return
        }
        if (!profileSyncEnabled) {
            onShowToast(context.getString(R.string.ai_autofill_sync_need_webdav))
            onOpenSyncSettings()
            return
        }
        val account = state.account
        syncBusy = true
        scope.launch {
            val result = profileVault.prepareCloudSync(account)
            syncBusy = false
            when (result) {
                ProfileCloudPrepareResult.AutoSynced ->
                    onShowToast(context.getString(R.string.ai_autofill_sync_synced_toast))
                ProfileCloudPrepareResult.NeedsCreate ->
                    masterDialogMode = ProfileMasterDialogMode.Create
                ProfileCloudPrepareResult.NeedsUnlock ->
                    masterDialogMode = ProfileMasterDialogMode.Unlock
                is ProfileCloudPrepareResult.Error ->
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
            title = stringResource(R.string.ai_autofill_profiles_title),
            onBack = onBack,
            actions = {
                GlassCircleButton(
                    icon = YuukaIcons.Plus,
                    contentDescription = stringResource(R.string.ai_autofill_profile_add),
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
            item(key = "sync") {
                ProfileVaultSyncCard(
                    state = state,
                    syncEnabled = profileSyncEnabled,
                    busy = syncBusy,
                    onSyncClick = ::triggerCloudSync,
                )
            }

            if (state.profiles.isEmpty()) {
                item(key = "empty") {
                    EmptyListCard(
                        icon = YuukaIcons.Profile,
                        title = stringResource(R.string.ai_autofill_profiles_empty),
                    ) {
                        GlassButton(
                            text = stringResource(R.string.ai_autofill_profile_add),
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
                            AutofillProfileRow(
                                profile = profile,
                                isDefault = profile.id == state.defaultProfile?.id,
                                onSelect = {
                                    if (profile.id == state.defaultProfile?.id) return@AutofillProfileRow
                                    val account = state.account
                                    scope.launch {
                                        val result = profileVault.selectDefault(account, profile.id)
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
            }
        }
    }

    if (showEditor) {
        ProfileEditorDialog(
            initial = editingProfile,
            onSave = { profile ->
                val account = state.account
                val selectDefault = editingProfile == null && state.profiles.isEmpty()
                val result = profileVault.saveProfile(account, profile, selectDefault = selectDefault)
                if (result.success) {
                    showEditor = false
                    editingProfile = null
                    onShowToast(context.getString(R.string.ai_autofill_profile_saved))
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
        ProfileMasterPasswordDialog(
            mode = mode,
            onSubmit = { master ->
                val result = profileVault.unlockOrCreateCloudSync(
                    id = state.account,
                    master = master,
                    create = mode == ProfileMasterDialogMode.Create,
                )
                if (result.success) {
                    masterDialogMode = null
                    val toastRes = if (mode == ProfileMasterDialogMode.Create) {
                        R.string.ai_autofill_sync_enabled_toast
                    } else {
                        R.string.ai_autofill_sync_unlocked_toast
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
            title = stringResource(R.string.ai_autofill_profile_delete_title),
            name = profile.label,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                val targetId = profile.id
                val account = state.account
                pendingDelete = null
                scope.launch {
                    val result = profileVault.deleteProfile(account, targetId)
                    onShowToast(
                        if (result.success) context.getString(R.string.ai_autofill_profile_deleted)
                        else result.message,
                    )
                }
            },
        )
    }
}

@Composable
private fun ProfileVaultSyncCard(
    state: ProfileVaultState,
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
            statusText = stringResource(R.string.ai_autofill_sync_locked)
            statusTint = colors.dangerSoft
            statusTextColor = colors.danger
            actionText = stringResource(R.string.ai_autofill_sync_unlock)
            actionTone = GlassButtonTone.Primary
        }
        syncEnabled && state.syncPending -> {
            statusText = stringResource(R.string.ai_autofill_sync_pending)
            statusTint = colors.accentSoft
            statusTextColor = colors.warning
            actionText = stringResource(R.string.ai_autofill_sync_now)
            actionTone = GlassButtonTone.Primary
        }
        syncEnabled && state.syncExists -> {
            statusText = stringResource(R.string.ai_autofill_sync_synced)
            statusTint = colors.success.copy(alpha = 0.14f)
            statusTextColor = colors.success
            actionText = stringResource(R.string.ai_autofill_sync_now)
            actionTone = GlassButtonTone.Tonal
        }
        else -> {
            statusText = stringResource(R.string.ai_autofill_sync_local_only)
            statusTint = colors.surfaceElevated
            statusTextColor = colors.textSecondary
            actionText = stringResource(R.string.ai_autofill_sync_enable)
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
                title = stringResource(R.string.ai_autofill_sync_title),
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
private fun AutofillProfileRow(
    profile: AutofillProfile,
    isDefault: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val filledCount = remember(profile) { countFilledFields(profile) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .padding(
                start = YuukaSpacing.lg,
                end = YuukaSpacing.xs,
                top = YuukaSpacing.md,
                bottom = YuukaSpacing.md,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(YuukaShapes.chip)
                .background(if (isDefault) colors.accentSoft else colors.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isDefault) YuukaIcons.Check else YuukaIcons.Profile,
                contentDescription = if (isDefault) stringResource(R.string.ai_autofill_profile_default) else null,
                tint = if (isDefault) colors.accent else colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }

        Spacer(Modifier.width(YuukaSpacing.md))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            Text(
                text = profile.label,
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                if (isDefault) {
                    ValueChip(
                        text = stringResource(R.string.ai_autofill_profile_default),
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                    )
                }
                ValueChip(text = stringResource(R.string.ai_autofill_fields_count, filledCount))
            }
        }

        GlassIconActionButton(
            icon = YuukaIcons.Edit,
            contentDescription = stringResource(R.string.ai_autofill_profile_edit),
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
private fun ProfileEditorDialog(
    initial: AutofillProfile?,
    onSave: suspend (AutofillProfile) -> SyncResult,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val draftId = remember(initial) { initial?.id ?: UUID.randomUUID().toString() }
    val isEditing = initial != null

    var label by remember(initial) { mutableStateOf(initial?.label.orEmpty()) }
    var fullName by remember(initial) { mutableStateOf(initial?.fullName.orEmpty()) }
    var email by remember(initial) { mutableStateOf(initial?.email.orEmpty()) }
    var phone by remember(initial) { mutableStateOf(initial?.phone.orEmpty()) }
    var organization by remember(initial) { mutableStateOf(initial?.organization.orEmpty()) }
    var jobTitle by remember(initial) { mutableStateOf(initial?.jobTitle.orEmpty()) }
    var addressLine1 by remember(initial) { mutableStateOf(initial?.addressLine1.orEmpty()) }
    var addressLine2 by remember(initial) { mutableStateOf(initial?.addressLine2.orEmpty()) }
    var city by remember(initial) { mutableStateOf(initial?.city.orEmpty()) }
    var stateProvince by remember(initial) { mutableStateOf(initial?.stateProvince.orEmpty()) }
    var postalCode by remember(initial) { mutableStateOf(initial?.postalCode.orEmpty()) }
    var country by remember(initial) { mutableStateOf(initial?.country.orEmpty()) }
    var website by remember(initial) { mutableStateOf(initial?.website.orEmpty()) }
    var notes by remember(initial) { mutableStateOf(initial?.notes.orEmpty()) }
    var nextCustomId by remember(initial) { mutableIntStateOf(initial?.customFields?.size ?: 0) }
    val customFields = remember(initial) {
        mutableStateListOf<CustomFieldDraft>().apply {
            initial?.customFields?.entries?.forEachIndexed { idx, (k, v) ->
                add(CustomFieldDraft(idx, k, v))
            }
        }
    }
    var saving by remember(initial) { mutableStateOf(false) }
    var formError by remember(initial) { mutableStateOf<String?>(null) }

    fun submitSave() {
        if (saving) return
        val cleanLabel = label.trim()
        if (cleanLabel.isEmpty()) {
            formError = context.getString(R.string.ai_autofill_label_required)
            return
        }
        val customMap = LinkedHashMap<String, String>()
        for (draft in customFields) {
            val k = draft.key.trim()
            if (k.isNotEmpty()) {
                customMap[k] = draft.value.trim()
            }
        }
        val profile = AutofillProfile(
            id = draftId,
            label = cleanLabel,
            fullName = fullName.trim(),
            email = email.trim(),
            phone = phone.trim(),
            organization = organization.trim(),
            jobTitle = jobTitle.trim(),
            addressLine1 = addressLine1.trim(),
            addressLine2 = addressLine2.trim(),
            city = city.trim(),
            stateProvince = stateProvince.trim(),
            postalCode = postalCode.trim(),
            country = country.trim(),
            website = website.trim(),
            notes = notes.trim(),
            customFields = customMap,
        )
        saving = true
        formError = null
        scope.launch {
            val result = onSave(profile)
            saving = false
            if (!result.success) {
                formError = result.message
            }
        }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = { if (!saving) onDismiss() },
        secure = true,
        disableAutofill = true,
        maxWidth = 520.dp,
    ) {
        Text(
            text = stringResource(
                if (isEditing) R.string.ai_autofill_profile_edit
                else R.string.ai_autofill_profile_add,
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
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_label),
                value = label,
                placeholder = stringResource(R.string.ai_autofill_field_label_placeholder),
                onValueChange = {
                    label = it
                    formError = null
                },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_full_name),
                value = fullName,
                onValueChange = { fullName = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_email),
                value = email,
                onValueChange = { email = it },
                keyboardType = KeyboardType.Email,
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_phone),
                value = phone,
                onValueChange = { phone = it },
                keyboardType = KeyboardType.Phone,
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_org),
                value = organization,
                onValueChange = { organization = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_job_title),
                value = jobTitle,
                onValueChange = { jobTitle = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_addr_1),
                value = addressLine1,
                onValueChange = { addressLine1 = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_addr_2),
                value = addressLine2,
                onValueChange = { addressLine2 = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_city),
                value = city,
                onValueChange = { city = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_state),
                value = stateProvince,
                onValueChange = { stateProvince = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_postal),
                value = postalCode,
                onValueChange = { postalCode = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_country),
                value = country,
                onValueChange = { country = it },
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_website),
                value = website,
                onValueChange = { website = it },
                keyboardType = KeyboardType.Uri,
            )
            LabeledProfileField(
                label = stringResource(R.string.ai_autofill_field_notes),
                value = notes,
                onValueChange = { notes = it },
                singleLine = false,
                maxLines = 4,
            )

            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.ai_autofill_custom_fields),
                    color = colors.textSecondary,
                    style = YuukaType.label,
                )
                GlassButton(
                    text = stringResource(R.string.ai_autofill_custom_add),
                    onClick = {
                        customFields.add(CustomFieldDraft(nextCustomId++, "", ""))
                    },
                    tone = GlassButtonTone.Tonal,
                    leadingIcon = YuukaIcons.Plus,
                    compact = true,
                )
            }

            customFields.forEachIndexed { index, draft ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    GlassTextField(
                        value = draft.key,
                        onValueChange = { draft.key = it },
                        placeholder = stringResource(R.string.ai_autofill_custom_key),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.weight(0.9f),
                    )
                    GlassTextField(
                        value = draft.value,
                        onValueChange = { draft.value = it },
                        placeholder = stringResource(R.string.ai_autofill_custom_value),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.weight(1.1f),
                    )
                    GlassIconActionButton(
                        icon = YuukaIcons.Close,
                        contentDescription = stringResource(R.string.common_remove),
                        onClick = { customFields.removeAt(index) },
                        tint = colors.danger,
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

        GlassDialogActions(
            cancelText = stringResource(R.string.common_cancel),
            confirmText = stringResource(if (saving) R.string.password_processing else R.string.common_save),
            onCancel = onDismiss,
            onConfirm = ::submitSave,
            confirmEnabled = !saving && label.isNotBlank(),
            cancelEnabled = !saving,
        )
    }
}

@Composable
private fun LabeledProfileField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
) {
    Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
        Text(
            text = label,
            color = LocalYuukaColors.current.textSecondary,
            style = YuukaType.label,
        )
        GlassTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder.ifBlank { label },
            singleLine = singleLine,
            maxLines = maxLines,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = if (singleLine) ImeAction.Next else ImeAction.Default,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ProfileMasterPasswordDialog(
    mode: ProfileMasterDialogMode,
    onSubmit: suspend (String) -> SyncResult,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val isCreate = mode == ProfileMasterDialogMode.Create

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
                if (isCreate) R.string.ai_autofill_create_master
                else R.string.ai_autofill_unlock_master,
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

private fun countFilledFields(profile: AutofillProfile): Int = listOf(
    profile.fullName,
    profile.email,
    profile.phone,
    profile.organization,
    profile.jobTitle,
    profile.addressLine1,
    profile.addressLine2,
    profile.city,
    profile.stateProvince,
    profile.postalCode,
    profile.country,
    profile.website,
    profile.notes,
).count { it.isNotBlank() } + profile.customFields.count { it.key.isNotBlank() && it.value.isNotBlank() }
