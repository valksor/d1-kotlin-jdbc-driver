package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.io.IOException
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.sql.SQLInvalidAuthorizationSpecException
import java.sql.SQLNonTransientConnectionException
import java.sql.SQLSyntaxErrorException
import java.sql.SQLTransientConnectionException

private const val LEAKED_TOKEN = "token-must-not-leak"

class D1ExceptionsTest : FunSpec({

    context("D1 API の失敗結果の変換") {
        test("HTTP 401 は認証失敗として 28000") {
            val failure = D1QueryResult.Failure(401, listOf(D1ApiError(10000, "Authentication error")))

            val ex = D1Exceptions.of(failure).shouldBeInstanceOf<SQLInvalidAuthorizationSpecException>()

            ex.sqlState shouldBe "28000"
            ex.message!! shouldContain "Authentication error"
        }

        test("HTTP 403 も認証失敗として 28000") {
            val failure = D1QueryResult.Failure(403, listOf(D1ApiError(10000, "Authentication error")))

            D1Exceptions.of(failure).shouldBeInstanceOf<SQLInvalidAuthorizationSpecException>()
                .sqlState shouldBe "28000"
        }

        test("その他の errors[] は SQL エラーとして 42000 とベンダーコード") {
            val failure = D1QueryResult.Failure(400, listOf(D1ApiError(7500, "near \"SELCT\": syntax error")))

            val ex = D1Exceptions.of(failure).shouldBeInstanceOf<SQLSyntaxErrorException>()

            ex.sqlState shouldBe "42000"
            ex.errorCode shouldBe 7500
            ex.message!! shouldContain "syntax error"
        }

        test("複数のエラーはすべてのメッセージが読み取れる") {
            val failure = D1QueryResult.Failure(
                400,
                listOf(D1ApiError(7500, "first problem"), D1ApiError(7501, "second problem")),
            )

            val ex = D1Exceptions.of(failure)

            ex.message!! shouldContain "first problem"
            ex.message!! shouldContain "second problem"
            // ベンダーコードは 1 つしか持てないため先頭を採る。
            ex.errorCode shouldBe 7500
        }

        test("エラーコードが無い失敗はベンダーコード 0 になる") {
            val failure = D1QueryResult.Failure(400, listOf(D1ApiError(null, "no code")))

            D1Exceptions.of(failure).errorCode shouldBe 0
        }

        test("errors[] が空でも黙って成功にしない") {
            val failure = D1QueryResult.Failure(500, emptyList())

            D1Exceptions.of(failure).shouldBeInstanceOf<SQLException>()
        }
    }

    context("内部例外の変換") {
        test("リトライ枯渇は 08006") {
            val cause = D1RetryExhaustedException(503, 4, "枯渇しました")

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLTransientConnectionException>()

            ex.sqlState shouldBe "08006"
            ex.cause shouldBe cause
        }

        test("サーバーエラー（非リトライ）は 08006") {
            val cause = D1ServerErrorException(503, "更新の可能性がある文なので再試行しません")

            D1Exceptions.of(cause).shouldBeInstanceOf<SQLTransientConnectionException>()
                .sqlState shouldBe "08006"
        }

        test("転送失敗は 08006") {
            val cause = D1TransportException("接続できません", IOException("refused"))

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLTransientConnectionException>()

            ex.sqlState shouldBe "08006"
            ex.cause shouldBe cause
        }

        test("応答解釈不能は 08000") {
            val cause = D1ResponseFormatException("JSON として解釈できません")

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLNonTransientConnectionException>()

            ex.sqlState shouldBe "08000"
            ex.cause shouldBe cause
        }

        test("URL 形式不正は 08001") {
            val cause = D1UrlException("database_id が UUID 形式ではありません: xxx")

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLNonTransientConnectionException>()

            ex.sqlState shouldBe "08001"
            ex.cause shouldBe cause
            ex.message!! shouldContain "UUID"
        }

        test("分類できない内部例外も汎用 SQLException になる") {
            val cause = D1ClientException("想定外")

            val ex = D1Exceptions.of(cause)

            ex.shouldBeInstanceOf<SQLException>()
            ex.cause shouldBe cause
        }
    }

    context("未実装機能") {
        test("未サポートは 0A000 で、対象の機能が分かる") {
            val ex = D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

            ex.shouldBeInstanceOf<SQLFeatureNotSupportedException>()
            ex.sqlState shouldBe "0A000"
            ex.message!! shouldContain "Connection"
            ex.message!! shouldContain "prepareStatement"
        }
    }

    context("シークレットの非漏洩") {
        test("変換後の例外にトークンが含まれない") {
            val causes = listOf(
                D1UrlException("API トークンが指定されていません（password または apiToken）"),
                D1TransportException("接続できません", IOException("refused")),
                D1RetryExhaustedException(500, 4, "枯渇しました"),
                D1ResponseFormatException("解釈できません"),
            )

            for (cause in causes) {
                val ex = D1Exceptions.of(cause)
                ex.message!! shouldNotContain LEAKED_TOKEN
                ex.toString() shouldNotContain LEAKED_TOKEN
            }
        }

        test("レスポンスボディを例外メッセージへ転記しない") {
            // ボディの errors[] 以外の場所にシークレットが載っていても持ち出さない。
            MockWebServer().use { server ->
                server.start()
                server.enqueue(
                    MockResponse(
                        code = 400,
                        body = """
                        {"success":false,
                         "debug":{"request_token":"$LEAKED_TOKEN"},
                         "errors":[{"code":7500,"message":"near \"SELCT\": syntax error"}]}
                        """.trimIndent(),
                    ),
                )
                val client = D1HttpClient(
                    accountId = "acct",
                    databaseId = "db",
                    apiToken = LEAKED_TOKEN,
                    baseUrl = server.url("/").toString().removeSuffix("/"),
                    sleep = {},
                )

                val failure = client.query("SELCT 1").shouldBeInstanceOf<D1QueryResult.Failure>()
                val ex = D1Exceptions.of(failure)

                ex.message!! shouldContain "syntax error"
                ex.message!! shouldNotContain LEAKED_TOKEN
                ex.toString() shouldNotContain LEAKED_TOKEN
            }
        }
    }
})
