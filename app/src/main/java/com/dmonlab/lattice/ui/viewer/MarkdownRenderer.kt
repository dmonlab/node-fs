package com.dmonlab.lattice.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Bullet(val text: String, val level: Int) : MarkdownBlock
    data class Numbered(val marker: String, val text: String, val level: Int) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val language: String, val code: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

private data class MarkdownColors(
    val plain: Color,
    val muted: Color,
    val code: Color,
    val codeBackground: Color,
    val link: Color,
)

private val bulletRegex = Regex("""^(\s*)[-*+]\s+(.*)$""")
private val numberedRegex = Regex("""^(\s*)(\d+)[.)]\s+(.*)$""")
private val dividerRegex = Regex("""^([-*_])(\s*\1){2,}$""")

private fun isBlockStart(line: String): Boolean {
    val trimmed = line.trim()
    return trimmed.isEmpty() ||
        trimmed.startsWith("```") ||
        trimmed.startsWith("#") ||
        trimmed.startsWith(">") ||
        bulletRegex.matches(line) ||
        numberedRegex.matches(line) ||
        dividerRegex.matches(trimmed)
}

private fun parseMarkdown(source: String): List<MarkdownBlock> {
    val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraph = StringBuilder()
    var index = 0

    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            blocks.add(MarkdownBlock.Paragraph(paragraph.toString().trim()))
            paragraph.clear()
        }
    }

    while (index < lines.size) {
        val line = lines[index]
        val trimmed = line.trim()

        if (trimmed.startsWith("```")) {
            flushParagraph()
            val language = trimmed.removePrefix("```").trim()
            val code = StringBuilder()
            index++
            while (index < lines.size && !lines[index].trim().startsWith("```")) {
                code.append(lines[index]).append('\n')
                index++
            }
            index++ // skip closing fence if present
            blocks.add(MarkdownBlock.Code(language, code.toString().trimEnd('\n')))
            continue
        }

        if (trimmed.isEmpty()) {
            flushParagraph()
            index++
            continue
        }

        val headingMatch = Regex("""^(#{1,6})(\s+.*|)$""").matchEntire(trimmed)
        if (headingMatch != null) {
            flushParagraph()
            blocks.add(MarkdownBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2].trim()))
            index++
            continue
        }

        if (dividerRegex.matches(trimmed)) {
            flushParagraph()
            blocks.add(MarkdownBlock.Divider)
            index++
            continue
        }

        if (trimmed.startsWith(">")) {
            flushParagraph()
            val quote = StringBuilder()
            while (index < lines.size && lines[index].trim().startsWith(">")) {
                if (quote.isNotEmpty()) quote.append(' ')
                quote.append(lines[index].trim().removePrefix(">").trimStart())
                index++
            }
            blocks.add(MarkdownBlock.Quote(quote.toString()))
            continue
        }

        val bullet = bulletRegex.matchEntire(line)
        if (bullet != null) {
            flushParagraph()
            val level = (bullet.groupValues[1].length / 2).coerceIn(0, 3)
            blocks.add(MarkdownBlock.Bullet(bullet.groupValues[2], level))
            index++
            continue
        }

        val numbered = numberedRegex.matchEntire(line)
        if (numbered != null) {
            flushParagraph()
            val level = (numbered.groupValues[1].length / 2).coerceIn(0, 3)
            blocks.add(MarkdownBlock.Numbered("${numbered.groupValues[2]}.", numbered.groupValues[3], level))
            index++
            continue
        }

        // Paragraph: gather consecutive plain lines.
        paragraph.append(trimmed)
        index++
        if (index >= lines.size || isBlockStart(lines[index])) {
            // Look ahead: a plain next line continues the paragraph; isBlockStart checked above.
        }
        while (index < lines.size && lines[index].isNotBlank() && !isBlockStart(lines[index])) {
            paragraph.append(' ').append(lines[index].trim())
            index++
        }
        flushParagraph()
    }
    flushParagraph()
    return blocks
}

private fun findNextSpecial(text: String, from: Int): Int {
    var index = from
    while (index < text.length) {
        val ch = text[index]
        if (ch == '*' || ch == '_' || ch == '`' || ch == '[' || ch == '~') return index
        index++
    }
    return text.length
}

