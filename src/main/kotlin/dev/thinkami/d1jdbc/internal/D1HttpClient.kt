package dev.thinkami.d1jdbc.internal

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * Cloudflare D1 の HTTP API クライアント。
 *
 * JDBC は同期 API なので送信も同期で行う。読み取り専用クエリに限り 429 / 5xx を再試行する
 * （更新文の二重実行を避けるため）。[sleep] を差し替えるとテストが実時間を消費しない。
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
     * [timeout] は 1 リクエストの制限時間。null なら既定値を使う。
     * JDBC の `Statement.setQueryTimeout` を実際に効かせるために受け取る。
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
                    "D1 API が HTTP " + status + " を返しました（更新の可能性がある文なので再試行しません）",
                )
            }
            if (attempts > BACKOFF_MILLIS.size) {
                throw D1RetryExhaustedException(
                    status,
                    attempts,
                    "D1 API が HTTP " + status + " を返し続けたため " + attempts + " 回で打ち切りました",
                )
            }
            sleep(BACKOFF_MILLIS[attempts - 1])
        }
    }

    /** トークンを漏らさないよう、接続先だけを示す。 */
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
            throw D1TransportException("D1 API へのリクエストに失敗しました: " + baseUrl, e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw D1TransportException("D1 API へのリクエストが中断されました: " + baseUrl, e)
        }

    private fun interpret(status: Int, body: String): D1QueryResult {
        val root = parseBody(body)
        val errors = readErrors(root)
        if (errors.isNotEmpty()) return D1QueryResult.Failure(status, errors)

        val success = root.members["success"]
        if (success == JsonBoolean(false)) {
            return D1QueryResult.Failure(
                status,
                listOf(D1ApiError(null, "D1 API が success:false を返しました")),
            )
        }
        if (success != JsonBoolean(true)) {
            throw D1ResponseFormatException("D1 API の応答に success フィールドがありません")
        }

        val results = (root.members["result"] as? JsonArray)?.elements
        if (results.isNullOrEmpty()) throw D1ResponseFormatException("D1 API の応答に result[0] がありません")

        // 複数文リクエストでは文ごとに 1 要素返るので、順序を保ったまま全要素を読む。
        return D1QueryResult.Success(
            results.map { element ->
                val block = element as? JsonObject
                    ?: throw D1ResponseFormatException("D1 API の result[] の要素がオブジェクトではありません")
                D1StatementResult(readRows(block), readMeta(block))
            },
        )
    }

    private fun parseBody(body: String): JsonObject {
        val root = try {
            Json.parse(body)
        } catch (e: JsonParseException) {
            throw D1ResponseFormatException("D1 API の応答を JSON として解釈できません", e)
        }
        return root as? JsonObject
            ?: throw D1ResponseFormatException("D1 API の応答が JSON オブジェクトではありません")
    }

    private fun readErrors(root: JsonObject): List<D1ApiError> {
        val errors = root.members["errors"] as? JsonArray ?: return emptyList()
        return errors.elements.map { element ->
            val error = element as? JsonObject
                ?: throw D1ResponseFormatException("D1 API の errors[] の要素がオブジェクトではありません")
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
                ?: throw D1ResponseFormatException("D1 API の results[] の要素がオブジェクトではありません")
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

    /** レスポンスボディの解釈より先にステータスで判定する（エラーボディが JSON とは限らないため）。 */
    private fun isRetryableStatus(status: Int): Boolean = status == TOO_MANY_REQUESTS || status >= SERVER_ERROR

    companion object {
        const val DEFAULT_BASE_URL: String = "https://api.cloudflare.com"

        private const val TOO_MANY_REQUESTS = 429
        private const val SERVER_ERROR = 500

        /** 読み取り専用クエリの再試行間隔。要素数がそのままリトライ上限（最大 3 回）になる。 */
        private val BACKOFF_MILLIS = longArrayOf(250L, 500L, 1000L)

        private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)
        private val REQUEST_TIMEOUT: Duration = Duration.ofSeconds(60)

        private fun defaultHttpClient(): HttpClient =
            HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
    }
}
