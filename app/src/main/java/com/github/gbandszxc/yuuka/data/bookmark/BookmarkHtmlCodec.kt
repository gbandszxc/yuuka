package com.github.gbandszxc.yuuka.data.bookmark

import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import java.util.UUID

data class BookmarkNode(
    val title: String,
    val url: String?,
    val isFolder: Boolean,
    val createdAt: Long,
    val children: List<BookmarkNode> = emptyList(),
)

object BookmarkHtmlCodec {
    private val WRAPPER_TITLES = setOf(
        "bookmarks",
        "bookmarks bar",
        "bookmarks toolbar",
        "bookmarks menu",
        "favorites bar",
        "书签栏",
        "书签工具栏",
        "书签菜单",
    )

    private enum class CaptureMode {
        NONE,
        LINK,
        FOLDER_TITLE,
    }

    private data class PendingFolder(
        val title: String,
        val createdAt: Long,
    )

    private class FolderFrame(
        val title: String?,
        val createdAt: Long,
        val children: MutableList<BookmarkNode> = mutableListOf(),
    )

    private sealed interface HtmlToken {
        data class StartTag(
            val name: String,
            val attrs: Map<String, String>,
            val selfClosing: Boolean,
        ) : HtmlToken

        data class EndTag(val name: String) : HtmlToken
        data class Text(val content: String) : HtmlToken
    }

