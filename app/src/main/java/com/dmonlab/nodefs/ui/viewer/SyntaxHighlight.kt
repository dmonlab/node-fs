package com.dmonlab.nodefs.ui.viewer

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.TextEditing

enum class CodeLanguage(
    val keywords: Set<String>,
    val lineComment: String?,
    val blockStart: String? = null,
    val blockEnd: String? = null,
    val markup: Boolean = false,
    val caseInsensitive: Boolean = false,
) {
    KOTLIN(
        keywords = setOf(
            "package", "import", "class", "interface", "object", "fun", "val", "var", "if", "else", "when", "for",
            "while", "do", "return", "break", "continue", "try", "catch", "finally", "throw", "true", "false", "null",
            "in", "is", "as", "by", "data", "sealed", "enum", "override", "private", "public", "internal", "protected",
            "suspend", "companion", "const", "lateinit", "this", "super", "typealias", "where", "init", "get", "set",
        ),
        lineComment = "//", blockStart = "/*", blockEnd = "*/",
    ),
    JAVA(
        keywords = setOf(
            "package", "import", "class", "interface", "enum", "extends", "implements", "public", "private",
            "protected", "static", "final", "void", "int", "long", "double", "float", "boolean", "char", "byte",
            "short", "if", "else", "for", "while", "do", "return", "break", "continue", "new", "try", "catch",
            "finally", "throw", "throws", "true", "false", "null", "this", "super", "switch", "case", "default",
            "abstract", "synchronized", "volatile", "transient", "instanceof", "record", "var",
        ),
        lineComment = "//", blockStart = "/*", blockEnd = "*/",
    ),
    PYTHON(
        keywords = setOf(
            "def", "class", "import", "from", "as", "if", "elif", "else", "for", "while", "return", "break",
            "continue", "try", "except", "finally", "raise", "with", "lambda", "True", "False", "None", "and",
            "or", "not", "in", "is", "pass", "yield", "global", "nonlocal", "async", "await", "assert", "del",
        ),
        lineComment = "#",
    ),
    SHELL(
        keywords = setOf(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "until", "case", "esac",
            "function", "return", "exit", "export", "local", "readonly", "echo", "cd", "source", "set", "unset",
        ),
        lineComment = "#",
    ),
    JSON(keywords = setOf("true", "false", "null"), lineComment = null),
    XML(keywords = emptySet(), lineComment = null, blockStart = "<!--", blockEnd = "-->", markup = true),
    CONFIG(keywords = setOf("true", "false", "null", "yes", "no", "on", "off"), lineComment = "#", caseInsensitive = true),
    SQL(
        keywords = setOf(
            "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create", "table",
            "drop", "alter", "join", "left", "right", "inner", "outer", "on", "group", "by", "order", "limit",
            "and", "or", "not", "null", "as", "index", "primary", "key", "distinct", "having", "union", "case",
            "when", "then", "else", "end",
        ),
        lineComment = "--", blockStart = "/*", blockEnd = "*/", caseInsensitive = true,
    ),
    GENERIC(keywords = emptySet(), lineComment = null),
}

fun languageForFileName(name: String): CodeLanguage {
    val ext = FileClassifier.extensionOf(name)
    return when (ext) {
        "kt", "kts", "gradle", "groovy" -> CodeLanguage.KOTLIN
        "java", "c", "h", "cpp", "cc", "cxx", "hpp", "cs", "swift", "dart", "go", "rs" -> CodeLanguage.JAVA
        "py" -> CodeLanguage.PYTHON
        "sh", "bash", "zsh", "fish", "ps1", "bat", "cmd" -> CodeLanguage.SHELL
        "json", "jsonl" -> CodeLanguage.JSON
        "xml", "html", "htm", "xhtml", "svg", "vue", "svelte" -> CodeLanguage.XML
        "yaml", "yml", "toml", "ini", "cfg", "conf", "properties", "env" -> CodeLanguage.CONFIG
        "sql" -> CodeLanguage.SQL
        else -> CodeLanguage.GENERIC
    }
}

data class SyntaxColors(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val tag: Color,
    val plain: Color,
)

@Composable
fun rememberSyntaxColors(): SyntaxColors {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        SyntaxColors(
            keyword = scheme.primary,
            string = scheme.tertiary,
            comment = scheme.onSurfaceVariant.copy(alpha = 0.72f),
            number = scheme.secondary,
            tag = scheme.primary,
            plain = scheme.onSurface,
        )
    }
}

/**
 * Lightweight O(n) tokenizer for viewer/editor highlighting. It is intentionally small: comments,
 * strings, numbers, markup tags and keywords. Unknown constructs stay in the plain text colour.
 */
