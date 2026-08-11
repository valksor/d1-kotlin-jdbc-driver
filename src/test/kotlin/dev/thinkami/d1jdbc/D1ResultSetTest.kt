package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import mockwebserver3.MockResponse
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException

/** 1 行だけの結果を返す応答を組み立てる。 */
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
  {"id":1,"name":"太郎"},
  {"id":2,"name":"次郎"}
],"meta":{}}]}
"""

class D1ResultSetTest : FunSpec({

    context("カーソル") {
        test("生成直後は最初の行の手前にある") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_COLUMN_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")

                shouldThrow<SQLException> { rs.getInt("id") }
            }
        }

        test("末尾を越えたら false を返し続ける") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_COLUMN_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")

                rs.next() shouldBe true
                rs.next() shouldBe true
                rs.next() shouldBe false
                rs.next() shouldBe false
            }
        }

        test("末尾の後で列を取ろうとすると例外") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_COLUMN_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")
                while (rs.next()) Unit

                shouldThrow<SQLException> { rs.getInt("id") }
            }
        }

        test("閉じた結果集合は操作できない") {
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

    context("列の指定") {
        test("1 始まりの列番号でアクセスする") {
            singleRow("id" to "1", "name" to "\"太郎\"") { rs ->
                rs.getInt(1) shouldBe 1
                rs.getString(2) shouldBe "太郎"
            }
        }

        test("範囲外の列番号は例外") {
            singleRow("id" to "1", "name" to "\"太郎\"") { rs ->
                shouldThrow<SQLException> { rs.getInt(0) }
                shouldThrow<SQLException> { rs.getInt(3) }
            }
        }

        test("列名の照合は大文字小文字を区別しない") {
            singleRow("name" to "\"太郎\"") { rs ->
                rs.getString("NAME") shouldBe "太郎"
                rs.getString("Name") shouldBe "太郎"
            }
        }

        test("存在しない列名は名前入りの例外") {
            singleRow("name" to "\"太郎\"") { rs ->
                val ex = shouldThrow<SQLException> { rs.getString("missing") }
                ex.message!! shouldContain "missing"
            }
        }

        test("列番号から列名を引ける") {
            singleRow("id" to "1", "name" to "\"太郎\"") { rs ->
                rs.findColumn("name") shouldBe 2
            }
        }

        test("列の順序は D1 が返した順を保つ") {
            singleRow("z" to "1", "a" to "2", "m" to "3") { rs ->
                rs.metaData.getColumnName(1) shouldBe "z"
                rs.metaData.getColumnName(2) shouldBe "a"
                rs.metaData.getColumnName(3) shouldBe "m"
            }
        }
    }

    context("値の型変換") {
        test("整数はどの数値型でも取れる") {
            singleRow("v" to "42") { rs ->
                rs.getInt("v") shouldBe 42
                rs.getLong("v") shouldBe 42L
                rs.getDouble("v") shouldBe 42.0
                rs.getString("v") shouldBe "42"
                rs.getObject("v") shouldBe 42L
            }
        }

        test("実数の整数取得は小数部を切り捨てる") {
            singleRow("v" to "3.9") { rs ->
                rs.getInt("v") shouldBe 3
                rs.getLong("v") shouldBe 3L
                rs.getDouble("v") shouldBe 3.9
                rs.getObject("v") shouldBe 3.9
            }
        }

        test("数値として解釈できる文字列は変換できる") {
            singleRow("v" to "\"123\"") { rs ->
                rs.getInt("v") shouldBe 123
                rs.getDouble("v") shouldBe 123.0
                rs.getObject("v") shouldBe "123"
            }
        }

        test("数値でない文字列の数値取得は例外") {
            singleRow("v" to "\"abc\"") { rs ->
                shouldThrow<SQLException> { rs.getInt("v") }
                shouldThrow<SQLException> { rs.getLong("v") }
                shouldThrow<SQLException> { rs.getDouble("v") }
            }
        }

        test("int で表現できない大きさは例外") {
            singleRow("v" to "9223372036854775807") { rs ->
                rs.getLong("v") shouldBe Long.MAX_VALUE
                shouldThrow<SQLException> { rs.getInt("v") }
            }
        }

        test("真偽値は数値・文字列からも取れる") {
            singleRow("t" to "1", "f" to "0", "s" to "\"TRUE\"", "e" to "\"\"") { rs ->
                rs.getBoolean("t") shouldBe true
                rs.getBoolean("f") shouldBe false
                rs.getBoolean("s") shouldBe true
                rs.getBoolean("e") shouldBe false
            }
        }

        test("真偽値として解釈できない文字列は例外") {
            singleRow("v" to "\"maybe\"") { rs ->
                shouldThrow<SQLException> { rs.getBoolean("v") }
            }
        }

        test("JSON の真偽値") {
            singleRow("v" to "true") { rs ->
                rs.getBoolean("v") shouldBe true
                rs.getString("v") shouldBe "true"
                rs.getObject("v") shouldBe true
            }
        }

        test("配列やオブジェクトの列は 0A000") {
            singleRow("v" to "[1,2,3]") { rs ->
                shouldThrow<SQLFeatureNotSupportedException> { rs.getObject("v") }.sqlState shouldBe "0A000"
                shouldThrow<SQLFeatureNotSupportedException> { rs.getString("v") }
            }
        }
    }

    context("NULL の扱い") {
        test("NULL はゼロ値と null で返り、wasNull が true") {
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

        test("wasNull は列取得のたびに更新される") {
            singleRow("n" to "null", "v" to "1") { rs ->
                rs.getString("n")
                rs.wasNull() shouldBe true

                rs.getInt("v")
                rs.wasNull() shouldBe false
            }
        }
    }

    context("結果集合メタデータ") {
        test("列数と列名・ラベルを返す") {
            singleRow("id" to "1", "name" to "\"太郎\"") { rs ->
                val meta = rs.metaData

                meta.columnCount shouldBe 2
                meta.getColumnName(1) shouldBe "id"
                meta.getColumnLabel(2) shouldBe "name"
            }
        }

        test("範囲外の列番号は例外") {
            singleRow("id" to "1") { rs ->
                shouldThrow<SQLException> { rs.metaData.getColumnName(2) }
                shouldThrow<SQLException> { rs.metaData.getColumnName(0) }
            }
        }

        test("0 行でも列は分からないので列数 0") {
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
