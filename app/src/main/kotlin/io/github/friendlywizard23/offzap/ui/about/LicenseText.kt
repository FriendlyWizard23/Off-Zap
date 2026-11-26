package io.github.friendlywizard23.offzap.ui.about

/** License texts shipped in `assets/licenses/` (see docs/THIRD_PARTY_NOTICES.md). */
internal enum class LicenseText(val title: String, val asset: String) {
    OFF_ZAP("MIT License", "licenses/off-zap.txt"),
    APACHE_2("Apache License 2.0", "licenses/apache-2.0.txt"),
    BOUNCY_CASTLE("Bouncy Castle License (MIT)", "licenses/bouncycastle.txt"),
    SQLCIPHER("SQLCipher License (BSD 3-Clause)", "licenses/sqlcipher.txt"),
    GPL2_CLASSPATH("GPL v2 with the Classpath Exception", "licenses/desugar_jdk_libs.txt"),
    ;

    companion object {
        /**
         * Joins the hard-wrapped lines of a plain-text license so that it wraps to the width of
         * a phone screen. Blank lines still separate paragraphs and list items ("1.", "(a)",
         * "b)", "-") still start on a new line. Only whitespace changes: the words stay the same.
         */
        fun reflow(text: String): String =
            text.replace("\r\n", "\n")
                .split(PARAGRAPH_BREAK)
                .map { joinLines(it) }
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")

        private fun joinLines(paragraph: String): String {
            val out = StringBuilder()
            for (raw in paragraph.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                if (out.isNotEmpty()) out.append(if (LIST_ITEM.containsMatchIn(line)) '\n' else ' ')
                out.append(line)
            }
            return out.toString()
        }

        private val PARAGRAPH_BREAK = Regex("\n[ \t]*\n\\s*")
        private val LIST_ITEM = Regex("""^([-*•]|\(?([0-9]{1,2}|[a-z])[.)])\s""")
    }
}
