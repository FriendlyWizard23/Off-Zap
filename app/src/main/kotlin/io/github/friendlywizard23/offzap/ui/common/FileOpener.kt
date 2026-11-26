package io.github.friendlywizard23.offzap.ui.common

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import io.github.friendlywizard23.offzap.appGraph
import io.github.friendlywizard23.offzap.export.ExportNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Lets another app on the device show a document from an archive ("Open with…").
 *
 * Archived files are named after their checksum, so the file is first copied, under its
 * original name, into the app's cache folder that [FileProvider] serves. That folder is emptied
 * every time Off-Zap starts. Nothing is sent anywhere: the receiving app only gets temporary
 * read access to that one copy.
 */
object FileOpener {

    enum class Result { OPENED, NO_APP, FAILED }

    suspend fun open(context: Context, source: File, displayName: String, mimeType: String?): Result {
        val copy = try {
            withContext(Dispatchers.IO) { copyForSharing(context, source, displayName) }
        } catch (e: IOException) {
            return Result.FAILED
        }
        val uri = try {
            FileProvider.getUriForFile(context, context.packageName + ".files", copy)
        } catch (e: IllegalArgumentException) {
            return Result.FAILED
        }
        val type = mimeType?.takeIf { it.contains('/') && it != "application/octet-stream" } ?: guessMimeType(copy.name)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            Result.OPENED
        } catch (e: ActivityNotFoundException) {
            Result.NO_APP
        } catch (e: SecurityException) {
            Result.FAILED
        }
    }

    private fun copyForSharing(context: Context, source: File, displayName: String): File {
        if (!source.isFile) throw IOException("The file is not in the archive")
        val folder = File(context.appGraph.shareDirectory, UUID.randomUUID().toString())
        if (!folder.mkdirs()) throw IOException("Cannot create a temporary folder")
        val target = File(folder, ExportNames.fileName(displayName, source.name))
        source.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output, BUFFER_SIZE) }
        }
        return target
    }

    fun guessMimeType(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }

    private const val BUFFER_SIZE = 256 * 1024
}
