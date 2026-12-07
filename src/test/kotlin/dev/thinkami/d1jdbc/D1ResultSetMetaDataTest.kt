package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import mockwebserver3.MockResponse
import java.sql.ResultSetMetaData
import java.sql.SQLException
import java.sql.Types

/** Response with 5 columns: integer, real, string, boolean, and all-NULL. */
private const val TYPED_ROWS_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"n":42,"r":1.5,"s":"Zoë","b":true,"nothing":null},
  {"n":7,"r":2.5,"s":"Chloé with a rather long name","b":false,"nothing":null}
],"meta":{"rows_read":2}}]}
"""

class D1ResultSetMetaDataTest : FunSpec({

    test("column types are inferred from the JSON type of values") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            md.columnCount shouldBe 5
            md.getColumnType(1) shouldBe Types.BIGINT
            md.getColumnType(2) shouldBe Types.DOUBLE
            md.getColumnType(3) shouldBe Types.VARCHAR
            md.getColumnType(4) shouldBe Types.BOOLEAN
            // Columns whose values give no clue are treated as strings.
            md.getColumnType(5) shouldBe Types.VARCHAR
        }
    }

    test("type names and class names match the type") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            md.getColumnTypeName(1) shouldBe "INTEGER"
            md.getColumnTypeName(2) shouldBe "REAL"
            md.getColumnTypeName(3) shouldBe "TEXT"
            md.getColumnTypeName(4) shouldBe "BOOLEAN"

            md.getColumnClassName(1) shouldBe "java.lang.Long"
            md.getColumnClassName(2) shouldBe "java.lang.Double"
            md.getColumnClassName(3) shouldBe "java.lang.String"
            md.getColumnClassName(4) shouldBe "java.lang.Boolean"
        }
    }

    test("only numeric columns are signed and only string columns are case-sensitive") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            md.isSigned(1) shouldBe true
            md.isSigned(2) shouldBe true
            md.isSigned(3) shouldBe false
            md.isCaseSensitive(3) shouldBe true
            md.isCaseSensitive(1) shouldBe false
        }
    }

    test("things a result set cannot know return the unknown values") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            md.isNullable(1) shouldBe ResultSetMetaData.columnNullableUnknown
            md.getPrecision(1) shouldBe 0
            md.getScale(1) shouldBe 0
            md.getTableName(1) shouldBe ""
            md.getSchemaName(1) shouldBe ""
            md.getCatalogName(1) shouldBe ""
            md.isAutoIncrement(1) shouldBe false
            md.isCurrency(1) shouldBe false
        }
    }

    test("display size comes from actual values and column names") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            md.getColumnDisplaySize(3) shouldBe "Chloé with a rather long name".length
            // A column without values still gets the width of its name.
            md.getColumnDisplaySize(5) shouldBeGreaterThanOrEqual "nothing".length
        }
    }

    test("no report the grid asks for throws") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            for (column in 1..md.columnCount) {
                md.getColumnName(column)
                md.getColumnLabel(column)
                md.getColumnType(column)
                md.getColumnTypeName(column)
                md.getColumnClassName(column)
                md.getColumnDisplaySize(column)
                md.isNullable(column)
                md.isSigned(column)
                md.isSearchable(column)
                md.isReadOnly(column)
                md.isWritable(column)
                md.isDefinitelyWritable(column)
            }
        }
    }

    test("an out-of-range column index throws for every report") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            shouldThrow<SQLException> { md.getColumnType(0) }
            shouldThrow<SQLException> { md.getColumnTypeName(6) }
            shouldThrow<SQLException> { md.isNullable(6) }
            shouldThrow<SQLException> { md.getColumnDisplaySize(6) }
        }
    }

    test("metadata listing result sets can also report") {
        withServer { _, connection ->
            val md = connection.metaData.tableTypes.metaData

            md.getColumnType(1) shouldBe Types.VARCHAR
            md.getColumnClassName(1) shouldBe "java.lang.String"
        }
    }
})
