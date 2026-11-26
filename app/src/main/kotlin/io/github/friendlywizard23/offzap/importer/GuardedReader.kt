package io.github.friendlywizard23.offzap.importer

import io.github.friendlywizard23.offzap.core.msgstore.MsgstoreReader
import java.util.concurrent.CancellationException

/**
 * Makes preview images optional. On Android a single cursor row is limited to about 2 MB, and a
 * few WhatsApp databases contain larger thumbnails or group pictures; reading one fails. Losing
 * a preview image must not stop an import, so such failures are counted and skipped.
 */
internal class GuardedReader(private val delegate: MsgstoreReader) : MsgstoreReader by delegate {

    /** Preview images that could not be read. */
    var failedThumbnails = 0
        private set

    var groupPhotosFailed = false
        private set

    override fun thumbnail(messageId: Long): ByteArray? = try {
        delegate.thumbnail(messageId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        failedThumbnails++
        null
    }

    override fun groupPhotos(): Map<Long, ByteArray> = try {
        delegate.groupPhotos()
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        groupPhotosFailed = true
        emptyMap()
    }
}
