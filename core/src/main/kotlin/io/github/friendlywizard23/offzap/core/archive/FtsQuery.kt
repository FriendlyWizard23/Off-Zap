package io.github.friendlywizard23.offzap.core.archive

/**
 * Turns what the user typed into an SQLite FTS4 `MATCH` expression: every word must occur, as
 * the start of a word. Each term is quoted, so FTS operators (`OR`, `NEAR`, `-`, `"`) typed by
 * the user are searched as text instead of changing the query.
 *
 * Words are split like FTS4's `unicode61` tokenizer splits them: letters, digits and combining
 * marks belong to words; spaces, punctuation and symbols separate them.
 */
object FtsQuery {
    private const val MAX_TERMS = 12

    fun build(input: String): String? {
        val terms = LinkedHashSet<String>()
        val current = StringBuilder()
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            if (isWordChar(cp)) {
                current.appendCodePoint(cp)
            } else if (current.isNotEmpty()) {
                terms += current.toString()
                current.setLength(0)
            }
            i += Character.charCount(cp)
        }
        if (current.isNotEmpty()) terms += current.toString()
        if (terms.isEmpty()) return null
        return terms.take(MAX_TERMS).joinToString(" ") { "\"$it*\"" }
    }

    private fun isWordChar(cp: Int): Boolean {
        if (Character.isLetterOrDigit(cp)) return true
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt(),
            Character.PRIVATE_USE.toInt(),
            -> true
            else -> false
        }
    }
}
