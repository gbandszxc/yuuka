package com.github.gbandszxc.yuuka.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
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
import com.github.gbandszxc.yuuka.ui.components.EmptyListCard
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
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
    backEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val scope = rememberCoroutineScope()

    var currentFolderId by rememberSaveable { mutableStateOf(initialFolderId) }
    var folderDirection by remember { mutableIntStateOf(1) }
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
    val showPath = !selecting && currentFolderId != null && searchQuery.isBlank()

    LaunchedEffect(byId) {
        if (currentFolderId != null && byId[currentFolderId]?.isFolder != true) currentFolderId = null
        selectedIds = selectedIds.intersect(byId.keys)
    }

    fun back() {
        when {
            selecting -> selectedIds = emptySet()
            searchQuery.isNotEmpty() -> searchQuery = ""
            currentFolderId != null -> {
                folderDirection = -1
                currentFolderId = byId[currentFolderId]?.parentId
            }
            else -> onBack()
        }
    }

    BackHandler(enabled = backEnabled && (selecting || searchQuery.isNotEmpty() || currentFolderId != null)) { back() }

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
                    onShowToast(context.getString(R.string.toast_bookmarks_unreadable))
                } else {
                    val count = onImportHtml(html, currentFolderId)
                    onShowToast(
                        if (count > 0) {
                            context.resources.getQuantityString(R.plurals.toast_bookmarks_imported, count, count)
                        } else {
                            context.getString(R.string.toast_bookmarks_no_valid)
                        },
                    )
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
                onShowToast(
                    if (ok) {
                        context.getString(R.string.toast_bookmarks_exported)
                    } else {
                        context.getString(R.string.toast_bookmarks_export_failed)
                    },
                )
            }
        }
    }

    val visibleItems = remember(bookmarks, currentFolderId, searchQuery) {
        val q = searchQuery.trim()
        val list = if (q.isNotEmpty()) {
            bookmarks.filter {
                it.title.contains(q, ignoreCase = true) || (it.url?.contains(q, ignoreCase = true) == true)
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
            title = stringResource(R.string.common_bookmarks),
            onBack = ::back,
            actions = {
                if (!selecting) {
                    GlassCircleButton(
                        YuukaIcons.Folder,
                        stringResource(R.string.bookmark_new_folder),
                        { showAddFolderDialog = true },
                    )
                    GlassCircleButton(
                        YuukaIcons.Plus,
                        stringResource(R.string.bookmark_add),
                        { showAddBookmarkDialog = true },
                    )
                }
                if (!selecting || visibleItems.any { it.isFolder }) Box {
                    GlassCircleButton(
                        YuukaIcons.MenuDots,
                        stringResource(R.string.common_more),
                        { showOverflowMenu = true },
                    )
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
                                text = { Text(stringResource(R.string.bookmark_all_folders), color = colors.textPrimary) },
                                onClick = {
                                    showOverflowMenu = false
                                    selectedIds = if (checked) selectedIds - folders else selectedIds + folders
                                },
                            )
                        }
                        if (!selecting) {
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.bookmark_import_html_menu), color = colors.textPrimary)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    importLauncher.launch(arrayOf("text/html", "application/xhtml+xml", "*/*"))
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.bookmark_export_html_menu), color = colors.textPrimary)
                                },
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
            Column(Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.lg)) {
                GlassTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = stringResource(R.string.bookmark_search_placeholder),
                    leadingIcon = YuukaIcons.Search,
                    modifier = Modifier.fillMaxWidth(),
                    floating = true,
                    trailing = if (searchQuery.isNotEmpty()) {
                        {
                            Icon(
                                imageVector = YuukaIcons.Close,
                                contentDescription = stringResource(R.string.common_clear),
                                tint = colors.textMuted,
                                modifier = Modifier.size(32.dp).clip(YuukaShapes.pill)
                                    .clickable { searchQuery = "" }.padding(6.dp),
                            )
                        }
                    } else null,
                )
                if (showPath) {
                    FolderPath(currentFolderId, byId, Modifier.padding(top = YuukaSpacing.xs)) {
                         folderDirection = -1
                         currentFolderId = it
                    }
                }
            }
        }
        Spacer(Modifier.height(if (showPath) YuukaSpacing.xs else YuukaSpacing.md))

        AnimatedContent(
            targetState = currentFolderId,
            transitionSpec = {
                val enterFrom = if (folderDirection > 0) 1 else -1
                (fadeIn(motion.effectsTween(160)) + slideInHorizontally(
                    animationSpec = motion.spatialSpring<IntOffset>(),
                    initialOffsetX = { enterFrom * it / 2 },
                )) togetherWith (fadeOut(motion.effectsTween(140)) + slideOutHorizontally(
                    animationSpec = motion.spatialSpring<IntOffset>(),
                    targetOffsetX = { -enterFrom * it / 2 },
                ))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "bookmark-folder",
        ) { targetFolderId ->
        val paneItems = remember(bookmarks, targetFolderId, searchQuery) {
            val q = searchQuery.trim()
            val list = if (q.isNotEmpty()) {
                bookmarks.filter {
                    it.title.contains(q, ignoreCase = true) || (it.url?.contains(q, ignoreCase = true) == true)
                }
            } else {
                bookmarks.filter { it.parentId == targetFolderId }
            }
            list.sortedWith(
                compareByDescending<BookmarkEntity> { it.isFolder }
                    .thenBy { it.position }
                    .thenBy { it.createdAt },
            )
        }
        Column(modifier = Modifier.fillMaxSize()) {
        if (paneItems.isEmpty()) {
            EmptyListCard(
                YuukaIcons.Bookmark,
                if (searchQuery.isNotBlank()) {
                    stringResource(R.string.bookmark_no_matches)
                } else {
                    stringResource(R.string.bookmark_folder_empty)
                },
                Modifier.padding(horizontal = YuukaSpacing.lg),
            ) {
                if (searchQuery.isBlank()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        GlassButton(
                            text = stringResource(R.string.bookmark_add),
                            leadingIcon = YuukaIcons.Plus,
                            onClick = { showAddBookmarkDialog = true },
                        )
                        GlassButton(
                            text = stringResource(R.string.bookmark_import_html_button),
                            tone = GlassButtonTone.Tonal,
                            onClick = {
                                importLauncher.launch(arrayOf("text/html", "application/xhtml+xml", "*/*"))
                            },
                        )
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
                itemsIndexed(paneItems, key = { _, item -> item.id }) { index, item ->
                    val checked = item.id in selectedIds
                    var menuOpen by remember { mutableStateOf(false) }
                    GroupedListRow(index, paneItems.size, contentPadding = PaddingValues(0.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .semantics { if (selecting) selected = checked }
                                .combinedClickable(
                                    onLongClickLabel = stringResource(R.string.bookmark_select_mode),
                                    onLongClick = { selectedIds = selectedIds + item.id },
                                    onClick = {
                                        when {
                                            selecting -> selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                                             item.isFolder -> {
                                                searchQuery = ""
                                                 folderDirection = 1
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
                                contentDescription = if (item.isFolder) {
                                    stringResource(R.string.bookmark_folder_desc)
                                } else {
                                    stringResource(R.string.common_bookmarks)
                                },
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
                                        color = colors.textSecondary,
                                        style = YuukaType.label,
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
                                        YuukaIcons.MenuDots,
                                        stringResource(R.string.common_more_actions),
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
                                            text = { Text(stringResource(R.string.common_edit), color = colors.textPrimary) },
                                            onClick = { menuOpen = false; editingItem = item },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.bookmark_move_to), color = colors.textPrimary) },
                                            onClick = { menuOpen = false; pendingMove = setOf(item.id) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.common_delete), color = colors.danger) },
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
                    Icon(YuukaIcons.Folder, stringResource(R.string.bookmark_move_to), tint = colors.accent, modifier = Modifier.size(48.dp)
                        .clip(YuukaShapes.pill).clickable { pendingMove = selectedIds }.padding(13.dp))
                    Icon(YuukaIcons.Trash, stringResource(R.string.common_delete), tint = colors.danger, modifier = Modifier.size(48.dp)
                        .clip(YuukaShapes.pill).clickable { pendingDelete = selectedIds }.padding(13.dp))
                    Icon(YuukaIcons.Close, stringResource(R.string.bookmark_exit_selection), tint = colors.textSecondary, modifier = Modifier.size(48.dp)
                        .clip(YuukaShapes.pill).clickable { selectedIds = emptySet() }.padding(13.dp))
                }
            }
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
                edit != null -> if (isFolder) {
                    stringResource(R.string.bookmark_edit_folder)
                } else {
                    stringResource(R.string.bookmark_edit_bookmark)
                }
                isFolder -> stringResource(R.string.bookmark_new_folder)
                else -> stringResource(R.string.bookmark_add)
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
                        onShowToast(
                            if (ok) {
                                context.getString(R.string.bookmark_updated)
                            } else {
                                context.getString(R.string.bookmark_save_changed)
                            },
                        )
                    } else if (url == null) {
                        onAddFolder(title, parentId)
                        onShowToast(context.getString(R.string.toast_folder_created))
                    } else {
                        onAddBookmark(title, url, parentId)
                        onShowToast(context.getString(R.string.toast_bookmark_added))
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
                    onShowToast(
                        if (ok) {
                            val target = byId[destination]?.title
                                ?: context.getString(R.string.bookmark_all)
                            context.getString(R.string.toast_bookmark_moved_to, target)
                        } else {
                            context.getString(R.string.bookmark_save_changed)
                        },
                    )
                }
            },
        )
    }

    if (pendingDelete.isNotEmpty()) {
        val ids = pendingDelete
        val includesFolder = ids.any { byId[it]?.isFolder == true }
        DeleteConfirmDialog(
            title = if (includesFolder) {
                stringResource(R.string.bookmark_delete_confirm_folder)
            } else {
                stringResource(R.string.bookmark_delete_confirm_bookmark)
            },
            name = byId[ids.singleOrNull()]?.title
                ?: stringResource(R.string.common_selected_count, ids.size),
            onDismiss = { pendingDelete = emptySet() },
            onConfirm = {
                pendingDelete = emptySet()
                selectedIds = emptySet()
                scope.launch {
                    onDeleteBookmarks(ids)
                    onShowToast(context.getString(R.string.toast_deleted))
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
    val homeLabel = stringResource(R.string.common_home)
    val bookmarkLabel = stringResource(R.string.common_bookmarks)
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
                    labelOf = { if (it) homeLabel else bookmarkLabel },
                    onSelect = { home = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            GlassTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = if (isFolder) {
                    stringResource(R.string.bookmark_name_placeholder)
                } else {
                    stringResource(R.string.bookmark_title_placeholder)
                },
                leadingIcon = if (isFolder) YuukaIcons.Folder else YuukaIcons.Bookmark,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!isFolder) {
                GlassTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = stringResource(R.string.bookmark_url_placeholder),
                    leadingIcon = YuukaIcons.Globe,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!home) {
                SettingActionRow(
                    icon = YuukaIcons.Folder,
                    title = (listOf(stringResource(R.string.bookmark_all)) + path.map { it.title })
                        .joinToString(" / "),
                    onClick = { picking = true },
                )
            }
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            GlassButton(
                stringResource(R.string.common_cancel),
                onDismiss,
                Modifier.weight(1f),
                tone = GlassButtonTone.Tonal,
            )
            GlassButton(
                text = stringResource(R.string.common_save),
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
        Text(
            if (isMove) stringResource(R.string.bookmark_move_to) else stringResource(R.string.bookmark_select_folder),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )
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
            GlassButton(
                stringResource(R.string.common_cancel),
                onDismiss,
                Modifier.weight(1f),
                tone = GlassButtonTone.Tonal,
            )
            GlassButton(
                text = if (isMove) {
                    stringResource(R.string.bookmark_move_here)
                } else {
                    stringResource(R.string.bookmark_select_here)
                },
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
                text = folder?.title ?: stringResource(R.string.bookmark_all),
                color = if (folderId == folder?.id) colors.accent else colors.textSecondary,
                style = YuukaType.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 210.dp).clip(YuukaShapes.pill)
                    .clickable { onSelect(folder?.id) }.padding(YuukaSpacing.sm, 10.dp),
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
