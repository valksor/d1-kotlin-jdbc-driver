package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.sql.SQLException
import java.sql.SQLSyntaxErrorException

private const val TWO_ROWS_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"id":1,"name":"Zoë"},
  {"id":2,"name":"Chloé"}
],"meta":{"rows_read":2}}]}
"""

private const val NO_ROWS_BODY = """
{"success":true,"errors":[],"result":[{"results":[],"meta":{"rows_read":0}}]}
"""

private const val CHANGES_BODY = """
{"success":true,"errors":[],"result":[{"results":[],"meta":{"changes":3,"last_row_id":7}}]}
"""

private const val NO_META_BODY = """
{"success":true,"errors":[],"result":[{"results":[]}]}
"""

private const val SYNTAX_ERROR_BODY = """
{"success":false,"errors":[{"code":7500,"message":"near \"SELCT\": syntax error"}],"result":[]}
"""

class D1StatementTest : FunSpec({

    context("query execution") {
        test("a SELECT with rows returns a result set") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))

                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")

                rs shouldNotBe null
                rs.next() shouldBe true
                rs.getInt("id") shouldBe 1
                rs.next() shouldBe true
                rs.getString("name") shouldBe "Chloé"
                rs.next() shouldBe false
            }
        }

        test("a SELECT without rows still returns an empty result set") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_ROWS_BODY))

                val rs = connection.createStatement().executeQuery("SELECT id FROM t WHERE 0")

                rs shouldNotBe null
                rs.next() shouldBe false
            }
        }

        test("D1 errors surface as 42000") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 400, body = SYNTAX_ERROR_BODY))

                val ex = shouldThrow<SQLSyntaxErrorException> {
                    connection.createStatement().executeQuery("SELCT 1")
                }

                ex.sqlState shouldBe "42000"
                ex.errorCode shouldBe 7500
                ex.message!! shouldContain "syntax error"
            }
        }
    }

    context("update execution") {
        test("returns meta.changes as the changed row count") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = CHANGES_BODY))

                connection.createStatement().executeUpdate("UPDATE t SET a = 1") shouldBe 3
            }
        }

        test("0 when no changed row count comes back") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_META_BODY))

                connection.createStatement().executeUpdate("CREATE TABLE t (a INTEGER)") shouldBe 0
            }
        }
    }

    context("generic execute and retrieving results") {
        test("SELECT returns true and update count -1") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()

                statement.execute("SELECT id, name FROM t") shouldBe true

                statement.resultSet shouldNotBe null
                statement.updateCount shouldBe -1
            }
        }

        test("a SELECT with zero rows still counts as having a result set") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_ROWS_BODY))
                val statement = connection.createStatement()

                statement.execute("SELECT id FROM t WHERE 0") shouldBe true

                statement.updateCount shouldBe -1
            }
        }

        test("UPDATE returns false and the update count") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = CHANGES_BODY))
                val statement = connection.createStatement()

                statement.execute("UPDATE t SET a = 1") shouldBe false

                statement.updateCount shouldBe 3
                statement.resultSet shouldBe null
            }
        }

        test("there is never a next result and the current result set is closed") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()
                statement.execute("SELECT id, name FROM t")
                val rs = statement.resultSet!!

                statement.moreResults shouldBe false

                rs.isClosed shouldBe true
            }
        }
    }

    context("lifecycle") {
        test("closing a statement closes its result set") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()
                val rs = statement.executeQuery("SELECT id, name FROM t")

                statement.close()

                rs.isClosed shouldBe true
                shouldThrow<SQLException> { rs.getInt(1) }
            }
        }

        test("re-execution closes the previous result set") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()

                val first = statement.executeQuery("SELECT id, name FROM t")
                val second = statement.executeQuery("SELECT id, name FROM t")

                first.isClosed shouldBe true
                second.isClosed shouldBe false
            }
        }

        test("a closed statement cannot execute") {
            withServer { _, connection ->
                val statement = connection.createStatement()
                statement.close()

                shouldThrow<SQLException> { statement.executeQuery("SELECT 1") }
                shouldThrow<SQLException> { statement.executeUpdate("UPDATE t SET a = 1") }
                shouldThrow<SQLException> { statement.execute("SELECT 1") }
            }
        }

        test("close is idempotent") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.close()
                statement.close()

                statement.isClosed shouldBe true
            }
        }

        test("the connection can be obtained from a statement") {
            withServer { _, connection ->
                connection.createStatement().connection shouldBe connection
            }
        }
    }

    context("warning chain") {
        test("statements and result sets never have warnings and return null") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()
                val rs = statement.executeQuery("SELECT id, name FROM t")

                statement.warnings shouldBe null
                statement.clearWarnings()
                rs.warnings shouldBe null
                rs.clearWarnings()
            }
        }

        test("the warning chain of a closed statement or result set throws") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()
                val rs = statement.executeQuery("SELECT id, name FROM t")
                statement.close()

                shouldThrow<SQLException> { statement.warnings }
                shouldThrow<SQLException> { rs.warnings }
            }
        }
    }
})
