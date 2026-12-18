package com.github.gbandszxc.yuuka.data.bookmark

import com.github.gbandszxc.yuuka.data.db.BookmarkEntity

internal fun List<BookmarkEntity>.bookmarkSubtree(ids: Set<String>): Set<String> {
    val children = groupBy { it.parentId }
    val visited = HashSet<String>()
    val queue = ArrayDeque(ids)
    while (queue.isNotEmpty()) {
        val id = queue.removeFirst()
        if (visited.add(id)) children[id]?.forEach { queue.addLast(it.id) }
    }
    return visited
}

internal fun List<BookmarkEntity>.planBookmarkMove(
    ids: Set<String>,
    parentId: String?,
    now: Long,
): List<BookmarkEntity>? {
    val selected = filter { it.id in ids }
    if (selected.isEmpty() || selected.size != ids.size) return null
    if (parentId != null && none { it.id == parentId && it.isFolder }) return null
    val subtree = bookmarkSubtree(ids)
    if (parentId in subtree) return null
    var next = (filter { it.parentId == parentId }.maxOfOrNull { it.position } ?: -1) + 1
    return selected.filter { it.parentId !in subtree }.map {
        it.copy(
            parentId = parentId,
            position = if (it.parentId == parentId) it.position else next++,
            updatedAt = now,
        )
    }
}
