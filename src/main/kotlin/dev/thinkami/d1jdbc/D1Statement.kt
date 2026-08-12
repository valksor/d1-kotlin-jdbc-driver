package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.SqlClassifier
import dev.thinkami.d1jdbc.internal.UnsupportedStatement
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Statement

/**
 * D1 に対して 1 文ずつ SQL を実行する文。
 *
 * D1 は 1 リクエストにつき 1 つの結果しか返さないため、複数結果の繰り越しは持たない。
 * 未実装のメソッドは [UnsupportedStatement] へ委ね、サポートするものだけを override する。
 */
class D1Statement internal constructor(
    private val connection: D1Connection,
) : Statement by UnsupportedStatement {

    private var closed = false
    private var currentResultSet: D1ResultSet? = null
    private var currentUpdateCount = -1

    override fun executeQuery(sql: String?): ResultSet {
        // D1 には「結果集合を返さない文」を確実に見分ける材料が無いため、
        // 更新文でも空の結果集合を返す（change B design.md D10）。
        perform(sql, resultSetExpected = true)
        return currentResultSet!!
    }

    override fun executeUpdate(sql: String?): Int {
        perform(sql, resultSetExpected = false)
        return currentUpdateCount
    }

    override fun execute(sql: String?): Boolean {
        perform(sql, resultSetExpected = null)
        return currentResultSet != null
    }

    override fun getResultSet(): ResultSet? {
        requireOpen()
        return currentResultSet
    }

    override fun getUpdateCount(): Int {
        requireOpen()
        return currentUpdateCount
    }

    /** D1 は 1 リクエスト 1 結果なので、次の結果は常に無い。 */
    override fun getMoreResults(): Boolean {
        requireOpen()
        closeCurrentResultSet()
        currentUpdateCount = -1
        return false
    }

    override fun getConnection(): Connection = connection

    /** D1 クライアント層は警告を生成しないため、警告チェーンは常に空。 */
    override fun getWarnings(): java.sql.SQLWarning? {
        requireOpen()
        return null
    }

    override fun clearWarnings() {
        requireOpen()
    }

    override fun close() {
        if (closed) return
        closed = true
        closeCurrentResultSet()
        connection.forget(this)
    }

    override fun isClosed(): Boolean = closed

    override fun toString(): String = "D1Statement(closed=" + closed + ")"

    /**
     * 文を実行し、結果集合の有無を決める。
     *
     * [resultSetExpected] が null のとき（`execute`）は「行がある、または読み取り専用文」を
     * 結果集合ありとする（change B design.md D9）。
     */
    private fun perform(sql: String?, resultSetExpected: Boolean?) {
        requireOpen()
        val statement = sql ?: throw SQLException("SQL が指定されていません", "22004")

        closeCurrentResultSet()
        val success = connection.execute(statement)

        val hasResultSet = resultSetExpected
            ?: (success.rows.isNotEmpty() || SqlClassifier.isReadOnly(statement))

        if (hasResultSet) {
            currentResultSet = D1ResultSet(this, success.rows)
            currentUpdateCount = -1
        } else {
            currentResultSet = null
            currentUpdateCount = (success.meta.changes ?: 0L).toInt()
        }
    }

    private fun closeCurrentResultSet() {
        currentResultSet?.close()
        currentResultSet = null
    }

    private fun requireOpen() {
        if (closed) throw SQLException("文は既に閉じられています", "24000")
    }
}
