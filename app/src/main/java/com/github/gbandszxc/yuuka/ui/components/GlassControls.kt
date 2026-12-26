package com.github.gbandszxc.yuuka.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Slider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaGlassLayer
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import com.github.gbandszxc.yuuka.ui.theme.yuukaTopSystemInsets
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Modifier.yuukaPressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    disabledAlpha: Float? = null,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = LocalYuukaMotion.current.pressSpring(),
        label = "press-scale",
    )
    return graphicsLayer {
        val scale = scaleState.value
        scaleX = scale
        scaleY = scale
        if (disabledAlpha != null) alpha = if (enabled) 1f else disabledAlpha
    }
}

@Composable
fun GlassCapsule(
    modifier: Modifier = Modifier,
    tint: Color = LocalYuukaColors.current.glassTint,
    shadowElevation: Dp = 12.dp,
    opticalSheen: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .yuukaLiquidGlass(
                shape = YuukaShapes.pill,
                tint = tint,
                shadowElevation = shadowElevation,
                opticalSheen = opticalSheen,
            )
            .clip(YuukaShapes.pill),
        content = content,
    )
}

@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    enabled: Boolean = true,
    tint: Color = LocalYuukaColors.current.glassTint,
    iconTint: Color = LocalYuukaColors.current.textPrimary,
    shadowElevation: Dp = 10.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .yuukaPressScale(interactionSource, enabled, pressedScale = 0.91f, disabledAlpha = 0.38f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .yuukaLiquidGlass(
                    shape = CircleShape,
                    tint = tint,
                    shadowElevation = if (enabled) shadowElevation else 0.dp,
                    opticalSheen = true,
                )
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun <T> GlassSegmentedPill(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    GlassSegmentedPill(options, selected, onSelect, modifier) { option, isSelected ->
        Text(
            text = labelOf(option),
            color = if (isSelected) colors.textPrimary else colors.textSecondary,
            style = YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun <T> GlassSegmentedPill(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (T, Boolean) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)

    Box(
        modifier = modifier
            .height(42.dp)
            .yuukaLiquidGlass(
                shape = YuukaShapes.pill,
                tint = colors.surfaceSunken.copy(alpha = if (colors.isDark) 0.9f else 0.78f),
                shadowElevation = 2.dp,
                opticalSheen = false,
            )
            .padding(4.dp),
    ) {
        val count = options.size.coerceAtLeast(1)
        val offsetFractionState = animateFloatAsState(
            targetValue = selectedIndex.toFloat(),
            animationSpec = motion.pillSlideSpring(),
            label = "segment-slide",
        )

        Box(
            modifier = Modifier
                .fillMaxWidth(1f / count)
                .height(34.dp)
                .graphicsLayer { translationX = size.width * offsetFractionState.value }
                .yuukaLiquidGlass(
                    shape = YuukaShapes.pill,
                    tint = colors.glassSelected,
                    shadowElevation = 5.dp,
                    opticalSheen = false,
                ),
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(YuukaShapes.pill)
                        .selectable(
                            selected = isSelected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                        ) { onSelect(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    content(option, isSelected)
                }
            }
        }
    }
}

@Composable
fun SelectionBar(
    selected: Int,
    total: Int,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCapsule(modifier, tint = colors.glassStrong, shadowElevation = 8.dp) {
        Row(
            Modifier.fillMaxWidth().padding(end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectAllCheckbox(selected, total, onSelect)
            Text(stringResource(R.string.common_selected_count, selected), style = YuukaType.bodyMedium, color = colors.textPrimary,
                maxLines = 1, modifier = Modifier.weight(1f))
            actions()
        }
    }
}

@Composable
private fun SelectAllCheckbox(selected: Int, total: Int, onSelect: (Boolean) -> Unit) {
    val all = total > 0 && selected == total
    val desc = stringResource(if (all) R.string.common_deselect_all else R.string.common_select_all)
    TriStateCheckbox(
        state = when {
            all -> ToggleableState.On
            selected == 0 -> ToggleableState.Off
            else -> ToggleableState.Indeterminate
        },
        enabled = total > 0,
        modifier = Modifier.semantics { contentDescription = desc },
        onClick = { onSelect(!all) },
    )
}

@Composable
fun GroupedListRow(
    index: Int,
    count: Int,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalYuukaColors.current
    val top = if (index == 0) YuukaShapes.card.topStart else CornerSize(0.dp)
    val bottom = if (index == count - 1) YuukaShapes.card.bottomStart else CornerSize(0.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.card.copy(top, top, bottom, bottom))
            .background(colors.surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        if (index > 0) {
            HorizontalDivider(Modifier.padding(horizontal = YuukaSpacing.lg), 0.5.dp, colors.divider)
        }
        Column(Modifier.fillMaxWidth().padding(contentPadding), content = content)
    }
}

@Composable
fun DeleteConfirmDialog(
    title: String,
    name: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String? = null,
    expandName: Boolean = false,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(visible = true, onDismissRequest = onDismiss) {
        Text(title, color = colors.textPrimary, style = YuukaType.headline)
        Spacer(Modifier.height(YuukaSpacing.md))
        Text(
            name, color = colors.textSecondary, style = YuukaType.body,
            maxLines = if (expandName) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            modifier = if (expandName) Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()) else Modifier,
        )
        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            GlassButton(stringResource(R.string.common_cancel), onDismiss, Modifier.weight(1f), tone = GlassButtonTone.Tonal)
            GlassButton(confirmLabel ?: stringResource(R.string.common_delete), onConfirm, Modifier.weight(1f), tone = GlassButtonTone.Danger)
        }
    }
}

@Composable
fun CardHeading(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        color = LocalYuukaColors.current.textPrimary,
        style = YuukaType.title,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
fun EmptyListCard(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    val colors = LocalYuukaColors.current
    GlassCard(modifier = modifier.fillMaxWidth(), contentPadding = PaddingValues(YuukaSpacing.xl)) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Icon(icon, null, Modifier.size(32.dp), tint = colors.textSecondary)
            Text(title, color = colors.textPrimary, style = YuukaType.bodyMedium)
            actions()
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = YuukaShapes.card,
    backgroundColor: Color = LocalYuukaColors.current.surface,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalYuukaColors.current
    val pressMod = if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        Modifier
            .yuukaPressScale(interactionSource, pressedScale = 0.985f)
            .clip(shape)
            .background(backgroundColor)
            .border(0.75.dp, colors.divider, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
    } else {
        Modifier
            .clip(shape)
            .background(backgroundColor)
            .border(0.75.dp, colors.divider, shape)
    }

    Column(
        modifier = modifier
            .then(pressMod)
            .padding(contentPadding),
        content = content,
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    lowIcon: ImageVector = YuukaIcons.TextSize,
    highIcon: ImageVector = YuukaIcons.TextSize,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = LocalYuukaColors.current
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val dragging by interactions.collectIsDraggedAsState()
    val pressureState = animateFloatAsState(
        if (pressed || dragging) 1f else 0f,
        animationSpec = LocalYuukaMotion.current.pressSpring(),
        label = "slider-pressure",
    )
    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    val diameter = 20.dp
    val thumbElevation = if (enabled) 3.dp else 0.dp
    Row(
        modifier.height(48.dp).graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(lowIcon, null, tint = colors.textSecondary, modifier = Modifier.size(19.dp))
        BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(diameter)
                    .graphicsLayer { scaleY = (20f + 3f * pressureState.value) / 20f }
                    .clip(YuukaShapes.pill)
                    .background(colors.textMuted.copy(alpha = if (colors.isDark) 0.26f else 0.15f)),
            )
            val fill = diameter + (maxWidth - diameter) * fraction
            Box(
                Modifier
                    .width(fill)
                    .height(diameter)
                    .graphicsLayer { scaleY = (20f + 3f * pressureState.value) / 20f }
                    .clip(YuukaShapes.pill)
                    .background(if (colors.isDark) colors.accent else Color(0xFF0784F9)),
            )
            Slider(
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = valueRange,
                interactionSource = interactions,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                thumb = {
                    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .size(18.dp)
                                .yuukaGlassLayer(thumbElevation) {
                                    val pressure = pressureState.value
                                    val s = (12f + 6f * pressure) / 18f
                                    scaleX = s
                                    scaleY = s
                                    alpha = 1f - 0.18f * pressure
                                }
                                .yuukaLiquidGlass(
                                    shape = CircleShape,
                                    tint = Color.White,
                                    rimWidth = 0.95.dp,
                                    shadowElevation = thumbElevation,
                                    opticalSheen = true,
                                ),
                        )
                    }
                },
                track = { Spacer(Modifier.fillMaxWidth().height(diameter)) },
            )
        }
        Icon(highIcon, null, tint = colors.textSecondary, modifier = Modifier.size(23.dp))
    }
}

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val progressState = animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = motion.pillSlideSpring(),
        label = "switch-thumb",
    )
    val trackColor = if (checked) colors.accent else colors.surfaceSunken

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Switch,
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(28.dp)
                .clip(YuukaShapes.pill)
                .background(trackColor.copy(alpha = if (enabled) 1f else 0.45f))
                .border(0.75.dp, if (checked) Color.Transparent else colors.outline, YuukaShapes.pill),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { translationX = (3.dp + 19.dp * progressState.value).toPx() }
                    .yuukaLiquidGlass(
                        shape = CircleShape,
                        tint = Color.White,
                        shadowElevation = if (enabled) 3.dp else 0.dp,
                        opticalSheen = false,
                    ),
            )
        }
    }
}