    fun parse(
        html: String,
        defaultCreatedAtMillis: Long = System.currentTimeMillis(),
    ): List<BookmarkNode> {
        if (html.isBlank()) return emptyList()

        val stack = ArrayDeque<FolderFrame>().apply {
            addLast(FolderFrame(title = null, createdAt = defaultCreatedAtMillis))
        }
        var seenRootDl = false
        var pendingFolder: PendingFolder? = null
        var captureMode = CaptureMode.NONE
        val captureBuffer = StringBuilder()
        var activeLinkHref: String? = null
        var activeLinkCreatedAt = defaultCreatedAtMillis
        var activeFolderCreatedAt = defaultCreatedAtMillis

        fun flushActiveCapture() {
            when (captureMode) {
                CaptureMode.LINK -> {
                    val href = activeLinkHref
                    if (href != null) {
                        pendingFolder?.let { pf ->
                            pendingFolder = null
                            stack.last().children.add(
                                BookmarkNode(
                                    title = pf.title,
                                    url = null,
                                    isFolder = true,
                                    createdAt = pf.createdAt,
                                ),
                            )
                        }
                        val title = unescapeHtml(captureBuffer.toString())
                            .trim()
                            .ifEmpty { href }
                        stack.last().children.add(
                            BookmarkNode(
                                title = title,
                                url = href,
                                isFolder = false,
                                createdAt = activeLinkCreatedAt,
                            ),
                        )
                    }
                    activeLinkHref = null
                }
                CaptureMode.FOLDER_TITLE -> {
                    val title = unescapeHtml(captureBuffer.toString())
                        .trim()
                        .ifEmpty { "Untitled" }
                    pendingFolder = PendingFolder(
                        title = title,
                        createdAt = activeFolderCreatedAt,
                    )
                }
                CaptureMode.NONE -> Unit
            }
            captureBuffer.clear()
            captureMode = CaptureMode.NONE
        }

        fun flushPendingFolder() {
            val pf = pendingFolder ?: return
            pendingFolder = null
            stack.last().children.add(
                BookmarkNode(
                    title = pf.title,
                    url = null,
                    isFolder = true,
                    createdAt = pf.createdAt,
                ),
            )
        }

        for (token in tokenize(html)) {
            when (token) {
                is HtmlToken.Text -> {
                    if (captureMode != CaptureMode.NONE) {
                        captureBuffer.append(token.content)
                    }
                }
                is HtmlToken.StartTag -> {
                    when (token.name) {
                        "dl" -> {
                            flushActiveCapture()
                            if (token.selfClosing) {
                                flushPendingFolder()
                            } else if (!seenRootDl && pendingFolder == null) {
                                seenRootDl = true
                            } else if (pendingFolder != null) {
                                val pf = pendingFolder!!
                                pendingFolder = null
                                seenRootDl = true
                                stack.addLast(
                                    FolderFrame(
                                        title = pf.title,
                                        createdAt = pf.createdAt,
                                    ),
                                )
                            } else {
                                stack.addLast(
                                    FolderFrame(
                                        title = null,
                                        createdAt = defaultCreatedAtMillis,
                                    ),
                                )
                            }
                        }
                        "dt" -> {
                            flushActiveCapture()
                            flushPendingFolder()
                        }
                        "dd" -> {
                            // Firefox places <DD> folder descriptions between <H3> and <DL>; keep pendingFolder intact.
                            flushActiveCapture()
                        }
                        "p", "hr", "br" -> {
                            flushActiveCapture()
                        }
                        "h3" -> {
                            flushActiveCapture()
                            flushPendingFolder()
                            activeFolderCreatedAt = parseAddDate(
                                token.attrs["add_date"],
                                defaultCreatedAtMillis,
                            )
                            if (token.selfClosing) {
                                pendingFolder = PendingFolder("Untitled", activeFolderCreatedAt)
                            } else {
                                captureMode = CaptureMode.FOLDER_TITLE
                            }
                        }
                        "a" -> {
                            flushActiveCapture()
                            flushPendingFolder()
                            val rawHref = token.attrs["href"]
                            if (rawHref != null) {
                                activeLinkHref = unescapeHtml(rawHref).trim()
                                activeLinkCreatedAt = parseAddDate(
                                    token.attrs["add_date"],
                                    defaultCreatedAtMillis,
                                )
                                if (token.selfClosing) {
                                    captureMode = CaptureMode.LINK
                                    flushActiveCapture()
                                } else {
                                    captureMode = CaptureMode.LINK
                                }
                            }
                        }
                    }
                }
                is HtmlToken.EndTag -> {
                    when (token.name) {
                        "dl" -> {
                            flushActiveCapture()
                            flushPendingFolder()
                            if (stack.size > 1) {
                                val frame = stack.removeLast()
                                if (frame.title != null) {
                                    stack.last().children.add(
                                        BookmarkNode(
                                            title = frame.title,
                                            url = null,
                                            isFolder = true,
                                            createdAt = frame.createdAt,
                                            children = frame.children.toList(),
                                        ),
                                    )
                                } else {
                                    stack.last().children.addAll(frame.children)
                                }
                            }
                        }
                        "h3" -> {
                            if (captureMode == CaptureMode.FOLDER_TITLE) {
                                flushActiveCapture()
                            }
                        }
                        "a" -> {
                            if (captureMode == CaptureMode.LINK) {
                                flushActiveCapture()
                            }
                        }
                        "dt" -> {
                            flushActiveCapture()
                        }
                    }
                }
            }
        }

        flushActiveCapture()
        flushPendingFolder()
        while (stack.size > 1) {
            val frame = stack.removeLast()
            if (frame.title != null) {
                stack.last().children.add(
                    BookmarkNode(
                        title = frame.title,
                        url = null,
                        isFolder = true,
                        createdAt = frame.createdAt,
                        children = frame.children.toList(),
                    ),
                )
            } else {
                stack.last().children.addAll(frame.children)
            }
        }

        val roots = stack.first().children.toList()
        if (roots.size == 1 && roots[0].isFolder && roots[0].children.isNotEmpty()) {
            val normalized = roots[0].title.trim().lowercase()
            if (normalized in WRAPPER_TITLES) {
                return roots[0].children
            }
        }
        return roots
    }