private fun inlineMarkdown(text: String, colors: MarkdownColors): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        val bold = text.startsWith("**", i) || text.startsWith("__", i)
        val strike = text.startsWith("~~", i)
        when {
            bold -> {
                val marker = text.substring(i, i + 2)
                val end = text.indexOf(marker, i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.plain)) {
                        append(inlineMarkdown(text.substring(i + 2, end), colors))
                    }
                    i = end + 2
                } else {
                    withStyle(SpanStyle(color = colors.plain)) { append(marker) }
                    i += 2
                }
            }

            strike -> {
                val end = text.indexOf("~~", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.muted)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    withStyle(SpanStyle(color = colors.plain)) { append("~~") }
                    i += 2
                }
            }

            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = colors.code,
                            background = colors.codeBackground,
                        ),
                    ) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    withStyle(SpanStyle(color = colors.plain)) { append('`') }
                    i++
                }
            }

            text[i] == '[' -> {
                val close = text.indexOf(']', i + 1)
                val openParen = if (close > i && close + 1 < text.length && text[close + 1] == '(') text.indexOf(')', close + 2) else -1
                if (close > i + 1 && openParen > close + 1) {
                    withStyle(
                        SpanStyle(
                            color = colors.link,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium,
                        ),
                    ) { append(text.substring(i + 1, close)) }
                    i = openParen + 1
                } else {
                    withStyle(SpanStyle(color = colors.plain)) { append('[') }
                    i++
                }
            }

            (text[i] == '*' || text[i] == '_') && i + 1 < text.length && !text[i + 1].isWhitespace() && text[i + 1] != text[i] -> {
                val marker = text[i]
                val end = text.indexOf(marker, i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = colors.plain)) {
                        append(inlineMarkdown(text.substring(i + 1, end), colors))
                    }
                    i = end + 1
                } else {
                    withStyle(SpanStyle(color = colors.plain)) { append(marker) }
                    i++
                }
            }

            else -> {
                val next = findNextSpecial(text, i + 1)
                withStyle(SpanStyle(color = colors.plain)) { append(text.substring(i, next)) }
                i = next
            }
        }
    }
}

/**
 * Native Markdown preview: headings, paragraphs, emphasis, inline code, fenced code blocks,
 * bullet/numbered lists, blockquotes and horizontal rules. Links are styled and readable; they
 * don't launch a browser from the preview.
 */
@Composable
fun MarkdownText(markdown: String, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { parseMarkdown(markdown) }
    val scheme = MaterialTheme.colorScheme
    val colors = remember(scheme) {
        MarkdownColors(
            plain = scheme.onSurface,
            muted = scheme.onSurfaceVariant,
            code = scheme.primary,
            codeBackground = scheme.surfaceContainerHighest,
            link = scheme.primary,
        )
    }
    val typography = MaterialTheme.typography
    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                            2 -> typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                            3 -> typography.titleLarge
                            else -> typography.titleMedium
                        }
                        Text(
                            text = inlineMarkdown(block.text, colors),
                            style = style,
                            modifier = Modifier.padding(top = if (block.level <= 2) 8.dp else 2.dp),
                        )
                    }

                    is MarkdownBlock.Paragraph -> Text(
                        text = inlineMarkdown(block.text, colors),
                        style = typography.bodyLarge,
                    )

                    is MarkdownBlock.Bullet -> Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.level * 16).dp),
                    ) {
                        Text(
                            text = "•",
                            style = typography.bodyLarge,
                            color = scheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.widthIn(min = 20.dp),
                        )
                        Text(
                            text = inlineMarkdown(block.text, colors),
                            style = typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    is MarkdownBlock.Numbered -> Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.level * 16).dp),
                    ) {
                        Text(
                            text = block.marker,
                            style = typography.bodyLarge,
                            color = scheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.widthIn(min = 28.dp),
                        )
                        Text(
                            text = inlineMarkdown(block.text, colors),
                            style = typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    is MarkdownBlock.Quote -> Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(scheme.primary),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = inlineMarkdown(block.text, colors),
                            style = typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    is MarkdownBlock.Code -> Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = block.code,
                            style = typography.bodySmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 19.sp),
                            color = scheme.onSurface,
                            softWrap = false,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(14.dp),
                        )
                    }

                    MarkdownBlock.Divider -> HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                }
            }
        }
    }
}
