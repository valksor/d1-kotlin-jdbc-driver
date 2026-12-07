package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.JsonBoolean
import dev.thinkami.d1jdbc.internal.JsonDouble
import dev.thinkami.d1jdbc.internal.JsonLong
import dev.thinkami.d1jdbc.internal.JsonNull
import dev.thinkami.d1jdbc.internal.JsonString
import dev.thinkami.d1jdbc.internal.JsonValue
import dev.thinkami.d1jdbc.internal.UnsupportedResultSetMetaData
import java.sql.ResultSetMetaData
import java.sql.SQLException
import java.sql.Types

/**
 * Reports on the columns of a result set.
 *
 * D1 returns only row data, not declared column types, so each column type is inferred from the
 * JSON types of the values actually returned. The JetBrains IDE grid asks for the type, class name,
 * and display width of every column, so throwing here stops results from being shown at all.
 * For things D1 cannot tell, such as precision and scale, the values JDBC defines as "unknown"
 * are returned (change C design.md Non-Goals).
 */
class D1ResultSetMetaData internal constructor(
    private val columnNames: List<String>,
    private val rows: List<Map<String, JsonValue>> = emptyList(),
) : ResultSetMetaData by UnsupportedResultSetMetaData {

    /** Inferred JSON type per column. null means all rows are NULL or there are no rows. */
    private val inferred: List<JsonValue?> by lazy {
        columnNames.map { name ->
            rows.firstNotNullOfOrNull { row -> row[name]?.takeIf { it != JsonNull } }
        }
    }

    override fun getColumnCount(): Int = columnNames.size

    override fun getColumnName(column: Int): String = nameOf(column)

    /** D1 does not return aliases separately, so the label equals the column name. */
    override fun getColumnLabel(column: Int): String = nameOf(column)

    override fun getColumnType(column: Int): Int = when (valueOf(column)) {
        is JsonLong -> Types.BIGINT
        is JsonDouble -> Types.DOUBLE
        is JsonBoolean -> Types.BOOLEAN
        is JsonString -> Types.VARCHAR
        // Columns whose values give no clue are treated as strings; every SQLite value has a text form.
        else -> Types.VARCHAR
    }

    override fun getColumnTypeName(column: Int): String = when (valueOf(column)) {
        is JsonLong -> "INTEGER"
        is JsonDouble -> "REAL"
        is JsonBoolean -> "BOOLEAN"
        else -> "TEXT"
    }

    override fun getColumnClassName(column: Int): String = when (valueOf(column)) {
        is JsonLong -> java.lang.Long::class.java.name
        is JsonDouble -> java.lang.Double::class.java.name
        is JsonBoolean -> java.lang.Boolean::class.java.name
        else -> String::class.java.name
    }

    /**
     * Nullability cannot be determined from a result set. Constraints live in the table definition and
     * do not appear in query results, so return "unknown" rather than guess (`DatabaseMetaData.getColumns` has it).
     */
    override fun isNullable(column: Int): Int {
        nameOf(column)
        return ResultSetMetaData.columnNullableUnknown
    }

    override fun isSigned(column: Int): Boolean = when (valueOf(column)) {
        is JsonLong, is JsonDouble -> true
        else -> false
    }

    override fun isCaseSensitive(column: Int): Boolean = valueOf(column) is JsonString

    override fun isSearchable(column: Int): Boolean {
        nameOf(column)
        return true
    }

    override fun isCurrency(column: Int): Boolean {
        nameOf(column)
        return false
    }

    /** A result set cannot tell whether a column is auto-incremented. */
    override fun isAutoIncrement(column: Int): Boolean {
        nameOf(column)
        return false
    }

    override fun isReadOnly(column: Int): Boolean {
        nameOf(column)
        return false
    }

    override fun isWritable(column: Int): Boolean {
        nameOf(column)
        return true
    }

    /** Writes cannot be guaranteed to succeed (columns may come from views or expressions). */
    override fun isDefinitelyWritable(column: Int): Boolean {
        nameOf(column)
        return false
    }

    /** Hint for the initial grid column width: the longest value actually returned. */
    override fun getColumnDisplaySize(column: Int): Int {
        val name = nameOf(column)
        val widest = rows.maxOfOrNull { row -> displayLength(row[name]) } ?: 0
        return maxOf(widest, name.length, MIN_DISPLAY_SIZE)
    }

    /** D1 reports no precision or scale, so return 0, JDBC's "unknown". */
    override fun getPrecision(column: Int): Int {
        nameOf(column)
        return 0
    }

    override fun getScale(column: Int): Int {
        nameOf(column)
        return 0
    }

    /** D1 does not say which table a result column came from, and has no catalogs or schemas here. */
    override fun getTableName(column: Int): String {
        nameOf(column)
        return ""
    }

    override fun getSchemaName(column: Int): String {
        nameOf(column)
        return ""
    }

    override fun getCatalogName(column: Int): String {
        nameOf(column)
        return ""
    }

    private fun valueOf(column: Int): JsonValue? {
        nameOf(column)
        return inferred[column - 1]
    }

    private fun displayLength(value: JsonValue?): Int = when (value) {
        is JsonString -> value.value.length
        is JsonLong -> value.value.toString().length
        is JsonDouble -> value.value.toString().length
        is JsonBoolean -> value.value.toString().length
        else -> 0
    }

    private fun nameOf(column: Int): String {
        if (column < 1 || column > columnNames.size) {
            throw SQLException("Column index " + column + " is out of range (1 to " + columnNames.size + ")", "42S22")
        }
        return columnNames[column - 1]
    }

    private companion object {

        /** Enough width that the grid does not collapse an empty column. */
        const val MIN_DISPLAY_SIZE = 1
    }
}
