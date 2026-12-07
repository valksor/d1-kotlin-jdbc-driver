package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import mockwebserver3.MockResponse
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Statement

private const val THREE_ROWS_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"id":1},{"id":2},{"id":3}
],"meta":{"rows_read":3}}]}
"""

/**
 * Checks the settings and state queries JetBrains IDEs make around result grids and introspection.
 *
 * A `SQLFeatureNotSupportedException` from any of these stops the IDE operation there, so this pins
 * the line: answer what D1 can answer, and never silently fake what it cannot.
 */
class D1JdbcSurfaceTest : FunSpec({

    context("connection settings and state") {
        test("catalog is null, schema is main, and set requests are ignored") {
            withServer { _, connection ->
                connection.catalog shouldBe null
                connection.schema shouldBe "main"
                connection.catalog = "anything"
                connection.schema = "anything"
                connection.catalog shouldBe null
                connection.schema shouldBe "main"
            }
        }

        test("setting a standard isolation level is accepted and the query reports the actual TRANSACTION_NONE") {
            withServer { _, connection ->
                connection.transactionIsolation shouldBe Connection.TRANSACTION_NONE

                // DataGrip also sets the isolation level when starting the transaction for a grid Submit.
                connection.transactionIsolation = Connection.TRANSACTION_READ_COMMITTED
                connection.transactionIsolation = Connection.TRANSACTION_SERIALIZABLE
                connection.transactionIsolation = Connection.TRANSACTION_NONE

                connection.transactionIsolation shouldBe Connection.TRANSACTION_NONE
                shouldThrow<SQLException> { connection.transactionIsolation = 999 }
            }
        }

        test("cursor holdability is close-at-commit only") {
            withServer { _, connection ->
                connection.holdability shouldBe ResultSet.CLOSE_CURSORS_AT_COMMIT
                connection.holdability = ResultSet.CLOSE_CURSORS_AT_COMMIT

                shouldThrow<SQLException> {
                    connection.holdability = ResultSet.HOLD_CURSORS_OVER_COMMIT
                }
            }
        }

        test("client info and type map are empty and nativeSQL returns the SQL unchanged") {
            withServer { _, connection ->
                connection.clientInfo.isEmpty shouldBe true
                connection.getClientInfo("anything") shouldBe null
                connection.typeMap.isEmpty() shouldBe true
                connection.nativeSQL("SELECT {fn now()}") shouldBe "SELECT {fn now()}"
                connection.networkTimeout shouldBe 0
            }
        }

        test("only unwrapping to itself is accepted") {
            withServer { _, connection ->
                connection.isWrapperFor(Connection::class.java) shouldBe true
                connection.unwrap(Connection::class.java) shouldBe connection

                connection.isWrapperFor(String::class.java) shouldBe false
                shouldThrow<SQLException> { connection.unwrap(String::class.java) }
            }
        }
    }

    context("result set type selection") {
        test("forward-only read-only statements can be created") {
            withServer { _, connection ->
                connection.createStatement(
                    ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY,
                ) shouldNotBe null
                connection.createStatement(
                    ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY,
                    ResultSet.CLOSE_CURSORS_AT_COMMIT,
                ) shouldNotBe null
                connection.prepareStatement(
                    "SELECT 1",
                    ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY,
                ) shouldNotBe null
            }
        }

        test("scrollable and updatable are refused rather than silently downgraded") {
            withServer { _, connection ->
                shouldThrow<SQLException> {
                    connection.createStatement(ResultSet.TYPE_SCROLL_INSENSITIVE, ResultSet.CONCUR_READ_ONLY)
                }
                shouldThrow<SQLException> {
                    connection.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_UPDATABLE)
                }
                shouldThrow<SQLException> {
                    connection.prepareStatement("SELECT 1", ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_UPDATABLE)
                }
            }
        }

        test("requesting generated keys by column also yields a prepared statement") {
            withServer { server, connection ->
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[],
                            "meta":{"changes":1,"last_row_id":9}}]}""",
                    ),
                )

                val statement = connection.prepareStatement("INSERT INTO t (a) VALUES (1)", arrayOf("id"))
                statement.executeUpdate()

                val keys = statement.generatedKeys
                keys.next() shouldBe true
                keys.getLong(1) shouldBe 9L
            }
        }
    }

    context("statement settings") {
        test("max rows takes effect and excess rows are not returned") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val statement = connection.createStatement()
                statement.maxRows = 2

                val rs = statement.executeQuery("SELECT id FROM t")

                rs.next() shouldBe true
                rs.next() shouldBe true
                rs.next() shouldBe false
            }
        }

        test("max rows 0 means no limit") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val statement = connection.createStatement()
                statement.maxRows = 0

                val rs = statement.executeQuery("SELECT id FROM t")

                var count = 0
                while (rs.next()) count++
                count shouldBe 3
            }
        }

        test("query timeout and fetch size are stored and reported") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.queryTimeout = 30
                statement.queryTimeout shouldBe 30
                statement.fetchSize = 100
                statement.fetchSize shouldBe 100
            }
        }

        test("negative settings are rejected") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                shouldThrow<SQLException> { statement.maxRows = -1 }
                shouldThrow<SQLException> { statement.queryTimeout = -1 }
                shouldThrow<SQLException> { statement.fetchSize = -1 }
            }
        }

        test("reports result set type and fetch direction") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.resultSetType shouldBe ResultSet.TYPE_FORWARD_ONLY
                statement.resultSetConcurrency shouldBe ResultSet.CONCUR_READ_ONLY
                statement.resultSetHoldability shouldBe ResultSet.CLOSE_CURSORS_AT_COMMIT
                statement.fetchDirection shouldBe ResultSet.FETCH_FORWARD
                statement.maxFieldSize shouldBe 0

                statement.fetchDirection = ResultSet.FETCH_FORWARD
                shouldThrow<SQLException> { statement.fetchDirection = ResultSet.FETCH_REVERSE }
                shouldThrow<SQLException> { statement.maxFieldSize = 1024 }
            }
        }

        test("accepting hint settings does not fake behavior") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.setEscapeProcessing(true)
                statement.isPoolable shouldBe false
                statement.isPoolable = true
                statement.isCloseOnCompletion shouldBe false
                statement.closeOnCompletion()
                statement.isCloseOnCompletion shouldBe true
            }
        }

        test("moving to the next result is false however the current result is handled") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val statement = connection.createStatement()
                statement.execute("SELECT id FROM t")

                statement.getMoreResults(Statement.CLOSE_CURRENT_RESULT) shouldBe false
            }
        }
    }

    context("result set state") {
        test("the cursor position can be queried") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id FROM t")

                rs.isBeforeFirst shouldBe true
                rs.row shouldBe 0

                rs.next()
                rs.isFirst shouldBe true
                rs.row shouldBe 1

                rs.next()
                rs.next()
                rs.isLast shouldBe true
                rs.row shouldBe 3

                rs.next() shouldBe false
                rs.isAfterLast shouldBe true
                rs.row shouldBe 0
            }
        }

        test("an empty result set has no before-first, last, or after-last") {
            withServer { server, connection ->
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[],"meta":{}}]}""",
                    ),
                )
                val rs = connection.createStatement().executeQuery("SELECT id FROM t WHERE 0")

                rs.isBeforeFirst shouldBe false
                rs.next() shouldBe false
                rs.isAfterLast shouldBe false
                rs.row shouldBe 0
            }
        }

        test("the result set reports type and fetch direction") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id FROM t")

                rs.type shouldBe ResultSet.TYPE_FORWARD_ONLY
                rs.concurrency shouldBe ResultSet.CONCUR_READ_ONLY
                rs.holdability shouldBe ResultSet.CLOSE_CURSORS_AT_COMMIT
                rs.fetchDirection shouldBe ResultSet.FETCH_FORWARD
                rs.fetchSize = 50
                rs.fetchSize shouldBe 50
                shouldThrow<SQLException> { rs.fetchDirection = ResultSet.FETCH_REVERSE }
            }
        }

        test("state queries on a closed result set throw") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id FROM t")
                rs.close()

                shouldThrow<SQLException> { rs.row }
                shouldThrow<SQLException> { rs.type }
            }
        }
    }
})
