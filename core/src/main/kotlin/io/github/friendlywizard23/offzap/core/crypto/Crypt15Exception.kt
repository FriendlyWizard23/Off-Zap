package io.github.friendlywizard23.offzap.core.crypto

import java.io.IOException

/** Every failure while reading or decrypting a backup, with a machine-readable [reason]. */
class Crypt15Exception(
    val reason: Reason,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {

    enum class Reason {
        /** The file is empty or does not start with a Crypt14/15 backup prefix. */
        NOT_A_BACKUP,

        /** The backup prefix could not be parsed. */
        MALFORMED_HEADER,

        /** A `.crypt14` (or older) backup; these need WhatsApp's server-side key and are not supported. */
        UNSUPPORTED_CRYPT14,

        /** The key is not 64 hexadecimal digits (or a valid key file). */
        INVALID_KEY_FORMAT,

        /** The key does not decrypt this backup. */
        WRONG_KEY,

        /** The authentication tag or compressed stream is invalid: the file is damaged or incomplete. */
        CORRUPTED,

        /** A multi-file (ZIP) backup, such as WhatsApp's "export" format. Not supported. */
        UNSUPPORTED_MULTI_FILE,

        /** The decrypted content is not a SQLite database. */
        UNEXPECTED_CONTENT,
    }
}
