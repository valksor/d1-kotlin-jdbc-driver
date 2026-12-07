package dev.thinkami.d1jdbc.internal

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * Client for the Cloudflare D1 HTTP API.
 *
 * JDBC is synchronous, so sending is too. 429 / 5xx are retried only for read-only queries
 * (to avoid running an update twice). Replacing [sleep] keeps tests from spending real time.
 */
class D1HttpClient(
    private val accountId: String,
    private val databaseId: String,
    private val apiToken: String,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: HttpClient = defaultHttpClient(),
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {

    private val endpoint: URI = URI.create(
        baseUrl.trimEnd('/') + "/client/v4/accounts/" + accountId + "/d1/database/" + databaseId + "/query",
    )

    /**
     * [timeout] is the time limit per request; null uses the default.
     * Accepted so that JDBC `Statement.setQueryTimeout` actually takes effect.
     */
    fun query(
        sql: String,
        params: List<JsonValue> = emptyList(),
        timeout: Duration? = null,
    ): D1QueryResult {
        val request = buildRequest(sql, params, timeout)
        val retryable = SqlClassifier.isReadOnly(sql)

        var attempts = 0
        while (true) {
            attempts++
            val response = send(request)
            val status = response.statusCode()
            if (!isRetryableStatus(status)) return interpret(status, response.body())

            if (!retryable) {
                throw D1ServerErrorException(
                    status,
                    "The D1 API returned HTTP " + status + " (not retried because the statement may write)",
                )
            }
            if (attempts > BACKOFF_MILLIS.size) {
                throw D1RetryExhaustedException(
                    status,
                    attempts,
                    "The D1 API kept returning HTTP " + status + "; gave up after this many attempts: " + attempts,
                )
            }
            sleep(BACKOFF_MILLIS[attempts - 1])
        }
    }

    /** Shows only the target, to avoid leaking the token. */
    override fun toString(): String = "D1HttpClient(baseUrl=" + baseUrl + ")"

    private fun buildRequest(sql: String, params: List<JsonValue>, timeout: Duration?): HttpRequest {
        val body = Json.write(
            JsonObject(
                linkedMapOf(
                    "sql" to JsonString(sql),
                    "params" to JsonArray(params),
                ),
            ),
        )
        return HttpRequest.newBuilder(endpoint)
            .header("Authorization", "Bearer " + apiToken)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .timeout(timeout ?: REQUEST_TIMEOUT)
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build()
    }

    private fun send(request: HttpRequest): HttpResponse<String> =
        try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: IOException) {
            throw D1TransportException("Request to the D1 API failed: " + baseUrl, e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw D1TransportException("Request to the D1 API was interrupted: " + baseUrl, e)
        }

    private fun interpret(status: Int, body: String): D1QueryResult {
        val root = parseBody(body)
        val errors = readErrors(root)
        if (errors.isNotEmpty()) return D1QueryResult.Failure(status, errors)

        val success = root.members["success"]
        if (success == JsonBoolean(false)) {
            return D1QueryResult.Failure(
                status,
                listOf(D1ApiError(null, "The D1 API returned success:false")),
            )
        }
        if (success != JsonBoolean(true)) {
            throw D1ResponseFormatException("The D1 API response has no success field")
        }

        val results = (root.members["result"] as? JsonArray)?.elements
        if (results.isNullOrEmpty()) throw D1ResponseFormatException("The D1 API response has no result[0]")

        // A multi-statement request returns one element per statement, so read them all, keeping order.
        return D1QueryResult.Success(
            results.map { element ->
                val block = element as? JsonObject
                    ?: throw D1ResponseFormatException("An element of result[] in the D1 API response is not an object")
                D1StatementResult(readRows(block), readMeta(block))
            },
        )
    }

    private fun parseBody(body: String): JsonObject {
        val root = try {
            Json.parse(body)
        } catch (e: JsonParseException) {
            throw D1ResponseFormatException("The D1 API response cannot be parsed as JSON", e)
        }
        return root as? JsonObject
            ?: throw D1ResponseFormatException("The D1 API response is not a JSON object")
    }

    private fun readErrors(root: JsonObject): List<D1ApiError> {
        val errors = root.members["errors"] as? JsonArray ?: return emptyList()
        return errors.elements.map { element ->
            val error = element as? JsonObject
                ?: throw D1ResponseFormatException("An element of errors[] in the D1 API response is not an object")
            D1ApiError(
                code = (error.members["code"] as? JsonLong)?.value?.toInt(),
                message = (error.members["message"] as? JsonString)?.value ?: "",
            )
        }
    }

    private fun readRows(result: JsonObject): List<Map<String, JsonValue>> {
        val results = result.members["results"] as? JsonArray ?: return emptyList()
        return results.elements.map { element ->
            (element as? JsonObject)?.members
                ?: throw D1ResponseFormatException("An element of results[] in the D1 API response is not an object")
        }
    }

    private fun readMeta(result: JsonObject): D1Meta {
        val meta = result.members["meta"] as? JsonObject ?: return D1Meta()
        return D1Meta(
            changes = meta.readLong("changes"),
            lastRowId = meta.readLong("last_row_id"),
            rowsRead = meta.readLong("rows_read"),
            rowsWritten = meta.readLong("rows_written"),
            duration = meta.readDouble("duration"),
        )
    }

    private fun JsonObject.readLong(name: String): Long? = when (val value = members[name]) {
        is JsonLong -> value.value
        is JsonDouble -> value.value.toLong()
        else -> null
    }

    private fun JsonObject.readDouble(name: String): Double? = when (val value = members[name]) {
        is JsonLong -> value.value.toDouble()
        is JsonDouble -> value.value
        else -> null
    }

    /** Judge by status before reading the body, since an error body is not necessarily JSON. */
    private fun isRetryableStatus(status: Int): Boolean = status == TOO_MANY_REQUESTS || status >= SERVER_ERROR

    companion object {
        const val DEFAULT_BASE_URL: String = "https://api.cloudflare.com"

        private const val TOO_MANY_REQUESTS = 429
        private const val SERVER_ERROR = 500

        /** Retry intervals for read-only queries. The element count is the retry limit (at most 3). */
        private val BACKOFF_MILLIS = longArrayOf(250L, 500L, 1000L)

        private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)
        private val REQUEST_TIMEOUT: Duration = Duration.ofSeconds(60)

        private fun defaultHttpClient(): HttpClient =
            HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
    }
}