    fun serialize(nodes: List<BookmarkNode>): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Bookmarks</TITLE>\n")
        sb.append("<H1>Bookmarks</H1>\n")
        sb.append("<DL><p>\n")
        appendNodes(sb, nodes, depth = 1)
        sb.append("</DL><p>\n")
        return sb.toString()
    }

    fun flattenToEntities(
        nodes: List<BookmarkNode>,
        parentId: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): List<BookmarkEntity> {
        val result = mutableListOf<BookmarkEntity>()
        fun walk(items: List<BookmarkNode>, currentParentId: String?) {
            items.forEachIndexed { index, node ->
                val id = idGenerator()
                val created = if (node.createdAt > 0L) node.createdAt else nowMillis
                result.add(
                    BookmarkEntity(
                        id = id,
                        parentId = currentParentId,
                        title = node.title,
                        url = if (node.isFolder) null else node.url,
                        isFolder = node.isFolder,
                        position = index,
                        faviconUrl = null,
                        createdAt = created,
                        updatedAt = nowMillis,
                        deletedAt = null,
                    ),
                )
                if (node.isFolder && node.children.isNotEmpty()) {
                    walk(node.children, id)
                }
            }
        }
        walk(nodes, parentId)
        return result
    }

    fun buildTreeFromEntities(entities: List<BookmarkEntity>): List<BookmarkNode> {
        val active = entities.filter { it.deletedAt == null }
        if (active.isEmpty()) return emptyList()

        val activeIds = active.mapTo(HashSet(active.size)) { it.id }
        val comparator = compareBy<BookmarkEntity>({ it.position }, { it.createdAt }, { it.id })
        val byParent = active.groupBy { entity ->
            val pid = entity.parentId
            if (pid != null && pid in activeIds) pid else null
        }

        val visited = HashSet<String>(active.size)
        fun buildChildren(parentId: String?): List<BookmarkNode> {
            val siblings = byParent[parentId]?.sortedWith(comparator) ?: return emptyList()
            return siblings.mapNotNull { entity ->
                if (!visited.add(entity.id)) return@mapNotNull null
                BookmarkNode(
                    title = entity.title,
                    url = entity.url,
                    isFolder = entity.isFolder,
                    createdAt = entity.createdAt,
                    children = if (entity.isFolder) buildChildren(entity.id) else emptyList(),
                )
            }
        }

        return buildChildren(null)
    }

    private fun appendNodes(sb: StringBuilder, nodes: List<BookmarkNode>, depth: Int) {
        val indent = "    ".repeat(depth)
        for (node in nodes) {
            val addDateSec = (node.createdAt.coerceAtLeast(0L)) / 1000L
            if (node.isFolder) {
                sb.append(indent)
                sb.append("<DT><H3 ADD_DATE=\"")
                sb.append(addDateSec)
                sb.append("\">")
                sb.append(escapeHtml(node.title))
                sb.append("</H3>\n")
                sb.append(indent)
                sb.append("<DL><p>\n")
                if (node.children.isNotEmpty()) {
                    appendNodes(sb, node.children, depth + 1)
                }
                sb.append(indent)
                sb.append("</DL><p>\n")
            } else {
                sb.append(indent)
                sb.append("<DT><A HREF=\"")
                sb.append(escapeHtml(node.url.orEmpty()))
                sb.append("\" ADD_DATE=\"")
                sb.append(addDateSec)
                sb.append("\">")
                sb.append(escapeHtml(node.title))
                sb.append("</A>\n")
            }
        }
    }

    private fun parseAddDate(raw: String?, fallbackMillis: Long): Long {
        val parsed = raw?.trim()?.toLongOrNull() ?: return fallbackMillis
        if (parsed <= 0L) return fallbackMillis
        // Netscape Bookmark ADD_DATE uses Unix seconds; accept millisecond values if already >= 10^10.
        return if (parsed < 10_000_000_000L) parsed * 1000L else parsed
    }

    internal data class SiteInfo(val title: String?, val icon: String?)

    internal fun siteInfo(html: String): SiteInfo {
        var title: String? = null
        var icon: String? = null
        var inTitle = false
        for (token in tokenize(html)) {
            when (token) {
                is HtmlToken.StartTag -> when (token.name) {
                    "body" -> break
                    "title" -> inTitle = true
                    "link" -> {
                        val rel = token.attrs["rel"]?.lowercase()?.split(' ').orEmpty()
                        val href = token.attrs["href"] ?: continue
                        if (("icon" in rel || "apple-touch-icon" in rel) && !href.endsWith(".svg", true)) {
                            icon = unescapeHtml(href.trim())
                        }
                    }
                }
                is HtmlToken.EndTag -> if (token.name == "title") inTitle = false
                is HtmlToken.Text -> if (inTitle && title == null) {
                    title = unescapeHtml(token.content.trim().take(180)).takeIf { it.isNotEmpty() }
                }
            }
        }
        return SiteInfo(title, icon)
    }

    private fun tokenize(html: String): Sequence<HtmlToken> = sequence {
        val len = html.length
        var i = 0
        while (i < len) {
            val lt = html.indexOf('<', i)
            if (lt < 0) {
                if (i < len) yield(HtmlToken.Text(html.substring(i)))
                break
            }
            if (lt > i) {
                yield(HtmlToken.Text(html.substring(i, lt)))
            }
            if (html.startsWith("<!--", lt)) {
                val endComment = html.indexOf("-->", lt + 4)
                i = if (endComment < 0) len else endComment + 3
                continue
            }
            if (html.startsWith("<!", lt)) {
                val gt = findTagEnd(html, lt + 2)
                i = if (gt < 0) len else gt + 1
                continue
            }
            val gt = findTagEnd(html, lt + 1)
            if (gt < 0) {
                yield(HtmlToken.Text(html.substring(lt)))
                break
            }
            val rawTag = html.substring(lt + 1, gt).trim()
            i = gt + 1
            if (rawTag.isEmpty()) continue
            if (rawTag.startsWith("/")) {
                val nameEnd = rawTag.indexOfFirst { it.isWhitespace() }.let { if (it < 0) rawTag.length else it }
                val name = rawTag.substring(1, nameEnd).lowercase()
                if (name.isNotEmpty()) {
                    yield(HtmlToken.EndTag(name))
                }
            } else {
                val selfClosing = rawTag.endsWith("/")
                val body = if (selfClosing) rawTag.dropLast(1).trimEnd() else rawTag
                val parsed = parseStartTag(body, selfClosing)
                if (parsed != null) {
                    yield(parsed)
                }
            }
        }
    }

    private fun findTagEnd(html: String, startIndex: Int): Int {
        var i = startIndex
        var quote: Char? = null
        while (i < html.length) {
            val ch = html[i]
            if (quote != null) {
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '\'', '"' -> quote = ch
                    '>' -> return i
                }
            }
            i++
        }
        return -1
    }

    private fun parseStartTag(body: String, selfClosing: Boolean): HtmlToken.StartTag? {
        if (body.isEmpty()) return null
        var pos = 0
        val len = body.length
        while (pos < len && !body[pos].isWhitespace()) pos++
        val tagName = body.substring(0, pos).lowercase()
        if (tagName.isEmpty()) return null
        while (pos < len && body[pos].isWhitespace()) pos++
        if (pos >= len) return HtmlToken.StartTag(tagName, emptyMap(), selfClosing)

        val attrs = LinkedHashMap<String, String>()
        while (pos < len) {
            while (pos < len && body[pos].isWhitespace()) pos++
            if (pos >= len) break

            val keyStart = pos
            while (pos < len && body[pos] != '=' && !body[pos].isWhitespace()) pos++
            val key = body.substring(keyStart, pos).lowercase()
            while (pos < len && body[pos].isWhitespace()) pos++

            if (pos < len && body[pos] == '=') {
                pos++
                while (pos < len && body[pos].isWhitespace()) pos++
                val value = if (pos < len && (body[pos] == '"' || body[pos] == '\'')) {
                    val q = body[pos++]
                    val vStart = pos
                    while (pos < len && body[pos] != q) pos++
                    val v = body.substring(vStart, pos)
                    if (pos < len) pos++
                    v
                } else {
                    val vStart = pos
                    while (pos < len && !body[pos].isWhitespace()) pos++
                    body.substring(vStart, pos)
                }
                if (key.isNotEmpty()) attrs[key] = value
            } else if (key.isNotEmpty()) {
                attrs[key] = ""
            }
        }
        return HtmlToken.StartTag(tagName, attrs, selfClosing)
    }

    private fun escapeHtml(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun unescapeHtml(text: String): String {
        if ('&' !in text) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            if (text[i] == '&') {
                val semi = text.indexOf(';', i + 1)
                if (semi > i + 1 && semi - i <= 12) {
                    val entity = text.substring(i + 1, semi)
                    val decoded = decodeEntity(entity)
                    if (decoded != null) {
                        sb.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
            }
            sb.append(text[i])
            i++
        }
        return sb.toString()
    }

    private fun decodeEntity(entity: String): String? {
        return when (entity.lowercase()) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "nbsp" -> " "
            else -> {
                if (entity.startsWith("#")) {
                    val code = if (entity.length > 1 && (entity[1] == 'x' || entity[1] == 'X')) {
                        entity.substring(2).toIntOrNull(16)
                    } else {
                        entity.substring(1).toIntOrNull(10)
                    }
                    if (code != null && Character.isValidCodePoint(code) && !Character.isSurrogate(code.toChar())) {
                        String(Character.toChars(code))
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        }
    }
}
