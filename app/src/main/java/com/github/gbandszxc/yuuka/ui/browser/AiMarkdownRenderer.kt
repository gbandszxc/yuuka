package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiMarkdownParser
import com.github.gbandszxc.yuuka.ai.MarkdownBlock
import com.github.gbandszxc.yuuka.ai.MarkdownInline
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

private const val INLINE_CODE_TAG = "yuuka_inline_code"
private const val INLINE_CODE_BASELINE_SHIFT = 0.03f
private const val INLINE_CODE_GAP = ' '

private val LEADING_NO_GAP_CHARS = setOf('(', '（', '[', '「', '【', '{', '"', '\'', '“', '‘')
private val TRAILING_NO_GAP_CHARS = setOf(',', '.', '，', '。', '、', '：', '；', ')', '）', ']', '」', '】', '}', '!', '?', '！', '？', '"', '\'', '”', '’', ':')

private val MarkdownBodyStyle = TextStyle(
    fontSize = 14.5.sp,
    lineHeight = 22.sp,
    fontWeight = FontWeight.Normal,
)

private val MarkdownCodeBlockStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.5.sp,
)

private val MarkdownCodeLangStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    lineHeight = 15.sp,
)

private val CodeBlockShape = RoundedCornerShape(10.dp)
private val BlockQuoteShape = RoundedCornerShape(8.dp)
private val TableShape = RoundedCornerShape(10.dp)

@Composable
internal fun AiMarkdownContent(
    markdown: String,
    onCopyCode: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(markdown) { AiMarkdownParser.parse(markdown) }
    val colors = LocalYuukaColors.current
    MarkdownBlocks(
        blocks = blocks,
        baseTextColor = colors.textPrimary,
        onCopyCode = onCopyCode,
        onOpenUrl = onOpenUrl,
        modifier = modifier,
    )
}

