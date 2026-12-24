package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AgentImageAttachment
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiModelCapabilities
import com.github.gbandszxc.yuuka.ai.AiProviderPresets
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.resolvedSupportsVision
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.components.GlassSearchField
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal val AiSessionTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

internal val AiMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.sp,
)

internal val AiMonoSmallStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    lineHeight = 15.sp,
)

private val UserBubbleShape = RoundedCornerShape(
    topStart = 16.dp,
    topEnd = 16.dp,
    bottomStart = 16.dp,
    bottomEnd = 5.dp,
)

private val AssistantCardShape = RoundedCornerShape(16.dp)
private val ToolCardShape = RoundedCornerShape(12.dp)
private val ComposerShape = RoundedCornerShape(22.dp)

internal data class AiSessionHistoryItem(
    val sessionId: String,
    val title: String,
    val turnCount: Int,
    val updatedAt: Long,
)

@Composable
internal fun AiCapsuleActionIcon(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    showBadgeDot: Boolean = false,
) {
    val colors = LocalYuukaColors.current
    val clickMod = if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Box(
        modifier = Modifier
            .size(width = 32.dp, height = 34.dp)
            .then(clickMod),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) colors.textPrimary else colors.textMuted.copy(alpha = 0.5f),
            modifier = Modifier.size(15.dp),
        )
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-6).dp, y = 7.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(colors.accent),
            )
        }
    }
}

@Composable
internal fun AiUnconfiguredChatCard(
    message: String,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
        contentPadding = PaddingValues(YuukaSpacing.xl),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Ai,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(21.dp),
                )
            }
            Text(
                text = message,
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
            )
            GlassButton(
                text = stringResource(R.string.devtools_ai_open_settings),
                onClick = onOpenSettings,
                tone = GlassButtonTone.Primary,
                leadingIcon = YuukaIcons.Settings,
            )
        }
    }
}

@Composable
internal fun AiUserBubble(
    message: AgentMessage.User,
    onOpenImage: (AgentImageAttachment) -> Unit = {},
) {
    val colors = LocalYuukaColors.current
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .padding(start = 44.dp)
                .widthIn(max = 460.dp)
                .clip(UserBubbleShape)
                .background(colors.accentSoft)
                .border(0.75.dp, colors.accent.copy(alpha = 0.25f), UserBubbleShape)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            if (!message.pickedElementLabel.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surface.copy(alpha = if (colors.isDark) 0.55f else 0.78f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.devtools_ai_user_element_prefix, message.pickedElementLabel),
                        color = colors.accent,
                        style = AiMonoSmallStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (message.images.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    message.images.forEach { image ->
                        AiImageThumbnail(
                            attachment = image,
                            size = 56.dp,
                            onClick = { onOpenImage(image) },
                        )
                    }
                }
            }
            if (message.text.isNotBlank()) {
                SelectionContainer {
                    Text(
                        text = message.text,
                        color = colors.textPrimary,
                        style = YuukaType.body.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AiAssistantCard(
    message: AgentMessage.Assistant,
    reasoningExpanded: Boolean,
    onToggleReasoning: () -> Unit,
    onCopy: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (message.reasoning.isNotBlank()) {
            val reasoningLabel = stringResource(
                if (message.isStreaming && message.text.isBlank()) {
                    R.string.devtools_ai_thinking
                } else {
                    R.string.devtools_ai_thought
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surfaceSunken.copy(alpha = 0.75f))
                        .border(0.75.dp, colors.divider, YuukaShapes.pill)
                        .clickable(role = Role.Button, onClick = onToggleReasoning)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Ai,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = reasoningLabel,
                        color = colors.textSecondary,
                        style = YuukaType.caption,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = YuukaIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(12.dp)
                            .graphicsLayer { rotationZ = if (reasoningExpanded) 90f else 0f },
                    )
                }
                if (reasoningExpanded) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .background(colors.surfaceSunken)
                            .border(0.75.dp, colors.divider, YuukaShapes.control)
                            .padding(YuukaSpacing.sm),
                    ) {
                        SelectionContainer {
                            Text(
                                text = message.reasoning,
                                color = colors.textSecondary,
                                style = AiMonoSmallStyle,
                            )
                        }
                    }
                }
            }
        }

        if (message.text.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AssistantCardShape)
                    .background(if (colors.isDark) colors.surfaceElevated else colors.surface)
                    .border(0.75.dp, colors.divider, AssistantCardShape)
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AiMarkdownContent(
                    markdown = message.text,
                    onCopyCode = onCopy,
                    onOpenUrl = onOpenUrl,
                )
                if (!message.isStreaming) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .background(colors.surfaceSunken.copy(alpha = 0.7f))
                                .clickable(role = Role.Button) { onCopy(message.text) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Copy,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = stringResource(R.string.devtools_ai_copy),
                                color = colors.textSecondary,
                                style = YuukaType.caption,
                            )
                        }
                    }
                }
            }
        } else if (message.isStreaming && message.reasoning.isBlank() && message.toolCalls.isEmpty()) {
            AiStreamingDots()
        }

        if (message.error != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ToolCardShape)
                    .background(colors.dangerSoft)
                    .border(0.75.dp, colors.danger.copy(alpha = 0.35f), ToolCardShape)
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
            ) {
                SelectionContainer {
                    Text(
                        text = stringResource(R.string.devtools_ai_error_prefix, message.error),
                        color = colors.danger,
                        style = YuukaType.caption,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AiStreamingDots() {
    val colors = LocalYuukaColors.current
    val animationsEnabled = LocalYuukaMotion.current.systemAnimationsEnabled
    val alpha = if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "ai-streaming-dots")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ai-streaming-alpha",
        )
        animated
    } else {
        0.75f
    }

    Row(
        modifier = Modifier
            .clip(AssistantCardShape)
            .background(if (colors.isDark) colors.surfaceElevated else colors.surface)
            .border(0.75.dp, colors.divider, AssistantCardShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer { this.alpha = alpha }
                    .clip(CircleShape)
                    .background(colors.accent),
            )
        }
    }
}

