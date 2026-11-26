package io.github.friendlywizard23.offzap.ui.images

import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.key.Keyer
import coil3.request.Options
import coil3.video.VideoFrameDecoder
import io.github.friendlywizard23.offzap.data.ArchiveSessions
import okio.Buffer
import okio.FileSystem
import java.io.FileNotFoundException

/** The preview picture WhatsApp stored with a message, kept in the archive database. */
data class ArchiveThumbnail(val archiveId: String, val messageId: Long)

/** The picture of a chat, kept in the archive database. */
data class ArchiveAvatar(val archiveId: String, val chatId: Long)

/**
 * Image loading for the viewer. Media files are plain files in the app's private storage and
 * are loaded as [java.io.File]s; previews and chat pictures are read from the encrypted archive
 * database. Decoded images are cached in memory only: no disk cache, no network.
 */
object ArchiveImages {

    fun newImageLoader(context: PlatformContext, sessions: ArchiveSessions): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(ThumbnailKeyer)
                add(AvatarKeyer)
                add(ThumbnailFetcherFactory(sessions))
                add(AvatarFetcherFactory(sessions))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    // Animated stickers (WebP) and GIFs.
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(VideoFrameDecoder.Factory())
            }
            .diskCache(null)
            .build()
}

private object ThumbnailKeyer : Keyer<ArchiveThumbnail> {
    override fun key(data: ArchiveThumbnail, options: Options): String = "thumbnail:${data.archiveId}:${data.messageId}"
}

private object AvatarKeyer : Keyer<ArchiveAvatar> {
    override fun key(data: ArchiveAvatar, options: Options): String = "avatar:${data.archiveId}:${data.chatId}"
}

private class ThumbnailFetcherFactory(private val sessions: ArchiveSessions) : Fetcher.Factory<ArchiveThumbnail> {
    override fun create(data: ArchiveThumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
        BlobFetcher { sessions.databaseBlocking(data.archiveId).dao().thumbnail(data.messageId) }
}

private class AvatarFetcherFactory(private val sessions: ArchiveSessions) : Fetcher.Factory<ArchiveAvatar> {
    override fun create(data: ArchiveAvatar, options: Options, imageLoader: ImageLoader): Fetcher =
        BlobFetcher { sessions.databaseBlocking(data.archiveId).dao().avatar(data.chatId) }
}

/** Serves image bytes stored in the database; Coil runs [fetch] off the main thread. */
private class BlobFetcher(private val load: () -> ByteArray?) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bytes = load()
        if (bytes == null || bytes.isEmpty()) throw FileNotFoundException("No picture stored")
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), FileSystem.SYSTEM),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }
}
