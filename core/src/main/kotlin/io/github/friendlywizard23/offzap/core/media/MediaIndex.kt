package io.github.friendlywizard23.offzap.core.media

/**
 * A file in the media folder chosen by the user.
 *
 * @param relativePath path below the chosen folder, with `/` separators
 * @param size length in bytes
 * @param handle how the app opens the file again (a content URI on Android, a path in tests)
 */
class MediaFile(val relativePath: String, val size: Long, val handle: String) {
    val name: String get() = relativePath.substringAfterLast('/')
}

/**
 * Finds the file WhatsApp saved for a message among the files of the chosen folder.
 *
 * The folder may be the `WhatsApp` folder, its `Media` subfolder or a copy anywhere else, and
 * WhatsApp recorded paths either relative (`Media/WhatsApp Images/…`) or absolute. Files are
 * therefore matched by name and ranked by size and by how many trailing folders they share
 * with the recorded path. The importer then checks the winner against the SHA-256 that
 * WhatsApp recorded, when there is one.
 */
class MediaIndex(files: Iterable<MediaFile>) {
    private val byName = HashMap<String, MutableList<MediaFile>>()
    private val bySize = HashMap<Long, MutableList<MediaFile>>()

    val fileCount: Int

    init {
        var count = 0
        for (file in files) {
            count++
            byName.getOrPut(file.name.lowercase()) { ArrayList(1) } += file
            if (file.size > 0L) bySize.getOrPut(file.size) { ArrayList(1) } += file
        }
        fileCount = count
    }

    /** Files that may belong to a message, best match first. */
    fun candidates(filePath: String?, mediaName: String?, size: Long?): List<MediaFile> {
        val wanted = filePath?.let { splitPath(it) }.orEmpty()
        val names = LinkedHashSet<String>()
        wanted.lastOrNull()?.let { names += it.lowercase() }
        mediaName?.let { splitPath(it).lastOrNull() }?.let { names += it.lowercase() }
        val found = LinkedHashSet<MediaFile>()
        for (name in names) byName[name]?.let { found += it }
        if (found.isEmpty()) return emptyList()
        val scored = found.map { it to score(it, wanted, size) }
        return scored.sortedWith(compareByDescending<Pair<MediaFile, Int>> { it.second }.thenBy { it.first.relativePath })
            .map { it.first }
    }

    /**
     * Files of exactly [size] bytes, used to find renamed files by content hash. Returns nothing
     * when more than [limit] files share the size, to keep hashing bounded.
     */
    fun sameSize(size: Long?, limit: Int): List<MediaFile> {
        if (size == null || size <= 0L) return emptyList()
        val files = bySize[size] ?: return emptyList()
        return if (files.size <= limit) files.toList() else emptyList()
    }

    companion object {
        private const val SIZE_MATCH = 1_000
        private const val FOLDER_MATCH = 10

        fun splitPath(path: String): List<String> =
            path.trim().removePrefix("file://").replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }

        /** Higher is better: same size first, then the number of matching trailing folders. */
        fun score(file: MediaFile, wanted: List<String>, size: Long?): Int {
            var score = 0
            if (size != null && size > 0L) score += if (file.size == size) SIZE_MATCH else -SIZE_MATCH
            val have = splitPath(file.relativePath)
            var i = have.size - 2
            var j = wanted.size - 2
            while (i >= 0 && j >= 0 && have[i].equals(wanted[j], ignoreCase = true)) {
                score += FOLDER_MATCH
                i--
                j--
            }
            return score
        }
    }
}