enum class GlassButtonTone {
    Primary,
    Tonal,
    Danger,
}

@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: GlassButtonTone = GlassButtonTone.Primary,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    compact: Boolean = false,
) {
    val colors = LocalYuukaColors.current
    val interactionSource = remember { MutableInteractionSource() }

    val containerColor = when (tone) {
        GlassButtonTone.Primary -> colors.accent
        GlassButtonTone.Tonal -> colors.surfaceElevated
        GlassButtonTone.Danger -> colors.dangerSoft
    }
    val contentColor = when (tone) {
        GlassButtonTone.Primary -> colors.onAccent
        GlassButtonTone.Tonal -> colors.textPrimary
        GlassButtonTone.Danger -> colors.danger
    }

    val click = Modifier.clickable(
        interactionSource = interactionSource,
        indication = null,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick,
    )
    val bounds = if (compact) {
        modifier.then(click).defaultMinSize(minHeight = 48.dp).padding(vertical = YuukaSpacing.sm)
    } else modifier.defaultMinSize(minHeight = 44.dp)
    Row(
        modifier = bounds
            .yuukaPressScale(interactionSource, enabled, pressedScale = 0.96f, disabledAlpha = 0.45f)
            .clip(YuukaShapes.pill)
            .background(containerColor)
            .border(
                0.75.dp,
                if (tone == GlassButtonTone.Tonal) colors.divider else Color.Transparent,
                YuukaShapes.pill,
            )
            .then(if (compact) Modifier else click)
            .padding(
                horizontal = if (compact) YuukaSpacing.md else YuukaSpacing.lg,
                vertical = if (compact) 6.dp else 10.dp,
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(if (compact) 14.dp else 18.dp),
            )
            Spacer(Modifier.width(if (compact) YuukaSpacing.xs else YuukaSpacing.sm))
        }
        Text(
            text = text,
            color = contentColor,
            style = if (compact) YuukaType.caption else YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 6,
    textStyle: TextStyle = YuukaType.body,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    floating: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 46.dp)
            .then(
                if (floating) Modifier.yuukaLiquidGlass(
                    YuukaShapes.pill, colors.glassStrong, shadowElevation = 6.dp, opticalSheen = true,
                ).clip(YuukaShapes.pill)
                else Modifier.clip(YuukaShapes.control)
                    .background(colors.surfaceSunken)
                    .border(0.75.dp, colors.divider, YuukaShapes.control),
            )
            .padding(horizontal = YuukaSpacing.md, vertical = if (singleLine) 10.dp else 12.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(YuukaSpacing.sm))
        }
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = colors.textSecondary.copy(alpha = 0.72f),
                    style = textStyle,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                maxLines = maxLines,
                textStyle = textStyle.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = visualTransformation,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(YuukaSpacing.xs))
            trailing()
        }
    }
}

