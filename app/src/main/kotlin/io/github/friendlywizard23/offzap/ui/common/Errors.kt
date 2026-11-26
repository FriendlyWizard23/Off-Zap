package io.github.friendlywizard23.offzap.ui.common

import io.github.friendlywizard23.offzap.data.ArchiveUnavailableException

/** Text for a failure while reading an archive. Shown on screen only, never logged. */
fun archiveErrorMessage(e: Throwable): String = when (e) {
    is ArchiveUnavailableException -> e.message ?: "This archive cannot be opened."
    is OutOfMemoryError -> "There is not enough memory to show this. Close other apps and try again."
    else -> "The archive could not be read (" + (e.message ?: e.javaClass.simpleName) + ")."
}
