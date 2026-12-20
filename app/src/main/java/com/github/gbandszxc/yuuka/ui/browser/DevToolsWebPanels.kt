package com.github.gbandszxc.yuuka.ui.browser

import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.browser.pageCookies
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private val ConsoleLogTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

private val MonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.sp,
)

private enum class ConsoleLevelFilter(val labelRes: Int) {
    All(R.string.common_all),
    Error(R.string.devtools_filter_errors),
    Warn(R.string.devtools_filter_warnings),
}

private enum class ElementsMode(val labelRes: Int) {
    Inspector(R.string.devtools_elements_inspector),
    Source(R.string.devtools_elements_source),
}

private enum class ElementEditMode(val labelRes: Int, val jsKey: String) {
    Text(R.string.devtools_edit_text, "innerText"),
    Html(R.string.devtools_edit_html, "outerHTML"),
    Style(R.string.devtools_edit_style, "style"),
}

private enum class NetworkTypeFilter(val labelRes: Int) {
    All(R.string.common_all),
    FetchXhr(R.string.devtools_net_fetch),
    Code(R.string.devtools_net_code),
    Images(R.string.devtools_net_img),
    Other(R.string.devtools_net_other),
}

private enum class StorageKind(val labelRes: Int) {
    Cookies(R.string.devtools_storage_cookies),
    Local(R.string.devtools_storage_local),
    Session(R.string.devtools_storage_session),
}

private data class ElementNodeRef(val label: String, val selector: String)

private data class InspectedElement(
    val tag: String,
    val id: String,
    val className: String,
    val selector: String,
    val width: Int,
    val height: Int,
    val path: List<ElementNodeRef>,
    val styles: List<Pair<String, String>>,
    val attrs: List<Pair<String, String>>,
    val children: List<ElementNodeRef>,
    val text: String,
    val outerHtml: String,
) {
    val isHidden: Boolean
        get() = styles.any { it.first == "display" && it.second.equals("none", true) }
}

private data class StorageItem(val key: String, val value: String)

private suspend fun evalJsUnwrapped(
    onEvaluate: (String, (String?) -> Unit) -> Unit,
    script: String,
): String? = suspendCancellableCoroutine { cont ->
    onEvaluate(script) { raw ->
        if (!cont.isActive) return@onEvaluate
        val unwrapped = runCatching {
            when (val token = JSONTokener(raw.orEmpty()).nextValue()) {
                is String -> token
                JSONObject.NULL, null -> null
                else -> token.toString()
            }
        }.getOrNull()
        cont.resume(unwrapped)
    }
}

private fun parseInspectedElement(json: String?): InspectedElement? {
    if (json.isNullOrBlank()) return null
    return runCatching {
        val obj = JSONObject(json)
        val pathArr = obj.optJSONArray("path") ?: JSONArray()
        val path = buildList {
            for (i in 0 until pathArr.length()) {
                val p = pathArr.optJSONObject(i) ?: continue
                add(ElementNodeRef(p.optString("label"), p.optString("selector")))
            }
        }
        val childArr = obj.optJSONArray("children") ?: JSONArray()
        val children = buildList {
            for (i in 0 until childArr.length()) {
                val c = childArr.optJSONObject(i) ?: continue
                add(ElementNodeRef(c.optString("label"), c.optString("selector")))
            }
        }
        val attrArr = obj.optJSONArray("attrs") ?: JSONArray()
        val attrs = buildList {
            for (i in 0 until attrArr.length()) {
                val a = attrArr.optJSONObject(i) ?: continue
                add(a.optString("k") to a.optString("v"))
            }
        }
        val stylesObj = obj.optJSONObject("styles") ?: JSONObject()
        val styles = listOf(
            "display", "position", "color", "backgroundColor",
            "fontSize", "margin", "padding", "zIndex",
        ).mapNotNull { key ->
            stylesObj.optString(key).takeIf { it.isNotBlank() }?.let { key to it }
        }
        val rect = obj.optJSONObject("rect")
        InspectedElement(
            tag = obj.optString("tag"),
            id = obj.optString("id"),
            className = obj.optString("className"),
            selector = obj.optString("selector"),
            width = rect?.optInt("w") ?: 0,
            height = rect?.optInt("h") ?: 0,
            path = path,
            styles = styles,
            attrs = attrs,
            children = children,
            text = obj.optString("text"),
            outerHtml = obj.optString("outerHTML"),
        )
    }.getOrNull()
}

