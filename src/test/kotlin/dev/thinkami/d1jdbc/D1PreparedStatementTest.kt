package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.Json
import dev.thinkami.d1jdbc.internal.JsonArray
import dev.thinkami.d1jdbc.internal.JsonBoolean
import dev.thinkami.d1jdbc.internal.JsonDouble
import dev.thinkami.d1jdbc.internal.JsonLong
import dev.thinkami.d1jdbc.internal.JsonNull
import dev.thinkami.d1jdbc.internal.JsonObject
import dev.thinkami.d1jdbc.internal.JsonString
import dev.thinkami.d1jdbc.internal.JsonValue
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.sql.SQLException
import java.sql.Statement

private const val ONE_ROW_BODY = """
{"success":true,"errors":[],"result":[{"results":[{"id":5,"name":"Zoë"}],"meta":{"rows_read":1}}]}
"""

private const val ONE_CHANGE_BODY = """
{"success":true,"errors":[],"result":[{"results":[],"meta":{"changes":1,"last_row_id":42}}]}
"""

private const val CONSTRAINT_ERROR_BODY = """
{"success":false,"errors":[{"code":7500,"message":"UNIQUE constraint failed: t.name"}],"result":[]}
"""

private fun MockWebServer.takeBody(): Pair<String, List<JsonValue>> {
    val body = takeRequest().body!!.utf8()
    val root = Json.parse(body) as JsonObject
    val sql = (root.members["sql"] as JsonString).value
    val params = (root.members["params"] as JsonArray).elements
    return sql to params
}

