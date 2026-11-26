package io.github.friendlywizard23.offzap.core.archive

/**
 * How the archive should be searched for what the user typed.
 *
 * Full-text search (SQLite FTS4, `unicode61` tokenizer) is fast and ignores case and accents,
 * but it finds words only by their beginning, cannot see inside runs of Chinese, Japanese, Thai
 * or similar scripts (written without spaces, so a whole run is one "word") and ignores emoji.
 * Such queries fall back to a slower substring search.
 */
sealed class SearchQuery {
    /** An FTS4 `MATCH` expression, see [FtsQuery]. */
    class FullText(val match: String) : SearchQuery()

    /** A `LIKE` pattern using `\` as escape character (`LIKE ? ESCAPE '\'`). */
    class Substring(val pattern: String) : SearchQuery()

    companion object {
        /** Returns null when there is nothing to search for. */
        fun parse(input: String): SearchQuery? {
            val terms = input.split(WHITESPACE).filter { it.isNotEmpty() }
            if (terms.isEmpty()) return null
            if (!hasUnsegmentedScript(input)) FtsQuery.build(input)?.let { return FullText(it) }
            return Substring(terms.joinToString("%", prefix = "%", postfix = "%") { escapeLike(it) })
        }

        private val WHITESPACE = Regex("\\s+")

        fun escapeLike(text: String): String = buildString(text.length) {
            for (c in text) {
                if (c == '\\' || c == '%' || c == '_') append('\\')
                append(c)
            }
        }

        /** True for scripts written without spaces between words, which FTS4 cannot split. */
        fun hasUnsegmentedScript(text: String): Boolean {
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                if (isUnsegmented(cp)) return true
                i += Character.charCount(cp)
            }
            return false
        }

        private fun isUnsegmented(cp: Int): Boolean =
            cp in 0x0E00..0x0EFF || // Thai, Lao
                cp in 0x1000..0x109F || // Myanmar
                cp in 0x1780..0x17FF || // Khmer
                cp in 0x3040..0x30FF || // Hiragana, Katakana
                cp in 0x31F0..0x31FF || // Katakana extensions
                cp in 0x3400..0x4DBF || // CJK extension A
                cp in 0x4E00..0x9FFF || // CJK unified ideographs
                cp in 0xF900..0xFAFF || // CJK compatibility ideographs
                cp in 0xFF66..0xFF9F || // Half-width Katakana
                cp in 0x20000..0x3134F // CJK extensions B–G
    }
}
