package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.D1Exceptions
import dev.thinkami.d1jdbc.internal.JsonArray
import dev.thinkami.d1jdbc.internal.JsonBoolean
import dev.thinkami.d1jdbc.internal.JsonDouble
import dev.thinkami.d1jdbc.internal.JsonLong
import dev.thinkami.d1jdbc.internal.JsonNull
import dev.thinkami.d1jdbc.internal.JsonObject
import dev.thinkami.d1jdbc.internal.JsonString
import dev.thinkami.d1jdbc.internal.JsonValue
import dev.thinkami.d1jdbc.internal.UnsupportedResultSet
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.SQLException
import java.sql.Statement

/**
 * A result set that reads the rows D1 returned in one request.
 *
 * The D1 API returns all rows at once, so there is no streaming; all rows are in memory.
 * Values keep their JSON types (integer, real, string, boolean, NULL) and are converted to the
 * requested JDBC type on access (change B design.md D8).
 */
class D1ResultSet internal constructor(
    private val statement: D1Statement?,
    private val rows: List<Map<String, JsonValue>>,
    declaredColumns: List<String>? = null,
) : ResultSet by UnsupportedResultSet {

    /**
     * Column order. For D1 results the key order of the first row is authoritative; for locally built
     * results [declaredColumns] is, so that columns can be reported even with zero rows.
     */
    private val columnNames: List<String> = declaredColumns ?: rows.firstOrNull()?.keys?.toList() ?: emptyList()

    /** Index from column name to 1-based column number. Case-insensitive; the lowest number wins for duplicates. */
    private val columnIndexes: Map<String, Int> = buildMap {
        columnNames.forEachIndexed { index, name -> putIfAbsent(name.lowercase(), index + 1) }
    }

    private val metaData = D1ResultSetMetaData(columnNames, rows)

    private var cursor = -1
    private var closed = false
    private var lastWasNull = false

    /** Fetch size hint. D1 always returns all rows, so it does not affect communication. */
    private var fetchSize = 0

    override fun next(): Boolean {
        requireOpen()
        if (cursor >= rows.size) return false
        cursor++
        return cursor < rows.size
    }

    override fun close() {
        closed = true
    }

    override fun isClosed(): Boolean = closed

    override fun getStatement(): Statement? = statement

    override fun getMetaData(): ResultSetMetaData = metaData.also { requireOpen() }

    override fun findColumn(columnLabel: String?): Int = indexOf(columnLabel)

    override fun getType(): Int {
        requireOpen()
        return ResultSet.TYPE_FORWARD_ONLY
    }

    override fun getConcurrency(): Int {
        requireOpen()
        return ResultSet.CONCUR_READ_ONLY
    }

    override fun getHoldability(): Int {
        requireOpen()
        return ResultSet.CLOSE_CURSORS_AT_COMMIT
    }

    /** 1-based current row. 0 before the first row and after the last (JDBC contract). */
    override fun getRow(): Int {
        requireOpen()
        return if (cursor in 0 until rows.size) cursor + 1 else 0
    }

    override fun isBeforeFirst(): Boolean {
        requireOpen()
        // With no rows there is no "before the first row" either.
        return rows.isNotEmpty() && cursor < 0
    }

    override fun isAfterLast(): Boolean {
        requireOpen()
        return rows.isNotEmpty() && cursor >= rows.size
    }

    override fun isFirst(): Boolean {
        requireOpen()
        return cursor == 0 && rows.isNotEmpty()
    }

    override fun isLast(): Boolean {
        requireOpen()
        return rows.isNotEmpty() && cursor == rows.size - 1
    }

    /** D1 returns all rows in one request, so the fetch size hint changes nothing on the wire. */
    override fun getFetchSize(): Int {
        requireOpen()
        return fetchSize
    }

    override fun setFetchSize(rows: Int) {
        requireOpen()
        if (rows < 0) throw SQLException("Fetch size must not be negative: " + rows, "22023")
        fetchSize = rows
    }

    override fun getFetchDirection(): Int {
        requireOpen()
        return ResultSet.FETCH_FORWARD
    }

    override fun setFetchDirection(direction: Int) {
        requireOpen()
        if (direction != ResultSet.FETCH_FORWARD) {
            throw SQLException("Result sets can only move forward (FETCH_FORWARD only)", "0A000")
        }
    }

    override fun isWrapperFor(iface: Class<*>?): Boolean = iface != null && iface.isInstance(this)

    override fun <T : Any?> unwrap(iface: Class<T>?): T {
        if (iface == null || !iface.isInstance(this)) {
            throw SQLException("This result set cannot be used as " + iface?.name, "0A000")
        }
        return iface.cast(this)
    }

    /** The D1 client layer produces no warnings, so the warning chain is always empty. */
    override fun getWarnings(): java.sql.SQLWarning? {
        requireOpen()
        return null
    }

    override fun clearWarnings() {
        requireOpen()
    }

    override fun wasNull(): Boolean = lastWasNull

    override fun getString(columnIndex: Int): String? = when (val value = valueAt(columnIndex)) {
        is JsonString -> value.value
        is JsonLong -> value.value.toString()
        is JsonDouble -> value.value.toString()
        is JsonBoolean -> value.value.toString()
        JsonNull -> null
        else -> throw unsupportedValue(columnIndex, value)
    }

    override fun getString(columnLabel: String?): String? = getString(indexOf(columnLabel))

    override fun getInt(columnIndex: Int): Int {
        val asLong = getLong(columnIndex)
        if (asLong < Int.MIN_VALUE || asLong > Int.MAX_VALUE) {
            throw SQLException("The value of column " + nameOf(columnIndex) + " does not fit in int: " + asLong, "22003")
        }
        return asLong.toInt()
    }

    override fun getInt(columnLabel: String?): Int = getInt(indexOf(columnLabel))

    override fun getLong(columnIndex: Int): Long = when (val value = valueAt(columnIndex)) {
        is JsonLong -> value.value
        is JsonDouble -> value.value.toLong()
        is JsonString -> value.value.toLongOrNull()
            ?: value.value.toDoubleOrNull()?.toLong()
            ?: throw notNumeric(columnIndex, value.value)
        is JsonBoolean -> if (value.value) 1L else 0L
        JsonNull -> 0L
        else -> throw unsupportedValue(columnIndex, value)
    }

    override fun getLong(columnLabel: String?): Long = getLong(indexOf(columnLabel))

    override fun getDouble(columnIndex: Int): Double = when (val value = valueAt(columnIndex)) {
        is JsonLong -> value.value.toDouble()
        is JsonDouble -> value.value
        is JsonString -> value.value.toDoubleOrNull() ?: throw notNumeric(columnIndex, value.value)
        is JsonBoolean -> if (value.value) 1.0 else 0.0
        JsonNull -> 0.0
        else -> throw unsupportedValue(columnIndex, value)
    }

    override fun getDouble(columnLabel: String?): Double = getDouble(indexOf(columnLabel))

    override fun getFloat(columnIndex: Int): Float = getDouble(columnIndex).toFloat()

    override fun getFloat(columnLabel: String?): Float = getFloat(indexOf(columnLabel))

    override fun getShort(columnIndex: Int): Short = getInt(columnIndex).toShort()

    override fun getShort(columnLabel: String?): Short = getShort(indexOf(columnLabel))

    override fun getByte(columnIndex: Int): Byte = getInt(columnIndex).toByte()

    override fun getByte(columnLabel: String?): Byte = getByte(indexOf(columnLabel))

    override fun getBoolean(columnIndex: Int): Boolean = when (val value = valueAt(columnIndex)) {
        is JsonBoolean -> value.value
        is JsonLong -> value.value != 0L
        is JsonDouble -> value.value != 0.0
        is JsonString -> when (value.value.lowercase()) {
            "true", "1", "t", "y", "yes" -> true
            "false", "0", "f", "n", "no", "" -> false
            else -> throw SQLException(
                "The value of column " + nameOf(columnIndex) + " cannot be read as a boolean",
                "22018",
            )
        }

        JsonNull -> false
        else -> throw unsupportedValue(columnIndex, value)
    }

    override fun getBoolean(columnLabel: String?): Boolean = getBoolean(indexOf(columnLabel))

    override fun getObject(columnIndex: Int): Any? = when (val value = valueAt(columnIndex)) {
        is JsonString -> value.value
        is JsonLong -> value.value
        is JsonDouble -> value.value
        is JsonBoolean -> value.value
        JsonNull -> null
        else -> throw unsupportedValue(columnIndex, value)
    }

    override fun getObject(columnLabel: String?): Any? = getObject(indexOf(columnLabel))

    /** Holds no token, but also omits row data, since values may contain secrets. */
    override fun toString(): String = "D1ResultSet(rows=" + rows.size + ", columns=" + columnNames.size + ")"

    private fun indexOf(columnLabel: String?): Int {
        requireOpen()
        val index = columnLabel?.lowercase()?.let { columnIndexes[it] }
        return index ?: throw SQLException("Column " + columnLabel + " is not in the result set", "42S22")
    }

    /** Reads one value and updates the NULL flag. All getters go through here. */
    private fun valueAt(columnIndex: Int): JsonValue {
        requireOpen()
        requireOnRow()
        if (columnIndex < 1 || columnIndex > columnNames.size) {
            throw SQLException(
                "Column index " + columnIndex + " is out of range (1 to " + columnNames.size + ")",
                "42S22",
            )
        }
        val value = rows[cursor][columnNames[columnIndex - 1]] ?: JsonNull
        lastWasNull = value == JsonNull
        return value
    }

    private fun nameOf(columnIndex: Int): String = columnNames.getOrElse(columnIndex - 1) { "#$columnIndex" }

    private fun notNumeric(columnIndex: Int, text: String): SQLException =
        SQLException("The value of column " + nameOf(columnIndex) + " cannot be read as a number: " + text, "22018")

    /** Arrays and objects (including D1 BLOBs) are not handled in this change. */
    private fun unsupportedValue(columnIndex: Int, value: JsonValue): SQLException {
        val kind = if (value is JsonArray) "array" else "object"
        return D1Exceptions.unsupported(
            "java.sql.ResultSet",
            "Reading a JSON " + kind + " value from column " + nameOf(columnIndex),
        )
    }

    private fun requireOpen() {
        if (closed) throw SQLException("The result set is already closed", "24000")
    }

    private fun requireOnRow() {
        if (cursor < 0) throw SQLException("The cursor is before the first row (call next)", "24000")
        if (cursor >= rows.size) throw SQLException("The cursor is past the last row", "24000")
    }

    internal companion object {

        /**
         * A result set built without calling D1.
         *
         * Serves metadata listings, static responses to PRAGMAs D1 does not support, and empty results,
         * so cursor and type conversion behavior match result sets from D1 (change C design.md D2).
         * [columns] is authoritative, so columns can be reported even with zero rows.
         */
        fun local(
            columns: List<String>,
            rows: List<List<JsonValue>> = emptyList(),
            statement: D1Statement? = null,
        ): D1ResultSet {
            val mapped = rows.map { values ->
                require(values.size == columns.size) {
                    "Row value count (" + values.size + ") does not match column count (" + columns.size + ")"
                }
                columns.indices.associateTo(LinkedHashMap()) { columns[it] to values[it] }
            }
            return D1ResultSet(statement, mapped, columns)
        }
    }
}
