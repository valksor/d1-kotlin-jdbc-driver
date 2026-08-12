package dev.thinkami.d1jdbc.internal

import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.sql.SQLInvalidAuthorizationSpecException
import java.sql.SQLNonTransientConnectionException
import java.sql.SQLSyntaxErrorException
import java.sql.SQLTransientConnectionException

/**
 * 内部層の失敗を JDBC の例外へ変換する。
 *
 * 利用者が「自分の設定の問題か・トークンの問題か・SQL の問題か・再試行で直るか」を
 * 例外の型と SQLState から判断できるようにするのがこの層の役目
 * （対応表は change B design.md §1-3）。
 */
object D1Exceptions {

    private const val STATE_CONNECTION = "08000"
    private const val STATE_URL = "08001"
    private const val STATE_TRANSIENT = "08006"
    private const val STATE_AUTH = "28000"
    private const val STATE_SYNTAX = "42000"
    private const val STATE_UNSUPPORTED = "0A000"

    private const val UNAUTHORIZED = 401
    private const val FORBIDDEN = 403

    /** D1 API が返した失敗を変換する。 */
    fun of(failure: D1QueryResult.Failure): SQLException {
        val message = describe(failure.errors)

        // 認証エラーが SQL の話に化けないよう、errors[] のコードより HTTP ステータスを優先する。
        if (failure.statusCode == UNAUTHORIZED || failure.statusCode == FORBIDDEN) {
            return SQLInvalidAuthorizationSpecException(
                "D1 への認証に失敗しました: " + message,
                STATE_AUTH,
                vendorCodeOf(failure.errors),
            )
        }
        if (failure.errors.isEmpty()) {
            return SQLException(
                "D1 API が理由の分からない失敗を返しました（HTTP " + failure.statusCode + "）",
                STATE_CONNECTION,
            )
        }
        // 7500 番台は構文エラーもテーブル不在も含む。SQLState クラス 42 は
        // 「syntax error or access rule violation」なので、まとめてここに割り当てる。
        return SQLSyntaxErrorException(
            "D1 がクエリを拒否しました: " + message,
            STATE_SYNTAX,
            vendorCodeOf(failure.errors),
        )
    }

    /** 内部例外を変換する。元の例外は必ず cause として残す。 */
    fun of(cause: D1ClientException): SQLException = when (cause) {
        is D1UrlException ->
            SQLNonTransientConnectionException(cause.message, STATE_URL, cause)

        is D1RetryExhaustedException, is D1ServerErrorException, is D1TransportException ->
            SQLTransientConnectionException(cause.message, STATE_TRANSIENT, cause)

        is D1ResponseFormatException ->
            SQLNonTransientConnectionException(cause.message, STATE_CONNECTION, cause)

        else -> SQLException(cause.message, STATE_CONNECTION, cause)
    }

    /** 未実装の JDBC メソッドが投げる例外。 */
    fun unsupported(interfaceName: String, methodName: String): SQLFeatureNotSupportedException =
        SQLFeatureNotSupportedException(
            interfaceName + "." + methodName + " はこのドライバーでは未実装です",
            STATE_UNSUPPORTED,
        )

    /** 先頭のエラーコードをベンダーコードにする。SQLException は 1 つしか持てない。 */
    private fun vendorCodeOf(errors: List<D1ApiError>): Int =
        errors.firstOrNull { it.code != null }?.code ?: 0

    /** すべてのエラーが利用者に届くよう連結する（先頭だけ拾って捨てない）。 */
    private fun describe(errors: List<D1ApiError>): String =
        errors.joinToString("; ") { error ->
            if (error.code == null) error.message else "[" + error.code + "] " + error.message
        }
}
