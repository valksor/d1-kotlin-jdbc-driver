package dev.valksor.d1jdbc

import dev.valksor.d1jdbc.internal.Json
import dev.valksor.d1jdbc.internal.JsonObject
import dev.valksor.d1jdbc.internal.JsonString
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.sql.BatchUpdateException
import java.sql.SQLException
import java.sql.Statement

/** Success response of a multi-statement request with results for 3 statements. */
private const val THREE_STATEMENTS_BODY = """
{"success":true,"errors":[],"result":[
  {"results":[],"meta":{"changes":1,"last_row_id":1}},
  {"results":[],"meta":{"changes":2,"last_row_id":3}},
  {"results":[],"meta":{"changes":1,"last_row_id":4}}
]}
"""

private const val CONSTRAINT_ERROR_BODY = """
{"success":false,"errors":[{"code":7500,"message":"UNIQUE constraint failed: t.name"}],"result":[]}
"""

private const val INSERT_KEY_BODY = """
{"success":true,"errors":[],"result":[{"results":[],"meta":{"changes":1,"last_row_id":42}}]}
"""

private const val NO_KEY_BODY = """
{"success":true,"errors":[],"result":[{"results":[],"meta":{"changes":1}}]}
"""

private const val TABLE_INFO_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"cid":0,"name":"id","type":"INTEGER","notnull":1,"dflt_value":null,"pk":1}
],"meta":{"rows_read":1}}]}
"""

private fun MockWebServer.takeSql(): String {
    val root = Json.parse(takeRequest().body!!.utf8()) as JsonObject
    return (root.members["sql"] as JsonString).value
}

class D1StatementBatchTest : FunSpec({

    context("statement batch execution") {
        test("combines the added SQL into one request and returns per-statement update counts") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_STATEMENTS_BODY))
                val statement = connection.createStatement()

                statement.addBatch("INSERT INTO t VALUES (1)")
                statement.addBatch("UPDATE t SET a = 1")
                statement.addBatch("DELETE FROM t WHERE a = 9")

                statement.executeBatch() shouldBe intArrayOf(1, 2, 1)

                server.requestCount shouldBe 1
                val sql = server.takeSql()
                sql shouldContain "INSERT INTO t VALUES (1)"
                sql shouldContain "UPDATE t SET a = 1"
                sql shouldContain "DELETE FROM t WHERE a = 9"
            }
        }

        test("trailing semicolons are not duplicated") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_STATEMENTS_BODY))
                val statement = connection.createStatement()

                statement.addBatch("INSERT INTO t VALUES (1);")
                statement.addBatch("INSERT INTO t VALUES (2) ;")
                statement.addBatch("INSERT INTO t VALUES (3)")
                statement.executeBatch()

                // Consecutive semicolons are an empty statement that D1 rejects, so they must not appear.
                server.takeSql() shouldNotContain ";;"
            }
        }

        test("if any statement fails, a BatchUpdateException with empty update counts") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 400, body = CONSTRAINT_ERROR_BODY))
                val statement = connection.createStatement()

                statement.addBatch("INSERT INTO t VALUES (1)")
                statement.addBatch("INSERT INTO t VALUES (1)")

                val ex = shouldThrow<BatchUpdateException> { statement.executeBatch() }

                // D1 returns no failure position and rolls back earlier statements, so no counts are invented.
                ex.updateCounts shouldBe IntArray(0)
                ex.message!! shouldContain "no effect"
            }
        }

        test("an empty batch returns an empty array and sends no request") {
            withServer { server, connection ->
                connection.createStatement().executeBatch() shouldBe IntArray(0)

                server.requestCount shouldBe 0
            }
        }

        test("recorded SQL is empty after execution and after clear") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_STATEMENTS_BODY))
                val statement = connection.createStatement()
                statement.addBatch("INSERT INTO t VALUES (1)")
                statement.executeBatch()

                statement.executeBatch() shouldBe IntArray(0)

                statement.addBatch("INSERT INTO t VALUES (2)")
                statement.clearBatch()
                statement.executeBatch() shouldBe IntArray(0)
                server.requestCount shouldBe 1
            }
        }
    }

    context("generated keys") {
        test("when requested, last_row_id is returned as one row") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = INSERT_KEY_BODY))
                val statement = connection.createStatement()

                statement.executeUpdate("INSERT INTO t (name) VALUES ('Zoë')", Statement.RETURN_GENERATED_KEYS)

                val keys = statement.generatedKeys
                keys shouldNotBe null
                keys.next() shouldBe true
                keys.getLong(1) shouldBe 42L
                keys.next() shouldBe false
            }
        }

        test("when not requested, an empty result set is returned") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = INSERT_KEY_BODY))
                val statement = connection.createStatement()

                statement.executeUpdate("INSERT INTO t (name) VALUES ('Zoë')")

                val keys = statement.generatedKeys
                keys shouldNotBe null
                keys.next() shouldBe false
                keys.metaData.columnCount shouldBe 1
            }
        }

        test("when no last_row_id comes back, an empty result set is returned") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_KEY_BODY))
                val statement = connection.createStatement()

                statement.executeUpdate("UPDATE t SET a = 1", Statement.RETURN_GENERATED_KEYS)

                statement.generatedKeys.next() shouldBe false
            }
        }

        test("even before execution an empty result set is returned, never null") {
            withServer { _, connection ->
                val keys = connection.createStatement().generatedKeys

                keys shouldNotBe null
                keys.next() shouldBe false
            }
        }

        test("generated keys are available from prepared statements too") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = INSERT_KEY_BODY))

                val statement = connection.prepareStatement(
                    "INSERT INTO t (name) VALUES (?)",
                    Statement.RETURN_GENERATED_KEYS,
                )
                statement.setString(1, "Zoë")
                statement.executeUpdate()

                val keys = statement.generatedKeys
                keys.next() shouldBe true
                keys.getLong(1) shouldBe 42L
            }
        }
    }

    context("intercepting PRAGMAs D1 does not support") {
        test("statically answered PRAGMAs return one row without a request") {
            withServer { server, connection ->
                val rs = connection.createStatement().executeQuery("PRAGMA journal_mode")

                rs.next() shouldBe true
                rs.getString("journal_mode") shouldBe "wal"
                rs.next() shouldBe false
                server.requestCount shouldBe 0
            }
        }

        test("table PRAGMAs on D1 internal _cf_ tables return no rows without a request") {
            withServer { server, connection ->
                val statement = connection.createStatement()
                for (sql in listOf(
                    "PRAGMA table_info(_cf_KV)",
                    "PRAGMA main.table_xinfo(\"_cf_KV\")",
                    "pragma index_list('_CF_KV')",
                    "PRAGMA foreign_key_list(`_cf_KV`)",
                    "pragma \"main\".table_xinfo(\"_cf_KV\")",
                )) {
                    statement.executeQuery(sql).next() shouldBe false
                }
                statement.executeQuery("PRAGMA table_info(_cf_KV)").metaData.getColumnName(2) shouldBe "name"

                server.requestCount shouldBe 0
            }
        }

        test("table PRAGMAs on user tables, index PRAGMAs on _cf_ indexes, and assignment forms still go to D1") {
            withServer { server, connection ->
                repeat(3) { server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY)) }
                val statement = connection.createStatement()

                statement.executeQuery("PRAGMA table_info(cf_users)")
                statement.executeQuery("PRAGMA index_info(sqlite_autoindex__cf_KV_1)")
                statement.execute("PRAGMA table_info('_cf_KV') = 1")

                server.requestCount shouldBe 3
            }
        }

        test("calls that set a value are also intercepted and succeed") {
            withServer { server, connection ->
                connection.createStatement().execute("PRAGMA synchronous = FULL") shouldBe true

                server.requestCount shouldBe 0
            }
        }

        test("PRAGMAs D1 accepts are kept out of the static table and passed through") {
            withServer { server, connection ->
                // D1 answers foreign_keys / page_size / recursive_triggers itself
                // (measured on a real D1, 2026-08-12). Intercepting them would contradict the actual settings.
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[
                            {"foreign_keys":1}
                        ],"meta":{}}]}""",
                    ),
                )

                val rs = connection.createStatement().executeQuery("PRAGMA foreign_keys")

                rs.next() shouldBe true
                rs.getInt("foreign_keys") shouldBe 1
                server.requestCount shouldBe 1
            }
        }

        test("intercepts regardless of case and schema qualifier") {
            withServer { server, connection ->
                val statement = connection.createStatement()

                statement.executeQuery("pragma JOURNAL_MODE").next() shouldBe true
                statement.executeQuery("PRAGMA main.journal_mode").next() shouldBe true
                server.requestCount shouldBe 0
            }
        }

        test("PRAGMAs D1 accepts are sent unchanged") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TABLE_INFO_BODY))

                val rs = connection.createStatement().executeQuery("PRAGMA table_info('users')")

                rs.next() shouldBe true
                rs.getString("name") shouldBe "id"
                server.requestCount shouldBe 1
                server.takeSql() shouldBe "PRAGMA table_info('users')"
            }
        }

        test("non-PRAGMA statements are not intercepted") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TABLE_INFO_BODY))

                connection.createStatement().executeQuery("SELECT * FROM pragma_table_info('users')")

                server.requestCount shouldBe 1
            }
        }

        test("listing PRAGMAs used by the SQLite introspector are also answered statically") {
            withServer { server, connection ->
                val statement = connection.createStatement()

                // database_list: always the single entry main.
                val databases = statement.executeQuery("PRAGMA database_list")
                databases.next() shouldBe true
                databases.getInt("seq") shouldBe 0
                databases.getString("name") shouldBe "main"
                databases.next() shouldBe false

                // collation_list: SQLite's built-in default collations.
                val collations = statement.executeQuery("PRAGMA collation_list")
                val names = buildList { while (collations.next()) add(collations.getString("name")) }
                names shouldBe listOf("BINARY", "NOCASE", "RTRIM")

                // Even empty answers include the columns.
                val functions = statement.executeQuery("PRAGMA function_list")
                functions.next() shouldBe false
                functions.metaData.getColumnName(1) shouldBe "name"

                server.requestCount shouldBe 0
            }
        }

        test("a closed statement cannot run intercepted PRAGMAs either") {
            withServer { _, connection ->
                val statement = connection.createStatement()
                statement.close()

                shouldThrow<SQLException> { statement.executeQuery("PRAGMA journal_mode") }
            }
        }
    }
})
