package com.github.gbandszxc.yuuka.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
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
    onUpdateBookmark: suspend (id: String, title: String, url: String?, parentId: String?) -> Unit,
    onDeleteBookmark: suspend (id: String) -> Unit,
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
    var pendingDeleteFolder by remember { mutableStateOf<BookmarkEntity?>(null) }

    val byId = remember(bookmarks) { bookmarks.associateBy { it.id } }
    val breadcrumbPath = remember(bookmarks, currentFolderId) {
        buildBreadcrumbPath(currentFolderId, byId)
    }

    BackHandler(enabled = currentFolderId != null) {
        currentFolderId = currentFolderId?.let { byId[it]?.parentId }
    }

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

    val allFolders = remember(bookmarks) {
        bookmarks.filter { it.isFolder }.sortedBy { it.title.lowercase() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = "书签",
            onBack = onBack,
            actions = {
                GlassCircleButton(
                    icon = YuukaIcons.Folder,
                    contentDescription = "新建文件夹",
                    onClick = { showAddFolderDialog = true },
                )
                GlassCircleButton(
                    icon = YuukaIcons.Plus,
                    contentDescription = "添加书签",
                    onClick = { showAddBookmarkDialog = true },
                )
                Box {
                    GlassCircleButton(
                        icon = YuukaIcons.MenuDots,
                        contentDescription = "更多",
                        onClick = { showOverflowMenu = true },
                    )
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = colors.surfaceElevated,
                    ) {
                        DropdownMenuItem(
                            text = { Text("导入 HTML 书签", color = colors.textPrimary, style = YuukaType.bodyMedium) },
                            onClick = {
                                showOverflowMenu = false
                                importLauncher.launch(arrayOf("text/html", "application/xhtml+xml", "*/*"))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("导出 HTML 书签", color = colors.textPrimary, style = YuukaType.bodyMedium) },
                            onClick = {
                                showOverflowMenu = false
                                exportLauncher.launch("yuuka_bookmarks.html")
                            },
                        )
                    }
                }
            },
        )

        GlassTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "搜索书签或文件夹",
            leadingIcon = YuukaIcons.Search,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg),
            trailing = if (searchQuery.isNotEmpty()) {
                {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = "清空",
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(YuukaShapes.pill)
                            .clickable { searchQuery = "" },
                    )
                }
            } else {
                null
            },
        )

        if (searchQuery.isBlank()) {
            Spacer(Modifier.height(YuukaSpacing.sm))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = YuukaSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                ValueChip(
                    text = "全部书签",
                    tint = if (currentFolderId == null) colors.accentSoft else colors.surface,
                    textColor = if (currentFolderId == null) colors.accent else colors.textSecondary,
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .clickable { currentFolderId = null },
                )
                breadcrumbPath.forEachIndexed { idx, folder ->
                    Icon(
                        imageVector = YuukaIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    val isLast = idx == breadcrumbPath.lastIndex
                    ValueChip(
                        text = folder.title,
                        tint = if (isLast) colors.accentSoft else colors.surface,
                        textColor = if (isLast) colors.accent else colors.textSecondary,
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .clickable { currentFolderId = folder.id },
                    )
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
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = YuukaSpacing.lg,
                    end = YuukaSpacing.lg,
                    bottom = YuukaSpacing.xxl,
                ),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                items(visibleItems, key = { it.id }) { item ->
                    val childCount = remember(bookmarks, item.id) {
                        if (item.isFolder) bookmarks.count { it.parentId == item.id } else 0
                    }
                    GlassCard(
                        onClick = {
                            if (item.isFolder) {
                                searchQuery = ""
                                currentFolderId = item.id
                            } else {
                                item.url?.let(onOpenUrl)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(YuukaShapes.chip)
                                    .background(
                                        if (item.isFolder) colors.accentSoft else colors.surfaceElevated,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (item.isFolder) YuukaIcons.Folder else YuukaIcons.BookmarkFilled,
                                    contentDescription = null,
                                    tint = if (item.isFolder) colors.accent else colors.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(Modifier.width(YuukaSpacing.md))
                            Column(modifier = Modifier.weight(1f)) {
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
                                ValueChip(text = "$childCount")
                                Spacer(Modifier.width(YuukaSpacing.xs))
                            }
                            Icon(
                                imageVector = YuukaIcons.Edit,
                                contentDescription = "编辑",
                                tint = colors.textSecondary,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(YuukaShapes.pill)
                                    .clickable { editingItem = item }
                                    .padding(7.dp),
                            )
                            Icon(
                                imageVector = YuukaIcons.Trash,
                                contentDescription = "删除",
                                tint = colors.danger,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(YuukaShapes.pill)
                                    .clickable {
                                        if (item.isFolder && childCount > 0) {
                                            pendingDeleteFolder = item
                                        } else {
                                            scope.launch {
                                                onDeleteBookmark(item.id)
                                                onShowToast("已删除")
                                            }
                                        }
                                    }
                                    .padding(7.dp),
                            )
                        }
                    }
                }
                item {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }
    }

    if (showAddFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        GlassDialog(
            visible = true,
            onDismissRequest = { showAddFolderDialog = false },
        ) {
            Text("新建文件夹", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassTextField(
                value = folderName,
                onValueChange = { folderName = it },
                placeholder = "文件夹名称",
                leadingIcon = YuukaIcons.Folder,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    onClick = { showAddFolderDialog = false },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "创建",
                    onClick = {
                        val name = folderName.trim().ifEmpty { "新建文件夹" }
                        showAddFolderDialog = false
                        scope.launch {
                            onAddFolder(name, currentFolderId)
                            onShowToast("已创建文件夹")
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showAddBookmarkDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        GlassDialog(
            visible = true,
            onDismissRequest = { showAddBookmarkDialog = false },
        ) {
            Text("添加书签", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = "标题",
                leadingIcon = YuukaIcons.Bookmark,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(YuukaSpacing.sm))
            GlassTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "网址 (https://...)",
                leadingIcon = YuukaIcons.Globe,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    onClick = { showAddBookmarkDialog = false },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "保存",
                    enabled = url.trim().isNotEmpty(),
                    onClick = {
                        val cleanUrl = normalizeBookmarkUrl(url)
                        val cleanTitle = title.trim().ifEmpty { cleanUrl }
                        showAddBookmarkDialog = false
                        scope.launch {
                            onAddBookmark(cleanTitle, cleanUrl, currentFolderId)
                            onShowToast("已添加书签")
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    val targetEdit = editingItem
    if (targetEdit != null) {
        var title by remember(targetEdit.id) { mutableStateOf(targetEdit.title) }
        var url by remember(targetEdit.id) { mutableStateOf(targetEdit.url.orEmpty()) }
        var selectedParentId by remember(targetEdit.id) { mutableStateOf(targetEdit.parentId) }

        val excludedFolderIds = remember(targetEdit.id, bookmarks) {
            if (targetEdit.isFolder) collectDescendantIds(targetEdit.id, bookmarks) else emptySet()
        }
        val availableParents = remember(allFolders, excludedFolderIds) {
            allFolders.filter { it.id !in excludedFolderIds }
        }

        GlassDialog(
            visible = true,
            onDismissRequest = { editingItem = null },
        ) {
            Text(
                text = if (targetEdit.isFolder) "编辑文件夹" else "编辑书签",
                color = colors.textPrimary,
                style = YuukaType.headline,
            )
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = "名称",
                leadingIcon = if (targetEdit.isFolder) YuukaIcons.Folder else YuukaIcons.Bookmark,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!targetEdit.isFolder) {
                Spacer(Modifier.height(YuukaSpacing.sm))
                GlassTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = "网址",
                    leadingIcon = YuukaIcons.Globe,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(YuukaSpacing.md))
            Text("所在目录", color = colors.textSecondary, style = YuukaType.label)
            Spacer(Modifier.height(YuukaSpacing.xs))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 160.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                FolderChoiceRow(
                    title = "全部书签",
                    selected = selectedParentId == null,
                    onClick = { selectedParentId = null },
                )
                availableParents.forEach { folder ->
                    FolderChoiceRow(
                        title = folder.title,
                        selected = selectedParentId == folder.id,
                        onClick = { selectedParentId = folder.id },
                    )
                }
            }
            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    onClick = { editingItem = null },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "保存",
                    enabled = title.trim().isNotEmpty() && (targetEdit.isFolder || url.trim().isNotEmpty()),
                    onClick = {
                        val finalUrl = if (targetEdit.isFolder) null else normalizeBookmarkUrl(url)
                        val finalTitle = title.trim()
                        val finalParent = selectedParentId
                        editingItem = null
                        scope.launch {
                            onUpdateBookmark(targetEdit.id, finalTitle, finalUrl, finalParent)
                            onShowToast("已更新")
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    val folderToDelete = pendingDeleteFolder
    GlassDialog(
        visible = folderToDelete != null,
        onDismissRequest = { pendingDeleteFolder = null },
    ) {
        if (folderToDelete != null) {
            Text("删除文件夹", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))
            Text(
                text = "确定删除「${folderToDelete.title}」及其全部子书签？",
                color = colors.textSecondary,
                style = YuukaType.body,
            )
            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    onClick = { pendingDeleteFolder = null },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "删除",
                    tone = GlassButtonTone.Danger,
                    onClick = {
                        val id = folderToDelete.id
                        pendingDeleteFolder = null
                        scope.launch {
                            onDeleteBookmark(id)
                            onShowToast("已删除文件夹")
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FolderChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.control)
            .background(if (selected) colors.accentSoft else colors.surfaceSunken)
            .border(
                0.75.dp,
                if (selected) colors.accent else colors.divider,
                YuukaShapes.control,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = YuukaIcons.Folder,
            contentDescription = null,
            tint = if (selected) colors.accent else colors.textSecondary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(YuukaSpacing.sm))
        Text(
            text = title,
            color = if (selected) colors.accent else colors.textPrimary,
            style = YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = YuukaIcons.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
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

private fun collectDescendantIds(
    rootId: String,
    all: List<BookmarkEntity>,
): Set<String> {
    val byParent = all.groupBy { it.parentId }
    val visited = HashSet<String>()
    val queue = ArrayDeque<String>()
    queue.addLast(rootId)
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        if (!visited.add(current)) continue
        byParent[current].orEmpty().forEach { child ->
            if (child.isFolder) queue.addLast(child.id)
        }
    }
    return visited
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