@Composable
private fun MarkdownBlocks(
    blocks: List<MarkdownBlock>,
    baseTextColor: Color,
    onCopyCode: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val headingStyle = when (block.level) {
                        1 -> TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
                        2 -> TextStyle(fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                        3 -> TextStyle(fontSize = 14.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                        else -> TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                    }
                    val headingColor = if (block.level >= 4) colors.textSecondary else baseTextColor
                    MarkdownRichText(
                        inlines = block.inlines,
                        style = headingStyle,
                        textColor = headingColor,
                        onOpenUrl = onOpenUrl,
                        modifier = if (index > 0 && block.level <= 2) {
                            Modifier.padding(top = 3.dp)
                        } else {
                            Modifier
                        },
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    MarkdownRichText(
                        inlines = block.inlines,
                        style = MarkdownBodyStyle,
                        textColor = baseTextColor,
                        onOpenUrl = onOpenUrl,
                    )
                }

                is MarkdownBlock.ListBlock -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        block.items.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = (item.indentLevel * 14).dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 16.dp)
                                        .padding(end = 6.dp),
                                    contentAlignment = Alignment.TopEnd,
                                ) {
                                    if (item.orderedMarker != null) {
                                        Text(
                                            text = item.orderedMarker,
                                            color = colors.textSecondary,
                                            style = MarkdownBodyStyle.copy(
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            maxLines = 1,
                                        )
                                    } else if (item.indentLevel == 0) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 8.5.dp, end = 3.dp)
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(colors.textSecondary.copy(alpha = 0.72f)),
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 8.5.dp, end = 3.dp)
                                                .size(4.5.dp)
                                                .clip(CircleShape)
                                                .border(1.dp, colors.textMuted, CircleShape),
                                        )
                                    }
                                }
                                MarkdownRichText(
                                    inlines = item.inlines,
                                    style = MarkdownBodyStyle,
                                    textColor = baseTextColor,
                                    onOpenUrl = onOpenUrl,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.CodeBlock -> {
                    MarkdownCodeBlockCard(
                        language = block.language,
                        code = block.code,
                        onCopy = onCopyCode,
                    )
                }

                is MarkdownBlock.BlockQuote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(BlockQuoteShape)
                            .background(colors.surfaceSunken.copy(alpha = 0.55f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(colors.accent.copy(alpha = 0.55f)),
                        )
                        MarkdownBlocks(
                            blocks = block.blocks,
                            baseTextColor = colors.textSecondary,
                            onCopyCode = onCopyCode,
                            onOpenUrl = onOpenUrl,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                is MarkdownBlock.Table -> {
                    MarkdownTable(
                        table = block,
                        onOpenUrl = onOpenUrl,
                    )
                }

                MarkdownBlock.HorizontalRule -> {
                    HorizontalDivider(
                        color = colors.divider,
                        thickness = 0.75.dp,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownCodeBlockCard(
    language: String,
    code: String,
    onCopy: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CodeBlockShape)
            .background(colors.surfaceSunken)
            .border(0.75.dp, colors.divider, CodeBlockShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language.ifBlank { "code" },
                color = colors.textMuted,
                style = MarkdownCodeLangStyle,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(role = Role.Button) { onCopy(code) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Copy,
                    contentDescription = stringResource(R.string.devtools_ai_copy),
                    tint = colors.textMuted,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 8.dp),
        ) {
            SelectionContainer {
                Text(
                    text = code,
                    color = colors.textPrimary,
                    style = MarkdownCodeBlockStyle,
                )
            }
        }
    }
}

@Composable
private fun MarkdownTable(
    table: MarkdownBlock.Table,
    onOpenUrl: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val cellTextStyle = YuukaType.label.copy(fontSize = 12.5.sp, lineHeight = 18.sp)
    val colCount = table.headers.size.coerceAtLeast(1)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TableShape)
            .border(0.75.dp, colors.divider, TableShape),
    ) {
        val minTableWidth = maxWidth
        val minColWidth = maxOf(76.dp, minTableWidth / colCount)
        Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Column(modifier = Modifier.widthIn(min = minTableWidth)) {
                Row(
                    modifier = Modifier
                        .background(colors.surfaceSunken)
                        .height(IntrinsicSize.Min),
                ) {
                    table.headers.forEach { header ->
                        Box(
                            modifier = Modifier
                                .widthIn(min = minColWidth, max = 190.dp)
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        ) {
                            MarkdownRichText(
                                inlines = header,
                                style = cellTextStyle.copy(fontWeight = FontWeight.SemiBold),
                                textColor = colors.textPrimary,
                                onOpenUrl = onOpenUrl,
                            )
                        }
                    }
                }
                table.rows.forEach { row ->
                    HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                    Row(
                        modifier = Modifier
                            .background(colors.surface)
                            .height(IntrinsicSize.Min),
                    ) {
                        row.forEach { cell ->
                            Box(
                                modifier = Modifier
                                    .widthIn(min = minColWidth, max = 190.dp)
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                            ) {
                                MarkdownRichText(
                                    inlines = cell,
                                    style = cellTextStyle,
                                    textColor = colors.textPrimary,
                                    onOpenUrl = onOpenUrl,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownRichText(
    inlines: List<MarkdownInline>,
    style: TextStyle,
    textColor: Color,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val density = LocalDensity.current
    val codeFontSize = (style.fontSize.value * 0.86f).sp
    val codeFontSizePx = with(density) { codeFontSize.toPx() }
    val codeBg = if (colors.isDark) colors.accent.copy(alpha = 0.16f) else colors.accent.copy(alpha = 0.09f)
    val codeBorder = if (colors.isDark) colors.accent.copy(alpha = 0.24f) else colors.accent.copy(alpha = 0.16f)
    val codeColor = colors.accent
    val linkColor = colors.accent

    val fontMetrics = remember(codeFontSizePx) {
        AndroidPaint().apply {
            typeface = Typeface.MONOSPACE
            textSize = codeFontSizePx
        }.fontMetrics
    }
    val hPadPx = with(density) { 2.5.dp.toPx() }
    val vPadPx = with(density) { 1.5.dp.toPx() }
    val lineClampInsetPx = with(density) { 0.75.dp.toPx() }
    val cornerRadiusPx = with(density) { 5.dp.toPx() }
    val borderStrokePx = with(density) { 0.6.dp.toPx() }
    val baselineShiftPx = -fontMetrics.ascent * INLINE_CODE_BASELINE_SHIFT

    val annotated = remember(inlines, codeFontSize, codeColor, linkColor, onOpenUrl) {
        buildInlineAnnotatedString(
            inlines = inlines,
            codeFontSize = codeFontSize,
            codeColor = codeColor,
            linkColor = linkColor,
            onOpenUrl = onOpenUrl,
        )
    }

    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }

    SelectionContainer(modifier = modifier) {
        Text(
            text = annotated,
            color = textColor,
            style = style,
            onTextLayout = { textLayout = it },
            modifier = Modifier.drawBehind {
                val layout = textLayout ?: return@drawBehind
                if (layout.layoutInput.text.text != annotated.text) return@drawBehind
                val annotations = annotated.getStringAnnotations(INLINE_CODE_TAG, 0, annotated.length)
                if (annotations.isEmpty()) return@drawBehind

                val stroke = Stroke(width = borderStrokePx)
                val corner = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                for (range in annotations) {
                    val start = range.start.coerceIn(0, annotated.length)
                    val end = range.end.coerceIn(start, annotated.length)
                    if (end <= start) continue
                    val firstLine = layout.getLineForOffset(start)
                    val lastLine = layout.getLineForOffset((end - 1).coerceAtLeast(start))
                    for (line in firstLine..lastLine) {
                        val segStart = maxOf(start, layout.getLineStart(line))
                        var segEnd = minOf(end, layout.getLineEnd(line, visibleEnd = true))
                        while (segEnd > segStart && annotated.text[segEnd - 1].isWhitespace()) {
                            segEnd--
                        }
                        if (segEnd <= segStart) continue

                        val startBox = layout.getBoundingBox(segStart)
                        val endBox = layout.getBoundingBox(segEnd - 1)
                        val left = (minOf(startBox.left, endBox.left) - hPadPx).coerceAtLeast(0f)
                        val right = (maxOf(startBox.right, endBox.right) + hPadPx).coerceAtMost(size.width)
                        if (right <= left) continue

                        val baseline = layout.getLineBaseline(line) - baselineShiftPx
                        val lineTopBound = layout.getLineTop(line) + lineClampInsetPx
                        val lineBottomBound = layout.getLineBottom(line) - lineClampInsetPx
                        val pillTop = (baseline + fontMetrics.ascent * 0.90f - vPadPx).coerceAtLeast(lineTopBound)
                        val pillBottom = (baseline + fontMetrics.descent * 0.95f + vPadPx).coerceAtMost(lineBottomBound)
                        if (pillBottom <= pillTop) continue

                        val topLeft = Offset(left, pillTop)
                        val rectSize = Size(right - left, pillBottom - pillTop)
                        drawRoundRect(color = codeBg, topLeft = topLeft, size = rectSize, cornerRadius = corner)
                        drawRoundRect(color = codeBorder, topLeft = topLeft, size = rectSize, cornerRadius = corner, style = stroke)
                    }
                }
            },
        )
    }
}

private fun buildInlineAnnotatedString(
    inlines: List<MarkdownInline>,
    codeFontSize: androidx.compose.ui.unit.TextUnit,
    codeColor: Color,
    linkColor: Color,
    onOpenUrl: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    val codeStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = codeFontSize,
        color = codeColor,
        baselineShift = BaselineShift(INLINE_CODE_BASELINE_SHIFT),
    )
    val linkStyle = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline,
        ),
    )
    var lastChar: Char? = null

    fun appendNodes(nodes: List<MarkdownInline>, nextCharAfterList: Char?) {
        nodes.forEachIndexed { idx, node ->
            val nextChar = firstCharOf(nodes, idx + 1) ?: nextCharAfterList
            when (node) {
                is MarkdownInline.Text -> {
                    append(node.value)
                    node.value.lastOrNull()?.let { lastChar = it }
                }

                is MarkdownInline.Code -> {
                    val prev = lastChar
                    if (prev != null && !prev.isWhitespace() && prev !in LEADING_NO_GAP_CHARS) {
                        append(INLINE_CODE_GAP)
                    }
                    pushStringAnnotation(tag = INLINE_CODE_TAG, annotation = "")
                    withStyle(codeStyle) {
                        append(node.value)
                    }
                    pop()
                    node.value.lastOrNull()?.let { lastChar = it }
                    if (nextChar != null && !nextChar.isWhitespace() && nextChar !in TRAILING_NO_GAP_CHARS) {
                        append(INLINE_CODE_GAP)
                        lastChar = INLINE_CODE_GAP
                    }
                }

                is MarkdownInline.Bold -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        appendNodes(node.children, nextChar)
                    }
                }

                is MarkdownInline.Italic -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        appendNodes(node.children, nextChar)
                    }
                }

                is MarkdownInline.Strikethrough -> {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        appendNodes(node.children, nextChar)
                    }
                }

                is MarkdownInline.Link -> {
                    val isHttp = node.url.startsWith("http://", ignoreCase = true) ||
                        node.url.startsWith("https://", ignoreCase = true)
                    if (isHttp) {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "url",
                                styles = linkStyle,
                                linkInteractionListener = { onOpenUrl(node.url) },
                            ),
                        ) {
                            appendNodes(node.label, nextChar)
                        }
                    } else {
                        appendNodes(node.label, nextChar)
                    }
                }
            }
        }
    }

    appendNodes(inlines, nextCharAfterList = null)
}

private fun firstCharOf(nodes: List<MarkdownInline>, startIndex: Int): Char? {
    for (i in startIndex until nodes.size) {
        val ch = firstCharOf(nodes[i])
        if (ch != null) return ch
    }
    return null
}

private fun firstCharOf(node: MarkdownInline): Char? = when (node) {
    is MarkdownInline.Text -> node.value.firstOrNull()
    is MarkdownInline.Code -> node.value.firstOrNull()
    is MarkdownInline.Bold -> firstCharOf(node.children, 0)
    is MarkdownInline.Italic -> firstCharOf(node.children, 0)
    is MarkdownInline.Strikethrough -> firstCharOf(node.children, 0)
    is MarkdownInline.Link -> firstCharOf(node.label, 0)
}
