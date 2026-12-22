package com.dmonlab.nodefs.data

enum class LineEnding(val label: String, val sequence: String) {
    LF("LF", "\n"),
    CRLF("CRLF", "\r\n"),
    CR("CR", "\r"),
}

/** Pure-JVM helpers for editor line-ending handling and non-overlapping find/replace matches. */
object TextEditing {
    data class Match(val start: Int, val end: Int)

    fun detectLineEnding(text: String): LineEnding {
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '\r' -> return if (i + 1 < text.length && text[i + 1] == '\n') LineEnding.CRLF else LineEnding.CR
                '\n' -> return LineEnding.LF
            }
            i++
        }
        return LineEnding.LF
    }

    fun normalizeLineEndings(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')

    fun applyLineEnding(text: String, ending: LineEnding): String {
        val normalized = normalizeLineEndings(text)
        return when (ending) {
            LineEnding.LF -> normalized
            LineEnding.CRLF -> normalized.replace("\n", "\r\n")
            LineEnding.CR -> normalized.replace("\n", "\r")
        }
    }

    fun findMatches(
        text: String,
        query: String,
        matchCase: Boolean = false,
        wholeWord: Boolean = false,
    ): List<Match> {
        if (query.isEmpty() || query.length > text.length) return emptyList()
        val result = mutableListOf<Match>()
        var index = 0
        while (index + query.length <= text.length) {
            if (text.regionMatches(index, query, 0, query.length, ignoreCase = !matchCase) &&
                (!wholeWord || isWordBoundary(text, index, index + query.length))
            ) {
                result.add(Match(index, index + query.length))
                index += query.length
            } else {
                index++
            }
        }
        return result
    }

    fun replaceAll(
        text: String,
        query: String,
        replacement: String,
        matchCase: Boolean = false,
        wholeWord: Boolean = false,
    ): Pair<String, Int> {
        val matches = findMatches(text, query, matchCase, wholeWord)
        if (matches.isEmpty()) return text to 0
        val builder = StringBuilder(text.length - matches.sumOf { it.end - it.start } + replacement.length * matches.size)
        var last = 0
        matches.forEach { match ->
            builder.append(text, last, match.start)
            builder.append(replacement)
            last = match.end
        }
        builder.append(text, last, text.length)
        return builder.toString() to matches.size
    }

    fun replaceRange(text: String, match: Match, replacement: String): String {
        if (match.start < 0 || match.end > text.length || match.end < match.start) return text
        return text.replaceRange(match.start, match.end, replacement)
    }

    private fun isWordBoundary(text: String, start: Int, end: Int): Boolean {
        val before = text.getOrNull(start - 1)
        val after = text.getOrNull(end)
        return !isWordChar(before) && !isWordChar(after)
    }

    private fun isWordChar(char: Char?): Boolean {
        if (char == null) return false
        return char.isLetterOrDigit() || char == '_'
    }
}
