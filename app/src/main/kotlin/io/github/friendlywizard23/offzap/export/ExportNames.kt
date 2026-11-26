package io.github.friendlywizard23.offzap.export

/**
 * Makes chat titles and attachment names safe as file names inside a ZIP file and on the file
 * systems it is extracted to (FAT/exFAT and NTFS forbid `\ / : * ? " < > |`).
 */
object ExportNames {
    private const val MAX_FOLDER_CHARS = 60
    private const val MAX_FILE_CHARS = 100
    private const val FORBIDDEN = "\\/:*?\"<>|"
    private val RESERVED = setOf(
        "con", "prn", "aux", "nul",
        "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
        "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9",
    )

    /** Folder name for a chat: its title plus its id, which keeps equal titles apart. */
    fun chatFolder(title: String, chatId: Long): String = "${clean(title, MAX_FOLDER_CHARS, "Chat")} ($chatId)"

    /** A safe file name; the extension is kept when the name has to be shortened. */
    fun fileName(name: String, fallback: String): String {
        val cleaned = clean(name, Int.MAX_VALUE, fallback)
        val dot = cleaned.lastIndexOf('.')
        val hasExtension = dot > 0 && cleaned.length - dot in 2..10
        val base = if (hasExtension) cleaned.substring(0, dot) else cleaned
        val extension = if (hasExtension) cleaned.substring(dot) else ""
        val shortBase = truncate(base, MAX_FILE_CHARS - extension.length).trimEnd(' ', '.')
        return (shortBase.ifEmpty { fallback } + extension)
    }

    /** Returns [name], or "name (2).ext", "name (3).ext"… if it is already in [taken] (case-insensitively). */
    fun unique(name: String, taken: MutableSet<String>): String {
        if (taken.add(name.lowercase())) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = "$base ($n)$extension"
            if (taken.add(candidate.lowercase())) return candidate
            n++
        }
    }

    private fun clean(name: String, maxChars: Int, fallback: String): String {
        val sb = StringBuilder(name.length)
        for (c in name) {
            sb.append(if (c < ' ' || c == '\u007f' || c in FORBIDDEN) '_' else c)
        }
        var result = truncate(sb.toString().trim(), maxChars).trim().trimEnd('.').trim()
        if (result.isEmpty() || result.all { it == '.' || it == '_' }) result = fallback
        if (result.substringBefore('.').lowercase() in RESERVED) result = "_$result"
        return result
    }

    /** Shortens [text] to at most [maxChars] UTF-16 units without splitting a surrogate pair. */
    private fun truncate(text: String, maxChars: Int): String {
        if (maxChars <= 0) return ""
        if (text.length <= maxChars) return text
        var end = maxChars
        if (Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end)
    }
}
