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
        {"id": 1, "name": "太郎", "score": 1.5},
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

    context("クエリリクエストの構築") {
        test("エンドポイント・認証ヘッダー・JSON ボディ") {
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

        test("パラメータなしのクエリでも params は空配列で送る") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = SUCCESS_BODY))

                client.query("SELECT 1")

                val body = Json.parse(server.takeRequest().body!!.utf8()).shouldBeInstanceOf<JsonObject>()
                body.members["params"] shouldBe JsonArray(emptyList())
            }
        }
    }

    context("成功レスポンスのモデル化") {
        test("行データと meta を取り出す") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = SUCCESS_BODY))

                val result = client.query("SELECT * FROM t").shouldBeInstanceOf<D1QueryResult.Success>()

                result.rows.size shouldBe 2
                result.rows[0] shouldBe mapOf(
                    "id" to JsonLong(1),
                    "name" to JsonString("太郎"),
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

        test("meta のフィールド欠落に耐える") {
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

        test("meta 自体が無くても成功として扱う") {
            withClient {
                server.enqueue(
                    MockResponse(code = 200, body = """{"success":true,"errors":[],"result":[{"results":[]}]}"""),
                )

                client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Success>().meta shouldBe D1Meta()
            }
        }
    }

    context("API エラーのモデル化") {
        test("errors[] を保持した失敗を返す") {
            withClient {
                server.enqueue(MockResponse(code = 400, body = ERROR_BODY))

                val result = client.query("SELCT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                result.statusCode shouldBe 400
                result.errors.size shouldBe 1
                result.errors[0].code shouldBe 7500
                result.errors[0].message shouldContain "syntax error"
            }
        }

        test("HTTP 200 でも success:false なら失敗") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = ERROR_BODY))

                val result = client.query("SELCT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                result.statusCode shouldBe 200
            }
        }

        test("認証エラーの HTTP ステータスを失敗結果に伝える") {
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

        test("JSON として不正なボディは解釈不能として失敗する") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = "<html>gateway</html>"))

                shouldThrow<D1ResponseFormatException> { client.query("SELECT 1") }
            }
        }

        test("期待した構造でないボディは解釈不能として失敗する") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = """{"success":true}"""))

                shouldThrow<D1ResponseFormatException> { client.query("SELECT 1") }
            }
        }

        test("静かに空結果扱いにしない") {
            withClient {
                server.enqueue(MockResponse(code = 200, body = """{"unexpected":1}"""))

                shouldThrow<D1ResponseFormatException> { client.query("SELECT 1") }
            }
        }
    }

    context("読み取り専用クエリのリトライ") {
        test("429 の後に成功する SELECT は送信 2 回") {
            withClient {
                server.enqueue(MockResponse(code = 429, body = "rate limited"))
                server.enqueue(MockResponse(code = 200, body = SUCCESS_BODY))

                client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Success>()

                server.requestCount shouldBe 2
                sleeps shouldContainExactly listOf(250L)
            }
        }

        test("5xx が続くと初回 + リトライ 3 回の計 4 回で枯渇する") {
            withClient {
                repeat(4) { server.enqueue(MockResponse(code = 503, body = "unavailable")) }

                val ex = shouldThrow<D1RetryExhaustedException> { client.query("SELECT 1") }

                server.requestCount shouldBe 4
                ex.statusCode shouldBe 503
                ex.attempts shouldBe 4
                sleeps shouldContainExactly listOf(250L, 500L, 1000L)
            }
        }

        test("INSERT は 503 でもリトライしない") {
            withClient {
                server.enqueue(MockResponse(code = 503, body = "unavailable"))

                val ex = shouldThrow<D1ServerErrorException> { client.query("INSERT INTO t VALUES (1)") }

                server.requestCount shouldBe 1
                ex.statusCode shouldBe 503
                sleeps shouldContainExactly emptyList()
            }
        }

        test("CTE 付き DML もリトライしない") {
            withClient {
                server.enqueue(MockResponse(code = 500, body = "boom"))

                shouldThrow<D1ServerErrorException> {
                    client.query("WITH c AS (SELECT id FROM t) DELETE FROM t WHERE id IN (SELECT id FROM c)")
                }

                server.requestCount shouldBe 1
            }
        }

        test("4xx はリトライしない") {
            withClient {
                server.enqueue(MockResponse(code = 400, body = ERROR_BODY))

                client.query("SELECT 1").shouldBeInstanceOf<D1QueryResult.Failure>()

                server.requestCount shouldBe 1
                sleeps shouldContainExactly emptyList()
            }
        }
    }

    context("シークレットの非漏洩") {
        test("失敗結果・例外・クライアントの文字列化にトークンが含まれない") {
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

        test("リトライ枯渇例外にトークンが含まれない") {
            withClient {
                repeat(4) { server.enqueue(MockResponse(code = 500, body = API_TOKEN)) }

                val ex = shouldThrow<D1RetryExhaustedException> { client.query("SELECT 1") }

                ex.message!! shouldNotContain API_TOKEN
                ex.toString() shouldNotContain API_TOKEN
            }
        }
    }

    context("接続できない場合") {
        test("輸送層の失敗は D1TransportException になる") {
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
