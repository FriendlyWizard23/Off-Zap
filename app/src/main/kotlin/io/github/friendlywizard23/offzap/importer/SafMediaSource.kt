package io.github.friendlywizard23.offzap.importer

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import io.github.friendlywizard23.offzap.core.archive.ImportCancelledException
import io.github.friendlywizard23.offzap.core.archive.MediaOpener
import io.github.friendlywizard23.offzap.core.media.MediaFile
import java.io.FileNotFoundException
import java.util.ArrayDeque

/**
 * Lists the files below a folder chosen with ACTION_OPEN_DOCUMENT_TREE. Only names and sizes
 * are read here; files are opened later, one by one, when a message needs them.
 */
internal class SafMediaSource(private val resolver: ContentResolver, private val tree: Uri) {

    class Scan(val files: List<MediaFile>, val unreadableFolders: Int)

    private class Folder(val documentId: String, val path: String, val depth: Int)

    fun scan(onProgress: (files: Int) -> Unit, cancelled: () -> Boolean): Scan {
        val files = ArrayList<MediaFile>()
        val visited = HashSet<String>()
        var unreadableFolders = 0
        val queue = ArrayDeque<Folder>()
        queue.add(Folder(DocumentsContract.getTreeDocumentId(tree), "", 0))
        var reported = 0
        while (true) {
            val folder = queue.poll() ?: break
            if (cancelled()) throw ImportCancelledException()
            if (!visited.add(folder.documentId)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder.documentId)
            val cursor = try {
                resolver.query(children, PROJECTION, null, null, null)
            } catch (e: RuntimeException) {
                null
            }
            if (cursor == null) {
                unreadableFolders++
                continue
            }
            cursor.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1)?.takeIf { it.isNotEmpty() } ?: continue
                    val mime = c.getString(2)
                    val path = if (folder.path.isEmpty()) name else folder.path + "/" + name
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (folder.depth < MAX_DEPTH) queue.add(Folder(id, path, folder.depth + 1))
                    } else {
                        val size = if (c.isNull(3)) -1L else c.getLong(3)
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        files += MediaFile(path, size, uri.toString())
                    }
                }
            }
            if (files.size - reported >= PROGRESS_STEP) {
                reported = files.size
                onProgress(reported)
            }
        }
        onProgress(files.size)
        return Scan(files, unreadableFolders)
    }

    /** Opens the files listed by [scan]. */
    fun opener(): MediaOpener = MediaOpener { file ->
        resolver.openInputStream(Uri.parse(file.handle)) ?: throw FileNotFoundException("Cannot open a media file")
    }

    companion object {
        private val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        private const val MAX_DEPTH = 32
        private const val PROGRESS_STEP = 500
    }
}
