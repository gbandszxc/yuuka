package com.github.gbandszxc.yuuka.ui.browser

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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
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
    val customEngineLabel = stringResource(R.string.common_custom)
    val suggestions = remember(visible, suggestionQuery, state.bookmarks, state.history, preview, customEngineLabel) {
        if (!visible) emptyList() else buildOmniboxSuggestions(suggestionQuery, state, preview, customEngineLabel)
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
        val item = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
        val clipText = item?.text?.toString()?.trim()
            ?: item?.uri?.takeIf { it.scheme == "https" || it.scheme == "http" }?.toString()
        when {
            clipText.isNullOrEmpty() -> actions.onShowToast(context.getString(R.string.omnibox_clipboard_empty))
            clipText.startsWith("javascript:", ignoreCase = true) -> actions.onShowToast(context.getString(R.string.omnibox_clipboard_js_blocked))
            else -> submit(clipText)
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
                        horizontal = if (state.isCompactWidth) YuukaSpacing.sm else YuukaSpacing.xl,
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
                        onSelectEngine = actions.onSwitchSearchEngine,
                        onPasteAndGo = pasteAndGo,
                    )
                    OmniboxInputBar(
                        engine = state.settings.searchEngine,
                        value = fieldValue,
                        onValueChange = { fieldValue = it },
                        focusRequester = focusRequester,
                        isIncognito = state.activeTab?.isIncognito == true,
                        onClear = { fieldValue = TextFieldValue("") },
                        onSubmit = { submit(fieldValue.text) },
                    )
                } else {
                    OmniboxInputBar(
                        engine = state.settings.searchEngine,
                        value = fieldValue,
                        onValueChange = { fieldValue = it },
                        focusRequester = focusRequester,
                        isIncognito = state.activeTab?.isIncognito == true,
                        onClear = { fieldValue = TextFieldValue("") },
                        onSubmit = { submit(fieldValue.text) },
                    )
                    SearchEngineAndPasteStrip(
                        currentEngine = state.settings.searchEngine,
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
    engine: SearchEngine,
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
            if (value.text.startsWith("https://", ignoreCase = true)) {
                Icon(
                    imageVector = YuukaIcons.Lock,
                    contentDescription = null,
                    tint = colors.success,
                    modifier = Modifier.size(28.dp).padding(5.dp),
                )
            } else {
                SearchEngineLogo(engine)
            }
            Spacer(Modifier.width(YuukaSpacing.sm))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.browser_search_placeholder),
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
                        contentDescription = stringResource(R.string.common_clear),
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
                        text = stringResource(R.string.omnibox_go),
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
    onSelectEngine: (SearchEngine) -> Unit,
    onPasteAndGo: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassButton(
            text = stringResource(R.string.omnibox_paste_and_go),
            onClick = onPasteAndGo,
            modifier = Modifier.heightIn(min = 48.dp),
        )
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
        ) {
            SearchEngine.entries.forEach { engine ->
                val selected = engine == currentEngine
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(YuukaShapes.pill)
                        .selectable(selected = selected, role = Role.Tab) { onSelectEngine(engine) }
                        .padding(2.dp)
                        .background(if (selected) colors.glassSelected else colors.glassTint, YuukaShapes.pill)
                        .border(
                            width = if (selected) 2.dp else 0.75.dp,
                            color = if (selected) colors.accent else colors.divider,
                            shape = YuukaShapes.pill,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    SearchEngineLogo(engine)
                }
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
                    contentDescription = stringResource(R.string.omnibox_fill_url),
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
    customEngineLabel: String,
): List<OmniboxSuggestion> {
    val result = ArrayList<OmniboxSuggestion>(16)
    val seenUrls = HashSet<String>()

    if (query.isNotEmpty()) {
        val engineName = if (state.settings.searchEngine == SearchEngine.Custom) {
            customEngineLabel
        } else {
            state.settings.searchEngine.displayName
        }
        result += OmniboxSuggestion(
            id = "search_direct",
            title = query,
            url = query,
            host = engineName,
            kind = OmniboxSuggestionKind.Search,
        )
    }

    val lowerQuery = query.lowercase()
    if (query.isNotEmpty() || preview.bookmarks) state.bookmarks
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

    if (query.isNotEmpty() || preview.history) {
        for (entry in state.history) {
            if (result.size >= 16) break
            if (entry.url.isBlank()) continue
            if (lowerQuery.isNotEmpty() &&
                !entry.title.contains(lowerQuery, ignoreCase = true) &&
                !entry.url.contains(lowerQuery, ignoreCase = true)
            ) continue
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
    }

    return result
}
