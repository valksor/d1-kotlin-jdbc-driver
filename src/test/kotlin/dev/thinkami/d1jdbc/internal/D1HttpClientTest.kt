package dev.thinkami.d1jdbc.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

private const val ACCOUNT_ID = "11111111111111111111111111111111"
private const val DATABASE_ID = "22222222-2222-2222-2222-222222222222"
private const val API_TOKEN = "test-api-token-must-not-leak"

private const val SUCCESS_BODY = """
{
  "success": true,
  "errors": [],
  "messages": [],
  "result": [
    {
      "results": [
        {"id": 1, "name": "Zoë", "score": 1.5},
        {"id": 2, "name": null, "score": 2.0}
      ],
      "success": true,
      "meta": {
        "changes": 0,
        "last_row_id": 0,
        "rows_read": 2,
        "rows_written": 0,
        "duration": 0.2841
      }
    }
  ]
}
"""

private const val ERROR_BODY = """
{"success": false, "errors": [{"code": 7500, "message": "near \"SELCT\": syntax error"}], "result": []}
"""

private class Fixture(val server: MockWebServer) {
    val sleeps = mutableListOf<Long>()

    val client = D1HttpClient(
        accountId = ACCOUNT_ID,
        databaseId = DATABASE_ID,
        apiToken = API_TOKEN,
        baseUrl = server.url("/").toString().removeSuffix("/"),
        sleep = { sleeps.add(it) },
    )
}

private fun withClient(block: Fixture.() -> Unit) {
    MockWebServer().use { server ->
        server.start()
        Fixture(server).block()
    }
}