fun highlightCode(text: String, language: CodeLanguage, colors: SyntaxColors): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")
    if (language == CodeLanguage.GENERIC || text.length > MAX_HIGHLIGHT_CHARS) {
        return AnnotatedString(text, spanStyle = SpanStyle(color = colors.plain))
    }
    val builder = buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val c = text[i]

            // Block comments (including XML <!-- -->).
            if (language.blockStart != null && language.blockEnd != null && text.startsWith(language.blockStart, i)) {
                val end = text.indexOf(language.blockEnd, i + language.blockStart.length)
                val stop = if (end < 0) text.length else end + language.blockEnd.length
                withStyle(SpanStyle(color = colors.comment, fontStyle = FontStyle.Italic)) { append(text.substring(i, stop)) }
                i = stop
                continue
            }

            // Line comments (only when not inside a markup tag: XML uses block comments only).
            if (language.lineComment != null && text.startsWith(language.lineComment, i)) {
                val end = text.indexOf('\n', i).let { if (it < 0) text.length else it }
                withStyle(SpanStyle(color = colors.comment, fontStyle = FontStyle.Italic)) { append(text.substring(i, end)) }
                i = end
                continue
            }

            // Markup tags: colour the entire <...> span, with quoted attributes highlighted inside.
            if (language.markup && c == '<') {
                val end = text.indexOf('>', i).let { if (it < 0) text.length - 1 else it }
                var j = i
                while (j <= end) {
                    val ch = text[j]
                    if (ch == '"' || ch == '\'') {
                        val close = text.indexOf(ch, j + 1).let { if (it < 0 || it > end) end else it }
                        withStyle(SpanStyle(color = colors.tag, fontWeight = FontWeight.SemiBold)) { append(text.substring(j, close + 1)) }
                        j = close + 1
                    } else {
                        val nextQuote = text.indexOfFirst(j + 1, end + 1) { it == '"' || it == '\'' }
                        val stop = if (nextQuote < 0) end + 1 else nextQuote
                        withStyle(SpanStyle(color = colors.tag)) { append(text.substring(j, stop)) }
                        j = stop
                    }
                }
                i = end + 1
                continue
            }

            // Strings (double, single and backtick where applicable).
            if (c == '"' || c == '\'' || (c == '`' && language != CodeLanguage.CONFIG)) {
                var j = i + 1
                var escaped = false
                while (j < text.length) {
                    val ch = text[j]
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\' && language != CodeLanguage.JSON) {
                        escaped = true
                    } else if (ch == c) {
                        j++
                        break
                    } else if (ch == '\n' && c != '`') {
                        break
                    }
                    j++
                }
                withStyle(SpanStyle(color = colors.string)) { append(text.substring(i, j)) }
                i = j
                continue
            }

            // Numbers at token boundaries.
            if (c.isDigit() && (i == 0 || !text[i - 1].isLetterOrDigit() && text[i - 1] != '_')) {
                var j = i + 1
                while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) j++
                withStyle(SpanStyle(color = colors.number)) { append(text.substring(i, j)) }
                i = j
                continue
            }

            // Identifiers / keywords.
            if (c.isLetter() || c == '_') {
                var j = i + 1
                while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                val word = text.substring(i, j)
                val isKeyword = language.keywords.let { set ->
                    if (language.caseInsensitive) set.any { it.equals(word, ignoreCase = true) } else word in set
                }
                if (isKeyword) {
                    withStyle(SpanStyle(color = colors.keyword, fontWeight = FontWeight.SemiBold)) { append(word) }
                } else {
                    withStyle(SpanStyle(color = colors.plain)) { append(word) }
                }
                i = j
                continue
            }

            withStyle(SpanStyle(color = colors.plain)) { append(c) }
            i++
        }
    }
    return builder
}

private fun String.indexOfFirst(fromIndex: Int, endExclusive: Int, predicate: (Char) -> Boolean): Int {
    var index = fromIndex
    while (index < endExclusive) {
        if (predicate(this[index])) return index
        index++
    }
    return -1
}

class SyntaxHighlightTransformation(
    private val fileName: String,
    private val colors: SyntaxColors,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val highlighted = highlightCode(text.text, languageForFileName(fileName), colors)
        return TransformedText(highlighted, OffsetMapping.Identity)
    }
}

/** Syntax highlighting plus find-match highlights; the current match gets the stronger colour. */
class EditorHighlightTransformation(
    private val fileName: String,
    private val colors: SyntaxColors,
    private val matches: List<TextEditing.Match>,
    private val currentIndex: Int,
    private val matchBackground: Color,
    private val currentBackground: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val highlighted = highlightCode(text.text, languageForFileName(fileName), colors)
        if (matches.isEmpty()) return TransformedText(highlighted, OffsetMapping.Identity)
        val spans = highlighted.spanStyles.toMutableList()
        matches.forEachIndexed { index, match ->
            if (match.start >= 0 && match.end <= highlighted.text.length && match.start < match.end) {
                spans.add(
                    AnnotatedString.Range(
                        SpanStyle(background = if (index == currentIndex) currentBackground else matchBackground),
                        match.start,
                        match.end,
                    ),
                )
            }
        }
        return TransformedText(AnnotatedString(highlighted.text, spans, highlighted.paragraphStyles), OffsetMapping.Identity)
    }
}

const val MAX_HIGHLIGHT_CHARS = 60_000
