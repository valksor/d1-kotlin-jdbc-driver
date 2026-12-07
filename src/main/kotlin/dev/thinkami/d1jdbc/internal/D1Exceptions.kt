package dev.thinkami.d1jdbc.internal

import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.sql.SQLInvalidAuthorizationSpecException
import java.sql.SQLNonTransientConnectionException
import java.sql.SQLSyntaxErrorException
import java.sql.SQLTransientConnectionException

/**
 * Converts internal-layer failures into JDBC exceptions.
 *
 * This layer lets users tell from the exception type and SQLState whether the problem is their
 * configuration, the token, the SQL, or something a retry would fix
 * (mapping table in change B design.md §1-3).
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

    fun of(failure: D1QueryResult.Failure): SQLException {
        val message = describe(failure.errors)

        // Prefer the HTTP status over the errors[] code, so auth errors are not reported as SQL problems.
        if (failure.statusCode == UNAUTHORIZED || failure.statusCode == FORBIDDEN) {
            return SQLInvalidAuthorizationSpecException(
                "D1 authentication failed: " + message,
                STATE_AUTH,
                vendorCodeOf(failure.errors),
            )
        }
        if (failure.errors.isEmpty()) {
            return SQLException(
                "The D1 API failed without giving a reason (HTTP " + failure.statusCode + ")",
                STATE_CONNECTION,
            )
        }
        // The 7500 range covers both syntax errors and missing tables. SQLState class 42 is
        // "syntax error or access rule violation", so map them all here.
        return SQLSyntaxErrorException(
            "D1 rejected the query: " + message,
            STATE_SYNTAX,
            vendorCodeOf(failure.errors),
        )
    }

    /** Converts an internal exception, always keeping the original as the cause. */
    fun of(cause: D1ClientException): SQLException = when (cause) {
        is D1UrlException ->
            SQLNonTransientConnectionException(cause.message, STATE_URL, cause)

        is D1RetryExhaustedException, is D1ServerErrorException, is D1TransportException ->
            SQLTransientConnectionException(cause.message, STATE_TRANSIENT, cause)

        is D1ResponseFormatException ->
            SQLNonTransientConnectionException(cause.message, STATE_CONNECTION, cause)

        else -> SQLException(cause.message, STATE_CONNECTION, cause)
    }

    fun unsupported(interfaceName: String, methodName: String): SQLFeatureNotSupportedException =
        SQLFeatureNotSupportedException(
            interfaceName + "." + methodName + " is not implemented by this driver",
            STATE_UNSUPPORTED,
        )

    /** Uses the first error code as the vendor code, since SQLException holds only one. */
    private fun vendorCodeOf(errors: List<D1ApiError>): Int =
        errors.firstOrNull { it.code != null }?.code ?: 0

    /** Concatenates all errors so that every one reaches the user. */
    private fun describe(errors: List<D1ApiError>): String =
        errors.joinToString("; ") { error ->
            if (error.code == null) error.message else "[" + error.code + "] " + error.message
        }
}