class D1HttpClientTest : FunSpec({

    context("building the query request") {
        test("endpoint, authorization header, and JSON body") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = SUCCESS_BODY))

                client.query("SELECT * FROM t WHERE id = ?", listOf(JsonLong(1)))

                server.requestCount shouldBe 1
                val request = server.takeRequest()
                request.method shouldBe "POST"
                request.url.encodedPath shouldBe
                    "/client/v4/accounts/$ACCOUNT_ID/d1/database/$DATABASE_ID/query"
                request.headers["Authorization"] shouldBe "Bearer $API_TOKEN"
                request.headers["Content-Type"] shouldBe "application/json"

                val body = Json.parse(request.body!!.utf8()).shouldBeInstanceOf<JsonObject>()
                body.members["sql"] shouldBe JsonString("SELECT * FROM t WHERE id = ?")
                body.members["params"] shouldBe JsonArray(listOf(JsonLong(1)))
            }
        }

        test("a query without parameters still sends an empty params array") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = SUCCESS_BODY))

                client.query("SELECT 1")

                val body = Json.parse(server.takeRequest().body!!.utf8()).shouldBeInstanceOf<JsonObject>()
                body.members["params"] shouldBe JsonArray(emptyList())
            }
        }
    }

    context("modeling successful responses") {
        test("extracts row data and meta") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = SUCCESS_BODY))

                val result = client.query("SELECT * FROM t").shouldBeInstanceOf<D1QueryResult.Success>()

                result.rows.size shouldBe 2
                result.rows[0] shouldBe mapOf(
                    "id" to JsonLong(1),
                    "name" to JsonString("Zoë"),
                    "score" to JsonDouble(1.5),
                )
                result.rows[1]["name"] shouldBe JsonNull
                result.meta.changes shouldBe 0L
                result.meta.lastRowId shouldBe 0L
                result.meta.rowsRead shouldBe 2L
                result.meta.rowsWritten shouldBe 0L
                result.meta.duration shouldBe 0.2841
            }
        }

        test("tolerates missing meta fields") {
            withClient {
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[],"meta":{}}]}""",
                    ),
                )

                val result = client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Success>()

                result.rows shouldBe emptyList()
                result.meta shouldBe D1Meta()
            }
        }

        test("a missing meta is still a success") {
            withClient {
                server.enqueue(
                    MockResponse(code = 200, body = """{"success":true,"errors":[],"result":[{"results":[]}]}"""),
                )

                client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Success>().meta shouldBe D1Meta()
            }
        }
    }

    context("modeling API errors") {
        test("returns a failure that keeps errors[]") {
            withClient {
                server.enqueue(MockResponse(code = 400, body = ERROR_BODY))

                val result = client.query("SELCT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                result.statusCode shouldBe 400
                result.errors.size shouldBe 1
                result.errors[0].code shouldBe 7500
                result.errors[0].message shouldContain "syntax error"
            }
        }

        test("success:false is a failure even with HTTP 200") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = ERROR_BODY))

                val result = client.query("SELCT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                result.statusCode shouldBe 200
            }
        }

        test("the HTTP status of an authentication error reaches the failure result") {
            withClient {
                server.enqueue(
                    MockResponse(
                        code = 403,
                        body = """{"success":false,"errors":[{"code":10000,"message":"Authentication error"}]}""",
                    ),
                )

                val result = client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                result.statusCode shouldBe 403
            }
        }

        test("a body that is not valid JSON fails as uninterpretable") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = "<html>gateway</html>"))

                shouldThrow<D1ResponseFormatException> { client.query("SELECT 1") }
            }
        }

        test("a body without the expected structure fails as uninterpretable") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = """{"success":true}"""))

                shouldThrow<D1ResponseFormatException> { client.query("SELECT 1") }
            }
        }

        test("it is not silently treated as an empty result") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = """{"unexpected":1}"""))

                shouldThrow<D1ResponseFormatException> { client.query("SELECT 1") }
            }
        }
    }

    context("retrying read-only queries") {
        test("a SELECT succeeding after 429 is sent twice") {
            withClient {
                server.enqueue(MockResponse(code = 429, body = "rate limited"))
                server.enqueue(MockResponse(code = 200, body = SUCCESS_BODY))

                client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Success>()

                server.requestCount shouldBe 2
                sleeps shouldContainExactly listOf(250L)
            }
        }

        test("persistent 5xx exhausts after 4 attempts (initial plus 3 retries)") {
            withClient {
                repeat(4) { server.enqueue(MockResponse(code = 503, body = "unavailable")) }

                val ex = shouldThrow<D1RetryExhaustedException> { client.query("SELECT 1") }

                server.requestCount shouldBe 4
                ex.statusCode shouldBe 503
                ex.attempts shouldBe 4
                sleeps shouldContainExactly listOf(250L, 500L, 1000L)
            }
        }

        test("INSERT is not retried even on 503") {
            withClient {
                server.enqueue(MockResponse(code = 503, body = "unavailable"))

                val ex = shouldThrow<D1ServerErrorException> { client.query("INSERT INTO t VALUES (1)") }

                server.requestCount shouldBe 1
                ex.statusCode shouldBe 503
                sleeps shouldContainExactly emptyList()
            }
        }

        test("DML with a CTE is not retried either") {
            withClient {
                server.enqueue(MockResponse(code = 500, body = "boom"))

                shouldThrow<D1ServerErrorException> {
                    client.query("WITH c AS (SELECT id FROM t) DELETE FROM t WHERE id IN (SELECT id FROM c)")
                }

                server.requestCount shouldBe 1
            }
        }

        test("4xx is not retried") {
            withClient {
                server.enqueue(MockResponse(code = 400, body = ERROR_BODY))

                client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                server.requestCount shouldBe 1
                sleeps shouldContainExactly emptyList()
            }
        }
    }

    context("no secret leakage") {
        test("the string forms of failure results, exceptions, and the client do not contain the token") {
            withClient {
                server.enqueue(
                    MockResponse(
                        code = 403,
                        body = """{"success":false,"errors":[{"code":10000,"message":"Authentication error"}]}""",
                    ),
                )

                val failure = client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                failure.toString() shouldNotContain API_TOKEN
                client.toString() shouldNotContain API_TOKEN
            }
        }

        test("the retry exhaustion exception does not contain the token") {
            withClient {
                repeat(4) { server.enqueue(MockResponse(code = 500, body = API_TOKEN)) }

                val ex = shouldThrow<D1RetryExhaustedException> { client.query("SELECT 1") }

                ex.message!! shouldNotContain API_TOKEN
                ex.toString() shouldNotContain API_TOKEN
            }
        }
    }

    context("when unable to connect") {
        test("a transport failure becomes D1TransportException") {
            val server = MockWebServer()
            server.start()
            val baseUrl = server.url("/").toString().removeSuffix("/")
            server.close()

            val client = D1HttpClient(
                accountId = ACCOUNT_ID,
                databaseId = DATABASE_ID,
                apiToken = API_TOKEN,
                baseUrl = baseUrl,
                sleep = {},
            )

            val ex = shouldThrow<D1TransportException> { client.query("SELECT 1") }
            ex.message!! shouldNotContain API_TOKEN
        }
    }
})
