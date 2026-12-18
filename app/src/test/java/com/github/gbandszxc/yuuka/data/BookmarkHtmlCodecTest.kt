package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.bookmark.BookmarkHtmlCodec
import com.github.gbandszxc.yuuka.data.bookmark.BookmarkNode
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class BookmarkHtmlCodecTest {
    @Test
    fun dialMetadataUsesOnlyThePageHeadAndDecodesHtmlEntities() {
        val head = BookmarkHtmlCodec.siteInfo(
            """<HTML><TITLE lang="en">A &amp; B</TITLE><!-- <link rel=icon href="/ad"> -->
                <link href="../a.png?x=1&amp;y=2" rel="shortcut icon"><body><link rel=icon href="/ignore">""",
        )
        assertEquals("A & B", head.title)
        assertEquals("../a.png?x=1&y=2", head.icon)
    }

    @Test
    fun parsesMultiLevelChromeAndFirefoxHtmlWithEntitiesAndUnclosedTags() {
        val html = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
            <TITLE>Bookmarks</TITLE>
            <H1>Bookmarks</H1>
            <DL><p>
                <DT><H3 ADD_DATE="1700000000" PERSONAL_TOOLBAR_FOLDER="true">书签栏</H3>
                <DL><p>
                    <DT><H3 ADD_DATE="1700000010">Tech &amp; Dev</H3>
                    <DD>Folder description should be ignored
                    <DL><p>
                        <DT><H3 ADD_DATE="1700000020">Languages</H3>
                        <DL><p>
                            <DT><H3 ADD_DATE="1700000030">Kotlin &lt;JVM&gt;</H3>
                            <DL><p>
                                <DT><A HREF="https://kotlinlang.org/?a=1&amp;b=2" ADD_DATE="1700000040">Kotlin &quot;Official&quot; &#39;Docs&#39;</A>
                                <DD>Link description
                            </DL><p>
                        </DL><p>
                        <DT><a href=https://github.com/unquoted ADD_DATE="1700000050">Unclosed &amp; Mixed Case &#x4E2D;&#25991;
                    </DL><p>
                    <DT><H3 ADD_DATE="1700000060">Empty Folder</H3>
                    <DT><A HREF="https://example.com" ADD_DATE="1700000070">Root Link</A>
                </DL><p>
            </DL><p>
        """.trimIndent()

        val roots = BookmarkHtmlCodec.parse(html, defaultCreatedAtMillis = 1_700_000_000_000L)

        assertEquals(3, roots.size)

        val tech = roots[0]
        assertTrue(tech.isFolder)
        assertEquals("Tech & Dev", tech.title)
        assertEquals(1_700_000_010_000L, tech.createdAt)
        assertEquals(2, tech.children.size)

        val languages = tech.children[0]
        assertTrue(languages.isFolder)
        assertEquals("Languages", languages.title)
        assertEquals(1, languages.children.size)

        val kotlinFolder = languages.children[0]
        assertTrue(kotlinFolder.isFolder)
        assertEquals("Kotlin <JVM>", kotlinFolder.title)
        assertEquals(1, kotlinFolder.children.size)

        val kotlinDocs = kotlinFolder.children[0]
        assertFalse(kotlinDocs.isFolder)
        assertEquals("https://kotlinlang.org/?a=1&b=2", kotlinDocs.url)
        assertEquals("Kotlin \"Official\" 'Docs'", kotlinDocs.title)
        assertEquals(1_700_000_040_000L, kotlinDocs.createdAt)

        val unclosedLink = tech.children[1]
        assertFalse(unclosedLink.isFolder)
        assertEquals("https://github.com/unquoted", unclosedLink.url)
        assertEquals("Unclosed & Mixed Case 中文", unclosedLink.title)

        val emptyFolder = roots[1]
        assertTrue(emptyFolder.isFolder)
        assertEquals("Empty Folder", emptyFolder.title)
        assertTrue(emptyFolder.children.isEmpty())

        val rootLink = roots[2]
        assertFalse(rootLink.isFolder)
        assertEquals("https://example.com", rootLink.url)
        assertEquals("Root Link", rootLink.title)
    }

    @Test
    fun preservesMultipleTopLevelFoldersAndHandlesRoundTrip() {
        val tree = listOf(
            BookmarkNode(
                title = "Bookmarks Bar",
                url = null,
                isFolder = true,
                createdAt = 1_700_000_000_000L,
                children = listOf(
                    BookmarkNode(
                        title = "Sub <1>",
                        url = null,
                        isFolder = true,
                        createdAt = 1_700_000_100_000L,
                        children = listOf(
                            BookmarkNode(
                                title = "Sub & 2",
                                url = null,
                                isFolder = true,
                                createdAt = 1_700_000_200_000L,
                                children = listOf(
                                    BookmarkNode(
                                        title = "Deep 'Item' \"X\"",
                                        url = "https://example.com/search?q=a&b=c",
                                        isFolder = false,
                                        createdAt = 1_700_000_300_000L,
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            BookmarkNode(
                title = "Other Bookmarks",
                url = null,
                isFolder = true,
                createdAt = 1_700_000_400_000L,
                children = listOf(
                    BookmarkNode(
                        title = "Fallback",
                        url = "https://fallback.example.org",
                        isFolder = false,
                        createdAt = 1_700_000_500_000L,
                    ),
                ),
            ),
        )

        val serialized = BookmarkHtmlCodec.serialize(tree)
        assertTrue(serialized.startsWith("<!DOCTYPE NETSCAPE-Bookmark-file-1>"))

        val reparsed = BookmarkHtmlCodec.parse(serialized, defaultCreatedAtMillis = 0L)
        assertEquals(tree, reparsed)
    }

    @Test
    fun flattenAndRebuildPreservesHierarchyAndIgnoresTombstones() {
        val tree = listOf(
            BookmarkNode(
                title = "Level 1",
                url = null,
                isFolder = true,
                createdAt = 1_700_000_000_000L,
                children = listOf(
                    BookmarkNode(
                        title = "Level 2",
                        url = null,
                        isFolder = true,
                        createdAt = 1_700_000_010_000L,
                        children = listOf(
                            BookmarkNode(
                                title = "Level 3",
                                url = null,
                                isFolder = true,
                                createdAt = 1_700_000_020_000L,
                                children = listOf(
                                    BookmarkNode(
                                        title = "Leaf",
                                        url = "https://leaf.dev",
                                        isFolder = false,
                                        createdAt = 1_700_000_030_000L,
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            BookmarkNode(
                title = "Top Item",
                url = "https://top.dev",
                isFolder = false,
                createdAt = 1_700_000_040_000L,
            ),
        )

        var seq = 0
        val entities = BookmarkHtmlCodec.flattenToEntities(
            nodes = tree,
            nowMillis = 1_700_000_999_000L,
            idGenerator = { "id_${++seq}" },
        )
        assertEquals(5, entities.size)
        assertEquals("id_1", entities[1].parentId)
        assertEquals("id_2", entities[2].parentId)
        assertEquals("id_3", entities[3].parentId)

        val withTombstone = entities + BookmarkEntity(
            id = "deleted_1",
            parentId = null,
            title = "Deleted",
            url = "https://deleted.example",
            isFolder = false,
            position = 2,
            faviconUrl = null,
            createdAt = 1_700_000_050_000L,
            updatedAt = 1_700_000_060_000L,
            deletedAt = 1_700_000_060_000L,
        )

        val rebuilt = BookmarkHtmlCodec.buildTreeFromEntities(withTombstone)
        assertEquals(tree, rebuilt)
    }
}
