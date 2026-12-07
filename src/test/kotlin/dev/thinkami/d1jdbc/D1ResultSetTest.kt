package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import mockwebserver3.MockResponse
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException

private fun rowBody(vararg columns: Pair<String, String>): String {
    val members = columns.joinToString(",") { (name, json) -> "\"$name\":$json" }
    return """{"success":true,"errors":[],"result":[{"results":[{$members}],"meta":{}}]}"""
}

private fun singleRow(vararg columns: Pair<String, String>, block: (ResultSet) -> Unit) {
    withServer { server, connection ->
        server.enqueue(MockResponse(code = 200, body = rowBody(*columns)))
        val rs = connection.createStatement().executeQuery("SELECT * FROM t")
        rs.next() shouldBe true
        block(rs)
    }
}

private const val TWO_COLUMN_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"id":1,"name":"Zoë"},
  {"id":2,"name":"Chloé"}
],"meta":{}}]}
"""

class D1ResultSetTest : FunSpec({

    context("cursor") {
        test("starts before the first row") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_COLUMN_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")

                shouldThrow<SQLException> { rs.getInt("id") }
            }
        }

        test("keeps returning false past the end") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_COLUMN_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")

                rs.next() shouldBe true
                rs.next() shouldBe true
                rs.next() shouldBe false
                rs.next() shouldBe false
            }
        }

        test("reading a column after the end throws") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_COLUMN_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")
                while (rs.next()) Unit

                shouldThrow<SQLException> { rs.getInt("id") }
            }
        }

        test("a closed result set cannot be used") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_COLUMN_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")
                rs.next()
                rs.close()

                rs.isClosed shouldBe true
                shouldThrow<SQLException> { rs.getInt("id") }
                shouldThrow<SQLException> { rs.next() }
            }
        }
    }

    context("column selection") {
        test("access by 1-based column index") {
            singleRow("id" to "1", "name" to "\"Zoë\"") { rs ->
                rs.getInt(1) shouldBe 1
                rs.getString(2) shouldBe "Zoë"
            }
        }

        test("an out-of-range column index throws") {
            singleRow("id" to "1", "name" to "\"Zoë\"") { rs ->
                shouldThrow<SQLException> { rs.getInt(0) }
                shouldThrow<SQLException> { rs.getInt(3) }
            }
        }

        test("column name matching is case-insensitive") {
            singleRow("name" to "\"Zoë\"") { rs ->
                rs.getString("NAME") shouldBe "Zoë"
                rs.getString("Name") shouldBe "Zoë"
            }
        }

        test("an unknown column name throws with the name") {
            singleRow("name" to "\"Zoë\"") { rs ->
                val ex = shouldThrow<SQLException> { rs.getString("missing") }
                ex.message!! shouldContain "missing"
            }
        }

        test("column names can be looked up by index") {
            singleRow("id" to "1", "name" to "\"Zoë\"") { rs ->
                rs.findColumn("name") shouldBe 2
            }
        }

        test("column order is the order D1 returned") {
            singleRow("z" to "1", "a" to "2", "m" to "3") { rs ->
                rs.metaData.getColumnName(1) shouldBe "z"
                rs.metaData.getColumnName(2) shouldBe "a"
                rs.metaData.getColumnName(3) shouldBe "m"
            }
        }
    }

    context("value type conversion") {
        test("integers can be read as any numeric type") {
            singleRow("v" to "42") { rs ->
                rs.getInt("v") shouldBe 42
                rs.getLong("v") shouldBe 42L
                rs.getDouble("v") shouldBe 42.0
                rs.getString("v") shouldBe "42"
                rs.getObject("v") shouldBe 42L
            }
        }

        test("reading a real as an integer truncates the fraction") {
            singleRow("v" to "3.9") { rs ->
                rs.getInt("v") shouldBe 3
                rs.getLong("v") shouldBe 3L
                rs.getDouble("v") shouldBe 3.9
                rs.getObject("v") shouldBe 3.9
            }
        }

        test("numeric strings can be converted") {
            singleRow("v" to "\"123\"") { rs ->
                rs.getInt("v") shouldBe 123
                rs.getDouble("v") shouldBe 123.0
                rs.getObject("v") shouldBe "123"
            }
        }

        test("reading a non-numeric string as a number throws") {
            singleRow("v" to "\"abc\"") { rs ->
                shouldThrow<SQLException> { rs.getInt("v") }
                shouldThrow<SQLException> { rs.getLong("v") }
                shouldThrow<SQLException> { rs.getDouble("v") }
            }
        }

        test("a value too large for int throws") {
            singleRow("v" to "9223372036854775807") { rs ->
                rs.getLong("v") shouldBe Long.MAX_VALUE
                shouldThrow<SQLException> { rs.getInt("v") }
            }
        }

        test("booleans can be read from numbers and strings") {
            singleRow("t" to "1", "f" to "0", "s" to "\"TRUE\"", "e" to "\"\"") { rs ->
                rs.getBoolean("t") shouldBe true
                rs.getBoolean("f") shouldBe false
                rs.getBoolean("s") shouldBe true
                rs.getBoolean("e") shouldBe false
            }
        }

        test("a string that is not a boolean throws") {
            singleRow("v" to "\"maybe\"") { rs ->
                shouldThrow<SQLException> { rs.getBoolean("v") }
            }
        }

        test("JSON booleans") {
            singleRow("v" to "true") { rs ->
                rs.getBoolean("v") shouldBe true
                rs.getString("v") shouldBe "true"
                rs.getObject("v") shouldBe true
            }
        }

        test("array or object columns give 0A000") {
            singleRow("v" to "[1,2,3]") { rs ->
                shouldThrow<SQLFeatureNotSupportedException> { rs.getObject("v") }.sqlState shouldBe "0A000"
                shouldThrow<SQLFeatureNotSupportedException> { rs.getString("v") }
            }
        }
    }

    context("NULL handling") {
        test("NULL returns zero values and null, and wasNull is true") {
            singleRow("v" to "null") { rs ->
                rs.getString("v") shouldBe null
                rs.wasNull() shouldBe true
                rs.getInt("v") shouldBe 0
                rs.wasNull() shouldBe true
                rs.getDouble("v") shouldBe 0.0
                rs.getBoolean("v") shouldBe false
                rs.getObject("v") shouldBe null
                rs.wasNull() shouldBe true
            }
        }

        test("wasNull is updated on every column read") {
            singleRow("n" to "null", "v" to "1") { rs ->
                rs.getString("n")
                rs.wasNull() shouldBe true

                rs.getInt("v")
                rs.wasNull() shouldBe false
            }
        }
    }

    context("result set metadata") {
        test("returns column count, names, and labels") {
            singleRow("id" to "1", "name" to "\"Zoë\"") { rs ->
                val meta = rs.metaData

                meta.columnCount shouldBe 2
                meta.getColumnName(1) shouldBe "id"
                meta.getColumnLabel(2) shouldBe "name"
            }
        }

        test("metadata with an out-of-range column index throws") {
            singleRow("id" to "1") { rs ->
                shouldThrow<SQLException> { rs.metaData.getColumnName(2) }
                shouldThrow<SQLException> { rs.metaData.getColumnName(0) }
            }
        }

        test("with zero rows columns are unknown, so the count is 0") {
            withServer { server, connection ->
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[],"meta":{}}]}""",
                    ),
                )
                val rs = connection.createStatement().executeQuery("SELECT id FROM t WHERE 0")

                rs.metaData.columnCount shouldBe 0
            }
        }
    }
})
