package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.bookmark.bookmarkSubtree
import com.github.gbandszxc.yuuka.data.bookmark.planBookmarkMove
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class BookmarkTreeTest {
    private fun folder(id: String, parent: String?, position: Int) =
        BookmarkEntity(id, parent, id, null, true, position, null, 1, 1, null)

    private val tree = listOf(
        folder("root", null, 3),
        folder("a", "root", 0),
        folder("b", "root", 1),
        folder("nested", "a", 0),
        folder("web", "nested", 0).copy(isFolder = false, url = "https://example.org"),
    )

    @Test
    fun promotesSelectedSiblingsWithoutFlatteningTheirContents() {
        val changes = tree.planBookmarkMove(setOf("nested", "b", "a"), null, 10)
        assertEquals(
            listOf(folder("a", null, 4).copy(updatedAt = 10), folder("b", null, 5).copy(updatedAt = 10)),
            changes,
        )
        assertEquals(setOf("a", "nested", "web"), tree.bookmarkSubtree(setOf("a")))
    }

    @Test
    fun rejectsInvalidDestinationsForTheWholeSelection() {
        for (target in listOf("a", "nested", "web", "missing")) {
            assertNull(tree.planBookmarkMove(setOf("a", "b"), target, 10))
        }
        assertNull(tree.planBookmarkMove(setOf("b"), "web", 10))
    }
}