@Composable
internal fun ConsoleTabContent(
    logs: List<ConsoleLogEntry>,
    activeTabId: String?,
    onExecuteCommand: (String) -> Unit,
    onClear: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    var filter by remember { mutableStateOf(ConsoleLevelFilter.All) }
    var command by remember { mutableStateOf("") }
    val history = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()
    var confirmingClear by remember { mutableStateOf(false) }

    if (confirmingClear) {
        DeleteConfirmDialog(
            title = stringResource(R.string.devtools_clear_logs_title),
            name = pluralStringResource(R.plurals.devtools_clear_logs_body, logs.size, logs.size),
            onDismiss = { confirmingClear = false },
            onConfirm = { confirmingClear = false; onClear() },
            confirmLabel = stringResource(R.string.common_clear),
        )
    }

    val filtered = remember(logs, activeTabId, filter) {
        logs.asSequence()
            .filter { activeTabId == null || it.tabId == activeTabId }
            .filter { entry ->
                when (filter) {
                    ConsoleLevelFilter.All -> true
                    ConsoleLevelFilter.Error -> entry.level.equals("error", true)
                    ConsoleLevelFilter.Warn -> entry.level.equals("warn", true)
                }
            }
            .toList()
    }

    LaunchedEffect(filtered.size) {
        if (filtered.isNotEmpty()) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }

    fun submit() {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        history.remove(trimmed)
        history.add(0, trimmed)
        if (history.size > 6) history.removeAt(history.lastIndex)
        command = ""
        onExecuteCommand(trimmed)
    }

    val snippets = remember {
        listOf("$0", "document.title", "location.href", "document.cookie", "__yuukaDevTools.summary()")
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            ConsoleLevelFilter.entries.forEach { levelFilter ->
                val selected = filter == levelFilter
                FilterChipPill(stringResource(levelFilter.labelRes), selected) { filter = levelFilter }
            }
            Spacer(Modifier.weight(1f))
            if (logs.isNotEmpty()) {
                SmallRoundActionButton(
                    icon = YuukaIcons.Trash,
                    contentDescription = stringResource(R.string.common_clear),
                    tint = colors.danger,
                    onClick = { confirmingClear = true },
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.devtools_no_logs),
                    color = colors.textMuted,
                    style = YuukaType.bodyMedium,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 320.dp),
            ) {
                itemsIndexed(filtered, key = { _, log -> log.id }) { index, entry ->
                    ConsoleLogRow(
                        index = index,
                        count = filtered.size,
                        entry = entry,
                        onClick = {
                            copyToClipboard(context, entry.message)
                            onShowToast(context.getString(R.string.devtools_log_copied))
                        },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            (history + snippets.filterNot { it in history }).forEach { snippet ->
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, colors.divider, YuukaShapes.pill)
                        .clickable { command = snippet }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = snippet,
                        color = colors.textSecondary,
                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        maxLines = 1,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            GlassTextField(
                value = command,
                onValueChange = { command = it },
                placeholder = stringResource(R.string.devtools_eval_placeholder),
                singleLine = true,
                textStyle = MonoStyle,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(YuukaShapes.pill)
                    .background(if (command.isNotBlank()) colors.accent else colors.surfaceElevated)
                    .clickable(enabled = command.isNotBlank(), role = Role.Button, onClick = ::submit),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Send,
                    contentDescription = stringResource(R.string.devtools_run),
                    tint = if (command.isNotBlank()) colors.onAccent else colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ConsoleLogRow(
    index: Int,
    count: Int,
    entry: ConsoleLogEntry,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val level = entry.level.lowercase(Locale.US)
    val levelColor = when (level) {
        "error" -> colors.danger
        "warn" -> colors.warning
        "cmd" -> colors.accent
        "result" -> colors.success
        else -> colors.textSecondary
    }
    val prefix = when (level) {
        "cmd" -> "> "
        "result" -> "← "
        else -> ""
    }
    val timeText = remember(entry.timestampMs) {
        ConsoleLogTimeFormatter.format(Instant.ofEpochMilli(entry.timestampMs))
    }

    GroupedListRow(
        index = index,
        count = count,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            ValueChip(
                text = when (level) {
                    "cmd" -> "JS"
                    "result" -> "OUT"
                    else -> level.uppercase(Locale.US)
                },
                tint = levelColor.copy(alpha = 0.14f),
                textColor = levelColor,
            )
            Text(timeText, color = colors.textMuted, style = YuukaType.caption)
            if (entry.source.isNotBlank()) {
                ValueChip(extractDisplayHost(entry.source), Modifier.widthIn(max = 120.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = prefix + entry.message,
            color = if (level == "error") colors.danger else colors.textPrimary,
            style = MonoStyle,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ElementsTabContent(
    pickedElementJson: String?,
    onClearPickedElementJson: () -> Unit,
    onStartElementPicker: () -> Unit,
    onEvaluate: (String, (String?) -> Unit) -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(ElementsMode.Inspector) }
    var selectorInput by remember { mutableStateOf("") }
    var element by remember { mutableStateOf<InspectedElement?>(null) }
    var matches by remember { mutableStateOf<List<ElementNodeRef>>(emptyList()) }
    var editingMode by remember { mutableStateOf<ElementEditMode?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var sourceLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var sourceTotalLength by remember { mutableStateOf(0) }
    var sourceTruncated by remember { mutableStateOf(false) }
    var sourceSearch by remember { mutableStateOf("") }

    fun inspectSelector(selector: String) {
        scope.launch {
            val res = evalJsUnwrapped(
                onEvaluate,
                "window.__yuukaDevTools && window.__yuukaDevTools.querySelector(${JSONObject.quote(selector)})",
            )
            element = parseInspectedElement(res)
            if (element != null && selector.isNotBlank()) {
                evalJsUnwrapped(
                    onEvaluate,
                    "window.__yuukaDevTools && window.__yuukaDevTools.highlightSelector(${JSONObject.quote(selector)})",
                )
            }
        }
    }

    fun runSelectorQuery() {
        val sel = selectorInput.trim()
        if (sel.isEmpty()) {
            matches = emptyList()
            inspectSelector("")
            return
        }
        scope.launch {
            val listRaw = evalJsUnwrapped(
                onEvaluate,
                "window.__yuukaDevTools && window.__yuukaDevTools.queryMatches(${JSONObject.quote(sel)})",
            )
            val parsedMatches = runCatching {
                val obj = JSONObject(listRaw.orEmpty())
                val arr = obj.optJSONArray("items") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        add(ElementNodeRef(item.optString("label"), item.optString("selector")))
                    }
                }
            }.getOrDefault(emptyList())
            matches = parsedMatches
            if (parsedMatches.isNotEmpty()) {
                inspectSelector(parsedMatches.first().selector)
            } else {
                element = null
            }
        }
    }

    fun applyEdit(jsMode: String, value: String) {
        scope.launch {
            val res = evalJsUnwrapped(
                onEvaluate,
                "window.__yuukaDevTools && window.__yuukaDevTools.editSelected(${JSONObject.quote(jsMode)}, ${JSONObject.quote(value)})",
            )
            parseInspectedElement(res)?.let { element = it }
        }
    }

    fun loadSource() {
        scope.launch {
            val raw = evalJsUnwrapped(
                onEvaluate,
                "window.__yuukaDevTools && window.__yuukaDevTools.getSource(180000)",
            ) ?: return@launch
            runCatching {
                val obj = JSONObject(raw)
                val html = obj.optString("html")
                sourceTruncated = obj.optBoolean("truncated", false)
                sourceTotalLength = obj.optInt("totalLength", html.length)
                sourceLines = html.split('\n')
            }
        }
    }

    LaunchedEffect(pickedElementJson) {
        if (!pickedElementJson.isNullOrBlank()) {
            mode = ElementsMode.Inspector
            element = parseInspectedElement(pickedElementJson)
            matches = emptyList()
            onClearPickedElementJson()
        } else if (element == null) {
            inspectSelector("")
        }
    }

    LaunchedEffect(mode) {
        if (mode == ElementsMode.Source && sourceLines.isEmpty()) {
            loadSource()
        }
    }

    editingMode?.let { currentEdit ->
        GlassDialog(visible = true, onDismissRequest = { editingMode = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
                Text(stringResource(R.string.devtools_element_edit_title), color = colors.textPrimary, style = YuukaType.title)
                val editModeLabels = ElementEditMode.entries.associateWith { stringResource(it.labelRes) }
                GlassSegmentedPill(
                    options = ElementEditMode.entries,
                    selected = currentEdit,
                    labelOf = editModeLabels::getValue,
                    onSelect = { next ->
                        editingMode = next
                        editDraft = when (next) {
                            ElementEditMode.Text -> element?.text.orEmpty()
                            ElementEditMode.Html -> element?.outerHtml.orEmpty()
                            ElementEditMode.Style -> element?.attrs?.firstOrNull { it.first == "style" }?.second.orEmpty()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassTextField(
                    value = editDraft,
                    onValueChange = { editDraft = it },
                    placeholder = "",
                    singleLine = false,
                    maxLines = 8,
                    textStyle = MonoStyle,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    GlassButton(stringResource(R.string.common_cancel), { editingMode = null }, Modifier.weight(1f), GlassButtonTone.Tonal)
                    GlassButton(
                        stringResource(R.string.common_save),
                        {
                            applyEdit(currentEdit.jsKey, editDraft)
                            editingMode = null
                        },
                        Modifier.weight(1f),
                    )
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        val elementsModeLabels = ElementsMode.entries.associateWith { stringResource(it.labelRes) }
        GlassSegmentedPill(
            options = ElementsMode.entries,
            selected = mode,
            labelOf = elementsModeLabels::getValue,
            onSelect = { mode = it },
            modifier = Modifier.fillMaxWidth(),
        )

        if (mode == ElementsMode.Source) {
            val query = sourceSearch.trim()
            val matchCount = remember(sourceLines, query) {
                if (query.isEmpty()) 0 else sourceLines.count { it.contains(query, ignoreCase = true) }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                GlassTextField(
                    value = sourceSearch,
                    onValueChange = { sourceSearch = it },
                    placeholder = stringResource(R.string.devtools_source_search),
                    leadingIcon = YuukaIcons.Search,
                    modifier = Modifier.weight(1f),
                )
                if (query.isNotEmpty()) {
                    ValueChip(matchCount.toString(), tint = colors.accentSoft, textColor = colors.accent)
                }
                SmallRoundActionButton(YuukaIcons.Refresh, stringResource(R.string.common_refresh)) { loadSource() }
                SmallRoundActionButton(YuukaIcons.Copy, stringResource(R.string.devtools_source_copy_all)) {
                    copyToClipboard(context, sourceLines.joinToString("\n"))
                    onShowToast(context.getString(R.string.devtools_source_copied))
                }
            }
            if (sourceTruncated) {
                ValueChip(
                    text = stringResource(R.string.devtools_source_truncated, sourceTotalLength),
                    tint = colors.warning.copy(alpha = 0.16f),
                    textColor = colors.warning,
                )
            }
            if (sourceLines.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.devtools_source_empty), color = colors.textMuted, style = YuukaType.bodyMedium)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceSunken)
                        .border(0.75.dp, colors.divider, YuukaShapes.control),
                ) {
                    itemsIndexed(sourceLines) { idx, line ->
                        val matched = query.isNotEmpty() && line.contains(query, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (matched) colors.accentSoft else Color.Transparent)
                                .clickable {
                                    copyToClipboard(context, line)
                                    onShowToast(context.getString(R.string.devtools_copied))
                                }
                                .padding(horizontal = YuukaSpacing.sm, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                        ) {
                            Text(
                                text = (idx + 1).toString(),
                                color = colors.textMuted,
                                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                modifier = Modifier.width(34.dp),
                            )
                            Text(
                                text = line,
                                color = colors.textPrimary,
                                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            return
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clip(YuukaShapes.pill)
                    .background(colors.accent)
                    .clickable(role = Role.Button, onClick = onStartElementPicker)
                    .padding(horizontal = YuukaSpacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(YuukaIcons.Crosshair, null, tint = colors.onAccent, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.devtools_pick_element), color = colors.onAccent, style = YuukaType.label)
                }
            }
            GlassTextField(
                value = selectorInput,
                onValueChange = { selectorInput = it },
                placeholder = stringResource(R.string.devtools_selector_placeholder),
                textStyle = MonoStyle,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSelectorQuery() }),
                modifier = Modifier.weight(1f),
            )
            SmallRoundActionButton(YuukaIcons.Search, stringResource(R.string.devtools_search_action)) { runSelectorQuery() }
        }

        if (matches.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                ValueChip(stringResource(R.string.devtools_element_matches, matches.size))
                matches.forEach { ref ->
                    FilterChipPill(ref.label, element?.selector == ref.selector) {
                        inspectSelector(ref.selector)
                    }
                }
            }
        }

        val current = element
        if (current == null) {
            Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.devtools_no_element), color = colors.textMuted, style = YuukaType.bodyMedium)
            }
            return
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                current.path.forEach { node ->
                    FilterChipPill(node.label, node.selector == current.selector) {
                        inspectSelector(node.selector)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                ValueChip("${current.width}×${current.height}", tint = colors.accentSoft, textColor = colors.accent)
                FilterChipPill(stringResource(R.string.devtools_element_highlight), false) {
                    scope.launch {
                        evalJsUnwrapped(
                            onEvaluate,
                            "window.__yuukaDevTools && window.__yuukaDevTools.highlightSelector(${JSONObject.quote(current.selector)})",
                        )
                    }
                }
                FilterChipPill(stringResource(R.string.common_edit), false) {
                    editDraft = current.text
                    editingMode = ElementEditMode.Text
                }
                FilterChipPill(
                    stringResource(if (current.isHidden) R.string.devtools_element_show else R.string.devtools_element_hide),
                    current.isHidden,
                ) {
                    applyEdit("toggleHide", "")
                }
                FilterChipPill(stringResource(R.string.devtools_element_remove), false) {
                    applyEdit("remove", "")
                }
                FilterChipPill(stringResource(R.string.devtools_element_copy_html), false) {
                    copyToClipboard(context, current.outerHtml)
                    onShowToast(context.getString(R.string.devtools_html_copied))
                }
                FilterChipPill(stringResource(R.string.devtools_element_copy_selector), false) {
                    copyToClipboard(context, current.selector)
                    onShowToast(context.getString(R.string.devtools_selector_copied))
                }
            }

            if (current.styles.isNotEmpty()) {
                Text(stringResource(R.string.devtools_element_styles), color = colors.textSecondary, style = YuukaType.caption)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceElevated)
                        .padding(YuukaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    current.styles.forEach { (k, v) ->
                        Text("$k: $v", color = colors.textPrimary, style = MonoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (current.attrs.isNotEmpty()) {
                Text(stringResource(R.string.devtools_element_attrs), color = colors.textSecondary, style = YuukaType.caption)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceElevated)
                        .padding(YuukaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    current.attrs.forEach { (k, v) ->
                        Text(
                            "$k=\"$v\"",
                            color = colors.textPrimary,
                            style = MonoStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                copyToClipboard(context, v)
                                onShowToast(context.getString(R.string.devtools_copied))
                            },
                        )
                    }
                }
            }

            if (current.children.isNotEmpty()) {
                Text(stringResource(R.string.devtools_element_children), color = colors.textSecondary, style = YuukaType.caption)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    current.children.forEach { child ->
                        FilterChipPill(child.label, false) { inspectSelector(child.selector) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NetworkTabContent(
    entries: List<DevToolsNetworkEntry>,
    onClear: () -> Unit,
    onOpenInTab: (String) -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    var filter by remember { mutableStateOf(NetworkTypeFilter.All) }
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<DevToolsNetworkEntry?>(null) }
    var confirmingClear by remember { mutableStateOf(false) }

    if (confirmingClear) {
        DeleteConfirmDialog(
            title = stringResource(R.string.devtools_net_clear_title),
            name = pluralStringResource(R.plurals.devtools_net_clear_body, entries.size, entries.size),
            onDismiss = { confirmingClear = false },
            onConfirm = { confirmingClear = false; onClear() },
            confirmLabel = stringResource(R.string.common_clear),
        )
    }

    selected?.let { item ->
        GlassDialog(visible = true, onDismissRequest = { selected = null }, maxWidth = 520.dp) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    ValueChip(item.method, tint = colors.accentSoft, textColor = colors.accent)
                    ValueChip(item.status?.toString() ?: "—", tint = statusColor(item.status).copy(alpha = 0.16f), textColor = statusColor(item.status))
                    ValueChip(item.resourceType.uppercase(Locale.US))
                    item.durationMs?.let { ValueChip("${it}ms") }
                }
                SelectionContainer {
                    Text(item.url, color = colors.textPrimary, style = MonoStyle)
                }
                if (item.contentType.isNotBlank()) {
                    Text(item.contentType, color = colors.textMuted, style = YuukaType.caption)
                }
                if (item.requestBody.isNotBlank()) {
                    Text(stringResource(R.string.devtools_net_request_body), color = colors.textSecondary, style = YuukaType.caption)
                    Box(Modifier.fillMaxWidth().clip(YuukaShapes.control).background(colors.surfaceSunken).padding(YuukaSpacing.sm)) {
                        SelectionContainer { Text(item.requestBody, color = colors.textPrimary, style = MonoStyle) }
                    }
                }
                if (item.responsePreview.isNotBlank()) {
                    Text(stringResource(R.string.devtools_net_response_preview), color = colors.textSecondary, style = YuukaType.caption)
                    Box(Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(YuukaShapes.control).background(colors.surfaceSunken).verticalScroll(rememberScrollState()).padding(YuukaSpacing.sm)) {
                        SelectionContainer { Text(item.responsePreview, color = colors.textPrimary, style = MonoStyle) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                    GlassButton(stringResource(R.string.common_copy_link), {
                        copyToClipboard(context, item.url)
                        onShowToast(context.getString(R.string.common_link_copied))
                    }, Modifier.weight(1f), GlassButtonTone.Tonal)
                    GlassButton(stringResource(R.string.devtools_net_copy_curl), {
                        copyToClipboard(context, buildCurlCommand(item))
                        onShowToast(context.getString(R.string.devtools_curl_copied))
                    }, Modifier.weight(1f), GlassButtonTone.Tonal)
                    GlassButton(stringResource(R.string.devtools_open_in_tab), {
                        selected = null
                        onOpenInTab(item.url)
                    }, Modifier.weight(1f))
                }
            }
        }
    }

    val query = search.trim()
    val filtered = remember(entries, filter, query) {
        entries.asSequence()
            .filter { entry ->
                when (filter) {
                    NetworkTypeFilter.All -> true
                    NetworkTypeFilter.FetchXhr -> entry.resourceType == "fetch" || entry.resourceType == "xhr"
                    NetworkTypeFilter.Code -> entry.resourceType == "js" || entry.resourceType == "css"
                    NetworkTypeFilter.Images -> entry.resourceType == "img"
                    NetworkTypeFilter.Other -> entry.resourceType !in setOf("fetch", "xhr", "js", "css", "img")
                }
            }
            .filter { query.isEmpty() || it.url.contains(query, ignoreCase = true) }
            .toList()
            .asReversed()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                NetworkTypeFilter.entries.forEach { f ->
                    FilterChipPill(stringResource(f.labelRes), filter == f) { filter = f }
                }
            }
            if (entries.isNotEmpty()) {
                SmallRoundActionButton(YuukaIcons.Trash, stringResource(R.string.common_clear), colors.danger) { confirmingClear = true }
            }
        }

        GlassTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = stringResource(R.string.devtools_net_search),
            leadingIcon = YuukaIcons.Search,
            modifier = Modifier.fillMaxWidth(),
        )

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.devtools_net_empty), color = colors.textMuted, style = YuukaType.bodyMedium)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                itemsIndexed(filtered, key = { _, e -> e.id }) { index, entry ->
                    val stColor = statusColor(entry.status)
                    val path = remember(entry.url) {
                        entry.url.substringAfter("://").substringAfter('/', "/").take(90)
                    }
                    GroupedListRow(
                        index = index,
                        count = filtered.size,
                        onClick = { selected = entry },
                        contentPadding = PaddingValues(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        ) {
                            ValueChip(entry.status?.toString() ?: "…", tint = stColor.copy(alpha = 0.14f), textColor = stColor)
                            ValueChip(entry.method)
                            ValueChip(entry.resourceType.uppercase(Locale.US))
                            entry.durationMs?.let {
                                Text("${it}ms", color = colors.textMuted, style = YuukaType.caption)
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(path, color = colors.textPrimary, style = MonoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(extractDisplayHost(entry.url), color = colors.textMuted, style = YuukaType.caption, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StorageTabContent(
    webView: WebView?,
    pageUrl: String,
    onEvaluate: (String, (String?) -> Unit) -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(StorageKind.Cookies) }
    var search by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<StorageItem>>(emptyList()) }
    var editing by remember { mutableStateOf<StorageItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    var keyDraft by remember { mutableStateOf("") }
    var valueDraft by remember { mutableStateOf("") }
    var confirmingClear by remember { mutableStateOf(false) }

    val httpUrl = remember(pageUrl) { pageUrl.toHttpUrlOrNull() }

    fun reload() {
        when (kind) {
            StorageKind.Cookies -> {
                if (webView == null || httpUrl == null) {
                    items = emptyList()
                    return
                }
                val cm = webView.pageCookies()
                val rawList = if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
                    CookieManagerCompat.getCookieInfo(cm, pageUrl).mapNotNull { line ->
                        Cookie.parse(httpUrl, line)?.let { StorageItem(it.name, it.value) }
                    }
                } else {
                    cm.getCookie(pageUrl).orEmpty()
                        .split(';')
                        .mapNotNull { pair ->
                            val idx = pair.indexOf('=')
                            if (idx <= 0) null else StorageItem(pair.substring(0, idx).trim(), pair.substring(idx + 1).trim())
                        }
                }
                items = rawList.sortedBy { it.key }
            }
            StorageKind.Local, StorageKind.Session -> {
                val jsKind = if (kind == StorageKind.Session) "session" else "local"
                scope.launch {
                    val raw = evalJsUnwrapped(
                        onEvaluate,
                        "window.__yuukaDevTools && window.__yuukaDevTools.readStorage('$jsKind')",
                    ).orEmpty()
                    items = runCatching {
                        val arr = JSONArray(raw)
                        buildList {
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                add(StorageItem(obj.optString("k"), obj.optString("v")))
                            }
                        }
                    }.getOrDefault(emptyList())
                }
            }
        }
    }

    LaunchedEffect(kind, pageUrl, webView) { reload() }

    fun saveEntry(k: String, v: String) {
        val cleanKey = k.trim()
        if (cleanKey.isEmpty()) return
        when (kind) {
            StorageKind.Cookies -> {
                if (webView == null || httpUrl == null) return
                val cm = webView.pageCookies()
                cm.setCookie(pageUrl, "$cleanKey=$v; Path=/") {
                    cm.flush()
                    reload()
                }
            }
            StorageKind.Local, StorageKind.Session -> {
                val target = if (kind == StorageKind.Session) "sessionStorage" else "localStorage"
                scope.launch {
                    evalJsUnwrapped(onEvaluate, "$target.setItem(${JSONObject.quote(cleanKey)}, ${JSONObject.quote(v)})")
                    reload()
                }
            }
        }
    }

    fun deleteEntry(k: String) {
        when (kind) {
            StorageKind.Cookies -> {
                if (webView == null || httpUrl == null) return
                val cm = webView.pageCookies()
                cm.setCookie(pageUrl, "$k=; Max-Age=0; Path=/") {
                    cm.flush()
                    reload()
                }
            }
            StorageKind.Local, StorageKind.Session -> {
                val target = if (kind == StorageKind.Session) "sessionStorage" else "localStorage"
                scope.launch {
                    evalJsUnwrapped(onEvaluate, "$target.removeItem(${JSONObject.quote(k)})")
                    reload()
                }
            }
        }
    }

    fun clearAll() {
        when (kind) {
            StorageKind.Cookies -> {
                if (webView == null || httpUrl == null) return
                val cm = webView.pageCookies()
                val keys = items.map { it.key }
                if (keys.isEmpty()) return
                var remaining = keys.size
                keys.forEach { k ->
                    cm.setCookie(pageUrl, "$k=; Max-Age=0; Path=/") {
                        if (--remaining == 0) {
                            cm.flush()
                            reload()
                        }
                    }
                }
            }
            StorageKind.Local, StorageKind.Session -> {
                val target = if (kind == StorageKind.Session) "sessionStorage" else "localStorage"
                scope.launch {
                    evalJsUnwrapped(onEvaluate, "$target.clear()")
                    reload()
                }
            }
        }
    }

    if (confirmingClear) {
        DeleteConfirmDialog(
            title = stringResource(R.string.devtools_storage_clear_title, stringResource(kind.labelRes)),
            name = "${items.size}",
            onDismiss = { confirmingClear = false },
            onConfirm = { confirmingClear = false; clearAll() },
            confirmLabel = stringResource(R.string.common_clear),
        )
    }

    if (adding || editing != null) {
        GlassDialog(visible = true, onDismissRequest = { adding = false; editing = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
                Text(
                    stringResource(if (editing != null) R.string.devtools_storage_edit else R.string.devtools_storage_add),
                    color = colors.textPrimary,
                    style = YuukaType.title,
                )
                GlassTextField(
                    value = keyDraft,
                    onValueChange = { if (editing == null) keyDraft = it },
                    placeholder = stringResource(R.string.devtools_storage_key),
                    textStyle = MonoStyle,
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassTextField(
                    value = valueDraft,
                    onValueChange = { valueDraft = it },
                    placeholder = stringResource(R.string.devtools_storage_value),
                    singleLine = false,
                    maxLines = 6,
                    textStyle = MonoStyle,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    GlassButton(stringResource(R.string.common_cancel), { adding = false; editing = null }, Modifier.weight(1f), GlassButtonTone.Tonal)
                    GlassButton(stringResource(R.string.common_save), {
                        saveEntry(keyDraft, valueDraft)
                        adding = false
                        editing = null
                    }, Modifier.weight(1f), enabled = keyDraft.isNotBlank())
                }
            }
        }
    }

    if (httpUrl == null) {
        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.devtools_storage_unavailable), color = colors.textMuted, style = YuukaType.bodyMedium)
        }
        return
    }

    val query = search.trim()
    val filtered = remember(items, query) {
        if (query.isEmpty()) items else items.filter {
            it.key.contains(query, true) || it.value.contains(query, true)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        val storageKindLabels = StorageKind.entries.associateWith { stringResource(it.labelRes) }
        GlassSegmentedPill(
            options = StorageKind.entries,
            selected = kind,
            labelOf = storageKindLabels::getValue,
            onSelect = { kind = it },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            GlassTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = stringResource(R.string.devtools_storage_search),
                leadingIcon = YuukaIcons.Search,
                modifier = Modifier.weight(1f),
            )
            SmallRoundActionButton(YuukaIcons.Plus, stringResource(R.string.devtools_storage_add)) {
                keyDraft = ""
                valueDraft = ""
                adding = true
            }
            SmallRoundActionButton(YuukaIcons.Refresh, stringResource(R.string.common_refresh)) { reload() }
            if (items.isNotEmpty()) {
                SmallRoundActionButton(YuukaIcons.Trash, stringResource(R.string.common_clear), colors.danger) { confirmingClear = true }
            }
        }
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.devtools_storage_empty), color = colors.textMuted, style = YuukaType.bodyMedium)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                itemsIndexed(filtered, key = { i, item -> "${item.key}:$i" }) { index, item ->
                    GroupedListRow(
                        index = index,
                        count = filtered.size,
                        onClick = {
                            keyDraft = item.key
                            valueDraft = item.value
                            editing = item
                        },
                        contentPadding = PaddingValues(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.key, color = colors.accent, style = MonoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.value, color = colors.textPrimary, style = MonoStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            SmallRoundActionButton(YuukaIcons.Copy, stringResource(R.string.common_copy_link)) {
                                copyToClipboard(context, item.value)
                                onShowToast(context.getString(R.string.devtools_storage_copied))
                            }
                            Spacer(Modifier.width(4.dp))
                            SmallRoundActionButton(YuukaIcons.Trash, stringResource(R.string.common_delete), colors.danger) { deleteEntry(item.key) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Box(
        modifier = Modifier
            .clip(YuukaShapes.pill)
            .background(if (selected) colors.accentSoft else colors.surfaceElevated)
            .border(0.75.dp, if (selected) colors.accent else colors.divider, YuukaShapes.pill)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = if (selected) colors.accent else colors.textSecondary,
            style = YuukaType.caption,
            maxLines = 1,
        )
    }
}

@Composable
private fun statusColor(status: Int?): Color {
    val colors = LocalYuukaColors.current
    return when {
        status == null -> colors.textMuted
        status in 200..299 -> colors.success
        status in 300..399 -> colors.accent
        else -> colors.danger
    }
}

private fun buildCurlCommand(entry: DevToolsNetworkEntry): String {
    val escapedUrl = entry.url.replace("'", "'\\''")
    return buildString {
        append("curl -X ").append(entry.method).append(" '").append(escapedUrl).append("'")
        if (entry.requestBody.isNotBlank()) {
            val escapedBody = entry.requestBody.replace("'", "'\\''")
            append(" --data-raw '").append(escapedBody).append("'")
        }
    }
}
