package io.github.friendlywizard23.offzap.ui.common

/** Text with the character ranges that matched a search. */
class Highlighted(val text: String, val ranges: List<IntRange>)

/** Finds the parts of a search result to emphasize. Plain Kotlin, unit-tested. */
object Highlights {
    /** Marks the archive's full-text `snippet()` query puts around matches. */
    const val START = '\u0002'
    const val END = '\u0003'

    /** Removes the [START]/[END] marks from an FTS snippet and records what they enclosed. */
    fun parseSnippet(snippet: String): Highlighted {
        val text = StringBuilder(snippet.length)
        val ranges = ArrayList<IntRange>()
        var start = -1
        for (c in snippet) {
            when (c) {
                START -> start = text.length
                END -> {
                    if (start >= 0 && start < text.length) ranges += start until text.length
                    start = -1
                }
                else -> text.append(c)
            }
        }
        return Highlighted(text.toString(), ranges)
    }

    /** Finds every occurrence of [terms] in [text], ignoring case; overlapping matches are merged. */
    fun find(text: String, terms: List<String>): Highlighted {
        val found = ArrayList<IntRange>()
        for (term in terms) {
            if (term.isEmpty()) continue
            var from = 0
            while (from <= text.length - term.length) {
                val index = text.indexOf(term, from, ignoreCase = true)
                if (index < 0) break
                found += index until index + term.length
                from = index + term.length
            }
        }
        return Highlighted(text, merge(found))
    }

    /** The words of a search to mark: what was typed, split at spaces, without surrounding punctuation. */
    fun terms(input: String): List<String> =
        input.split(WHITESPACE)
            .map { word -> word.trim { !it.isLetterOrDigit() }.ifEmpty { word } }
            .filter { it.isNotEmpty() }
            .distinct()

    /**
     * One line of [text] around the first match of [terms], about [length] characters long, with
     * "…" where the text was cut and every match inside marked. For results without a snippet.
     */
    fun excerpt(text: String, terms: List<String>, length: Int = 120, before: Int = 30): Highlighted {
        val flat = flatten(text)
        val matches = find(flat, terms).ranges
        val first = matches.firstOrNull()?.first ?: 0
        var start = (first - before).coerceAtLeast(0)
        if (start > 0 && flat[start - 1] != ' ') {
            // Start at a word instead of in the middle of one.
            val space = flat.indexOf(' ', start)
            if (space in start until first) start = space + 1
        }
        if (start in 1 until first && Character.isLowSurrogate(flat[start])) start++
        var end = (start + length).coerceAtMost(flat.length)
        if (end in start + 1 until flat.length && Character.isHighSurrogate(flat[end - 1])) end--
        val prefix = if (start > 0) ELLIPSIS else ""
        val suffix = if (end < flat.length) ELLIPSIS else ""
        val shift = prefix.length - start
        val ranges = ArrayList<IntRange>()
        for (range in matches) {
            val from = maxOf(range.first, start)
            val to = minOf(range.last, end - 1)
            if (from <= to) ranges += (from + shift)..(to + shift)
        }
        return Highlighted(prefix + flat.substring(start, end) + suffix, ranges)
    }

    /** [highlighted] with line breaks replaced by spaces; the text keeps its length, so the ranges stay valid. */
    fun oneLine(highlighted: Highlighted): Highlighted = Highlighted(flatten(highlighted.text), highlighted.ranges)

    /** [highlighted] after [prefix], with its ranges moved along. */
    fun prefixed(prefix: String, highlighted: Highlighted): Highlighted {
        if (prefix.isEmpty()) return highlighted
        val n = prefix.length
        return Highlighted(prefix + highlighted.text, highlighted.ranges.map { (it.first + n)..(it.last + n) })
    }

    private const val ELLIPSIS = "…"
    private val WHITESPACE = Regex("\\s+")

    private fun flatten(text: String): String = text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')

    private fun merge(ranges: List<IntRange>): List<IntRange> {
        if (ranges.size < 2) return ranges
        val sorted = ranges.sortedBy { it.first }
        val merged = ArrayList<IntRange>()
        var current = sorted[0]
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.first <= current.last + 1) {
                current = current.first..maxOf(current.last, next.last)
            } else {
                merged += current
                current = next
            }
        }
        merged += current
        return merged
    }
}
