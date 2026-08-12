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
 * 結果集合の列に関する申告。
 *
 * D1 は行データしか返さず、列の宣言型を伝えない。そこで実際に返ってきた値の JSON 型から
 * 列の型を推定する。JetBrains IDE のグリッドは列ごとに型・クラス名・表示幅を尋ねてくるので、
 * ここで例外を投げると結果の表示自体が止まる。精度・スケールのような D1 から知りようが
 * ない申告は、JDBC が「不明」と定めた値を返す（change C design.md Non-Goals）。
 */
class D1ResultSetMetaData internal constructor(
    private val columnNames: List<String>,
    private val rows: List<Map<String, JsonValue>> = emptyList(),
) : ResultSetMetaData by UnsupportedResultSetMetaData {

    /** 列ごとに推定した JSON 型。null は「全行 NULL または行が無い」を表す。 */
    private val inferred: List<JsonValue?> by lazy {
        columnNames.map { name ->
            rows.firstNotNullOfOrNull { row -> row[name]?.takeIf { it != JsonNull } }
        }
    }

    override fun getColumnCount(): Int = columnNames.size

    override fun getColumnName(column: Int): String = nameOf(column)

    /** D1 は別名を区別して返さないため、ラベルは列名と同じ。 */
    override fun getColumnLabel(column: Int): String = nameOf(column)

    override fun getColumnType(column: Int): Int = when (valueOf(column)) {
        is JsonLong -> Types.BIGINT
        is JsonDouble -> Types.DOUBLE
        is JsonBoolean -> Types.BOOLEAN
        is JsonString -> Types.VARCHAR
        // 値から判断できない列は文字列として扱う。SQLite の値は文字列表現を必ず持つ。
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
     * NULL 許容は結果集合からは判断できない。制約は表の定義にあり、問い合わせの結果には
     * 現れないため、憶測せず「不明」を返す（列定義上の NULL 許容は `DatabaseMetaData.getColumns`）。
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

    /** 自動採番かどうかは結果集合からは分からない。 */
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

    /** 書き込みが必ず成功するとは言えない（ビューや式の列がありうる）。 */
    override fun isDefinitelyWritable(column: Int): Boolean {
        nameOf(column)
        return false
    }

    /** グリッドの初期列幅の目安。実際に返ってきた値の最大長を使う。 */
    override fun getColumnDisplaySize(column: Int): Int {
        val name = nameOf(column)
        val widest = rows.maxOfOrNull { row -> displayLength(row[name]) } ?: 0
        return maxOf(widest, name.length, MIN_DISPLAY_SIZE)
    }

    /** D1 は精度・スケールを申告しないため、JDBC の「不明」である 0 を返す。 */
    override fun getPrecision(column: Int): Int {
        nameOf(column)
        return 0
    }

    override fun getScale(column: Int): Int {
        nameOf(column)
        return 0
    }

    /** D1 は結果の列がどの表に由来するかを返さない。カタログとスキーマの概念も無い。 */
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
            throw SQLException("列番号 " + column + " は範囲外です（1〜" + columnNames.size + "）", "42S22")
        }
        return columnNames[column - 1]
    }

    private companion object {

        /** 空の列でもグリッドが潰れないだけの幅を確保する。 */
        const val MIN_DISPLAY_SIZE = 1
    }
}