@Composable
fun GlassPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    showPassword: Boolean,
    onToggleVisible: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    GlassTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        leadingIcon = YuukaIcons.Lock,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = modifier,
        trailing = onToggleVisible?.let { toggle ->
            {
                ValueChip(
                    text = stringResource(if (showPassword) R.string.common_hide else R.string.common_show),
                    modifier = Modifier.clip(YuukaShapes.pill).clickable(onClick = toggle),
                )
            }
        },
    )
}

@Composable
fun GlassTopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .yuukaTopSystemInsets()
            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            GlassCircleButton(
                icon = YuukaIcons.Back,
                contentDescription = stringResource(R.string.common_back),
                onClick = onBack,
            )
            Spacer(Modifier.width(YuukaSpacing.sm))
        }
        Text(
            text = title,
            color = colors.textPrimary,
            style = YuukaType.headline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

@Composable
private fun SettingRowBase(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = LocalYuukaColors.current.accent,
    enabled: Boolean = true,
    verticalPadding: Dp = YuukaSpacing.md,
    trailing: @Composable RowScope.() -> Unit,
) {
    val colors = LocalYuukaColors.current
    val tint = if (enabled) iconTint else colors.textMuted
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = YuukaSpacing.lg, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(YuukaShapes.chip)
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(YuukaSpacing.md))
        Text(
            text = title,
            color = if (enabled) colors.textPrimary else colors.textMuted,
            style = YuukaType.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
fun SettingActionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    valueBadge: String? = null,
    iconTint: Color = LocalYuukaColors.current.accent,
    showChevron: Boolean = true,
    enabled: Boolean = true,
) = SettingRowBase(icon, title, onClick, modifier, iconTint, enabled) {
    if (!valueBadge.isNullOrBlank()) {
        ValueChip(text = valueBadge)
        if (showChevron) Spacer(Modifier.width(YuukaSpacing.xs))
    }
    if (showChevron) {
        Icon(YuukaIcons.ChevronRight, null, tint = LocalYuukaColors.current.textMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = LocalYuukaColors.current.accent,
    statusChip: String? = null,
) = SettingRowBase(icon, title, { onCheckedChange(!checked) }, modifier, iconTint, verticalPadding = YuukaSpacing.sm) {
    if (!statusChip.isNullOrBlank()) {
        ValueChip(text = statusChip)
        Spacer(Modifier.width(YuukaSpacing.sm))
    }
    GlassSwitch(checked = checked, onCheckedChange = onCheckedChange)
}

@Composable
fun GlassDialogActions(
    cancelText: String = stringResource(R.string.common_cancel),
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    confirmEnabled: Boolean = true,
    cancelEnabled: Boolean = true,
    confirmTone: GlassButtonTone = GlassButtonTone.Primary,
    leadingAction: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
        leadingAction?.invoke(this)
        GlassButton(cancelText, onCancel, Modifier.weight(1f), tone = GlassButtonTone.Tonal, enabled = cancelEnabled)
        GlassButton(confirmText, onConfirm, Modifier.weight(1f), tone = confirmTone, enabled = confirmEnabled)
    }
}

@Composable
fun GlassCheckboxRow(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(YuukaShapes.control)
            .clickable(enabled = enabled, role = Role.Checkbox) { onCheckedChange(!checked) }
            .padding(horizontal = YuukaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = colors.accent, checkmarkColor = colors.onAccent),
        )
        Spacer(Modifier.width(YuukaSpacing.xs))
        Text(
            text = label,
            color = if (enabled) colors.textPrimary else colors.textMuted,
            style = YuukaType.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun GlassIconActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 18.dp,
    tint: Color = LocalYuukaColors.current.textSecondary,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else LocalYuukaColors.current.textMuted,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun GlassSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    floating: Boolean = false,
) {
    GlassTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = placeholder,
        leadingIcon = YuukaIcons.Search,
        floating = floating,
        modifier = modifier.fillMaxWidth(),
        trailing = if (query.isNotEmpty()) {
            {
                GlassIconActionButton(
                    icon = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.common_clear),
                    onClick = { onQueryChange("") },
                    iconSize = 16.dp,
                    modifier = Modifier.size(36.dp),
                )
            }
        } else null,
    )
}

