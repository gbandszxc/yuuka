package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.autofill.AutofillPrivacyMode
import com.github.gbandszxc.yuuka.ai.autofill.AutofillProposal
import com.github.gbandszxc.yuuka.ai.autofill.SmartAutofillController
import com.github.gbandszxc.yuuka.ai.autofill.TabAutofillState
import com.github.gbandszxc.yuuka.data.crypto.AutofillProfile
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.data.repository.ProfileVaultState
import com.github.gbandszxc.yuuka.ui.components.EmptyListCard
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

@Composable
fun AutofillSheet(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    isRouteInteractive: Boolean,
    isCompactWidth: Boolean,
    state: TabAutofillState?,
    aiState: AiConfigState,
    profileState: ProfileVaultState,
    onSelectProfile: (String) -> Unit,
    onSetPrivacyMode: (AutofillPrivacyMode) -> Unit,
    onScan: () -> Unit,
    onToggleProposal: (String) -> Unit,
    onUpdateProposalValue: (String, String) -> Unit,
    onApplySelected: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenAiModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible && isRouteInteractive, onBack = onDismiss)
    GlassAnchoredSheet(
        visible = visible,
        onDismiss = { if (isRouteInteractive) onDismiss() },
        origin = TransformOrigin(0.5f, 0.96f),
        alignment = Alignment.BottomCenter,
        modifier = Modifier
            .browserToolSheetBounds(isCompactWidth)
            .heightIn(max = if (isCompactWidth) 620.dp else 660.dp),
        progress = progress,
    ) {
        AutofillSheetContent(
            compact = isCompactWidth,
            state = state,
            aiState = aiState,
            profileState = profileState,
            onSelectProfile = onSelectProfile,
            onSetPrivacyMode = onSetPrivacyMode,
            onScan = onScan,
            onToggleProposal = onToggleProposal,
            onUpdateProposalValue = onUpdateProposalValue,
            onApplySelected = onApplySelected,
            onOpenProfiles = onOpenProfiles,
            onOpenAiModels = onOpenAiModels,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun AutofillSheetContent(
    compact: Boolean,
    state: TabAutofillState?,
    aiState: AiConfigState,
    profileState: ProfileVaultState,
    onSelectProfile: (String) -> Unit,
    onSetPrivacyMode: (AutofillPrivacyMode) -> Unit,
    onScan: () -> Unit,
    onToggleProposal: (String) -> Unit,
    onUpdateProposalValue: (String, String) -> Unit,
    onApplySelected: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenAiModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val hasModel = aiState.profileFor(AiModelRole.Fast) != null || aiState.profileFor(AiModelRole.Default) != null
    val profiles = profileState.profiles
    val selectedProfileId = state?.selectedProfileId?.takeIf { id -> profiles.any { it.id == id } }
        ?: profileState.defaultProfile?.id
    val privacyMode = state?.privacyMode ?: AutofillPrivacyMode.DesensitizedOnly
    val proposals = state?.proposals.orEmpty()
    val isScanning = state?.isScanning == true
    val isApplying = state?.isApplying == true
    val selectedCount = remember(proposals) {
        proposals.count { it.selected && it.proposedValue.isNotBlank() }
    }
    val desensitizedLabel = stringResource(R.string.ai_autofill_privacy_desensitized)
    val draftingLabel = stringResource(R.string.ai_autofill_privacy_drafting)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (compact) 12.dp else YuukaSpacing.lg,
                vertical = if (compact) 12.dp else YuukaSpacing.lg,
            ),
        verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else YuukaSpacing.md),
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
                    imageVector = YuukaIcons.Ai,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = stringResource(R.string.ai_autofill_title),
                color = colors.textPrimary,
                style = YuukaType.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            GlassCircleButton(
                icon = YuukaIcons.Close,
                contentDescription = stringResource(R.string.common_close),
                onClick = onDismiss,
                size = 40.dp,
            )
        }

        HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

        when {
            !hasModel -> {
                EmptyListCard(
                    icon = YuukaIcons.Ai,
                    title = stringResource(R.string.ai_autofill_no_model),
                ) {
                    GlassButton(
                        text = stringResource(R.string.ai_autofill_configure_model),
                        onClick = onOpenAiModels,
                        leadingIcon = YuukaIcons.Settings,
                    )
                }
            }
            profiles.isEmpty() -> {
                EmptyListCard(
                    icon = YuukaIcons.Profile,
                    title = stringResource(R.string.ai_autofill_no_profile),
                ) {
                    GlassButton(
                        text = stringResource(R.string.ai_autofill_add_profile),
                        onClick = onOpenProfiles,
                        leadingIcon = YuukaIcons.Plus,
                    )
                }
            }
            else -> {
                PersonaSelectorRow(
                    profiles = profiles,
                    selectedProfileId = selectedProfileId,
                    onSelectProfile = onSelectProfile,
                    onOpenProfiles = onOpenProfiles,
                )

                GlassSegmentedPill(
                    options = AutofillPrivacyMode.entries,
                    selected = privacyMode,
                    labelOf = { mode ->
                        when (mode) {
                            AutofillPrivacyMode.DesensitizedOnly -> desensitizedLabel
                            AutofillPrivacyMode.AllowTextDrafting -> draftingLabel
                        }
                    },
                    onSelect = onSetPrivacyMode,
                    modifier = Modifier.fillMaxWidth(),
                )

                val statusError = state?.error?.let { resolveAutofillError(it) }
                val appliedCount = state?.appliedCount
                val usageTokens = state?.usage?.let { it.inputTokens + it.outputTokens }?.takeIf { it > 0 }

                if (statusError != null || appliedCount != null || usageTokens != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        if (statusError != null) {
                            ValueChip(
                                text = statusError,
                                tint = colors.dangerSoft,
                                textColor = colors.danger,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        } else if (appliedCount != null) {
                            ValueChip(
                                text = stringResource(R.string.ai_autofill_applied_count, appliedCount),
                                tint = colors.success.copy(alpha = 0.14f),
                                textColor = colors.success,
                            )
                        }
                        Box(modifier = Modifier.weight(1f))
                        if (usageTokens != null) {
                            ValueChip(text = stringResource(R.string.ai_autofill_usage_tokens, usageTokens))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = if (compact) 340.dp else 380.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isScanning -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accent,
                                )
                                Text(
                                    text = stringResource(R.string.ai_autofill_scanning),
                                    color = colors.textSecondary,
                                    style = YuukaType.bodyMedium,
                                )
                            }
                        }
                        proposals.isEmpty() -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                            ) {
                                Icon(
                                    imageVector = YuukaIcons.Scan,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(30.dp),
                                )
                                Text(
                                    text = stringResource(R.string.ai_autofill_empty_proposals),
                                    color = colors.textSecondary,
                                    style = YuukaType.bodyMedium,
                                )
                            }
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                itemsIndexed(proposals, key = { _, item -> item.fieldId }) { index, proposal ->
                                    AutofillProposalRow(
                                        index = index,
                                        count = proposals.size,
                                        proposal = proposal,
                                        onToggle = { onToggleProposal(proposal.fieldId) },
                                        onValueChange = { onUpdateProposalValue(proposal.fieldId, it) },
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton(
                        text = stringResource(
                            if (proposals.isEmpty()) R.string.ai_autofill_scan
                            else R.string.ai_autofill_rematch,
                        ),
                        onClick = onScan,
                        tone = if (proposals.isEmpty()) GlassButtonTone.Primary else GlassButtonTone.Tonal,
                        enabled = !isScanning && !isApplying,
                        leadingIcon = if (proposals.isEmpty()) YuukaIcons.Scan else YuukaIcons.Refresh,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    )
                    GlassButton(
                        text = if (isApplying) {
                            stringResource(R.string.ai_autofill_applying)
                        } else {
                            stringResource(R.string.ai_autofill_fill_selected, selectedCount)
                        },
                        onClick = onApplySelected,
                        tone = GlassButtonTone.Primary,
                        enabled = !isScanning && !isApplying && selectedCount > 0,
                        leadingIcon = if (isApplying) null else YuukaIcons.Check,
                        modifier = Modifier.weight(1.25f).heightIn(min = 48.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonaSelectorRow(
    profiles: List<AutofillProfile>,
    selectedProfileId: String?,
    onSelectProfile: (String) -> Unit,
    onOpenProfiles: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            profiles.forEach { profile ->
                val selected = profile.id == selectedProfileId
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(YuukaShapes.pill)
                        .background(if (selected) colors.accentSoft else colors.surfaceElevated)
                        .border(
                            0.75.dp,
                            if (selected) colors.accent else colors.divider,
                            YuukaShapes.pill,
                        )
                        .clickable(role = Role.RadioButton) { onSelectProfile(profile.id) }
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = profile.label,
                        color = if (selected) colors.accent else colors.textPrimary,
                        style = YuukaType.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        GlassIconActionButton(
            icon = YuukaIcons.Edit,
            contentDescription = stringResource(R.string.ai_autofill_profiles_title),
            onClick = onOpenProfiles,
            tint = colors.textSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutofillProposalRow(
    index: Int,
    count: Int,
    proposal: AutofillProposal,
    onToggle: () -> Unit,
    onValueChange: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val isMultiline = proposal.fieldType == "textarea"
    GroupedListRow(
        index = index,
        count = count,
        contentPadding = PaddingValues(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            Checkbox(
                checked = proposal.selected,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = colors.accent,
                    checkmarkColor = colors.onAccent,
                ),
            )
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                Text(
                    text = proposal.fieldLabel,
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                ValueChip(
                    text = proposal.fieldType,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                if (proposal.sensitive) {
                    Icon(
                        imageVector = YuukaIcons.Lock,
                        contentDescription = stringResource(R.string.ai_autofill_sensitive),
                        tint = colors.warning,
                        modifier = Modifier
                            .size(14.dp)
                            .align(Alignment.CenterVertically),
                    )
                }
            }
        }
        GlassTextField(
            value = proposal.proposedValue,
            onValueChange = onValueChange,
            placeholder = proposal.fieldLabel,
            singleLine = !isMultiline,
            maxLines = if (isMultiline) 3 else 1,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = YuukaSpacing.md, top = YuukaSpacing.xs),
        )
    }
}

@Composable
private fun resolveAutofillError(code: String): String = when (code) {
    SmartAutofillController.ERROR_NO_MODEL -> stringResource(R.string.ai_autofill_no_model)
    SmartAutofillController.ERROR_NO_PROFILE -> stringResource(R.string.ai_autofill_no_profile)
    SmartAutofillController.ERROR_SCAN_UNAVAILABLE -> stringResource(R.string.ai_autofill_err_scan_unavailable)
    SmartAutofillController.ERROR_NO_FIELDS -> stringResource(R.string.ai_autofill_err_no_fields)
    SmartAutofillController.ERROR_NO_MATCHES -> stringResource(R.string.ai_autofill_err_no_matches)
    SmartAutofillController.ERROR_APPLY_FAILED -> stringResource(R.string.ai_autofill_err_apply_failed)
    else -> code
}
