package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import mockwebserver3.MockResponse
import java.sql.ResultSetMetaData
import java.sql.SQLException
import java.sql.Types

/** 整数・実数・文字列・真偽値・全行 NULL の 5 列を返す応答。 */
private const val TYPED_ROWS_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"n":42,"r":1.5,"s":"太郎","b":true,"nothing":null},
  {"n":7,"r":2.5,"s":"次郎という長めの名前","b":false,"nothing":null}
],"meta":{"rows_read":2}}]}
"""

class D1ResultSetMetaDataTest : FunSpec({

    test("値の JSON 型から列の型を推定する") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            md.columnCount shouldBe 5
            md.getColumnType(1) shouldBe Types.BIGINT
            md.getColumnType(2) shouldBe Types.DOUBLE
            md.getColumnType(3) shouldBe Types.VARCHAR
            md.getColumnType(4) shouldBe Types.BOOLEAN
            // 値から判断できない列は文字列として扱う。
            md.getColumnType(5) shouldBe Types.VARCHAR
        }
    }

    test("型名とクラス名も型に合わせて返す") {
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

    test("数値列だけが符号付き、文字列列だけが大文字小文字を区別する") {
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

    test("結果集合からは分からない申告は不明を表す値を返す") {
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

    test("表示幅は実際の値と列名から決まる") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            md.getColumnDisplaySize(3) shouldBe "次郎という長めの名前".length
            // 値が無い列でも列名ぶんの幅は確保する。
            md.getColumnDisplaySize(5) shouldBeGreaterThanOrEqual "nothing".length
        }
    }

    test("グリッドが呼ぶ申告はどれも例外にならない") {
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

    test("範囲外の列番号はどの申告でも例外") {
        withServer { server, connection ->
            server.enqueue(MockResponse(code = 200, body = TYPED_ROWS_BODY))

            val md = connection.createStatement().executeQuery("SELECT * FROM t").metaData

            shouldThrow<SQLException> { md.getColumnType(0) }
            shouldThrow<SQLException> { md.getColumnTypeName(6) }
            shouldThrow<SQLException> { md.isNullable(6) }
            shouldThrow<SQLException> { md.getColumnDisplaySize(6) }
        }
    }

    test("メタデータの列挙が返す結果集合でも申告できる") {
        withServer { _, connection ->
            val md = connection.metaData.tableTypes.metaData

            md.getColumnType(1) shouldBe Types.VARCHAR
            md.getColumnClassName(1) shouldBe "java.lang.String"
        }
    }
})
