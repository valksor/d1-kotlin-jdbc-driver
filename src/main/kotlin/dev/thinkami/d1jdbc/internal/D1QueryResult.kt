package dev.thinkami.d1jdbc.internal

/**
 * Result of calling the D1 API when the response could be interpreted.
 *
 * Sealed so callers can cover success and failure exhaustively with `when`.
 * Transport problems (cannot connect, cannot interpret) are not results but [D1ClientException].
 */
sealed interface D1QueryResult {

    /**
     * The query ran.
     *
     * D1 returns one result per statement for a multi-statement request, so [statements] is in the
     * order sent (one element for a single statement). Batch execution maps this to update counts.
     */
    data class Success(val statements: List<D1StatementResult>) : D1QueryResult {

        /** Rows when treated as a single statement; the first statement's rows if there are several. */
        val rows: List<Map<String, JsonValue>> get() = statements.firstOrNull()?.rows.orEmpty()

        /** Metadata when treated as a single statement; the first statement's if there are several. */
        val meta: D1Meta get() = statements.firstOrNull()?.meta ?: D1Meta()
    }

    /**
     * The D1 API returned `errors[]`.
     *
     * [statusCode] is the HTTP status, which the JDBC layer uses to tell authentication failures
     * (401/403) from SQL errors. That is sturdier than relying on the `errors[]` codes alone.
     */
    data class Failure(val statusCode: Int, val errors: List<D1ApiError>) : D1QueryResult
}

/** Result of one statement. [rows] is a list of column name to value maps. */
data class D1StatementResult(val rows: List<Map<String, JsonValue>>, val meta: D1Meta)

data class D1ApiError(val code: Int?, val message: String)

/** The D1 API `meta`. Any field may be missing, to tolerate changes on the D1 side. */
data class D1Meta(
    val changes: Long? = null,
    val lastRowId: Long? = null,
    val rowsRead: Long? = null,
    val rowsWritten: Long? = null,
    val duration: Double? = null,
)

/**
 * A failure inside the driver's internal layer. Converting to SQLException is the JDBC layer's job.
 *
 * Messages never include the token or response body (the body may carry secrets).
 */
open class D1ClientException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** No response was received (cannot connect, timeout, and so on). */
class D1TransportException(message: String, cause: Throwable? = null) : D1ClientException(message, cause)

/** A response was received but could not be interpreted as a D1 API response. */
class D1ResponseFormatException(message: String, cause: Throwable? = null) : D1ClientException(message, cause)

/** Failed with a retryable status (429 / 5xx) and was not retried. */
class D1ServerErrorException(val statusCode: Int, message: String) : D1ClientException(message)

/** Kept failing with [statusCode] up to the retry limit. */
class D1RetryExhaustedException(
    val statusCode: Int,
    val attempts: Int,
    message: String,
) : D1ClientException(message)
