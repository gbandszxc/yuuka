package com.github.gbandszxc.yuuka.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import com.github.gbandszxc.yuuka.ui.components.SelectionBar
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.bookmark.bookmarkSubtree
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BookmarksScreen(
    bookmarks: List<BookmarkEntity>,
    initialFolderId: String? = null,
    onOpenUrl: (String) -> Unit,
    onAddBookmark: suspend (title: String, url: String, parentId: String?) -> Unit,
    onAddFolder: suspend (title: String, parentId: String?) -> Unit,
    onUpdateBookmark: suspend (id: String, title: String, url: String?, parentId: String?) -> Boolean,
    onMoveBookmarks: suspend (ids: Set<String>, parentId: String?) -> Boolean,
    onDeleteBookmarks: suspend (ids: Set<String>) -> Unit,
    onImportHtml: suspend (html: String, targetParentId: String?) -> Int,
    onExportHtml: suspend () -> String,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()

    var currentFolderId by rememberSaveable { mutableStateOf(initialFolderId) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showOverflowMenu by remember { mutableStateOf(false) }

    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var showAddFolderDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<BookmarkEntity?>(null) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var pendingMove by remember { mutableStateOf(emptySet<String>()) }
    var pendingDelete by remember { mutableStateOf(emptySet<String>()) }
    val byId = remember(bookmarks) { bookmarks.associateBy { it.id } }
    val childCounts = remember(bookmarks) { bookmarks.groupingBy { it.parentId }.eachCount() }
    val selecting = selectedIds.isNotEmpty()

    LaunchedEffect(byId) {
        if (currentFolderId != null && byId[currentFolderId]?.isFolder != true) currentFolderId = null
        selectedIds = selectedIds.intersect(byId.keys)
    }

    fun back() {
        when {
            selecting -> selectedIds = emptySet()
            searchQuery.isNotEmpty() -> searchQuery = ""
            currentFolderId != null -> currentFolderId = byId[currentFolderId]?.parentId
            else -> onBack()
        }
    }

    BackHandler(enabled = selecting || searchQuery.isNotEmpty() || currentFolderId != null) { back() }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val html = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (html.isNullOrBlank()) {
                    onShowToast("无法读取书签文件")
                } else {
                    val count = onImportHtml(html, currentFolderId)
                    onShowToast(if (count > 0) "已导入 $count 条书签" else "未解析到有效书签")
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/html"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val html = onExportHtml()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(html)
                        }
                        true
                    }.getOrDefault(false)
                }
                onShowToast(if (ok) "书签已导出" else "导出失败")
            }
        }
    }

    val visibleItems = remember(bookmarks, currentFolderId, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val list = if (q.isNotEmpty()) {
            bookmarks.filter {
                it.title.lowercase().contains(q) || (it.url?.lowercase()?.contains(q) == true)
            }
        } else {
            bookmarks.filter { it.parentId == currentFolderId }
        }
        list.sortedWith(
            compareByDescending<BookmarkEntity> { it.isFolder }
                .thenBy { it.position }
                .thenBy { it.createdAt },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = "书签",
            onBack = ::back,
            actions = {
                if (!selecting) {
                    GlassCircleButton(YuukaIcons.Folder, "新建文件夹", { showAddFolderDialog = true })
                    GlassCircleButton(YuukaIcons.Plus, "添加书签", { showAddBookmarkDialog = true })
                }
                if (!selecting || visibleItems.any { it.isFolder }) Box {
                    GlassCircleButton(YuukaIcons.MenuDots, "更多", { showOverflowMenu = true })
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = colors.surfaceElevated,
                    ) {
                        val folders = visibleItems.filter { it.isFolder }.mapTo(mutableSetOf()) { it.id }
                        if (selecting && folders.isNotEmpty()) {
                            val checked = selectedIds.containsAll(folders)
                            DropdownMenuItem(
                                leadingIcon = { Checkbox(checked, onCheckedChange = null) },
                                text = { Text("全部文件夹", color = colors.textPrimary) },
                                onClick = {
                                    showOverflowMenu = false
                                    selectedIds = if (checked) selectedIds - folders else selectedIds + folders
                                },
                            )
                        }
                        if (!selecting) {
                            DropdownMenuItem(
                                text = { Text("导入 HTML 书签", color = colors.textPrimary) },
                                onClick = {
                                    showOverflowMenu = false
                                    importLauncher.launch(arrayOf("text/html", "application/xhtml+xml", "*/*"))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("导出 HTML 书签", color = colors.textPrimary) },
                                onClick = {
                                    showOverflowMenu = false
                                    exportLauncher.launch("yuuka_bookmarks.html")
                                },
                            )
                        }
                    }
                }
            },
        )

        if (!selecting) {
            GlassTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "搜索书签或文件夹",
                leadingIcon = YuukaIcons.Search,
                modifier = Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.lg),
                trailing = if (searchQuery.isNotEmpty()) {
                    {
                        Icon(
                            imageVector = YuukaIcons.Close,
                            contentDescription = "清空",
                            tint = colors.textMuted,
                            modifier = Modifier.size(32.dp).clip(YuukaShapes.pill)
                                .clickable { searchQuery = "" }.padding(6.dp),
                        )
                    }
                } else null,
            )
            if (searchQuery.isBlank()) {
                Spacer(Modifier.height(YuukaSpacing.sm))
                FolderPath(currentFolderId, byId, Modifier.padding(horizontal = YuukaSpacing.lg)) {
                    currentFolderId = it
                }
            }
        }
        Spacer(Modifier.height(YuukaSpacing.md))

        if (visibleItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(YuukaSpacing.xxl),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Bookmark,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = if (searchQuery.isNotBlank()) "无匹配书签" else "当前目录为空",
                        color = colors.textSecondary,
                        style = YuukaType.title,
                    )
                    if (searchQuery.isBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                            GlassButton(
                                text = "添加书签",
                                leadingIcon = YuukaIcons.Plus,
                                onClick = { showAddBookmarkDialog = true },
                            )
                            GlassButton(
                                text = "导入 HTML",
                                tone = GlassButtonTone.Tonal,
                                onClick = {
                                    importLauncher.launch(arrayOf("text/html", "application/xhtml+xml", "*/*"))
                                },
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = YuukaSpacing.lg,
                    end = YuukaSpacing.lg,
                    bottom = YuukaSpacing.xxl,
                ),
            ) {
                itemsIndexed(visibleItems, key = { _, item -> item.id }) { index, item ->
                    val checked = item.id in selectedIds
                    var menuOpen by remember { mutableStateOf(false) }
                    GroupedListRow(index, visibleItems.size, contentPadding = PaddingValues(0.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .semantics { if (selecting) selected = checked }
                                .combinedClickable(
                                    onLongClickLabel = "多选",
                                    onLongClick = { selectedIds = selectedIds + item.id },
                                    onClick = {
                                        when {
                                            selecting -> selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                                            item.isFolder -> {
                                                searchQuery = ""
                                                currentFolderId = item.id
                                            }
                                            else -> item.url?.let(onOpenUrl)
                                        }
                                    },
                                )
                                .padding(end = YuukaSpacing.xs)
                                .heightIn(min = 60.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (selecting) {
                                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                    Checkbox(checked, onCheckedChange = null)
                                }
                            } else {
                                Spacer(Modifier.width(YuukaSpacing.lg))
                            }
                            Icon(
                                imageVector = if (item.isFolder) YuukaIcons.Folder else YuukaIcons.Bookmark,
                                contentDescription = if (item.isFolder) "文件夹" else "书签",
                                tint = if (item.isFolder) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(YuukaSpacing.md))
                            Column(modifier = Modifier.weight(1f).padding(vertical = YuukaSpacing.sm)) {
                                Text(
                                    text = item.title,
                                    color = colors.textPrimary,
                                    style = YuukaType.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!item.isFolder && !item.url.isNullOrBlank()) {
                                    Text(
                                        text = item.url,
                                        color = colors.textMuted,
                                        style = YuukaType.caption,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (item.isFolder) {
                                Text(
                                    text = (childCounts[item.id] ?: 0).toString(),
                                    style = YuukaType.label,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = YuukaSpacing.sm),
                                )
                            }
                            if (!selecting) {
                                Box {
                                    Icon(
                                        YuukaIcons.MenuDots, "更多操作",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(48.dp).clip(YuukaShapes.pill)
                                            .clickable { menuOpen = true }.padding(14.dp),
                                    )
                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                        containerColor = colors.surfaceElevated,
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("编辑", color = colors.textPrimary) },
                                            onClick = { menuOpen = false; editingItem = item },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("移动到", color = colors.textPrimary) },
                                            onClick = { menuOpen = false; pendingMove = setOf(item.id) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("删除", color = colors.danger) },
                                            onClick = { menuOpen = false; pendingDelete = setOf(item.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (!selecting) item { Spacer(Modifier.navigationBarsPadding()) }
            }
            if (selecting) {
                SelectionBar(
                    selected = selectedIds.size,
                    total = visibleItems.size,
                    onSelect = { all ->
                        selectedIds = if (all) visibleItems.mapTo(mutableSetOf()) { it.id } else emptySet()
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding()
                        .widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                ) {
                    Icon(YuukaIcons.Folder, "移动到", tint = colors.accent, modifier = Modifier.size(48.dp)
                        .clip(YuukaShapes.pill).clickable { pendingMove = selectedIds }.padding(13.dp))
                    Icon(YuukaIcons.Trash, "删除", tint = colors.danger, modifier = Modifier.size(48.dp)
                        .clip(YuukaShapes.pill).clickable { pendingDelete = selectedIds }.padding(13.dp))
                    Icon(YuukaIcons.Close, "退出多选", tint = colors.textSecondary, modifier = Modifier.size(48.dp)
                        .clip(YuukaShapes.pill).clickable { selectedIds = emptySet() }.padding(13.dp))
                }
            }
        }
    }

    val edit = editingItem
    if (edit != null || showAddBookmarkDialog || showAddFolderDialog) {
        val isFolder = edit?.isFolder ?: showAddFolderDialog
        fun dismiss() {
            showAddBookmarkDialog = false
            showAddFolderDialog = false
            editingItem = null
        }
        BookmarkEditor(
            heading = when {
                edit != null -> if (isFolder) "编辑文件夹" else "编辑书签"
                isFolder -> "新建文件夹"
                else -> "添加书签"
            },
            bookmarks = bookmarks,
            initialTitle = edit?.title.orEmpty(),
            initialUrl = if (isFolder) null else edit?.url.orEmpty(),
            initialParent = if (edit != null) edit.parentId else currentFolderId,
            itemId = edit?.id,
            onDismiss = ::dismiss,
            onSave = { title, url, parentId ->
                dismiss()
                scope.launch {
                    if (edit != null) {
                        val ok = onUpdateBookmark(edit.id, title, url, parentId)
                        onShowToast(if (ok) "已更新" else "书签或目标目录已变更")
                    } else if (url == null) {
                        onAddFolder(title, parentId)
                        onShowToast("已创建文件夹")
                    } else {
                        onAddBookmark(title, url, parentId)
                        onShowToast("已添加书签")
                    }
                }
            },
        )
    }

    if (pendingMove.isNotEmpty()) {
        val ids = pendingMove
        val parent = ids.firstNotNullOfOrNull { byId[it] }?.parentId
        FolderPicker(
            bookmarks = bookmarks,
            initialParent = parent,
            excluded = ids,
            isMove = true,
            onDismiss = { pendingMove = emptySet() },
            onSelect = { destination ->
                pendingMove = emptySet()
                selectedIds = emptySet()
                scope.launch {
                    val ok = onMoveBookmarks(ids, destination)
                    onShowToast(if (ok) "已移动到${byId[destination]?.title ?: "全部书签"}" else "书签或目标目录已变更")
                }
            },
        )
    }

    if (pendingDelete.isNotEmpty()) {
        val ids = pendingDelete
        val includesFolder = ids.any { byId[it]?.isFolder == true }
        DeleteConfirmDialog(
            title = if (includesFolder) "删除所选项及文件夹内全部内容？" else "删除书签？",
            name = byId[ids.singleOrNull()]?.title ?: "已选 ${ids.size} 项",
            onDismiss = { pendingDelete = emptySet() },
            onConfirm = {
                pendingDelete = emptySet()
                selectedIds = emptySet()
                scope.launch {
                    onDeleteBookmarks(ids)
                    onShowToast("已删除")
                }
            },
        )
    }
}

@Composable
internal fun BookmarkEditor(
    heading: String,
    bookmarks: List<BookmarkEntity>,
    initialTitle: String,
    initialUrl: String?,
    initialParent: String?,
    itemId: String?,
    onDismiss: () -> Unit,
    onSave: (String, String?, String?) -> Unit,
    onAddHome: ((String, String) -> Unit)? = null,
) {
    val colors = LocalYuukaColors.current
    val isFolder = initialUrl == null
    var title by remember { mutableStateOf(initialTitle) }
    var url by remember { mutableStateOf(initialUrl.orEmpty()) }
    var parent by remember { mutableStateOf(initialParent) }
    var home by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val path = remember(bookmarks, parent) {
        buildBreadcrumbPath(parent, bookmarks.associateBy { it.id })
    }
    if (picking) {
        FolderPicker(
            bookmarks = bookmarks,
            initialParent = parent,
            excluded = setOfNotNull(itemId),
            isMove = false,
            onDismiss = { picking = false },
            onSelect = {
                parent = it
                picking = false
            },
        )
        return
    }
    GlassDialog(visible = true, onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(heading, color = colors.textPrimary, style = YuukaType.headline, modifier = Modifier.weight(1f))
            }
            if (onAddHome != null) {
                GlassSegmentedPill(
                    options = listOf(false, true),
                    selected = home,
                    labelOf = { if (it) "主页" else "书签" },
                    onSelect = { home = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            GlassTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = if (isFolder) "文件夹名称" else "标题",
                leadingIcon = if (isFolder) YuukaIcons.Folder else YuukaIcons.Bookmark,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!isFolder) {
                GlassTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = "网址",
                    leadingIcon = YuukaIcons.Globe,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!home) {
                SettingActionRow(
                    icon = YuukaIcons.Folder,
                    title = (listOf("全部书签") + path.map { it.title }).joinToString(" / "),
                    onClick = { picking = true },
                )
            }
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            GlassButton("取消", onDismiss, Modifier.weight(1f), tone = GlassButtonTone.Tonal)
            GlassButton(
                text = "保存",
                enabled = (if (isFolder) title.isNotBlank() else url.isNotBlank()) &&
                    (home || parent == null || path.lastOrNull()?.isFolder == true),
                modifier = Modifier.weight(1f),
                onClick = {
                    val cleanUrl = when {
                        isFolder -> null
                        url == initialUrl -> url
                        else -> normalizeBookmarkUrl(url)
                    }
                    val name = title.trim().ifEmpty { cleanUrl.orEmpty() }
                    if (home && cleanUrl != null) onAddHome?.invoke(title.trim(), cleanUrl)
                    else onSave(name, cleanUrl, parent)
                },
            )
        }
    }
}

@Composable
private fun FolderPicker(
    bookmarks: List<BookmarkEntity>,
    initialParent: String?,
    excluded: Set<String>,
    isMove: Boolean,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val byId = remember(bookmarks) { bookmarks.associateBy { it.id } }
    val blocked = remember(bookmarks, excluded) { bookmarks.bookmarkSubtree(excluded) }
    var folder by remember { mutableStateOf(initialParent.takeUnless { it in blocked }) }
    val children = remember(bookmarks, folder, blocked) {
        bookmarks.filter { it.isFolder && it.parentId == folder && it.id !in blocked }
    }
    GlassDialog(visible = true, onDismissRequest = onDismiss) {
        Text(if (isMove) "移动到" else "选择文件夹", color = colors.textPrimary, style = YuukaType.headline)
        FolderPath(folder, byId) { folder = it }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 300.dp)) {
            itemsIndexed(children, key = { _, item -> item.id }) { index, child ->
                GroupedListRow(index, children.size, contentPadding = PaddingValues(0.dp)) {
                    SettingActionRow(YuukaIcons.Folder, child.title, { folder = child.id })
                }
            }
        }
        Spacer(Modifier.height(YuukaSpacing.lg))
        Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            GlassButton("取消", onDismiss, Modifier.weight(1f), tone = GlassButtonTone.Tonal)
            GlassButton(
                text = if (isMove) "移到此处" else "选择此处",
                onClick = { onSelect(folder) },
                modifier = Modifier.weight(1f),
                enabled = (folder == null || (byId[folder]?.isFolder == true && folder !in blocked)) &&
                    (!isMove || excluded.any { byId[it]?.parentId != folder }),
            )
        }
    }
}

@Composable
private fun FolderPath(
    folderId: String?,
    byId: Map<String, BookmarkEntity>,
    modifier: Modifier = Modifier,
    onSelect: (String?) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val path = remember(folderId, byId) { listOf(null) + buildBreadcrumbPath(folderId, byId) }
    val scroll = rememberScrollState()
    LaunchedEffect(folderId, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(scroll),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        path.forEach { folder ->
            if (folder != null) Icon(YuukaIcons.ChevronRight, null, Modifier.size(14.dp), tint = colors.textMuted)
            Text(
                text = folder?.title ?: "全部书签",
                color = if (folderId == folder?.id) colors.accent else colors.textSecondary,
                style = YuukaType.bodyMedium,
                maxLines = 1,
                modifier = Modifier.clip(YuukaShapes.control)
                    .clickable { onSelect(folder?.id) }.padding(YuukaSpacing.sm, YuukaSpacing.md),
            )
        }
    }
}

private fun buildBreadcrumbPath(
    folderId: String?,
    byId: Map<String, BookmarkEntity>,
): List<BookmarkEntity> {
    if (folderId == null) return emptyList()
    val result = ArrayList<BookmarkEntity>()
    val visited = HashSet<String>()
    var cursor: String? = folderId
    while (cursor != null && visited.add(cursor)) {
        val node = byId[cursor] ?: break
        result.add(node)
        cursor = node.parentId
    }
    return result.asReversed()
}

private fun normalizeBookmarkUrl(raw: String): String {
    val trimmed = raw.trim()
    val lower = trimmed.lowercase()
    return if (lower.startsWith("http://") || lower.startsWith("https://")) {
        trimmed
    } else {
        "https://$trimmed"
    }
}
