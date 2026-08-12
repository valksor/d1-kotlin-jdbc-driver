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
  {"id":1,"name":"太郎"},
  {"id":2,"name":"次郎"}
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

    context("クエリの実行") {
        test("行のある SELECT は結果集合を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))

                val rs = connection.createStatement().executeQuery("SELECT id, name FROM t")

                rs shouldNotBe null
                rs.next() shouldBe true
                rs.getInt("id") shouldBe 1
                rs.next() shouldBe true
                rs.getString("name") shouldBe "次郎"
                rs.next() shouldBe false
            }
        }

        test("行のない SELECT でも空の結果集合を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_ROWS_BODY))

                val rs = connection.createStatement().executeQuery("SELECT id FROM t WHERE 0")

                rs shouldNotBe null
                rs.next() shouldBe false
            }
        }

        test("D1 のエラーは 42000 で伝わる") {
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

    context("更新文の実行") {
        test("meta.changes を変更行数として返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = CHANGES_BODY))

                connection.createStatement().executeUpdate("UPDATE t SET a = 1") shouldBe 3
            }
        }

        test("変更行数が返らない文は 0") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_META_BODY))

                connection.createStatement().executeUpdate("CREATE TABLE t (a INTEGER)") shouldBe 0
            }
        }
    }

    context("汎用実行と結果の取り出し") {
        test("SELECT は true を返し、更新件数は -1") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()

                statement.execute("SELECT id, name FROM t") shouldBe true

                statement.resultSet shouldNotBe null
                statement.updateCount shouldBe -1
            }
        }

        test("行が 0 件の SELECT でも結果集合ありと判定する") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_ROWS_BODY))
                val statement = connection.createStatement()

                statement.execute("SELECT id FROM t WHERE 0") shouldBe true

                statement.updateCount shouldBe -1
            }
        }

        test("UPDATE は false を返し、更新件数を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = CHANGES_BODY))
                val statement = connection.createStatement()

                statement.execute("UPDATE t SET a = 1") shouldBe false

                statement.updateCount shouldBe 3
                statement.resultSet shouldBe null
            }
        }

        test("次の結果は常に無く、現在の結果集合は閉じられる") {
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

    context("ライフサイクル") {
        test("文を閉じると結果集合も閉じる") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TWO_ROWS_BODY))
                val statement = connection.createStatement()
                val rs = statement.executeQuery("SELECT id, name FROM t")

                statement.close()

                rs.isClosed shouldBe true
                shouldThrow<SQLException> { rs.getInt(1) }
            }
        }

        test("再実行すると前の結果集合は閉じられる") {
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

        test("閉じた文では実行できない") {
            withServer { _, connection ->
                val statement = connection.createStatement()
                statement.close()

                shouldThrow<SQLException> { statement.executeQuery("SELECT 1") }
                shouldThrow<SQLException> { statement.executeUpdate("UPDATE t SET a = 1") }
                shouldThrow<SQLException> { statement.execute("SELECT 1") }
            }
        }

        test("close は冪等") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.close()
                statement.close()

                statement.isClosed shouldBe true
            }
        }

        test("文から接続を取り出せる") {
            withServer { _, connection ->
                connection.createStatement().connection shouldBe connection
            }
        }
    }

    context("警告チェーン") {
        test("文と結果集合の警告は常に無く、null を返す") {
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

        test("閉じた文・結果集合の警告チェーンは例外") {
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
