package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.util.Properties

private const val CONN_DATABASE_ID = "3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607"
private const val CONN_ACCOUNT_ID = "11111111111111111111111111111111"
private const val CONN_API_TOKEN = "token-must-not-leak"

internal const val SELECT_ONE_BODY = """
{"success":true,"errors":[],"result":[{"results":[{"1":1}],"meta":{"rows_read":1}}]}
"""

internal const val AUTH_ERROR_BODY = """
{"success":false,"errors":[{"code":10000,"message":"Authentication error"}],"result":[]}
"""

internal fun connectTo(server: MockWebServer): Connection {
    val properties = Properties().apply {
        setProperty("user", CONN_ACCOUNT_ID)
        setProperty("password", CONN_API_TOKEN)
        setProperty("baseUrl", server.url("/").toString().removeSuffix("/"))
    }
    return D1Driver().connect("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties)!!
}

internal fun withServer(block: (MockWebServer, Connection) -> Unit) {
    MockWebServer().use { server ->
        server.start()
        connectTo(server).use { connection -> block(server, connection) }
    }
}

class D1ConnectionTest : FunSpec({

    context("establishing a connection") {
        test("creating a connection sends no request") {
            MockWebServer().use { server ->
                server.start()

                connectTo(server).use { it.isClosed shouldBe false }

                server.requestCount shouldBe 0
            }
        }

        test("creating a connection succeeds even with an unreachable base URL") {
            val properties = Properties().apply {
                setProperty("user", CONN_ACCOUNT_ID)
                setProperty("password", CONN_API_TOKEN)
                setProperty("baseUrl", "http://127.0.0.1:1")
            }

            D1Driver().connect("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties)!!.use {
                it.isClosed shouldBe false
            }
        }
    }

    context("validity check") {
        test("on success sends SELECT 1 and returns true") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY))

                connection.isValid(5) shouldBe true

                server.requestCount shouldBe 1
                val body = server.takeRequest().body!!.utf8()
                body shouldContain "SELECT 1"
            }
        }

        test("returns false without throwing on authentication errors") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 403, body = AUTH_ERROR_BODY))

                connection.isValid(5) shouldBe false
            }
        }

        test("returns false without throwing when unable to connect") {
            val properties = Properties().apply {
                setProperty("user", CONN_ACCOUNT_ID)
                setProperty("password", CONN_API_TOKEN)
                setProperty("baseUrl", "http://127.0.0.1:1")
            }

            D1Driver().connect("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties)!!.use {
                it.isValid(5) shouldBe false
            }
        }

        test("returns false for a closed connection") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                connection.isValid(5) shouldBe false
                server.requestCount shouldBe 0
            }
        }

        test("a negative timeout throws") {
            withServer { _, connection ->
                shouldThrow<SQLException> { connection.isValid(-1) }
            }
        }
    }

    context("lifecycle") {
        test("close is idempotent") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)

                connection.close()
                connection.close()

                connection.isClosed shouldBe true
            }
        }

        test("a closed connection cannot create statements") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.createStatement() }
            }
        }

        test("closing the connection closes open statements") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                val first = connection.createStatement()
                val second = connection.createStatement()

                connection.close()

                first.isClosed shouldBe true
                second.isClosed shouldBe true
            }
        }
    }

    context("transaction control") {
        test("auto-commit is the default") {
            withServer { _, connection ->
                connection.autoCommit shouldBe true
            }
        }

        test("the same call sequence as a grid Submit succeeds") {
            // JetBrains IDE grid editing takes this path regardless of Tx mode or number of changes,
            // and unconditionally calls a defensive rollback right after starting the transaction
            // (observed on 2026-08-12). Rejecting it would make grid editing unusable.
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY))

                connection.autoCommit = false
                connection.autoCommit shouldBe false
                connection.rollback()
                connection.createStatement().executeUpdate("UPDATE t SET a = 1")
                connection.commit()
                connection.autoCommit = true

                connection.autoCommit shouldBe true
            }
        }

        test("each statement is sent immediately even while auto-commit is disabled") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY))
                connection.autoCommit = false

                connection.createStatement().executeUpdate("UPDATE t SET a = 1")

                // Sent without waiting for commit, so execution is still auto-commit.
                server.requestCount shouldBe 1
            }
        }

        test("commit while auto-commit is disabled succeeds as a no-op and sends no request") {
            withServer { server, connection ->
                connection.autoCommit = false

                connection.commit()

                server.requestCount shouldBe 0
            }
        }

        test("commit during auto-commit throws (JDBC contract)") {
            withServer { _, connection ->
                shouldThrow<SQLException> { connection.commit() }
            }
        }

        test("rollback succeeds as a no-op when nothing was written") {
            withServer { server, connection ->
                connection.autoCommit = false

                // With nothing to undo, "rolls back nothing" is true, so it succeeds.
                connection.rollback()

                server.requestCount shouldBe 0
            }
        }

        test("rollback succeeds after reads only") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY))
                connection.autoCommit = false
                connection.createStatement().executeQuery("SELECT 1")

                connection.rollback()
            }
        }

        test("rollback after a write fails with 0A000 and says it cannot be undone") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY))
                connection.autoCommit = false
                connection.createStatement().executeUpdate("UPDATE t SET a = 1")

                val ex = shouldThrow<SQLFeatureNotSupportedException> { connection.rollback() }

                ex.sqlState shouldBe "0A000"
                ex.message!! shouldContain "not undone"
            }
        }

        test("after commit closes the span a later rollback succeeds") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY))
                connection.autoCommit = false
                connection.createStatement().executeUpdate("UPDATE t SET a = 1")
                connection.commit()

                connection.rollback()
            }
        }
    }

    context("warning chain") {
        test("there are never warnings and null is returned") {
            withServer { _, connection ->
                connection.warnings shouldBe null
                connection.clearWarnings()
                connection.warnings shouldBe null
            }
        }

        test("the warning chain of a closed connection throws") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.warnings }
                shouldThrow<SQLException> { connection.clearWarnings() }
            }
        }
    }

    context("no secret leakage") {
        test("the connection string form does not contain the token") {
            withServer { _, connection ->
                connection.toString() shouldNotContain CONN_API_TOKEN
                connection.createStatement().toString() shouldNotContain CONN_API_TOKEN
            }
        }
    }

    context("same behavior for connections from DriverManager") {
        test("metadata and prepared statements work, and unimplemented features give 0A000") {
            MockWebServer().use { server ->
                server.start()
                val properties = Properties().apply {
                    setProperty("user", CONN_ACCOUNT_ID)
                    setProperty("password", CONN_API_TOKEN)
                    setProperty("baseUrl", server.url("/").toString().removeSuffix("/"))
                }

                DriverManager.getConnection("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties).use {
                    it.metaData.driverName shouldBe "Cloudflare D1 JDBC Driver for JetBrains IDEs"
                    it.prepareStatement("SELECT 1") shouldNotBe null
                    shouldThrow<SQLFeatureNotSupportedException> { it.prepareCall("SELECT 1") }
                    shouldThrow<SQLFeatureNotSupportedException> { it.setSavepoint() }
                }
            }
        }
    }
})