@Composable
fun <T> SegmentedSettingBlock(
    icon: ImageVector,
    title: String,
    badgeText: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    iconGap: Dp = YuukaSpacing.sm,
) {
    val colors = LocalYuukaColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = colors.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(iconGap))
            Text(title, color = colors.textPrimary, style = YuukaType.bodyMedium, modifier = Modifier.weight(1f))
            ValueChip(text = badgeText)
        }
        Spacer(Modifier.height(YuukaSpacing.sm))
        GlassSegmentedPill(options, selected, labelOf, onSelect, Modifier.fillMaxWidth())
    }
}

@Composable
fun TabFaviconBadge(
    tab: BrowserTabState,
    isActive: Boolean,
    activeAccent: Color,
    size: Dp = 16.dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val faviconBitmap = remember(tab.favicon) { tab.favicon?.asImageBitmap() }
    if (faviconBitmap != null && !tab.isHome) {
        Image(
            bitmap = faviconBitmap,
            contentDescription = null,
            modifier = modifier.size(size).clip(RoundedCornerShape(4.dp)),
        )
    } else {
        Icon(
            imageVector = when {
                tab.isHome -> YuukaIcons.Home
                tab.isIncognito -> YuukaIcons.Incognito
                else -> YuukaIcons.Globe
            },
            contentDescription = null,
            tint = if (isActive) activeAccent else colors.textSecondary,
            modifier = modifier.size(size),
        )
    }
}

