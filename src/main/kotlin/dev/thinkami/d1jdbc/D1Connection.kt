package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.D1ClientException
import dev.thinkami.d1jdbc.internal.D1ConnectionSettings
import dev.thinkami.d1jdbc.internal.D1Exceptions
import dev.thinkami.d1jdbc.internal.D1HttpClient
import dev.thinkami.d1jdbc.internal.D1QueryResult
import dev.thinkami.d1jdbc.internal.UnsupportedConnection
import java.sql.Connection
import java.sql.SQLException
import java.sql.Statement

/**
 * Cloudflare D1 への JDBC 接続。
 *
 * D1 の HTTP API はリクエストごとに独立しているため、この接続は「設定を束ねて保持し、
 * 文の生成と後始末を引き受ける」だけの存在で、TCP のような常時接続は持たない。
 * 生成の時点ではネットワークに触れず、疎通は [isValid] とクエリ実行が担う
 * （change B design.md D4）。
 *
 * 未実装のメソッドは [UnsupportedConnection] へ委ね、サポートするものだけを override する。
 */
class D1Connection internal constructor(
    private val settings: D1ConnectionSettings,
    private val client: D1HttpClient,
) : Connection by UnsupportedConnection {

    private var closed = false

    /** この接続が開いた文。接続を閉じるときにまとめて閉じる。 */
    private val statements = mutableListOf<D1Statement>()

    override fun createStatement(): Statement {
        requireOpen()
        return D1Statement(this).also { statements.add(it) }
    }

    override fun close() {
        if (closed) return
        closed = true
        // 閉じる過程で statements が変化しうるのでコピーしてから回す。
        for (statement in statements.toList()) statement.close()
        statements.clear()
    }

    override fun isClosed(): Boolean = closed

    /**
     * `SELECT 1` を実際に送って疎通を確かめる。
     *
     * 「URL・設定の誤り」は接続生成時に例外で伝えているので、ここで false になるのは
     * トークンかネットワークの問題である、と切り分けられる。
     */
    override fun isValid(timeout: Int): Boolean {
        if (timeout < 0) throw SQLException("isValid のタイムアウトに負の値は指定できません: $timeout", "22023")
        if (closed) return false

        return try {
            execute("SELECT 1")
            true
        } catch (e: SQLException) {
            // 到達性・認証の失敗は false で表す契約なので、ここでは握りつぶす。
            false
        }
    }

    /** D1 にトランザクションは無いので、常に自動コミット（change B design.md D5）。 */
    override fun getAutoCommit(): Boolean = true

    override fun setAutoCommit(autoCommit: Boolean) {
        requireOpen()
        // 黙って無視すると「rollback で戻せる」と誤解させるため、無効化は明示的に拒否する。
        if (!autoCommit) throw D1Exceptions.unsupported("java.sql.Connection", "setAutoCommit(false)")
    }

    /**
     * D1 クライアント層は警告を生成しないため、警告チェーンは常に空。
     * DataGrip は Test Connection でここを読みに来るので、0A000 にせず null を返す
     * （仕様上 null を返すメソッドは明示的に override する方針。PLAN.md §5）。
     */
    override fun getWarnings(): java.sql.SQLWarning? {
        requireOpen()
        return null
    }

    override fun clearWarnings() {
        requireOpen()
    }

    override fun isReadOnly(): Boolean = false

    override fun setReadOnly(readOnly: Boolean) {
        requireOpen()
        if (readOnly) throw D1Exceptions.unsupported("java.sql.Connection", "setReadOnly(true)")
    }

    /** トークンを漏らさないよう、接続先だけを示す。 */
    override fun toString(): String = "D1Connection(databaseId=" + settings.databaseId + ")"

    /**
     * 文の実行経路。内部層の失敗（例外・API エラーの双方）から JDBC 例外への変換を
     * ここに集約し、呼び出し側は成功結果だけを扱えるようにする。
     */
    internal fun execute(sql: String): D1QueryResult.Success {
        val result = try {
            client.query(sql)
        } catch (e: D1ClientException) {
            throw D1Exceptions.of(e)
        }

        return when (result) {
            is D1QueryResult.Success -> result
            is D1QueryResult.Failure -> throw D1Exceptions.of(result)
        }
    }

    internal fun forget(statement: D1Statement) {
        statements.remove(statement)
    }

    private fun requireOpen() {
        if (closed) throw SQLException("接続は既に閉じられています", "08003")
    }
}
