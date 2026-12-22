package com.github.gbandszxc.yuuka.ai

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val inlines: List<MarkdownInline>) : MarkdownBlock
    data class Paragraph(val inlines: List<MarkdownInline>) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class ListBlock(val items: List<MarkdownListItem>) : MarkdownBlock
    data class BlockQuote(val blocks: List<MarkdownBlock>) : MarkdownBlock
    data class Table(
        val headers: List<List<MarkdownInline>>,
        val rows: List<List<List<MarkdownInline>>>,
    ) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

data class MarkdownListItem(
    val indentLevel: Int,
    val orderedMarker: String?,
    val inlines: List<MarkdownInline>,
)

sealed interface MarkdownInline {
    data class Text(val value: String) : MarkdownInline
    data class Code(val value: String) : MarkdownInline
    data class Bold(val children: List<MarkdownInline>) : MarkdownInline
    data class Italic(val children: List<MarkdownInline>) : MarkdownInline
    data class Strikethrough(val children: List<MarkdownInline>) : MarkdownInline
    data class Link(val label: List<MarkdownInline>, val url: String) : MarkdownInline
}

object AiMarkdownParser {
    private const val MAX_NESTING_DEPTH = 4
    private val HEADING_REGEX = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*$""")
    private val TRAILING_HASH_REGEX = Regex("""\s+#+\s*$""")
    private val FENCE_OPEN_REGEX = Regex("""^\s{0,3}(`{3,}|~{3,})(.*)$""")
    private val HR_REGEX = Regex("""^\s{0,3}(?:(\*\s*){3,}|(-\s*){3,}|(_\s*){3,})$""")
    private val BLOCKQUOTE_REGEX = Regex("""^\s{0,3}>\s?(.*)$""")
    private val UNORDERED_LIST_REGEX = Regex("""^(\s*)([-*+])\s+(.*)$""")
    private val ORDERED_LIST_REGEX = Regex("""^(\s*)(\d{1,4})([.)])\s+(.*)$""")
    private val TABLE_SEPARATOR_CELL_REGEX = Regex("""^:?-{3,}:?$""")
    private val ESCAPABLE_PUNCTUATION = setOf('\\', '`', '*', '_', '[', ']', '~', '#', '|')

    fun parse(raw: String): List<MarkdownBlock> {
        if (raw.isEmpty()) return emptyList()
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        return parseBlocks(normalized.split('\n'), depth = 0)
    }

