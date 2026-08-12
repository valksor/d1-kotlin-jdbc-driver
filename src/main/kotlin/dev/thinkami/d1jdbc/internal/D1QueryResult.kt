package dev.thinkami.d1jdbc.internal

/**
 * D1 API を呼び出し、レスポンスを解釈できた場合の結果。
 *
 * 呼び出し側が `when` で成功・失敗を網羅できるよう sealed にしている。
 * 接続不能や解釈不能といった輸送層の異常は結果ではなく [D1ClientException] で表す。
 */
sealed interface D1QueryResult {

    /**
     * クエリが実行された。
     *
     * D1 は複数文を 1 リクエストで受け取ると文ごとに結果を返すため、[statements] は
     * 送った文と同じ順に並ぶ（単文なら 1 要素）。バッチ実行はこの並びを更新件数の配列へ写す。
     */
    data class Success(val statements: List<D1StatementResult>) : D1QueryResult {

        /** 単文として扱うときの行。複数文なら先頭の文の行。 */
        val rows: List<Map<String, JsonValue>> get() = statements.firstOrNull()?.rows.orEmpty()

        /** 単文として扱うときのメタデータ。複数文なら先頭の文のもの。 */
        val meta: D1Meta get() = statements.firstOrNull()?.meta ?: D1Meta()
    }

    /**
     * D1 API が `errors[]` を返した。
     *
     * [statusCode] は応答の HTTP ステータス。JDBC 層が認証失敗（401/403）と SQL エラーを
     * 区別するために使う。`errors[]` のコード体系だけに頼るより壊れにくい。
     */
    data class Failure(val statusCode: Int, val errors: List<D1ApiError>) : D1QueryResult
}

/** 1 文ぶんの実行結果。[rows] は列名から値への写像の並び。 */
data class D1StatementResult(val rows: List<Map<String, JsonValue>>, val meta: D1Meta)

/** D1 API の `errors[]` の 1 要素。 */
data class D1ApiError(val code: Int?, val message: String)

/** D1 API の `meta`。D1 側の変更に備え、どのフィールドも欠落しうるものとして扱う。 */
data class D1Meta(
    val changes: Long? = null,
    val lastRowId: Long? = null,
    val rowsRead: Long? = null,
    val rowsWritten: Long? = null,
    val duration: Double? = null,
)

/**
 * ドライバー内部層の異常。JDBC の SQLException への変換は上位層（JDBC 層）の責務とする。
 *
 * メッセージにはトークンとレスポンスボディを含めない（ボディにシークレットが載りうるため）。
 */
open class D1ClientException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** 接続できない・タイムアウトした等、レスポンスを受け取れなかった。 */
class D1TransportException(message: String, cause: Throwable? = null) : D1ClientException(message, cause)

/** レスポンスを受け取ったが D1 API の応答として解釈できなかった。 */
class D1ResponseFormatException(message: String, cause: Throwable? = null) : D1ClientException(message, cause)

/** リトライ対象のステータス（429 / 5xx）で失敗し、再試行しなかった。 */
class D1ServerErrorException(val statusCode: Int, message: String) : D1ClientException(message)

/** リトライ上限まで再試行しても [statusCode] で失敗し続けた。 */
class D1RetryExhaustedException(
    val statusCode: Int,
    val attempts: Int,
    message: String,
) : D1ClientException(message)
