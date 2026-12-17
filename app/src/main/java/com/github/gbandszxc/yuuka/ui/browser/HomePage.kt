package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCapsule
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import kotlin.math.absoluteValue

private val QuickDialPalette = listOf(
    Color(0xFF2563EB),
    Color(0xFF0EA5E9),
    Color(0xFF10B981),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899),
    Color(0xFFF59E0B),
    Color(0xFF06B6D4),
    Color(0xFF6366F1),
)

@Composable
fun HomePage(
    state: BrowserWorkspaceState,
    onOpenOmnibox: () -> Unit,
    actions: BrowserWorkspaceActions,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val haptic = LocalHapticFeedback.current
    val isIncognito = state.activeTab?.isIncognito == true
    var showAddDialog by remember { mutableStateOf(false) }
    var editingDial by remember { mutableStateOf<QuickDialEntity?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop()
            .then(
                if (isIncognito) {
                    Modifier.background(colors.incognitoTint.copy(alpha = 0.28f))
                } else {
                    Modifier
                },
            ),
    ) {
        val columns = if (state.isCompactWidth) 4 else 6
        val bottomClearance = if (state.isCompactWidth) 116.dp else 36.dp
        val topClearance = if (state.isCompactWidth) 36.dp else 118.dp

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = if (state.isCompactWidth) YuukaSpacing.lg else YuukaSpacing.xxxl,
                end = if (state.isCompactWidth) YuukaSpacing.lg else YuukaSpacing.xxxl,
                top = topClearance,
                bottom = bottomClearance,
            ),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
        ) {
            item(key = "home_header", span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    YuukaLogo(modifier = Modifier.size(72.dp))
                    Spacer(Modifier.height(YuukaSpacing.md))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Text(
                            text = "Yuuka",
                            color = colors.textPrimary,
                            style = YuukaType.display,
                        )
                        if (isIncognito) {
                            ValueChip(
                                text = "无痕",
                                tint = colors.incognitoTint,
                                textColor = colors.textPrimary,
                            )
                        }
                    }
                    Spacer(Modifier.height(YuukaSpacing.xl))
                    GlassCapsule(
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .height(54.dp),
                        tint = if (isIncognito) colors.incognitoTint else colors.glassStrong,
                        shadowElevation = 14.dp,
                        opticalSheen = true,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(role = Role.Button, onClick = onOpenOmnibox)
                                .padding(horizontal = YuukaSpacing.lg),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Search,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(YuukaSpacing.md))
                            Text(
                                text = "搜索或输入网址",
                                color = colors.textMuted,
                                style = YuukaType.body,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            ValueChip(text = state.settings.searchEngine.displayName)
                        }
                    }
                    Spacer(Modifier.height(YuukaSpacing.xl))
                }
            }

            items(state.quickDials, key = { it.id }) { dial ->
                QuickDialTile(
                    dial = dial,
                    onClick = { actions.onNavigateInput(dial.url) },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        editingDial = dial
                    },
                )
            }

            item(key = "add_quick_dial") {
                AddQuickDialTile(onClick = { showAddDialog = true })
            }
        }
    }

    QuickDialEditorDialog(
        visible = showAddDialog,
        initialTitle = "",
        initialUrl = "",
        confirmLabel = "添加",
        onDismiss = { showAddDialog = false },
        onConfirm = { title, url ->
            actions.onAddQuickDial(title, url)
            showAddDialog = false
        },
        onDelete = null,
    )

    val currentEdit = editingDial
    QuickDialEditorDialog(
        visible = currentEdit != null,
        initialTitle = currentEdit?.title.orEmpty(),
        initialUrl = currentEdit?.url.orEmpty(),
        confirmLabel = "保存",
        onDismiss = { editingDial = null },
        onConfirm = { title, url ->
            if (currentEdit != null) {
                actions.onUpdateQuickDial(currentEdit.id, title, url)
            }
            editingDial = null
        },
        onDelete = if (currentEdit != null) {
            {
                actions.onDeleteQuickDial(currentEdit.id)
                editingDial = null
            }
        } else {
            null
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickDialTile(
    dial: QuickDialEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val host = remember(dial.url) { extractDisplayHost(dial.url) }
    val monogram = remember(dial.title, host) {
        val source = dial.title.trim().ifEmpty { host }
        source.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    }
    val badgeColor = remember(dial.url, dial.title) {
        val seed = (host.ifEmpty { dial.title }).hashCode().absoluteValue
        QuickDialPalette[seed % QuickDialPalette.size]
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.card)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = YuukaSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .yuukaLiquidGlass(
                    shape = YuukaShapes.thumb,
                    tint = colors.glassTint,
                    shadowElevation = 8.dp,
                    opticalSheen = true,
                )
                .clip(YuukaShapes.thumb),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(YuukaShapes.chip)
                    .background(badgeColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = monogram,
                    color = badgeColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = dial.title.ifBlank { host },
            color = colors.textPrimary,
            style = YuukaType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AddQuickDialTile(
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = YuukaSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(YuukaShapes.thumb)
                .background(colors.surfaceElevated.copy(alpha = 0.65f))
                .border(1.dp, colors.outline, YuukaShapes.thumb),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YuukaIcons.Plus,
                contentDescription = "添加快捷方式",
                tint = colors.textSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "添加",
            color = colors.textSecondary,
            style = YuukaType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun QuickDialEditorDialog(
    visible: Boolean,
    initialTitle: String,
    initialUrl: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = LocalYuukaColors.current
    var title by remember(visible, initialTitle) { mutableStateOf(initialTitle) }
    var url by remember(visible, initialUrl) { mutableStateOf(initialUrl) }
    val submit = {
        val cleanUrl = url.trim()
        if (cleanUrl.isNotEmpty()) {
            val cleanTitle = title.trim().ifEmpty { extractDisplayHost(cleanUrl) }
            onConfirm(cleanTitle, cleanUrl)
        }
    }

    GlassDialog(
        visible = visible,
        onDismissRequest = onDismiss,
    ) {
        Text(
            text = if (onDelete == null) "添加快捷方式" else "编辑快捷方式",
            color = colors.textPrimary,
            style = YuukaType.title,
        )
        Spacer(Modifier.height(YuukaSpacing.lg))
        GlassTextField(
            value = title,
            onValueChange = { title = it },
            placeholder = "名称",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(YuukaSpacing.md))
        GlassTextField(
            value = url,
            onValueChange = { url = it },
            placeholder = "https://",
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            if (onDelete != null) {
                GlassButton(
                    text = "删除",
                    onClick = onDelete,
                    tone = GlassButtonTone.Danger,
                )
            }
            Spacer(Modifier.weight(1f))
            GlassButton(
                text = "取消",
                onClick = onDismiss,
                tone = GlassButtonTone.Tonal,
            )
            GlassButton(
                text = confirmLabel,
                onClick = submit,
                enabled = url.isNotBlank(),
                tone = GlassButtonTone.Primary,
            )
        }
    }
}
