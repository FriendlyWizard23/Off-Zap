package io.github.friendlywizard23.offzap.data.sql

import android.database.Cursor
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.friendlywizard23.offzap.core.db.SqlRow
import io.github.friendlywizard23.offzap.core.db.SqlSource
import java.util.Locale

/** [SqlSource] on top of an Android database, used to read the decrypted WhatsApp database. */
class SupportSqlSource(private val db: SupportSQLiteDatabase) : SqlSource {

    override fun query(sql: String, args: List<Any?>, onRow: (SqlRow) -> Unit) {
        db.query(SimpleSQLiteQuery(sql, args.toTypedArray())).use { cursor ->
            val row = CursorRow(cursor)
            while (cursor.moveToNext()) onRow(row)
        }
    }

    override fun execute(sql: String) = db.execSQL(sql)
}

/**
 * The current row of [cursor]. Values are converted like SQLite's own loose typing would:
 * numeric text is read as a number, text as a blob and numbers as text.
 */
internal class CursorRow(private val cursor: Cursor) : SqlRow {
    private val columns: Map<String, Int> = HashMap<String, Int>().also { map ->
        val names = cursor.columnNames
        for (i in names.indices) {
            val key = names[i].lowercase(Locale.ROOT)
            if (!map.containsKey(key)) map[key] = i
        }
    }

    private fun index(column: String): Int =
        columns[column.lowercase(Locale.ROOT)] ?: throw IllegalArgumentException("No column $column")

    override fun long(column: String): Long? {
        val i = index(column)
        return when (cursor.getType(i)) {
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i).toLong()
            Cursor.FIELD_TYPE_STRING -> cursor.getString(i)?.trim()?.toLongOrNull()
            else -> null
        }
    }

    override fun double(column: String): Double? {
        val i = index(column)
        return when (cursor.getType(i)) {
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i).toDouble()
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i)
            Cursor.FIELD_TYPE_STRING -> cursor.getString(i)?.trim()?.toDoubleOrNull()
            else -> null
        }
    }

    override fun string(column: String): String? {
        val i = index(column)
        return when (cursor.getType(i)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i).toString()
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i).toString()
            Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(i)?.toString(Charsets.UTF_8)
            else -> cursor.getString(i)
        }
    }

    override fun blob(column: String): ByteArray? {
        val i = index(column)
        return when (cursor.getType(i)) {
            Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(i)
            Cursor.FIELD_TYPE_STRING -> cursor.getString(i)?.toByteArray(Charsets.UTF_8)
            else -> null
        }
    }
}