@Composable
fun rememberUtf8DocumentPicker(
    onRead: (String) -> Unit,
    onError: () -> Unit,
): (Array<String>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnRead by rememberUpdatedState(onRead)
    val currentOnError by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Unable to open document")
                }
            }
            result.onSuccess(currentOnRead).onFailure { currentOnError() }
        }
    }
    return { mimeTypes -> launcher.launch(mimeTypes) }
}

@Composable
fun ValueChip(
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalYuukaColors.current.surfaceElevated,
    textColor: Color = LocalYuukaColors.current.textSecondary,
) {
    Box(
        modifier = modifier
            .clip(YuukaShapes.pill)
            .background(tint)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = textColor,
            style = YuukaType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun GlassDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    secure: Boolean = false,
    disableAutofill: Boolean = secure,
    maxWidth: Dp = 460.dp,
    toastMessage: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = if (secure) androidx.compose.ui.window.SecureFlagPolicy.SecureOn
                else androidx.compose.ui.window.SecureFlagPolicy.Inherit,
        ),
    ) {
        if (disableAutofill) {
            val dialogView = LocalView.current
            SideEffect {
                dialogView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest,
                )
                .padding(YuukaSpacing.xl),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .yuukaLiquidGlass(
                        shape = YuukaShapes.dialog,
                        tint = colors.glassStrong,
                        shadowElevation = 24.dp,
                        opticalSheen = true,
                    )
                    .clip(YuukaShapes.dialog)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(YuukaSpacing.xl),
                content = content,
            )
            GlassToastPill(
                message = toastMessage,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

internal data class AnchoredSheetTransform(
    val scale: Float,
    val alpha: Float,
    val scrimAlphaFactor: Float,
    val offsetFactor: Float,
)

internal fun computeAnchoredSheetTransform(
    progress: Float,
    collapsedScale: Float,
): AnchoredSheetTransform {
    val clamped = progress.coerceIn(0f, 1f)
    val alphaT = (clamped / 0.42f).coerceIn(0f, 1f)
    return AnchoredSheetTransform(
        scale = collapsedScale + (1f - collapsedScale) * progress,
        alpha = alphaT * alphaT * (3f - 2f * alphaT),
        scrimAlphaFactor = clamped,
        offsetFactor = 1f - progress,
    )
}

private class SheetSnapshotHolder {
    var hasSnapshot: Boolean = false
    var size: IntSize = IntSize.Zero
}

@Composable
fun GlassAnchoredSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    origin: TransformOrigin,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.BottomCenter,
    slideOffsetRatioY: Float = 0.14f,
    collapsedScale: Float = 0.72f,
    slideOffsetRatioX: Float = 0f,
    progress: Animatable<Float, AnimationVector1D> = remember { Animatable(if (visible) 1f else 0f) },
    layout: @Composable (@Composable () -> Unit) -> Unit = { sheet -> sheet() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalYuukaColors.current
    val sheetElevation = 24.dp
    GlassAnchoredOverlay(
        visible = visible,
        onDismiss = onDismiss,
        shadowElevation = sheetElevation,
        origin = origin,
        alignment = alignment,
        slideOffsetRatioY = slideOffsetRatioY,
        collapsedScale = collapsedScale,
        slideOffsetRatioX = slideOffsetRatioX,
        progress = progress,
        layout = layout,
    ) {
        Column(
            modifier = modifier
                .yuukaLiquidGlass(
                    shape = YuukaShapes.sheet,
                    tint = colors.glassStrong,
                    shadowElevation = sheetElevation,
                    opticalSheen = true,
                )
                .clip(YuukaShapes.sheet)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            content = content,
        )
    }
}

@Composable
fun GlassAnchoredOverlay(
    visible: Boolean,
    onDismiss: (() -> Unit)?,
    origin: TransformOrigin,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.BottomCenter,
    slideOffsetRatioY: Float = 0.14f,
    collapsedScale: Float = 0.72f,
    slideOffsetRatioX: Float = 0f,
    showScrim: Boolean = true,
    shadowElevation: Dp = 0.dp,
    prepareContent: Boolean = false,
    progress: Animatable<Float, AnimationVector1D> = remember { Animatable(if (visible) 1f else 0f) },
    layout: @Composable (@Composable () -> Unit) -> Unit = { panel -> panel() },
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalYuukaColors.current
    val mounted = rememberAnchoredMountState(visible, progress)
    if (!mounted && !prepareContent) return

    Box(modifier = modifier.fillMaxSize()) {
        if (showScrim && mounted) {
            // Compose clickable(enabled = false) still installs a PointerInputModifierNode that intercepts taps underneath.
            val scrimClickModifier = if (visible && onDismiss != null) {
                Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val t = computeAnchoredSheetTransform(progress.value, collapsedScale)
                        drawRect(colors.scrim.copy(alpha = colors.scrim.alpha * t.scrimAlphaFactor))
                    }
                    .then(scrimClickModifier),
            )
        }

        layout {
            AnchoredSnapshotBox(
                visible = visible,
                progress = progress,
                origin = origin,
                slideOffsetRatioY = slideOffsetRatioY,
                collapsedScale = collapsedScale,
                slideOffsetRatioX = slideOffsetRatioX,
                modifier = Modifier.align(alignment),
                prepareContent = prepareContent,
                shadowElevation = shadowElevation,
                content = content,
            )
        }
    }
}

@Composable
fun GlassAnchoredReveal(
    visible: Boolean,
    origin: TransformOrigin,
    modifier: Modifier = Modifier,
    slideOffsetRatioY: Float = 0.14f,
    collapsedScale: Float = 0.88f,
    slideOffsetRatioX: Float = 0f,
    progress: Animatable<Float, AnimationVector1D> = remember { Animatable(if (visible) 1f else 0f) },
    content: @Composable BoxScope.() -> Unit,
) {
    if (!rememberAnchoredMountState(visible, progress)) return
    AnchoredSnapshotBox(
        visible = visible,
        shadowElevation = 16.dp,
        progress = progress,
        origin = origin,
        slideOffsetRatioY = slideOffsetRatioY,
        collapsedScale = collapsedScale,
        slideOffsetRatioX = slideOffsetRatioX,
        modifier = modifier,
        content = content,
    )
}

@Composable
private fun rememberAnchoredMountState(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
): Boolean {
    val motion = LocalYuukaMotion.current
    LaunchedEffect(visible, motion.systemAnimationsEnabled) {
        val target = if (visible) 1f else 0f
        if (!motion.systemAnimationsEnabled) {
            progress.snapTo(target)
        } else {
            progress.animateTo(
                targetValue = target,
                animationSpec = if (visible) motion.sheetExpandSpring() else motion.sheetCollapseSpring(),
            )
        }
    }
    val isMounted by remember(progress, visible) {
        derivedStateOf { visible || progress.value > 0.001f }
    }
    return isMounted
}

@Composable
private fun AnchoredSnapshotBox(
    shadowElevation: Dp,
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    origin: TransformOrigin,
    slideOffsetRatioY: Float,
    collapsedScale: Float,
    slideOffsetRatioX: Float,
    modifier: Modifier = Modifier,
    prepareContent: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val highRate = progress.isRunning || (prepareContent && visible && LocalYuukaMotion.current.systemAnimationsEnabled)
    val frameRate = if (highRate) FrameRateCategory.High else FrameRateCategory.Default

    GlassSnapshot(
        visible = visible,
        prepareContent = prepareContent,
        content = content,
        modifier = modifier.preferredFrameRate(frameRate).yuukaGlassLayer(shadowElevation) { contentSize ->
            compositingStrategy = if (prepareContent && progress.isRunning) {
                CompositingStrategy.Offscreen
            } else CompositingStrategy.Auto
            val transform = computeAnchoredSheetTransform(progress.value, collapsedScale)
            scaleX = transform.scale
            scaleY = transform.scale
            translationX = contentSize.width * slideOffsetRatioX * transform.offsetFactor
            translationY = contentSize.height * slideOffsetRatioY * transform.offsetFactor
            alpha = transform.alpha
            transformOrigin = origin
        },
    )
}

@Composable
internal fun GlassSnapshot(
    visible: Boolean,
    modifier: Modifier = Modifier,
    prepareContent: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val sheetLayer = rememberGraphicsLayer()
    val snapshot = remember { SheetSnapshotHolder() }
    Box(modifier) {
        if (visible || prepareContent) {
            val placement = if (prepareContent) {
                Modifier.clipToBounds().layout { measurable, constraints ->
                    val panel = measurable.measure(constraints)
                    layout(panel.width, panel.height) {
                        panel.placeRelativeWithLayer(if (visible) 0 else -panel.width, 0) {
                            alpha = if (visible) 1f else 0f
                        }
                    }
                }
            } else Modifier
            Box(
                modifier = placement.drawWithContent {
                    if (!visible) return@drawWithContent
                    val width = size.width.roundToInt()
                    val height = size.height.roundToInt()
                    if (width > 0 && height > 0) {
                        sheetLayer.clip = false
                        sheetLayer.record(size = IntSize(width, height)) {
                            this@drawWithContent.drawContent()
                        }
                        snapshot.size = IntSize(width, height)
                        snapshot.hasSnapshot = true
                        drawLayer(sheetLayer)
                    } else {
                        drawContent()
                    }
                },
                content = content,
            )
        }
        if (!visible && snapshot.hasSnapshot && snapshot.size.width > 0 && snapshot.size.height > 0) {
            Spacer(
                modifier = Modifier
                    .size(
                        with(density) {
                            DpSize(snapshot.size.width.toDp(), snapshot.size.height.toDp())
                        },
                    )
                    .drawBehind { drawLayer(sheetLayer) },
            )
        }
    }
}

data class GlassToastAction(
    val label: String,
    val onClick: () -> Unit,
    val emphasized: Boolean = true,
)

@Composable
fun GlassToastPill(
    message: String?,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val actions = if (!actionLabel.isNullOrBlank() && onAction != null) {
        listOf(GlassToastAction(label = actionLabel, onClick = onAction, emphasized = true))
    } else {
        emptyList()
    }
    GlassToastPill(message = message, actions = actions, modifier = modifier)
}

@Composable
fun GlassToastPill(
    message: String?,
    actions: List<GlassToastAction>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    GlassAnchoredReveal(
        visible = !message.isNullOrBlank(),
        origin = TransformOrigin(0.5f, 0f),
        modifier = modifier,
        slideOffsetRatioY = -0.25f,
        collapsedScale = 0.88f,
    ) {
        GlassCapsule(
            tint = colors.glassStrong,
            shadowElevation = 14.dp,
            opticalSheen = true,
        ) {
            Row(
                modifier = Modifier.widthIn(max = 440.dp).defaultMinSize(minHeight = 48.dp)
                    .padding(horizontal = YuukaSpacing.lg, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(colors.accent))
                Text(
                    text = message.orEmpty(),
                    color = colors.textPrimary,
                    style = YuukaType.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (actions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        actions.forEach { action ->
                            Text(
                                text = action.label,
                                color = if (action.emphasized) colors.accent else colors.textPrimary,
                                style = YuukaType.label,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(YuukaShapes.pill)
                                    .background(if (action.emphasized) colors.accentSoft else colors.surfaceSunken)
                                    .clickable(onClick = action.onClick)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
