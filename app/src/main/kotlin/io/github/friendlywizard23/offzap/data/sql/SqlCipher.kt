package io.github.friendlywizard23.offzap.data.sql

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Helpers around SQLCipher for Android, which provides the SQLite library of the whole app.
 *
 * SQLCipher is used in two ways:
 * - every archive database is encrypted with its own random 256-bit key. The key is passed in
 *   SQLCipher's raw-key syntax (`x'…'`), so no password-based key derivation is involved;
 * - plain SQLite files (the decrypted WhatsApp database during an import, temporary export
 *   files) are opened with an empty key, which SQLCipher treats as "not encrypted".
 */
object SqlCipher {
    const val KEY_BYTES = 32

    private val lock = Any()

    @Volatile
    private var loaded = false

    private val hexDigits = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)

    fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (!loaded) {
                System.loadLibrary("sqlcipher")
                loaded = true
            }
        }
    }

    /**
     * Returns [key] in SQLCipher's raw-key syntax, `x'<64 hex digits>'`, as ASCII bytes. It is
     * built without an intermediate String so that the caller can wipe it.
     */
    fun rawKeyPassphrase(key: ByteArray): ByteArray {
        require(key.size == KEY_BYTES) { "Archive keys have $KEY_BYTES bytes" }
        val out = ByteArray(3 + KEY_BYTES * 2)
        out[0] = 'x'.code.toByte()
        out[1] = '\''.code.toByte()
        var i = 2
        for (b in key) {
            val v = b.toInt() and 0xFF
            out[i++] = hexDigits[v ushr 4]
            out[i++] = hexDigits[v and 0x0F]
        }
        out[i] = '\''.code.toByte()
        return out
    }

    /**
     * Opens (or creates) the plain SQLite file [file] for reading and writing. The schema version
     * stored in the file is left unchanged.
     */
    fun openPlain(context: Context, file: File): PlainDatabase {
        ensureLoaded()
        val userVersion = readUserVersion(file)
        // SupportSQLiteOpenHelper needs a version >= 1 and rewrites the stored one when they
        // differ, so the helper is given the stored version and a no-op callback.
        val helperVersion = maxOf(1, userVersion)
        val callback = object : SupportSQLiteOpenHelper.Callback(helperVersion) {
            override fun onCreate(db: SupportSQLiteDatabase) = Unit

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

            override fun onCorruption(db: SupportSQLiteDatabase) = Unit
        }
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(file.absolutePath)
            .callback(callback)
            .build()
        val helper = SupportOpenHelperFactory(ByteArray(0)).create(configuration)
        val db = try {
            helper.writableDatabase
        } catch (e: RuntimeException) {
            helper.close()
            throw e
        }
        if (userVersion != helperVersion) db.execSQL("PRAGMA user_version = $userVersion")
        return PlainDatabase(helper, db)
    }

    /**
     * Writes an encrypted copy of the plain database [plain] into the new file [target], using
     * SQLCipher's documented `ATTACH … KEY` + `sqlcipher_export()` procedure.
     */
    fun exportEncrypted(plain: SupportSQLiteDatabase, target: File, passphrase: ByteArray) {
        val version = plain.queryLong("PRAGMA main.user_version") ?: 0L
        plain.execSQL("ATTACH DATABASE ? AS enc KEY ?", arrayOf<Any?>(target.absolutePath, passphrase))
        try {
            plain.query("SELECT sqlcipher_export('enc')").use { it.moveToFirst() }
            plain.execSQL("PRAGMA enc.user_version = $version")
        } finally {
            plain.execSQL("DETACH DATABASE enc")
        }
    }

    /**
     * Writes a plain copy of the encrypted database [source] into the new file [target]
     * (`sqlcipher_export(target, source)`).
     */
    fun exportPlain(context: Context, source: File, passphrase: ByteArray, target: File) {
        openPlain(context, target).use { plain ->
            val db = plain.db
            // Opening the new file created Android's locale table; sqlcipher_export copies the
            // source's own one and fails on tables that already exist.
            db.execSQL("DROP TABLE IF EXISTS main.android_metadata")
            db.execSQL("ATTACH DATABASE ? AS enc KEY ?", arrayOf<Any?>(source.absolutePath, passphrase))
            try {
                db.query("SELECT sqlcipher_export('main', 'enc')").use { it.moveToFirst() }
                val version = db.queryLong("PRAGMA enc.user_version") ?: 0L
                db.execSQL("PRAGMA main.user_version = $version")
            } finally {
                db.execSQL("DETACH DATABASE enc")
            }
        }
    }

    /** The `user_version` field of a plain SQLite file's header, or 0. */
    fun readUserVersion(file: File): Int {
        if (!file.isFile || file.length() < 100) return 0
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(60)
            return raf.readInt()
        }
    }
}

/** A plain database opened with [SqlCipher.openPlain]. */
class PlainDatabase internal constructor(
    private val helper: SupportSQLiteOpenHelper,
    val db: SupportSQLiteDatabase,
) : Closeable {
    override fun close() = helper.close()
}

/** First column of the first row as a long, or null. */
fun SupportSQLiteDatabase.queryLong(sql: String): Long? =
    query(sql).use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null }

/** `PRAGMA quick_check` problems; empty when the database is intact. */
fun SupportSQLiteDatabase.quickCheck(maxErrors: Int = 20): List<String> {
    val problems = ArrayList<String>()
    query("PRAGMA quick_check($maxErrors)").use { cursor ->
        while (cursor.moveToNext()) {
            val line = cursor.getString(0) ?: continue
            if (!line.equals("ok", ignoreCase = true)) problems += line
        }
    }
    return problems
}
