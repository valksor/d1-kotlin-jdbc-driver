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

    context("converting D1 API failure results") {
        test("HTTP 401 is an authentication failure with 28000") {
            val failure = D1QueryResult.Failure(401, listOf(D1ApiError(10000, "Authentication error")))

            val ex = D1Exceptions.of(failure).shouldBeInstanceOf<SQLInvalidAuthorizationSpecException>()

            ex.sqlState shouldBe "28000"
            ex.message!! shouldContain "Authentication error"
        }

        test("HTTP 403 is also an authentication failure with 28000") {
            val failure = D1QueryResult.Failure(403, listOf(D1ApiError(10000, "Authentication error")))

            D1Exceptions.of(failure).shouldBeInstanceOf<SQLInvalidAuthorizationSpecException>()
                .sqlState shouldBe "28000"
        }

        test("other errors[] are SQL errors with 42000 and the vendor code") {
            val failure = D1QueryResult.Failure(400, listOf(D1ApiError(7500, "near \"SELCT\": syntax error")))

            val ex = D1Exceptions.of(failure).shouldBeInstanceOf<SQLSyntaxErrorException>()

            ex.sqlState shouldBe "42000"
            ex.errorCode shouldBe 7500
            ex.message!! shouldContain "syntax error"
        }

        test("all messages of multiple errors are readable") {
            val failure = D1QueryResult.Failure(
                400,
                listOf(D1ApiError(7500, "first problem"), D1ApiError(7501, "second problem")),
            )

            val ex = D1Exceptions.of(failure)

            ex.message!! shouldContain "first problem"
            ex.message!! shouldContain "second problem"
            // Only one vendor code fits, so the first is used.
            ex.errorCode shouldBe 7500
        }

        test("a failure without an error code has vendor code 0") {
            val failure = D1QueryResult.Failure(400, listOf(D1ApiError(null, "no code")))

            D1Exceptions.of(failure).errorCode shouldBe 0
        }

        test("an empty errors[] is not silently treated as success") {
            val failure = D1QueryResult.Failure(500, emptyList())

            D1Exceptions.of(failure).shouldBeInstanceOf<SQLException>()
        }
    }

    context("converting internal exceptions") {
        test("exhausted retries give 08006") {
            val cause = D1RetryExhaustedException(503, 4, "retries exhausted")

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLTransientConnectionException>()

            ex.sqlState shouldBe "08006"
            ex.cause shouldBe cause
        }

        test("a server error (not retried) gives 08006") {
            val cause = D1ServerErrorException(503, "not retried because the statement may write")

            D1Exceptions.of(cause).shouldBeInstanceOf<SQLTransientConnectionException>()
                .sqlState shouldBe "08006"
        }

        test("a transport failure gives 08006") {
            val cause = D1TransportException("cannot connect", IOException("refused"))

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLTransientConnectionException>()

            ex.sqlState shouldBe "08006"
            ex.cause shouldBe cause
        }

        test("an uninterpretable response gives 08000") {
            val cause = D1ResponseFormatException("cannot parse as JSON")

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLNonTransientConnectionException>()

            ex.sqlState shouldBe "08000"
            ex.cause shouldBe cause
        }

        test("an invalid URL format gives 08001") {
            val cause = D1UrlException("database_id is not a UUID: xxx")

            val ex = D1Exceptions.of(cause).shouldBeInstanceOf<SQLNonTransientConnectionException>()

            ex.sqlState shouldBe "08001"
            ex.cause shouldBe cause
            ex.message!! shouldContain "UUID"
        }

        test("an unclassified internal exception still becomes a generic SQLException") {
            val cause = D1ClientException("unexpected")

            val ex = D1Exceptions.of(cause)

            ex.shouldBeInstanceOf<SQLException>()
            ex.cause shouldBe cause
        }
    }

    context("unimplemented features") {
        test("unsupported gives 0A000 and names the feature") {
            val ex = D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

            ex.shouldBeInstanceOf<SQLFeatureNotSupportedException>()
            ex.sqlState shouldBe "0A000"
            ex.message!! shouldContain "Connection"
            ex.message!! shouldContain "prepareStatement"
        }
    }

    context("no secret leakage") {
        test("converted exceptions do not contain the token") {
            val causes = listOf(
                D1UrlException("API token is not specified (password or apiToken)"),
                D1TransportException("cannot connect", IOException("refused")),
                D1RetryExhaustedException(500, 4, "retries exhausted"),
                D1ResponseFormatException("cannot parse"),
            )

            for (cause in causes) {
                val ex = D1Exceptions.of(cause)
                ex.message!! shouldNotContain LEAKED_TOKEN
                ex.toString() shouldNotContain LEAKED_TOKEN
            }
        }

        test("the response body is not copied into exception messages") {
            // A secret elsewhere in the body than errors[] is not carried out either.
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
