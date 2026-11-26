package io.github.friendlywizard23.offzap.core.contacts

/**
 * Small RFC 4180 CSV reader. Accepts `,`, `;` and tab delimiters, CRLF/LF/CR line ends,
 * quoted fields with embedded delimiters, quotes and newlines, and a leading UTF-8 BOM.
 */
object CsvParser {
    private val CANDIDATES = charArrayOf(',', ';', '\t')

    fun parse(text: String, delimiter: Char = detectDelimiter(text)): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = if (text.startsWith('\uFEFF')) 1 else 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else if (c == '"' && field.isEmpty()) {
                inQuotes = true
            } else if (c == delimiter) {
                row += field.toString()
                field.setLength(0)
            } else if (c == '\r' || c == '\n') {
                row += field.toString()
                field.setLength(0)
                rows += row
                row = ArrayList()
                if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
            } else {
                field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    /** Picks the candidate delimiter that occurs most often (outside quotes) in the first line. */
    fun detectDelimiter(text: String): Char {
        val counts = IntArray(CANDIDATES.size)
        var inQuotes = false
        for (c in text) {
            if (c == '"') inQuotes = !inQuotes
            if (inQuotes) continue
            if (c == '\n' || c == '\r') break
            val index = CANDIDATES.indexOf(c)
            if (index >= 0) counts[index]++
        }
        var best = 0
        for (i in counts.indices) if (counts[i] > counts[best]) best = i
        return CANDIDATES[best]
    }
}