    private fun parseBlocks(lines: List<String>, depth: Int): List<MarkdownBlock> {
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0
        val count = lines.size

        while (i < count) {
            val line = lines[i]
            if (line.isBlank()) {
                i++
                continue
            }

            val fenceMatch = FENCE_OPEN_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val marker = fenceMatch.groupValues[1]
                val fenceChar = marker[0]
                val fenceLen = marker.length
                val info = fenceMatch.groupValues[2].trim()
                val language = info.substringBefore(' ').substringBefore('\t').trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < count) {
                    val candidate = lines[i]
                    if (isClosingFence(candidate, fenceChar, fenceLen)) {
                        i++
                        break
                    }
                    codeLines.add(candidate)
                    i++
                }
                blocks.add(MarkdownBlock.CodeBlock(language, codeLines.joinToString("\n")))
                continue
            }

            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length.coerceIn(1, 4)
                val titleRaw = headingMatch.groupValues[2].replace(TRAILING_HASH_REGEX, "").trim()
                blocks.add(MarkdownBlock.Heading(level, parseInlines(titleRaw)))
                i++
                continue
            }

            if (HR_REGEX.matches(line)) {
                blocks.add(MarkdownBlock.HorizontalRule)
                i++
                continue
            }

            if (i + 1 < count && isTableHeaderStart(line, lines[i + 1])) {
                val headerCells = splitTableRow(line)
                val colCount = headerCells.size
                val rows = mutableListOf<List<List<MarkdownInline>>>()
                i += 2
                while (i < count) {
                    val rowLine = lines[i]
                    if (rowLine.isBlank() || !rowLine.contains('|')) break
                    if (startsNonParagraphBlock(rowLine, lines.getOrNull(i + 1))) break
                    val rawCells = splitTableRow(rowLine)
                    val normalizedCells = List(colCount) { idx ->
                        parseInlines(rawCells.getOrElse(idx) { "" })
                    }
                    rows.add(normalizedCells)
                    i++
                }
                blocks.add(
                    MarkdownBlock.Table(
                        headers = headerCells.map(::parseInlines),
                        rows = rows,
                    ),
                )
                continue
            }

            if (BLOCKQUOTE_REGEX.matches(line)) {
                val quoteLines = mutableListOf<String>()
                while (i < count) {
                    val qMatch = BLOCKQUOTE_REGEX.matchEntire(lines[i]) ?: break
                    quoteLines.add(qMatch.groupValues[1])
                    i++
                }
                val innerBlocks = if (depth < MAX_NESTING_DEPTH) {
                    parseBlocks(quoteLines, depth + 1)
                } else {
                    listOf(MarkdownBlock.Paragraph(parseInlines(quoteLines.joinToString("\n"))))
                }
                blocks.add(MarkdownBlock.BlockQuote(innerBlocks))
                continue
            }

            val listStart = matchListLine(line)
            if (listStart != null) {
                val items = mutableListOf<MutableListItem>()
                while (i < count) {
                    val current = lines[i]
                    if (current.isBlank()) break
                    val nextList = matchListLine(current)
                    if (nextList != null) {
                        items.add(
                            MutableListItem(
                                indentLevel = nextList.indentLevel,
                                orderedMarker = nextList.orderedMarker,
                                text = StringBuilder(nextList.content),
                            ),
                        )
                        i++
                        continue
                    }
                    if (isIndentedContinuation(current) && !startsNonParagraphBlock(current, lines.getOrNull(i + 1))) {
                        items.last().text.append('\n').append(current.trim())
                        i++
                        continue
                    }
                    break
                }
                blocks.add(
                    MarkdownBlock.ListBlock(
                        items.map { item ->
                            MarkdownListItem(
                                indentLevel = item.indentLevel,
                                orderedMarker = item.orderedMarker,
                                inlines = parseInlines(item.text.toString()),
                            )
                        },
                    ),
                )
                continue
            }

            val paragraphLines = mutableListOf(line)
            i++
            while (i < count) {
                val next = lines[i]
                if (next.isBlank()) break
                if (startsNonParagraphBlock(next, lines.getOrNull(i + 1))) break
                paragraphLines.add(next)
                i++
            }
            blocks.add(MarkdownBlock.Paragraph(parseInlines(paragraphLines.joinToString("\n"))))
        }

        return blocks
    }

    private fun isClosingFence(line: String, fenceChar: Char, minLen: Int): Boolean {
        val trimmedStart = line.trimStart()
        val leadingSpaces = line.length - trimmedStart.length
        if (leadingSpaces > 3) return false
        var count = 0
        while (count < trimmedStart.length && trimmedStart[count] == fenceChar) {
            count++
        }
        return count >= minLen && trimmedStart.substring(count).isBlank()
    }

    private fun startsNonParagraphBlock(line: String, nextLine: String?): Boolean =
        FENCE_OPEN_REGEX.matches(line) ||
            HEADING_REGEX.matches(line) ||
            HR_REGEX.matches(line) ||
            BLOCKQUOTE_REGEX.matches(line) ||
            matchListLine(line) != null ||
            (nextLine != null && isTableHeaderStart(line, nextLine))

    private fun isTableHeaderStart(headerLine: String, separatorLine: String): Boolean {
        if (!headerLine.contains('|') || !separatorLine.contains('-')) return false
        val headers = splitTableRow(headerLine)
        val separators = splitTableRow(separatorLine)
        if (headers.isEmpty() || separators.isEmpty()) return false
        return headers.size == separators.size &&
            separators.all { TABLE_SEPARATOR_CELL_REGEX.matches(it) }
    }

    private fun splitTableRow(row: String): List<String> {
        var trimmed = row.trim()
        if (trimmed.startsWith('|')) trimmed = trimmed.substring(1)
        if (trimmed.endsWith('|') && !isEscaped(trimmed, trimmed.lastIndex)) {
            trimmed = trimmed.dropLast(1)
        }
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        var inBacktickRun = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            when {
                ch == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|' && inBacktickRun == 0 -> {
                    current.append('|')
                    i += 2
                }
                ch == '`' -> {
                    var runLen = 0
                    while (i + runLen < trimmed.length && trimmed[i + runLen] == '`') runLen++
                    if (inBacktickRun == 0) inBacktickRun = runLen
                    else if (inBacktickRun == runLen) inBacktickRun = 0
                    current.append(trimmed, i, i + runLen)
                    i += runLen
                }
                ch == '|' && inBacktickRun == 0 -> {
                    cells.add(current.toString().trim())
                    current.clear()
                    i++
                }
                else -> {
                    current.append(ch)
                    i++
                }
            }
        }
        cells.add(current.toString().trim())
        return cells
    }

    private fun isEscaped(text: String, index: Int): Boolean {
        var backslashes = 0
        var pos = index - 1
        while (pos >= 0 && text[pos] == '\\') {
            backslashes++
            pos--
        }
        return backslashes % 2 == 1
    }

    private fun matchListLine(line: String): ParsedListLine? {
        UNORDERED_LIST_REGEX.matchEntire(line)?.let { match ->
            val indent = leadingIndentWidth(match.groupValues[1])
            return ParsedListLine(
                indentLevel = (indent / 2).coerceIn(0, 4),
                orderedMarker = null,
                content = match.groupValues[3],
            )
        }
        ORDERED_LIST_REGEX.matchEntire(line)?.let { match ->
            val indent = leadingIndentWidth(match.groupValues[1])
            val number = match.groupValues[2]
            val punct = match.groupValues[3]
            return ParsedListLine(
                indentLevel = (indent / 2).coerceIn(0, 4),
                orderedMarker = "$number$punct",
                content = match.groupValues[4],
            )
        }
        return null
    }

    private fun isIndentedContinuation(line: String): Boolean =
        line.startsWith("  ") || line.startsWith('\t')

    private fun leadingIndentWidth(ws: String): Int {
        var width = 0
        for (ch in ws) {
            width += if (ch == '\t') 2 else 1
        }
        return width
    }

    fun parseInlines(text: String): List<MarkdownInline> {
        if (text.isEmpty()) return emptyList()
        return mergeAdjacentText(parseInlineRange(text, 0))
    }

    private fun parseInlineRange(text: String, depth: Int): List<MarkdownInline> {
        if (depth >= MAX_NESTING_DEPTH) {
            return if (text.isEmpty()) emptyList() else listOf(MarkdownInline.Text(text))
        }
        val nodes = mutableListOf<MarkdownInline>()
        val buf = StringBuilder()
        var i = 0
        val len = text.length

        fun flushText() {
            if (buf.isNotEmpty()) {
                nodes.add(MarkdownInline.Text(buf.toString()))
                buf.clear()
            }
        }

        while (i < len) {
            val ch = text[i]

            if (ch == '\\' && i + 1 < len && text[i + 1] in ESCAPABLE_PUNCTUATION) {
                buf.append(text[i + 1])
                i += 2
                continue
            }

            if (ch == '`') {
                var runLen = 0
                while (i + runLen < len && text[i + runLen] == '`') runLen++
                val close = findClosingBacktickRun(text, i + runLen, runLen)
                if (close >= 0) {
                    flushText()
                    var content = text.substring(i + runLen, close)
                    if (content.length >= 2 && content.startsWith(' ') && content.endsWith(' ') && content.any { it != ' ' }) {
                        content = content.substring(1, content.length - 1)
                    }
                    nodes.add(MarkdownInline.Code(content))
                    i = close + runLen
                    continue
                } else {
                    buf.append(text, i, i + runLen)
                    i += runLen
                    continue
                }
            }

            if (ch == '[') {
                val parsedLink = tryParseLink(text, i, depth + 1)
                if (parsedLink != null) {
                    flushText()
                    nodes.add(parsedLink.first)
                    i = parsedLink.second
                    continue
                }
            }

            if (text.startsWith("***", i)) {
                val close = findClosingMarker(text, i + 3, "***", wordBoundary = false)
                if (close > i + 3) {
                    flushText()
                    val inner = parseInlineRange(text.substring(i + 3, close), depth + 1)
                    nodes.add(MarkdownInline.Bold(listOf(MarkdownInline.Italic(mergeAdjacentText(inner)))))
                    i = close + 3
                    continue
                }
            }

            if (text.startsWith("**", i)) {
                val close = findClosingMarker(text, i + 2, "**", wordBoundary = false)
                if (close > i + 2) {
                    flushText()
                    val inner = parseInlineRange(text.substring(i + 2, close), depth + 1)
                    nodes.add(MarkdownInline.Bold(mergeAdjacentText(inner)))
                    i = close + 2
                    continue
                }
            }

            if (text.startsWith("__", i) && isLeftWordBoundary(text, i)) {
                val close = findClosingMarker(text, i + 2, "__", wordBoundary = true)
                if (close > i + 2) {
                    flushText()
                    val inner = parseInlineRange(text.substring(i + 2, close), depth + 1)
                    nodes.add(MarkdownInline.Bold(mergeAdjacentText(inner)))
                    i = close + 2
                    continue
                }
            }

            if (text.startsWith("~~", i)) {
                val close = findClosingMarker(text, i + 2, "~~", wordBoundary = false)
                if (close > i + 2) {
                    flushText()
                    val inner = parseInlineRange(text.substring(i + 2, close), depth + 1)
                    nodes.add(MarkdownInline.Strikethrough(mergeAdjacentText(inner)))
                    i = close + 2
                    continue
                }
            }

            if (ch == '*' && !text.startsWith("**", i)) {
                val close = findClosingSingleAsterisk(text, i + 1)
                if (close > i + 1) {
                    flushText()
                    val inner = parseInlineRange(text.substring(i + 1, close), depth + 1)
                    nodes.add(MarkdownInline.Italic(mergeAdjacentText(inner)))
                    i = close + 1
                    continue
                }
            }

            if (ch == '_' && !text.startsWith("__", i) && isLeftWordBoundary(text, i)) {
                val close = findClosingSingleUnderscore(text, i + 1)
                if (close > i + 1) {
                    flushText()
                    val inner = parseInlineRange(text.substring(i + 1, close), depth + 1)
                    nodes.add(MarkdownInline.Italic(mergeAdjacentText(inner)))
                    i = close + 1
                    continue
                }
            }

            buf.append(ch)
            i++
        }

        flushText()
        return nodes
    }

    private fun findClosingBacktickRun(text: String, start: Int, runLen: Int): Int {
        var i = start
        val len = text.length
        while (i < len) {
            if (text[i] == '`') {
                var count = 0
                while (i + count < len && text[i + count] == '`') count++
                if (count == runLen) return i
                i += count
            } else {
                i++
            }
        }
        return -1
    }

    private fun findClosingMarker(
        text: String,
        start: Int,
        marker: String,
        wordBoundary: Boolean,
    ): Int {
        if (start >= text.length || text[start].isWhitespace()) return -1
        var i = start
        while (i <= text.length - marker.length) {
            if (text[i] == '\\' && i + 1 < text.length) {
                i += 2
                continue
            }
            if (text[i] == '`') {
                var runLen = 0
                while (i + runLen < text.length && text[i + runLen] == '`') runLen++
                val close = findClosingBacktickRun(text, i + runLen, runLen)
                i = if (close >= 0) close + runLen else i + runLen
                continue
            }
            if (text.startsWith(marker, i) &&
                i > start &&
                !text[i - 1].isWhitespace() &&
                (!wordBoundary || isRightWordBoundary(text, i + marker.length))
            ) {
                return i
            }
            i++
        }
        return -1
    }

    private fun findClosingSingleAsterisk(text: String, start: Int): Int {
        if (start >= text.length || text[start].isWhitespace()) return -1
        var i = start
        while (i < text.length) {
            if (text[i] == '\\' && i + 1 < text.length) {
                i += 2
                continue
            }
            if (text[i] == '`') {
                var runLen = 0
                while (i + runLen < text.length && text[i + runLen] == '`') runLen++
                val close = findClosingBacktickRun(text, i + runLen, runLen)
                i = if (close >= 0) close + runLen else i + runLen
                continue
            }
            if (text[i] == '*') {
                if (i + 1 < text.length && text[i + 1] == '*') {
                    i += 2
                    continue
                }
                if (i > start && !text[i - 1].isWhitespace()) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun findClosingSingleUnderscore(text: String, start: Int): Int {
        if (start >= text.length || text[start].isWhitespace()) return -1
        var i = start
        while (i < text.length) {
            if (text[i] == '\\' && i + 1 < text.length) {
                i += 2
                continue
            }
            if (text[i] == '`') {
                var runLen = 0
                while (i + runLen < text.length && text[i + runLen] == '`') runLen++
                val close = findClosingBacktickRun(text, i + runLen, runLen)
                i = if (close >= 0) close + runLen else i + runLen
                continue
            }
            if (text[i] == '_') {
                if (i + 1 < text.length && text[i + 1] == '_') {
                    i += 2
                    continue
                }
                if (i > start && !text[i - 1].isWhitespace() && isRightWordBoundary(text, i + 1)) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun tryParseLink(text: String, start: Int, depth: Int): Pair<MarkdownInline.Link, Int>? {
        var i = start + 1
        var bracketDepth = 1
        while (i < text.length && bracketDepth > 0) {
            when {
                text[i] == '\\' && i + 1 < text.length -> i += 2
                text[i] == '`' -> {
                    var runLen = 0
                    while (i + runLen < text.length && text[i + runLen] == '`') runLen++
                    val close = findClosingBacktickRun(text, i + runLen, runLen)
                    i = if (close >= 0) close + runLen else i + runLen
                }
                text[i] == '[' -> {
                    bracketDepth++
                    i++
                }
                text[i] == ']' -> {
                    bracketDepth--
                    if (bracketDepth == 0) break
                    i++
                }
                else -> i++
            }
        }
        if (bracketDepth != 0 || i + 1 >= text.length || text[i + 1] != '(') return null
        val labelRaw = text.substring(start + 1, i)
        if (labelRaw.isEmpty()) return null

        var urlPos = i + 2
        var parenDepth = 1
        while (urlPos < text.length && parenDepth > 0) {
            val ch = text[urlPos]
            when {
                ch == '\\' && urlPos + 1 < text.length -> urlPos += 2
                ch == '(' -> {
                    parenDepth++
                    urlPos++
                }
                ch == ')' -> {
                    parenDepth--
                    if (parenDepth == 0) break
                    urlPos++
                }
                else -> urlPos++
            }
        }
        if (parenDepth != 0) return null
        val urlRaw = text.substring(i + 2, urlPos).trim()
        if (urlRaw.isEmpty() || urlRaw.any { it.isWhitespace() }) return null
        val labelNodes = mergeAdjacentText(parseInlineRange(labelRaw, depth))
        return MarkdownInline.Link(labelNodes, urlRaw) to (urlPos + 1)
    }

    private fun isLeftWordBoundary(text: String, index: Int): Boolean =
        index == 0 || (!isIdentifierChar(text[index - 1]) && text[index - 1] != '.')

    private fun isRightWordBoundary(text: String, endExclusive: Int): Boolean =
        endExclusive >= text.length || !isIdentifierChar(text[endExclusive])

    private fun isIdentifierChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    private fun mergeAdjacentText(nodes: List<MarkdownInline>): List<MarkdownInline> {
        if (nodes.size <= 1) return nodes
        val merged = ArrayList<MarkdownInline>(nodes.size)
        for (node in nodes) {
            val prev = merged.lastOrNull()
            if (node is MarkdownInline.Text && prev is MarkdownInline.Text) {
                merged[merged.lastIndex] = MarkdownInline.Text(prev.value + node.value)
            } else {
                merged.add(node)
            }
        }
        return merged
    }

    private class ParsedListLine(
        val indentLevel: Int,
        val orderedMarker: String?,
        val content: String,
    )

    private class MutableListItem(
        val indentLevel: Int,
        val orderedMarker: String?,
        val text: StringBuilder,
    )
}
