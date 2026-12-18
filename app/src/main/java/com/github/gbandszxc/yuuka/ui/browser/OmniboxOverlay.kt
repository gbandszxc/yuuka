package com.github.gbandszxc.yuuka.ui.browser

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.github.gbandszxc.yuuka.data.repository.SearchPreview
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassCapsule
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import com.github.gbandszxc.yuuka.ui.theme.yuukaSystemBarCutoutInsets

private enum class OmniboxSuggestionKind {
    Bookmark,
    History,
    Search,
}

private data class OmniboxSuggestion(
    val id: String,
    val title: String,
    val url: String,
    val host: String,
    val kind: OmniboxSuggestionKind,
)

@Composable
fun OmniboxOverlay(
    scannedText: String,
    visible: Boolean,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    val initialText = remember(visible, state.activeTab?.id, state.activeTab?.url, state.activeTab?.isHome) {
        val tab = state.activeTab
        scannedText.ifEmpty { if (tab != null && !tab.isHome) tab.url else "" }
    }
    var fieldValue by remember(visible) {
        mutableStateOf(
            TextFieldValue(
                text = initialText,
                selection = TextRange(0, initialText.length),
            ),
        )
    }

    val hasClipboardText = remember(visible) {
        if (!visible) {
            false
        } else {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val desc = clipboard?.primaryClipDescription
            clipboard?.hasPrimaryClip() == true && (
                desc?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true ||
                    desc?.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) == true ||
                    desc?.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST) == true
                )
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val query = fieldValue.text.trim()
    val preview = if (state.activeTab?.isIncognito == true) SearchPreview.None else state.settings.searchPreview
    val suggestionQuery = if (query == initialText && scannedText.isEmpty()) "" else query
    val suggestions = remember(suggestionQuery, state.bookmarks, state.history, preview) {
        buildOmniboxSuggestions(suggestionQuery, state, preview)
    }

    val submit: (String) -> Unit = { raw ->
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty()) {
            keyboardController?.hide()
            actions.onNavigateInput(trimmed)
            onDismiss()
        }
    }

    val pasteAndGo: () -> Unit = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clipText = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            ?.trim()
        if (!clipText.isNullOrEmpty()) {
            submit(clipText)
        } else {
            actions.onShowToast("剪贴板为空")
        }
    }

    val origin = if (state.isCompactWidth) {
        TransformOrigin(0.5f, 0.92f)
    } else {
        TransformOrigin(0.5f, 0.08f)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(motion.effectsTween(180)),
            exit = fadeOut(motion.effectsTween(140)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = motion.originExpandEnter(origin),
            exit = motion.originCollapseExit(origin),
            modifier = Modifier.align(
                if (state.isCompactWidth) Alignment.BottomCenter else Alignment.TopCenter,
            ),
        ) {
            Column(
                modifier = Modifier
                    .then(
                        if (state.isCompactWidth) {
                            Modifier.fillMaxWidth()
                        } else {
                            Modifier
                                .widthIn(max = 720.dp)
                                .fillMaxWidth()
                        },
                    )
                    .yuukaSystemBarCutoutInsets()
                    .imePadding()
                    .padding(
                        horizontal = if (state.isCompactWidth) YuukaSpacing.md else YuukaSpacing.xl,
                        vertical = if (state.isCompactWidth) YuukaSpacing.sm else YuukaSpacing.lg,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                if (state.isCompactWidth) {
                    if (suggestions.isNotEmpty()) {
                        OmniboxSuggestionsCard(
                            suggestions = suggestions,
                            reverseOrder = true,
                            onSelect = { submit(it.url) },
                            onFill = { url ->
                                fieldValue = TextFieldValue(url, TextRange(url.length))
                                focusRequester.requestFocus()
                            },
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    SearchEngineAndPasteStrip(
                        currentEngine = state.settings.searchEngine,
                        hasClipboardText = hasClipboardText,
                        onSelectEngine = actions.onSwitchSearchEngine,
                        onPasteAndGo = pasteAndGo,
                    )
                    OmniboxInputBar(
                        value = fieldValue,
                        onValueChange = { fieldValue = it },
                        focusRequester = focusRequester,
                        isIncognito = state.activeTab?.isIncognito == true,
                        onClear = { fieldValue = TextFieldValue("") },
                        onSubmit = { submit(fieldValue.text) },
                    )
                } else {
                    OmniboxInputBar(
                        value = fieldValue,
                        onValueChange = { fieldValue = it },
                        focusRequester = focusRequester,
                        isIncognito = state.activeTab?.isIncognito == true,
                        onClear = { fieldValue = TextFieldValue("") },
                        onSubmit = { submit(fieldValue.text) },
                    )
                    SearchEngineAndPasteStrip(
                        currentEngine = state.settings.searchEngine,
                        hasClipboardText = hasClipboardText,
                        onSelectEngine = actions.onSwitchSearchEngine,
                        onPasteAndGo = pasteAndGo,
                    )
                    if (suggestions.isNotEmpty()) {
                        OmniboxSuggestionsCard(
                            suggestions = suggestions,
                            reverseOrder = false,
                            onSelect = { submit(it.url) },
                            onFill = { url ->
                                fieldValue = TextFieldValue(url, TextRange(url.length))
                                focusRequester.requestFocus()
                            },
                            modifier = Modifier.heightIn(max = 380.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OmniboxInputBar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    isIncognito: Boolean,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassCapsule(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        tint = if (isIncognito) colors.incognitoTint else colors.glassStrong,
        shadowElevation = 18.dp,
        opticalSheen = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = YuukaSpacing.lg, end = YuukaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (value.text.startsWith("https://", ignoreCase = true)) {
                    YuukaIcons.Lock
                } else {
                    YuukaIcons.Search
                },
                contentDescription = null,
                tint = if (value.text.startsWith("https://", ignoreCase = true)) {
                    colors.success
                } else {
                    colors.textMuted
                },
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(YuukaSpacing.sm))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.text.isEmpty()) {
                    Text(
                        text = "搜索或输入网址",
                        color = colors.textMuted,
                        style = YuukaType.body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = YuukaType.body.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { onSubmit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (value.text.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(YuukaShapes.pill)
                        .clickable(role = Role.Button, onClick = onClear),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = "清空",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            if (value.text.isNotBlank()) {
                Spacer(Modifier.width(YuukaSpacing.xs))
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.accent)
                        .clickable(role = Role.Button, onClick = onSubmit)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "前往",
                        color = colors.onAccent,
                        style = YuukaType.label,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchEngineAndPasteStrip(
    currentEngine: SearchEngine,
    hasClipboardText: Boolean,
    onSelectEngine: (SearchEngine) -> Unit,
    onPasteAndGo: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasClipboardText) {
            Row(
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .background(colors.accentSoft)
                    .border(0.75.dp, colors.accent.copy(alpha = 0.55f), YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onPasteAndGo)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                Icon(
                    imageVector = YuukaIcons.Copy,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "粘贴并前往",
                    color = colors.accent,
                    style = YuukaType.caption,
                )
            }
        }

        SearchEngine.entries.forEach { engine ->
            val selected = engine == currentEngine
            Box(
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .background(if (selected) colors.glassSelected else colors.glassTint)
                    .border(
                        width = if (selected) 1.dp else 0.75.dp,
                        color = if (selected) colors.accent else colors.divider,
                        shape = YuukaShapes.pill,
                    )
                    .clickable(role = Role.Tab) { onSelectEngine(engine) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = engine.displayName,
                    color = if (selected) colors.accent else colors.textSecondary,
                    style = YuukaType.caption,
                )
            }
        }
    }
}

@Composable
private fun OmniboxSuggestionsCard(
    suggestions: List<OmniboxSuggestion>,
    reverseOrder: Boolean,
    onSelect: (OmniboxSuggestion) -> Unit,
    onFill: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val ordered = remember(suggestions, reverseOrder) {
        if (reverseOrder) suggestions.asReversed() else suggestions
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .yuukaLiquidGlass(
                shape = YuukaShapes.card,
                tint = colors.glassStrong,
                shadowElevation = 20.dp,
                opticalSheen = true,
            )
            .clip(YuukaShapes.card),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            reverseLayout = reverseOrder,
            contentPadding = PaddingValues(vertical = YuukaSpacing.xs),
        ) {
            items(ordered, key = { it.id }) { item ->
                OmniboxSuggestionRow(
                    suggestion = item,
                    onClick = { onSelect(item) },
                    onFill = { onFill(item.url) },
                )
                HorizontalDivider(
                    color = colors.divider,
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(horizontal = YuukaSpacing.lg),
                )
            }
        }
    }
}

@Composable
private fun OmniboxSuggestionRow(
    suggestion: OmniboxSuggestion,
    onClick: () -> Unit,
    onFill: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val icon = when (suggestion.kind) {
        OmniboxSuggestionKind.Bookmark -> YuukaIcons.BookmarkFilled
        OmniboxSuggestionKind.History -> YuukaIcons.History
        OmniboxSuggestionKind.Search -> YuukaIcons.Search
    }
    val iconTint = when (suggestion.kind) {
        OmniboxSuggestionKind.Bookmark -> colors.accent
        OmniboxSuggestionKind.History -> colors.textSecondary
        OmniboxSuggestionKind.Search -> colors.accentSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = YuukaSpacing.lg, end = YuukaSpacing.sm, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(YuukaSpacing.md))
        Text(
            text = suggestion.title,
            color = colors.textPrimary,
            style = YuukaType.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (suggestion.host.isNotBlank() && suggestion.kind != OmniboxSuggestionKind.Search) {
            Spacer(Modifier.width(YuukaSpacing.sm))
            ValueChip(
                text = suggestion.host,
                modifier = Modifier.widthIn(max = 136.dp),
            )
        }
        if (suggestion.kind != OmniboxSuggestionKind.Search) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Edit,
                    contentDescription = "填充地址",
                    tint = colors.textMuted,
                    modifier = Modifier.size(15.dp),
                )
            }
        } else {
            Spacer(Modifier.width(YuukaSpacing.sm))
        }
    }
}

private fun buildOmniboxSuggestions(
    query: String,
    state: BrowserWorkspaceState,
    preview: SearchPreview,
): List<OmniboxSuggestion> {
    val result = ArrayList<OmniboxSuggestion>(16)
    val seenUrls = HashSet<String>()

    if (query.isNotEmpty()) {
        result += OmniboxSuggestion(
            id = "search_direct",
            title = query,
            url = query,
            host = state.settings.searchEngine.displayName,
            kind = OmniboxSuggestionKind.Search,
        )
    }

    val lowerQuery = query.lowercase()
    if (query.isNotEmpty() || preview == SearchPreview.Bookmarks) state.bookmarks
        .asSequence()
        .filter { !it.isFolder && it.deletedAt == null && !it.url.isNullOrBlank() }
        .filter {
            lowerQuery.isEmpty() ||
                it.title.lowercase().contains(lowerQuery) ||
                it.url.orEmpty().lowercase().contains(lowerQuery)
        }
        .take(8)
        .forEach { bookmark ->
            val url = bookmark.url.orEmpty()
            if (seenUrls.add(url)) {
                result += OmniboxSuggestion(
                    id = "bm_${bookmark.id}",
                    title = bookmark.title.ifBlank { extractDisplayHost(url) },
                    url = url,
                    host = extractDisplayHost(url),
                    kind = OmniboxSuggestionKind.Bookmark,
                )
            }
        }

    if (query.isNotEmpty() || preview == SearchPreview.History) state.history
        .asSequence()
        .filter { it.url.isNotBlank() }
        .filter {
            lowerQuery.isEmpty() ||
                it.title.lowercase().contains(lowerQuery) ||
                it.url.lowercase().contains(lowerQuery)
        }
        .forEach { entry ->
            if (result.size >= 16) return@forEach
            if (seenUrls.add(entry.url)) {
                result += OmniboxSuggestion(
                    id = "hist_${entry.id}",
                    title = entry.title.ifBlank { extractDisplayHost(entry.url) },
                    url = entry.url,
                    host = extractDisplayHost(entry.url),
                    kind = OmniboxSuggestionKind.History,
                )
            }
        }

    return result
}
