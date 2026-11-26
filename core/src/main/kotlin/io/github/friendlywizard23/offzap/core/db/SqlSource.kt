package io.github.friendlywizard23.offzap.core.db

/**
 * Minimal SQL access used by the msgstore readers, so the same parsing code runs on Android
 * (through SQLCipher's bundled SQLite) and in plain JVM unit tests (through JDBC).
 */
interface SqlSource {
    /** Runs [sql] with positional [args] and calls [onRow] for every row, in order. */
    fun query(sql: String, args: List<Any?> = emptyList(), onRow: (SqlRow) -> Unit)

    /**
     * Executes a statement that returns no rows. Only used on Off-Zap's private working copy
     * of a decrypted database (helper indexes); the user's original backup is never modified.
     */
    fun execute(sql: String)
}

/** One result row. Columns are addressed by their (aliased) result name. */
interface SqlRow {
    fun long(column: String): Long?
    fun double(column: String): Double?
    fun string(column: String): String?
    fun blob(column: String): ByteArray?

    fun int(column: String): Int? = long(column)?.toInt()
    fun bool(column: String): Boolean = (long(column) ?: 0L) != 0L
}

/** Returns the first column of the first row as a long, or null. */
fun SqlSource.queryLong(sql: String, args: List<Any?> = emptyList(), column: String): Long? {
    var result: Long? = null
    var first = true
    query(sql, args) { row ->
        if (first) {
            result = row.long(column)
            first = false
        }
    }
    return result
}

/**
 * Cached view of a database schema. WhatsApp has added and removed many tables and columns
 * over the years, so every optional table or column is checked before it is referenced.
 */
class SqlSchema(private val source: SqlSource) {
    private val objects: Map<String, String> by lazy {
        val map = HashMap<String, String>()
        source.query("SELECT name AS name, type AS type FROM sqlite_master WHERE type IN ('table', 'view')") { row ->
            val name = row.string("name") ?: return@query
            map[name.lowercase()] = row.string("type") ?: "table"
        }
        map
    }
    private val columnCache = HashMap<String, Set<String>>()

    fun hasTable(name: String): Boolean = objects[name.lowercase()] == "table"

    fun hasView(name: String): Boolean = objects[name.lowercase()] == "view"

    /** Lower-case column names of [table], or an empty set when the table does not exist. */
    fun columns(table: String): Set<String> {
        val key = table.lowercase()
        columnCache[key]?.let { return it }
        val result = if (key in objects) {
            val names = HashSet<String>()
            source.query("PRAGMA table_info(${quoteIdentifier(table)})") { row ->
                row.string("name")?.let { names += it.lowercase() }
            }
            names
        } else {
            emptySet()
        }
        columnCache[key] = result
        return result
    }

    fun hasColumn(table: String, column: String): Boolean = column.lowercase() in columns(table)

    /** Invalidates cached information after Off-Zap created helper objects. */
    fun refresh(): SqlSchema = SqlSchema(source)

    companion object {
        fun quoteIdentifier(name: String): String = "\"" + name.replace("\"", "\"\"") + "\""
    }
}
