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
 * D1 が 1 リクエストで返した行を順に読み出す結果集合。
 *
 * D1 の API は全行をまとめて返すためストリーミングの余地がなく、行はすべてメモリ上にある。
 * 値は JSON の型（整数・実数・文字列・真偽値・NULL）を保ったまま持ち、取得時に
 * 要求された JDBC の型へ寄せる（change B design.md D8）。
 */
class D1ResultSet internal constructor(
    private val statement: D1Statement?,
    private val rows: List<Map<String, JsonValue>>,
    declaredColumns: List<String>? = null,
) : ResultSet by UnsupportedResultSet {

    /**
     * 列の並び。D1 由来の結果では最初の行のキー順を正とし、ローカル構築の結果では
     * [declaredColumns] を正とする（行が 0 件でも列構成を申告できるようにするため）。
     */
    private val columnNames: List<String> = declaredColumns ?: rows.firstOrNull()?.keys?.toList() ?: emptyList()

    /** 列名から列番号（1 始まり）への索引。大文字小文字を区別せず、同名は最小の番号を採る。 */
    private val columnIndexes: Map<String, Int> = buildMap {
        columnNames.forEachIndexed { index, name -> putIfAbsent(name.lowercase(), index + 1) }
    }

    private val metaData = D1ResultSetMetaData(columnNames, rows)

    private var cursor = -1
    private var closed = false
    private var lastWasNull = false

    /** 取得件数のヒント。D1 は常に全行を返すため通信には影響しない。 */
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

    /** 1 始まりの現在行。行の手前・末尾の後では 0（JDBC の契約）。 */
    override fun getRow(): Int {
        requireOpen()
        return if (cursor in 0 until rows.size) cursor + 1 else 0
    }

    override fun isBeforeFirst(): Boolean {
        requireOpen()
        // 行が 1 件も無いときは「最初の行の手前」も存在しない。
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

    /** D1 は 1 リクエストで全行を返すため、取得件数のヒントは通信を変えない。 */
    override fun getFetchSize(): Int {
        requireOpen()
        return fetchSize
    }

    override fun setFetchSize(rows: Int) {
        requireOpen()
        if (rows < 0) throw SQLException("取得件数に負の値は指定できません: " + rows, "22023")
        fetchSize = rows
    }

    override fun getFetchDirection(): Int {
        requireOpen()
        return ResultSet.FETCH_FORWARD
    }

    override fun setFetchDirection(direction: Int) {
        requireOpen()
        if (direction != ResultSet.FETCH_FORWARD) {
            throw SQLException("結果集合は前方向にしか進めません（FETCH_FORWARD のみ）", "0A000")
        }
    }

    override fun isWrapperFor(iface: Class<*>?): Boolean = iface != null && iface.isInstance(this)

    override fun <T : Any?> unwrap(iface: Class<T>?): T {
        if (iface == null || !iface.isInstance(this)) {
            throw SQLException("この結果集合は " + iface?.name + " として扱えません", "0A000")
        }
        return iface.cast(this)
    }

    /** D1 クライアント層は警告を生成しないため、警告チェーンは常に空。 */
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
            throw SQLException("列 " + nameOf(columnIndex) + " の値は int で表現できません: " + asLong, "22003")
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
                "列 " + nameOf(columnIndex) + " の値を真偽値として解釈できません",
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

    /** トークンを持たないが、行データも出さない（値に秘密が載りうるため）。 */
    override fun toString(): String = "D1ResultSet(rows=" + rows.size + ", columns=" + columnNames.size + ")"

    private fun indexOf(columnLabel: String?): Int {
        requireOpen()
        val index = columnLabel?.lowercase()?.let { columnIndexes[it] }
        return index ?: throw SQLException("列 " + columnLabel + " は結果集合にありません", "42S22")
    }

    /** 値を 1 つ取り出し、NULL 判定を更新する。取得系はすべてここを通る。 */
    private fun valueAt(columnIndex: Int): JsonValue {
        requireOpen()
        requireOnRow()
        if (columnIndex < 1 || columnIndex > columnNames.size) {
            throw SQLException(
                "列番号 " + columnIndex + " は範囲外です（1〜" + columnNames.size + "）",
                "42S22",
            )
        }
        val value = rows[cursor][columnNames[columnIndex - 1]] ?: JsonNull
        lastWasNull = value == JsonNull
        return value
    }

    private fun nameOf(columnIndex: Int): String = columnNames.getOrElse(columnIndex - 1) { "#$columnIndex" }

    private fun notNumeric(columnIndex: Int, text: String): SQLException =
        SQLException("列 " + nameOf(columnIndex) + " の値を数値として解釈できません: " + text, "22018")

    /** 配列・オブジェクト（D1 の BLOB を含む）は本 change では扱わない。 */
    private fun unsupportedValue(columnIndex: Int, value: JsonValue): SQLException {
        val kind = if (value is JsonArray) "配列" else "オブジェクト"
        return D1Exceptions.unsupported(
            "java.sql.ResultSet",
            "列 " + nameOf(columnIndex) + " の JSON " + kind + "値の取得",
        )
    }

    private fun requireOpen() {
        if (closed) throw SQLException("結果集合は既に閉じられています", "24000")
    }

    private fun requireOnRow() {
        if (cursor < 0) throw SQLException("まだ行の手前にあります（next を呼んでください）", "24000")
        if (cursor >= rows.size) throw SQLException("最後の行を越えています", "24000")
    }

    internal companion object {

        /**
         * D1 を呼ばずに組み立てる結果集合。
         *
         * メタデータの列挙・D1 非対応 PRAGMA への静的応答・空の結果集合をこれで賄い、
         * カーソルと型変換の挙動が D1 由来の結果集合と揃うようにする（change C design.md D2）。
         * 列は行が 0 件でも申告できるよう [columns] を正とする。
         */
        fun local(
            columns: List<String>,
            rows: List<List<JsonValue>> = emptyList(),
            statement: D1Statement? = null,
        ): D1ResultSet {
            val mapped = rows.map { values ->
                require(values.size == columns.size) {
                    "行の値の数（" + values.size + "）が列数（" + columns.size + "）と一致しません"
                }
                columns.indices.associateTo(LinkedHashMap()) { columns[it] to values[it] }
            }
            return D1ResultSet(statement, mapped, columns)
        }
    }
}