class D1PreparedStatementTest : FunSpec({

    context("parameter binding") {
        test("bound values are sent as params and not embedded in SQL") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))

                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ? AND name = ?")
                statement.setInt(1, 5)
                statement.setString(2, "Zoë")
                statement.executeQuery()

                val (sql, params) = server.takeBody()
                sql shouldBe "SELECT * FROM t WHERE id = ? AND name = ?"
                sql shouldNotContain "Zoë"
                params shouldBe listOf(JsonLong(5), JsonString("Zoë"))
            }
        }

        test("each type is sent as its JSON value") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t VALUES (?, ?, ?, ?)")
                statement.setLong(1, 9007199254740993L)
                statement.setDouble(2, 1.5)
                statement.setBoolean(3, true)
                statement.setNull(4, java.sql.Types.VARCHAR)
                statement.executeUpdate()

                server.takeBody().second shouldBe listOf(
                    JsonLong(9007199254740993L),
                    JsonDouble(1.5),
                    JsonBoolean(true),
                    JsonNull,
                )
            }
        }

        test("setString(null) is sent as NULL") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, null)
                statement.executeUpdate()

                server.takeBody().second shouldBe listOf(JsonNull)
            }
        }

        test("setObject accepts supported types and throws for unsupported ones") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t VALUES (?, ?, ?)")
                statement.setObject(1, "text")
                statement.setObject(2, 7)
                statement.setObject(3, null)
                statement.executeUpdate()

                server.takeBody().second shouldBe listOf(JsonString("text"), JsonLong(7), JsonNull)

                val other = connection.prepareStatement("INSERT INTO t VALUES (?)")
                shouldThrow<SQLException> { other.setObject(1, java.math.BigInteger.ONE) }
            }
        }

        test("an out-of-range parameter index throws") {
            withServer { _, connection ->
                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ?")

                shouldThrow<SQLException> { statement.setInt(2, 1) }
                shouldThrow<SQLException> { statement.setInt(0, 1) }
            }
        }

        test("a ? inside string literals and comments is not counted as a placeholder") {
            withServer { _, connection ->
                val statement = connection.prepareStatement(
                    "SELECT '?' AS q, /* ? */ x FROM t WHERE id = ? -- ?\n",
                )

                statement.setInt(1, 1)
                shouldThrow<SQLException> { statement.setInt(2, 1) }
            }
        }
    }

    context("unset parameters") {
        test("executing with an unset parameter throws without sending a request") {
            withServer { server, connection ->
                val statement = connection.prepareStatement("SELECT * FROM t WHERE a = ? AND b = ?")
                statement.setInt(1, 1)

                val ex = shouldThrow<SQLException> { statement.executeQuery() }

                ex.message!! shouldContain "2"
                server.requestCount shouldBe 0
            }
        }
    }

    context("keeping and clearing parameters") {
        test("re-execution uses the previous bound values") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))

                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ?")
                statement.setInt(1, 5)
                statement.executeQuery()
                statement.executeQuery()

                server.takeBody().second shouldBe listOf(JsonLong(5))
                server.takeBody().second shouldBe listOf(JsonLong(5))
            }
        }

        test("rebinding the same index replaces the value") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))

                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ?")
                statement.setInt(1, 5)
                statement.setInt(1, 6)
                statement.executeQuery()

                server.takeBody().second shouldBe listOf(JsonLong(6))
            }
        }

        test("after clearParameters they are unset again") {
            withServer { server, connection ->
                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ?")
                statement.setInt(1, 5)
                statement.clearParameters()

                shouldThrow<SQLException> { statement.executeQuery() }
                server.requestCount shouldBe 0
            }
        }
    }

    context("execution API") {
        test("executeQuery returns a result set") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))

                val statement = connection.prepareStatement("SELECT id, name FROM t WHERE id = ?")
                statement.setInt(1, 5)
                val rs = statement.executeQuery()

                rs.next() shouldBe true
                rs.getInt("id") shouldBe 5
                rs.getString("name") shouldBe "Zoë"
            }
        }

        test("executeUpdate returns the changed row count") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, "Zoë")

                statement.executeUpdate() shouldBe 1
            }
        }

        test("execute returns whether there is a result set") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val query = connection.prepareStatement("SELECT id FROM t WHERE id = ?")
                query.setInt(1, 5)
                query.execute() shouldBe true

                val update = connection.prepareStatement("UPDATE t SET name = ? WHERE id = 1")
                update.setString(1, "Chloé")
                update.execute() shouldBe false
                update.updateCount shouldBe 1
            }
        }

        test("execution APIs that take SQL are rejected") {
            withServer { _, connection ->
                val statement = connection.prepareStatement("SELECT 1")

                shouldThrow<SQLException> { statement.executeQuery("SELECT 2") }
                shouldThrow<SQLException> { statement.executeUpdate("UPDATE t SET a = 1") }
                shouldThrow<SQLException> { statement.execute("SELECT 2") }
                shouldThrow<SQLException> { statement.addBatch("SELECT 2") }
            }
        }
    }

    context("batch execution") {
        test("sends one request per item in order and returns the update counts") {
            withServer { server, connection ->
                repeat(3) { server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY)) }

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                for (name in listOf("Anaïs", "Björn", "Dóra")) {
                    statement.setString(1, name)
                    statement.addBatch()
                }

                statement.executeBatch() shouldBe intArrayOf(1, 1, 1)

                server.requestCount shouldBe 3
                server.takeBody().second shouldBe listOf(JsonString("Anaïs"))
                server.takeBody().second shouldBe listOf(JsonString("Björn"))
                server.takeBody().second shouldBe listOf(JsonString("Dóra"))
            }
        }

        test("a midway failure becomes a BatchUpdateException with the successful update counts") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))
                server.enqueue(MockResponse(code = 400, body = CONSTRAINT_ERROR_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                for (name in listOf("Anaïs", "Björn", "Dóra")) {
                    statement.setString(1, name)
                    statement.addBatch()
                }

                val ex = shouldThrow<java.sql.BatchUpdateException> { statement.executeBatch() }

                // The first item stays successful and the third is not sent.
                ex.updateCounts shouldBe intArrayOf(1)
                server.requestCount shouldBe 2
            }
        }

        test("an empty batch returns an empty array and sends no request") {
            withServer { server, connection ->
                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")

                statement.executeBatch() shouldBe IntArray(0)
                server.requestCount shouldBe 0
            }
        }

        test("recorded items are empty after execution and after clear") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, "Anaïs")
                statement.addBatch()
                statement.executeBatch()

                statement.executeBatch() shouldBe IntArray(0)

                statement.addBatch()
                statement.clearBatch()
                statement.executeBatch() shouldBe IntArray(0)
                server.requestCount shouldBe 1
            }
        }

        test("addBatch copies the bound values at that moment") {
            withServer { server, connection ->
                repeat(2) { server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY)) }

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, "Anaïs")
                statement.addBatch()
                statement.setString(1, "Björn")
                statement.addBatch()
                statement.executeBatch()

                server.takeBody().second shouldBe listOf(JsonString("Anaïs"))
                server.takeBody().second shouldBe listOf(JsonString("Björn"))
            }
        }

        test("addBatch with an unset parameter throws") {
            withServer { _, connection ->
                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")

                shouldThrow<SQLException> { statement.addBatch() }
            }
        }
    }

    context("parameter metadata") {
        test("the count is known, types are reported unknown, and nothing throws") {
            withServer { _, connection ->
                val statement = connection.prepareStatement("SELECT * FROM t WHERE a = ? AND b = ?")

                val md = statement.parameterMetaData
                md.parameterCount shouldBe 2
                md.isNullable(1) shouldBe java.sql.ParameterMetaData.parameterNullableUnknown
                md.getParameterType(1) shouldBe java.sql.Types.OTHER
                md.getParameterMode(2) shouldBe java.sql.ParameterMetaData.parameterModeIn

                shouldThrow<SQLException> { md.getParameterType(3) }
            }
        }
    }

    context("creation from a connection") {
        test("returns a prepared statement with or without the generated keys option") {
            withServer { _, connection ->
                connection.prepareStatement("SELECT 1") shouldNotBe null
                connection.prepareStatement("SELECT 1", Statement.RETURN_GENERATED_KEYS) shouldNotBe null
                connection.prepareStatement("SELECT 1", Statement.NO_GENERATED_KEYS) shouldNotBe null
            }
        }

        test("cannot be created from a closed connection") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.prepareStatement("SELECT 1") }
            }
        }

        test("closing the connection also closes prepared statements") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                val statement = connection.prepareStatement("SELECT 1")

                connection.close()

                statement.isClosed shouldBe true
            }
        }
    }
})
