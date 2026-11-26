package io.github.friendlywizard23.offzap.core.testing

import io.github.friendlywizard23.offzap.core.db.SqlRow
import io.github.friendlywizard23.offzap.core.db.SqlSource
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

/**
 * [SqlSource] over an in-memory SQLite database (xerial sqlite-jdbc), converting values the same
 * way the Android implementation does: SQLite is dynamically typed, and old WhatsApp databases
 * store some numbers as text.
 */
class JdbcSqlSource private constructor(private val connection: Connection) : SqlSource, AutoCloseable {

    override fun query(sql: String, args: List<Any?>, onRow: (SqlRow) -> Unit) {
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { i, arg -> statement.setObject(i + 1, arg) }
            statement.executeQuery().use { rs ->
                val meta = rs.metaData
                val index = HashMap<String, Int>()
                for (i in 1..meta.columnCount) {
                    val name = meta.getColumnLabel(i).lowercase()
                    if (name !in index) index[name] = i
                }
                val row = Row(rs, index)
                while (rs.next()) onRow(row)
            }
        }
    }

    override fun execute(sql: String) {
        connection.createStatement().use { it.execute(sql) }
    }

    /** Runs a script whose statements each end with `;` at the end of a line. */
    fun runScript(script: String) {
        val current = StringBuilder()
        for (line in script.lines()) {
            if (current.isEmpty() && (line.isBlank() || line.trimStart().startsWith("--"))) continue
            current.append(line).append('\n')
            if (line.trimEnd().endsWith(";")) {
                execute(current.toString().trimEnd().removeSuffix(";"))
                current.setLength(0)
            }
        }
        check(current.isBlank()) { "Unterminated statement: $current" }
    }

    override fun close() = connection.close()

    private class Row(private val rs: ResultSet, private val index: Map<String, Int>) : SqlRow {
        private fun value(column: String): Any? =
            rs.getObject(index[column.lowercase()] ?: throw IllegalArgumentException("No column $column"))

        override fun long(column: String): Long? = when (val v = value(column)) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull()
            else -> null
        }

        override fun double(column: String): Double? = when (val v = value(column)) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        }

        override fun string(column: String): String? = when (val v = value(column)) {
            null -> null
            is ByteArray -> String(v, Charsets.UTF_8)
            else -> v.toString()
        }

        override fun blob(column: String): ByteArray? = when (val v = value(column)) {
            is ByteArray -> v
            is String -> v.toByteArray(Charsets.UTF_8)
            else -> null
        }
    }

    companion object {
        fun inMemory(): JdbcSqlSource = JdbcSqlSource(DriverManager.getConnection("jdbc:sqlite::memory:"))

        /** A fresh in-memory database populated from a test resource script. */
        fun fromResource(name: String): JdbcSqlSource {
            val script = requireNotNull(JdbcSqlSource::class.java.getResource(name)) { "Missing resource $name" }
                .readText(Charsets.UTF_8)
            return inMemory().also { it.runScript(script) }
        }
    }
}
