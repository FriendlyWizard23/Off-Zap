package io.github.friendlywizard23.offzap.core.testing

import io.github.friendlywizard23.offzap.core.archive.MediaOpener
import io.github.friendlywizard23.offzap.core.media.MediaFile
import io.github.friendlywizard23.offzap.core.media.MediaIndex
import java.io.File
import java.io.FileInputStream

/** A media folder on the local disk, standing in for the folder the user picks on Android. */
class FolderMedia(private val root: File) {

    fun write(relativePath: String, content: ByteArray): File {
        val file = File(root, relativePath)
        file.parentFile.mkdirs()
        file.writeBytes(content)
        return file
    }

    fun write(relativePath: String, content: String): File = write(relativePath, content.toByteArray(Charsets.UTF_8))

    fun index(): MediaIndex = MediaIndex(
        root.walkTopDown().filter { it.isFile }.map { file ->
            MediaFile(file.relativeTo(root).invariantSeparatorsPath, file.length(), file.absolutePath)
        }.toList(),
    )

    val opener = MediaOpener { FileInputStream(it.handle) }
}