@Composable
internal fun AiToolCard(
    message: AgentMessage.Tool,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopy: (String) -> Unit,
    onOpenImage: (AgentImageAttachment) -> Unit = {},
) {
    val colors = LocalYuukaColors.current
    val borderColor = if (message.isError) colors.danger.copy(alpha = 0.38f) else colors.divider
    val statusColor = if (message.isError) colors.danger else colors.success

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ToolCardShape)
            .background(colors.surfaceSunken.copy(alpha = 0.55f))
            .border(0.75.dp, borderColor, ToolCardShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 34.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Text(
                text = message.toolName,
                color = colors.textPrimary,
                style = AiMonoSmallStyle.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
            if (message.argumentsSummary.isNotBlank()) {
                Text(
                    text = message.argumentsSummary,
                    color = colors.textMuted,
                    style = AiMonoSmallStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (message.images.isNotEmpty()) {
                Icon(
                    imageVector = YuukaIcons.Image,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = "${message.durationMs}ms",
                color = colors.textMuted,
                style = AiMonoSmallStyle,
                maxLines = 1,
            )
            Icon(
                imageVector = YuukaIcons.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier
                    .size(13.dp)
                    .graphicsLayer { rotationZ = if (expanded) 90f else 0f },
            )
        }

        if (message.images.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                message.images.forEach { image ->
                    AiImageThumbnail(
                        attachment = image,
                        size = 48.dp,
                        onClick = { onOpenImage(image) },
                    )
                }
            }
        }

        if (expanded) {
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceSunken),
            ) {
                val preview = message.output.ifBlank { message.argumentsSummary }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    if (message.argumentsSummary.isNotBlank() && message.output.isNotBlank()) {
                        Text(
                            text = message.argumentsSummary,
                            color = colors.textMuted,
                            style = AiMonoSmallStyle,
                        )
                    }
                    SelectionContainer {
                        Text(
                            text = preview,
                            color = if (message.isError) colors.danger else colors.textPrimary,
                            style = AiMonoSmallStyle,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(YuukaShapes.pill)
                        .clickable(role = Role.Button) { onCopy(preview) }
                        .padding(8.dp),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Copy,
                        contentDescription = stringResource(R.string.devtools_ai_copy),
                        tint = colors.textMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AiComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    running: Boolean,
    attachedElementLabel: String?,
    onClearAttachedElement: () -> Unit,
    onStartElementPicker: () -> Unit,
    visionSupported: Boolean,
    pendingImages: List<AgentImageAttachment>,
    onAttachImageClick: () -> Unit,
    onRemovePendingImage: (String) -> Unit,
    placeholder: String,
    onSend: () -> Unit,
    onCancelRun: () -> Unit,
    showElementPicker: Boolean = true,
) {
    val colors = LocalYuukaColors.current
    val inputTextStyle = YuukaType.body.copy(fontSize = 14.5.sp, lineHeight = 20.sp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        if (attachedElementLabel != null || pendingImages.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (attachedElementLabel != null) {
                    Row(
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .background(colors.accentSoft)
                            .border(0.75.dp, colors.accent.copy(alpha = 0.4f), YuukaShapes.pill)
                            .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.devtools_ai_user_element_prefix, attachedElementLabel),
                            color = colors.accent,
                            style = AiMonoSmallStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 200.dp),
                        )
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onClearAttachedElement),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Close,
                                contentDescription = stringResource(R.string.common_close),
                                tint = colors.accent,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
                pendingImages.forEach { image ->
                    AiImageThumbnail(
                        attachment = image,
                        size = 44.dp,
                        onClick = {},
                        onRemove = { onRemovePendingImage(image.id) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ComposerShape)
                .background(colors.surfaceSunken)
                .border(0.75.dp, colors.divider, ComposerShape)
                .padding(4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (showElementPicker) {
                val pickDesc = stringResource(R.string.devtools_ai_pick_element)
                val hasElement = attachedElementLabel != null
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (hasElement) colors.accentSoft else colors.surface)
                        .border(
                            0.75.dp,
                            if (hasElement) colors.accent.copy(alpha = 0.42f) else colors.divider,
                            CircleShape,
                        )
                        .clickable(role = Role.Button, onClick = onStartElementPicker)
                        .semantics { contentDescription = pickDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Crosshair,
                        contentDescription = null,
                        tint = if (hasElement) colors.accent else colors.textSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            if (visionSupported) {
                val attachDesc = stringResource(R.string.devtools_ai_attach_image)
                val hasImages = pendingImages.isNotEmpty()
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (hasImages) colors.accentSoft else colors.surface)
                        .border(
                            0.75.dp,
                            if (hasImages) colors.accent.copy(alpha = 0.42f) else colors.divider,
                            CircleShape,
                        )
                        .clickable(role = Role.Button, onClick = onAttachImageClick)
                        .semantics { contentDescription = attachDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Image,
                        contentDescription = null,
                        tint = if (hasImages) colors.accent else colors.textSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 36.dp)
                    .padding(horizontal = 4.dp, vertical = 7.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = colors.textMuted,
                        style = inputTextStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    singleLine = false,
                    maxLines = 4,
                    textStyle = inputTextStyle.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val canSend = draft.isNotBlank() || pendingImages.isNotEmpty()
            val sendModifier = when {
                running -> Modifier.clickable(role = Role.Button, onClick = onCancelRun)
                canSend -> Modifier.clickable(role = Role.Button, onClick = onSend)
                else -> Modifier
            }
            val actionDesc = stringResource(if (running) R.string.devtools_ai_stop else R.string.devtools_ai_send)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            running -> colors.danger
                            canSend -> colors.accent
                            else -> colors.surface
                        },
                    )
                    .border(
                        0.75.dp,
                        if (running || canSend) Color.Transparent else colors.divider,
                        CircleShape,
                    )
                    .then(sendModifier)
                    .semantics { contentDescription = actionDesc },
                contentAlignment = Alignment.Center,
            ) {
                if (running) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(colors.onAccent),
                    )
                } else {
                    Icon(
                        imageVector = YuukaIcons.Send,
                        contentDescription = null,
                        tint = if (canSend) colors.onAccent else colors.textMuted,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AiImageThumbnail(
    attachment: AgentImageAttachment,
    size: Dp,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val colors = LocalYuukaColors.current
    val bitmap by produceAiImageBitmap(attachment, maxPx = 256)
    Box(modifier = Modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceSunken)
                .border(0.75.dp, colors.divider, RoundedCornerShape(8.dp))
                .clickable(role = Role.Image, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val loaded = bitmap
            if (loaded != null) {
                Image(
                    bitmap = loaded,
                    contentDescription = attachment.label.ifBlank { null },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = YuukaIcons.Image,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(colors.glassStrong)
                    .border(0.5.dp, colors.divider, CircleShape)
                    .clickable(role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.common_close),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
    }
}

@Composable
internal fun AiImageAttachDialog(
    onPickFromLibrary: () -> Unit,
    onCapturePage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(visible = true, onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.devtools_ai_attach_image),
                style = YuukaType.title,
                color = colors.textPrimary,
            )
            Spacer(Modifier.height(YuukaSpacing.sm))
            SettingActionRow(
                icon = YuukaIcons.Image,
                title = stringResource(R.string.picker_choose_image),
                onClick = {
                    onDismiss()
                    onPickFromLibrary()
                },
            )
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(
                icon = YuukaIcons.Scan,
                title = stringResource(R.string.devtools_ai_capture_page),
                onClick = {
                    onDismiss()
                    onCapturePage()
                },
            )
        }
    }
}

@Composable
internal fun AiImageLightboxDialog(
    attachment: AgentImageAttachment,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val bitmap by produceAiImageBitmap(attachment, maxPx = 1280)
    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
        maxWidth = 520.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Text(
                    text = attachment.label.ifBlank { stringResource(R.string.devtools_ai_image_attached) },
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                ValueChip(text = "${attachment.width}×${attachment.height}")
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 460.dp)
                    .clip(YuukaShapes.control)
                    .background(colors.surfaceSunken),
                contentAlignment = Alignment.Center,
            ) {
                val loaded = bitmap
                if (loaded != null) {
                    Image(
                        bitmap = loaded,
                        contentDescription = attachment.label.ifBlank { null },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = colors.accent,
                    )
                }
            }
            GlassButton(
                text = stringResource(R.string.common_close),
                onClick = onDismiss,
                tone = GlassButtonTone.Tonal,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun produceAiImageBitmap(
    attachment: AgentImageAttachment,
    maxPx: Int,
) = produceState<ImageBitmap?>(
    initialValue = BitmapCaches.cachedSmall("ai-img:${attachment.filePath}:$maxPx"),
    key1 = attachment.filePath,
    key2 = attachment.byteSize,
    key3 = maxPx,
) {
    val cacheKey = "ai-img:${attachment.filePath}:$maxPx"
    BitmapCaches.cachedSmall(cacheKey)?.let {
        value = it
        return@produceState
    }
    value = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(attachment.filePath)
            if (!file.isFile) return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / sample > maxPx * 2 || bounds.outHeight / sample > maxPx * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()?.also {
                BitmapCaches.putSmall(cacheKey, it)
            }
        }.getOrNull()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiModelSwitcherDialog(
    profiles: List<AiProviderProfile>,
    activeProfile: AiProviderProfile,
    modelCache: MutableMap<String, List<String>>,
    onFetchModels: suspend (AiProviderProfile) -> Result<List<String>>,
    onSelectModel: (profileId: String, model: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var targetProfileId by remember(activeProfile.id) { mutableStateOf(activeProfile.id) }
    val targetProfile = profiles.firstOrNull { it.id == targetProfileId } ?: activeProfile
    val cacheKey = "${targetProfile.id}|${targetProfile.baseUrl}|${targetProfile.protocol.wireId}"
    var query by remember(cacheKey) { mutableStateOf("") }
    var fetching by remember { mutableStateOf(false) }
    var dialogToast by remember { mutableStateOf<String?>(null) }
    var dialogToastVersion by remember { mutableIntStateOf(0) }

    fun showDialogToast(msg: String) {
        dialogToast = msg
        dialogToastVersion++
    }

    LaunchedEffect(dialogToastVersion) {
        if (dialogToastVersion == 0) return@LaunchedEffect
        delay(3500L)
        dialogToast = null
    }

    suspend fun fetchFor(profile: AiProviderProfile, key: String, showErrors: Boolean) {
        if (fetching) return
        fetching = true
        val result = onFetchModels(profile)
        fetching = false
        result.onSuccess { list ->
            modelCache[key] = list
            if (showErrors && list.isEmpty()) {
                showDialogToast(context.getString(R.string.ai_models_no_models_found))
            }
        }.onFailure { err ->
            if (showErrors) {
                showDialogToast(err.message ?: context.getString(R.string.ai_models_no_models_found))
            }
        }
    }

    LaunchedEffect(cacheKey) {
        if (cacheKey !in modelCache) {
            fetchFor(targetProfile, cacheKey, showErrors = false)
        }
    }

    val preset = remember(targetProfile.presetId) { AiProviderPresets.byId(targetProfile.presetId) }
    val fetched = modelCache[cacheKey].orEmpty()
    val allModels = remember(targetProfile.model, preset, fetched) {
        (listOf(targetProfile.model) + preset.suggestedModels + fetched)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    val needle = query.trim()
    val filteredModels = remember(allModels, needle) {
        if (needle.isEmpty()) allModels
        else allModels.filter { it.contains(needle, ignoreCase = true) }
    }
    val showCustomOption = needle.isNotEmpty() && allModels.none { it.equals(needle, ignoreCase = true) }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
        maxWidth = 460.dp,
        toastMessage = dialogToast,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.devtools_ai_switch_model),
                color = colors.textPrimary,
                style = YuukaType.title,
                modifier = Modifier.weight(1f),
            )
            if (fetching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colors.accent,
                )
            }
            GlassButton(
                text = stringResource(
                    if (fetching) R.string.ai_models_fetching_models
                    else R.string.ai_models_fetch_models,
                ),
                onClick = { scope.launch { fetchFor(targetProfile, cacheKey, showErrors = true) } },
                tone = GlassButtonTone.Tonal,
                enabled = !fetching,
                leadingIcon = if (fetching) null else YuukaIcons.Refresh,
                compact = true,
            )
        }

        Spacer(Modifier.height(YuukaSpacing.sm))

        if (profiles.size > 1) {
            Text(
                text = stringResource(R.string.devtools_ai_provider_label),
                color = colors.textSecondary,
                style = YuukaType.caption,
            )
            Spacer(Modifier.height(YuukaSpacing.xs))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                profiles.forEach { profile ->
                    val selected = profile.id == targetProfile.id
                    Box(
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .background(if (selected) colors.accentSoft else colors.surfaceSunken)
                            .border(
                                0.75.dp,
                                if (selected) colors.accent else colors.divider,
                                YuukaShapes.pill,
                            )
                            .clickable(role = Role.Tab) { targetProfileId = profile.id }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = profile.name.ifBlank { profile.model },
                            color = if (selected) colors.accent else colors.textSecondary,
                            style = YuukaType.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                Text(
                    text = targetProfile.name.ifBlank { targetProfile.model },
                    color = colors.textSecondary,
                    style = YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ValueChip(text = protocolChipLabel(targetProfile.protocol))
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassSearchField(
            query = query,
            onQueryChange = { query = it },
            placeholder = stringResource(R.string.ai_models_model_placeholder),
        )

        Spacer(Modifier.height(YuukaSpacing.sm))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp),
        ) {
            if (showCustomOption) {
                item(key = "custom:$needle") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .clip(YuukaShapes.control)
                            .clickable { onSelectModel(targetProfile.id, needle) }
                            .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Icon(
                            imageVector = YuukaIcons.Plus,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.devtools_ai_use_custom_model, needle),
                            color = colors.accent,
                            style = YuukaType.label.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
            if (filteredModels.isEmpty() && !showCustomOption) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.ai_models_no_models_found),
                        color = colors.textSecondary,
                        style = YuukaType.body,
                        modifier = Modifier.padding(vertical = YuukaSpacing.lg),
                    )
                }
            } else {
                items(filteredModels, key = { it }) { id ->
                    val selected = targetProfile.id == activeProfile.id && id == activeProfile.model
                    val overrideFlag = if (id == targetProfile.model) targetProfile.supportsVision else null
                    val supportsVision = AiModelCapabilities.supportsVision(id, overrideFlag)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .clip(YuukaShapes.control)
                            .background(if (selected) colors.accentSoft else Color.Transparent)
                            .clickable(role = Role.RadioButton) { onSelectModel(targetProfile.id, id) }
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
                        if (supportsVision) {
                            ValueChip(
                                text = stringResource(R.string.ai_models_vision_badge),
                                tint = colors.accentSoft,
                                textColor = colors.accent,
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = YuukaIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassButton(
            text = stringResource(R.string.common_close),
            onClick = onDismiss,
            tone = GlassButtonTone.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun AiSessionHistoryDialog(
    sessions: List<AiSessionHistoryItem>,
    activeSessionId: String,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
        maxWidth = 460.dp,
    ) {
        Text(
            text = stringResource(R.string.devtools_ai_history),
            color = colors.textPrimary,
            style = YuukaType.title,
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        if (sessions.isEmpty()) {
            Text(
                text = stringResource(R.string.devtools_ai_history_empty),
                color = colors.textSecondary,
                style = YuukaType.body,
                modifier = Modifier.padding(vertical = YuukaSpacing.lg),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
            ) {
                items(sessions, key = { it.sessionId }) { item ->
                    val isCurrent = item.sessionId == activeSessionId
                    val title = item.title.ifBlank { stringResource(R.string.devtools_ai_session_untitled) }
                    val timeText = remember(item.updatedAt) {
                        AiSessionTimeFormatter.format(Instant.ofEpochMilli(item.updatedAt))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(YuukaShapes.control)
                            .background(if (isCurrent) colors.accentSoft else Color.Transparent)
                            .clickable(role = Role.Button) { onSelect(item.sessionId) }
                            .padding(start = YuukaSpacing.sm, end = 2.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = title,
                                color = if (isCurrent) colors.accent else colors.textPrimary,
                                style = YuukaType.bodyMedium.copy(fontSize = 14.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.devtools_ai_session_turns, item.turnCount),
                                    color = colors.textMuted,
                                    style = YuukaType.caption,
                                )
                                Text(
                                    text = timeText,
                                    color = colors.textMuted,
                                    style = AiMonoSmallStyle,
                                )
                                if (isCurrent) {
                                    ValueChip(
                                        text = stringResource(R.string.devtools_ai_session_current),
                                        tint = colors.accentSoft,
                                        textColor = colors.accent,
                                    )
                                }
                            }
                        }
                        GlassIconActionButton(
                            icon = YuukaIcons.Trash,
                            contentDescription = stringResource(R.string.common_delete),
                            onClick = { onDelete(item.sessionId) },
                            iconSize = 16.dp,
                            tint = colors.danger,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassButton(
            text = stringResource(R.string.common_close),
            onClick = onDismiss,
            tone = GlassButtonTone.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun protocolChipLabel(protocol: AiApiProtocol): String = when (protocol) {
    AiApiProtocol.OpenAiChat -> stringResource(R.string.ai_models_protocol_chat)
    AiApiProtocol.OpenAiResponses -> stringResource(R.string.ai_models_protocol_responses)
    AiApiProtocol.Anthropic -> stringResource(R.string.ai_models_protocol_anthropic)
}

internal fun AgentMessage.shouldRender(): Boolean = when (this) {
    is AgentMessage.Assistant ->
        text.isNotBlank() ||
            reasoning.isNotBlank() ||
            error != null ||
            (isStreaming && toolCalls.isEmpty())
    is AgentMessage.User, is AgentMessage.Tool -> true
}

internal fun AgentMessage.itemKey(): String = when (this) {
    is AgentMessage.User -> "u:$id"
    is AgentMessage.Assistant -> "a:$id"
    is AgentMessage.Tool -> "t:$id"
}

internal fun parsePickedElementRef(json: String): Pair<String, String>? = runCatching {
    val obj = JSONObject(json)
    val selector = obj.optString("selector").trim()
    val tag = obj.optString("tag").trim().lowercase(Locale.ROOT)
    val id = obj.optString("id").trim()
    val firstClass = obj.optString("className")
        .trim()
        .split(Regex("\\s+"))
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
    val label = buildString {
        append(tag.ifBlank { selector })
        if (id.isNotBlank()) append('#').append(id)
        if (firstClass.isNotBlank()) append('.').append(firstClass)
    }
    if (selector.isBlank() && label.isBlank()) null else label to selector
}.getOrNull()

internal fun formatTokenCount(count: Int): String = when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0).replace(".0M", "M")
    count >= 1_000 -> String.format(Locale.US, "%.1fk", count / 1_000.0).replace(".0k", "k")
    else -> count.toString()
}

@Composable
internal fun AiAgentChatScaffold(
    tabId: String,
    activeSessionId: String,
    profiles: List<AiProviderProfile>,
    activeProfile: AiProviderProfile?,
    messages: List<AgentMessage>,
    running: Boolean,
    totalUsage: AiUsage,
    historySessions: List<AiSessionHistoryItem>,
    hasOtherSavedSessions: Boolean,
    canNewChat: Boolean,
    attachedElementLabel: String?,
    pendingImages: List<AgentImageAttachment>,
    placeholder: String,
    unconfiguredMessage: String,
    onSendMessage: (String) -> Unit,
    onCancelRun: () -> Unit,
    onClearAttachedElement: () -> Unit,
    onStartElementPicker: () -> Unit,
    onAttachImage: (Bitmap) -> Unit,
    onAttachScreenshot: () -> Unit,
    onRemovePendingImage: (String) -> Unit,
    onNewSession: () -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onSelectModel: (profileId: String, model: String) -> Unit,
    onFetchModels: suspend (AiProviderProfile) -> Result<List<String>>,
    onOpenAiModels: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
    showElementPicker: Boolean = true,
    showHeaderDivider: Boolean = false,
    scrollTriggerKey: Any? = null,
    headerExtraChip: @Composable RowScope.() -> Unit = {},
    emptyContent: @Composable () -> Unit = {},
    bottomAccessory: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val focusManager = LocalFocusManager.current
    val visionSupported = activeProfile?.resolvedSupportsVision() == true
    val visibleMessages = remember(messages) { messages.filter(AgentMessage::shouldRender) }

    var inputDraft by rememberSaveable(tabId, activeSessionId) { mutableStateOf("") }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var historyDialogOpen by remember { mutableStateOf(false) }
    var attachMenuOpen by remember { mutableStateOf(false) }
    var previewImage by remember { mutableStateOf<AgentImageAttachment?>(null) }
    val modelCache = remember { mutableStateMapOf<String, List<String>>() }
    val expandedReasoning = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
    val expandedTools = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
    val listState = rememberLazyListState()
    val openImagePicker = rememberImagePicker(allowUrl = false, maxEdge = 1280, onPicked = onAttachImage)

    val userMessageCount = remember(visibleMessages) { visibleMessages.count { it is AgentMessage.User } }
    val lastMsg = visibleMessages.lastOrNull()
    val lastContentLen = when (lastMsg) {
        is AgentMessage.Assistant -> lastMsg.text.length + lastMsg.reasoning.length + (lastMsg.error?.length ?: 0)
        is AgentMessage.Tool -> lastMsg.output.length + lastMsg.images.size
        is AgentMessage.User -> lastMsg.text.length + lastMsg.images.size
        null -> 0
    }
    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 2
        }
    }

    LaunchedEffect(tabId, activeSessionId, userMessageCount) {
        if (visibleMessages.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(visibleMessages.size)
    }

    LaunchedEffect(tabId, activeSessionId, visibleMessages.size, lastContentLen, scrollTriggerKey) {
        if (visibleMessages.isEmpty() || !nearBottom) return@LaunchedEffect
        val isStreamingTail = lastMsg is AgentMessage.Assistant && lastMsg.isStreaming
        if (isStreamingTail) {
            listState.scrollToItem(visibleMessages.size)
        } else {
            listState.animateScrollToItem(visibleMessages.size)
        }
    }

    fun copyText(text: String) {
        copyToClipboard(context, text)
        onShowToast(context.getString(R.string.devtools_ai_copied))
    }

    fun submitInput() {
        val trimmed = inputDraft.trim()
        if ((trimmed.isEmpty() && pendingImages.isEmpty()) || running) return
        inputDraft = ""
        onSendMessage(trimmed)
    }

    if (modelPickerOpen && activeProfile != null) {
        AiModelSwitcherDialog(
            profiles = profiles,
            activeProfile = activeProfile,
            modelCache = modelCache,
            onFetchModels = onFetchModels,
            onSelectModel = { profileId, model ->
                modelPickerOpen = false
                onSelectModel(profileId, model)
            },
            onDismiss = { modelPickerOpen = false },
        )
    }

    if (historyDialogOpen) {
        AiSessionHistoryDialog(
            sessions = historySessions,
            activeSessionId = activeSessionId,
            onSelect = { sid ->
                historyDialogOpen = false
                onSelectSession(sid)
            },
            onDelete = onDeleteSession,
            onDismiss = { historyDialogOpen = false },
        )
    }

    if (attachMenuOpen) {
        AiImageAttachDialog(
            onPickFromLibrary = openImagePicker,
            onCapturePage = onAttachScreenshot,
            onDismiss = { attachMenuOpen = false },
        )
    }

    previewImage?.let { img ->
        AiImageLightboxDialog(
            attachment = img,
            onDismiss = { previewImage = null },
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        val totalPromptTokens = totalUsage.inputTokens + totalUsage.cacheReadTokens
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modelLabel = activeProfile?.let { it.model.ifBlank { it.name } }
                        ?: stringResource(R.string.devtools_ai_switch_model)
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .height(34.dp)
                            .clip(YuukaShapes.pill)
                            .background(colors.accentSoft)
                            .border(0.75.dp, colors.accent.copy(alpha = 0.28f), YuukaShapes.pill)
                            .clickable(
                                onClickLabel = stringResource(R.string.devtools_ai_switch_model),
                                role = Role.Button,
                                onClick = {
                                    if (activeProfile != null) {
                                        modelPickerOpen = true
                                    } else {
                                        focusManager.clearFocus()
                                        onOpenAiModels()
                                    }
                                },
                            )
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (visionSupported) YuukaIcons.Eye else YuukaIcons.Ai,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = modelLabel,
                            color = colors.accent,
                            style = YuukaType.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (activeProfile != null) {
                            Icon(
                                imageVector = YuukaIcons.ChevronDown,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                    headerExtraChip()
                }

                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(YuukaShapes.pill)
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, YuukaShapes.pill),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AiCapsuleActionIcon(
                        icon = YuukaIcons.History,
                        contentDescription = stringResource(R.string.devtools_ai_history),
                        enabled = historySessions.isNotEmpty(),
                        showBadgeDot = hasOtherSavedSessions,
                        onClick = { historyDialogOpen = true },
                    )
                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .fillMaxHeight(0.52f)
                            .background(colors.divider.copy(alpha = 0.6f)),
                    )
                    AiCapsuleActionIcon(
                        icon = YuukaIcons.Plus,
                        contentDescription = stringResource(R.string.devtools_ai_new_chat),
                        enabled = canNewChat,
                        onClick = onNewSession,
                    )
                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .fillMaxHeight(0.52f)
                            .background(colors.divider.copy(alpha = 0.6f)),
                    )
                    AiCapsuleActionIcon(
                        icon = YuukaIcons.Settings,
                        contentDescription = stringResource(R.string.devtools_ai_open_settings),
                        enabled = true,
                        onClick = {
                            focusManager.clearFocus()
                            onOpenAiModels()
                        },
                    )
                }
            }

            if (totalPromptTokens > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val formatted = formatTokenCount(totalPromptTokens)
                    if (totalUsage.cacheReadTokens > 0) {
                        val pct = ((totalUsage.cacheReadTokens * 100L) / totalPromptTokens).toInt().coerceIn(0, 100)
                        ValueChip(
                            text = stringResource(R.string.devtools_ai_cache_hit, formatted, pct),
                            tint = colors.success.copy(alpha = 0.14f),
                            textColor = colors.success,
                        )
                    } else {
                        ValueChip(
                            text = formatted,
                            tint = colors.surfaceSunken,
                            textColor = colors.textMuted,
                        )
                    }

                    if (historySessions.size > 1) {
                        val idx = historySessions.indexOfFirst { it.sessionId == activeSessionId }
                        val badgeText = if (idx >= 0) "${idx + 1}/${historySessions.size}" else "${historySessions.size}"
                        ValueChip(
                            text = badgeText,
                            tint = colors.surfaceSunken,
                            textColor = colors.textSecondary,
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .clickable(role = Role.Button) { historyDialogOpen = true },
                        )
                    }
                }
            }

            if (showHeaderDivider) {
                HorizontalDivider(
                    color = colors.divider.copy(alpha = 0.55f),
                    thickness = 0.5.dp,
                )
            }
        }

        if (activeProfile == null) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                AiUnconfiguredChatCard(
                    message = unconfiguredMessage,
                    onOpenSettings = {
                        focusManager.clearFocus()
                        onOpenAiModels()
                    },
                )
            }
        } else if (visibleMessages.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().heightIn(min = 120.dp),
                contentAlignment = Alignment.Center,
            ) {
                emptyContent()
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(visibleMessages, key = { it.itemKey() }) { message ->
                    when (message) {
                        is AgentMessage.User -> AiUserBubble(
                            message = message,
                            onOpenImage = { previewImage = it },
                        )
                        is AgentMessage.Assistant -> AiAssistantCard(
                            message = message,
                            reasoningExpanded = expandedReasoning[message.id] == true,
                            onToggleReasoning = {
                                expandedReasoning[message.id] = !(expandedReasoning[message.id] ?: false)
                            },
                            onCopy = ::copyText,
                            onOpenUrl = onOpenUrl,
                        )
                        is AgentMessage.Tool -> AiToolCard(
                            message = message,
                            expanded = expandedTools[message.id] == true,
                            onToggle = {
                                expandedTools[message.id] = !(expandedTools[message.id] ?: false)
                            },
                            onCopy = ::copyText,
                            onOpenImage = { previewImage = it },
                        )
                    }
                }
                item(key = "bottom_anchor") {
                    Spacer(Modifier.height(1.dp))
                }
            }
        }

        bottomAccessory()

        if (activeProfile != null) {
            AiComposerBar(
                draft = inputDraft,
                onDraftChange = { inputDraft = it },
                running = running,
                attachedElementLabel = attachedElementLabel,
                onClearAttachedElement = onClearAttachedElement,
                onStartElementPicker = onStartElementPicker,
                visionSupported = visionSupported,
                pendingImages = pendingImages,
                onAttachImageClick = { attachMenuOpen = true },
                onRemovePendingImage = onRemovePendingImage,
                placeholder = placeholder,
                onSend = ::submitInput,
                onCancelRun = onCancelRun,
                showElementPicker = showElementPicker,
            )
        }
    }
}
