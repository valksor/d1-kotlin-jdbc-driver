package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.UnsupportedResultSetMetaData
import java.sql.ResultSetMetaData
import java.sql.SQLException

/**
 * 結果集合の列に関する最小限の申告。
 *
 * D1 は行データしか返さず列の宣言型を伝えないため、本 change では列数と名前だけを扱う。
 * SQL 型・精度・スケールの申告は change C で必要になった時点で足す。
 */
class D1ResultSetMetaData internal constructor(
    private val columnNames: List<String>,
) : ResultSetMetaData by UnsupportedResultSetMetaData {

    override fun getColumnCount(): Int = columnNames.size

    override fun getColumnName(column: Int): String = nameOf(column)

    /** D1 は別名を区別して返さないため、ラベルは列名と同じ。 */
    override fun getColumnLabel(column: Int): String = nameOf(column)

    private fun nameOf(column: Int): String {
        if (column < 1 || column > columnNames.size) {
            throw SQLException("列番号 " + column + " は範囲外です（1〜" + columnNames.size + "）", "42S22")
        }
        return columnNames[column - 1]
    }
}
