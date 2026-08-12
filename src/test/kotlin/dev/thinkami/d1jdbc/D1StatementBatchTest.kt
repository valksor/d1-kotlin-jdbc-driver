package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.Json
import dev.thinkami.d1jdbc.internal.JsonObject
import dev.thinkami.d1jdbc.internal.JsonString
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

/** 3 文ぶんの結果が並んで返る、複数文リクエストの成功応答。 */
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

    context("文のバッチ実行") {
        test("積んだ SQL を 1 リクエストにまとめ、文ごとの更新件数を返す") {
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

        test("文末のセミコロンは重複しない") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_STATEMENTS_BODY))
                val statement = connection.createStatement()

                statement.addBatch("INSERT INTO t VALUES (1);")
                statement.addBatch("INSERT INTO t VALUES (2) ;")
                statement.addBatch("INSERT INTO t VALUES (3)")
                statement.executeBatch()

                // 連続したセミコロンは空文として D1 に拒否されるため、現れてはならない。
                server.takeSql() shouldNotContain ";;"
            }
        }

        test("いずれかの文が失敗すると更新件数は空のまま BatchUpdateException") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 400, body = CONSTRAINT_ERROR_BODY))
                val statement = connection.createStatement()

                statement.addBatch("INSERT INTO t VALUES (1)")
                statement.addBatch("INSERT INTO t VALUES (1)")

                val ex = shouldThrow<BatchUpdateException> { statement.executeBatch() }

                // D1 は失敗位置を返さず、先行文もロールバックされるので件数を捏造しない。
                ex.updateCounts shouldBe IntArray(0)
                ex.message!! shouldContain "残っていません"
            }
        }

        test("空のバッチは空配列を返し、リクエストを送らない") {
            withServer { server, connection ->
                connection.createStatement().executeBatch() shouldBe IntArray(0)

                server.requestCount shouldBe 0
            }
        }

        test("実行後とクリア後は記録済み SQL が空になる") {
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

    context("生成キーの取得") {
        test("生成キーを要求した実行では last_row_id が 1 行で返る") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = INSERT_KEY_BODY))
                val statement = connection.createStatement()

                statement.executeUpdate("INSERT INTO t (name) VALUES ('太郎')", Statement.RETURN_GENERATED_KEYS)

                val keys = statement.generatedKeys
                keys shouldNotBe null
                keys.next() shouldBe true
                keys.getLong(1) shouldBe 42L
                keys.next() shouldBe false
            }
        }

        test("要求しなかった実行では空の結果集合を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = INSERT_KEY_BODY))
                val statement = connection.createStatement()

                statement.executeUpdate("INSERT INTO t (name) VALUES ('太郎')")

                val keys = statement.generatedKeys
                keys shouldNotBe null
                keys.next() shouldBe false
                keys.metaData.columnCount shouldBe 1
            }
        }

        test("last_row_id が返らない実行では空の結果集合を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = NO_KEY_BODY))
                val statement = connection.createStatement()

                statement.executeUpdate("UPDATE t SET a = 1", Statement.RETURN_GENERATED_KEYS)

                statement.generatedKeys.next() shouldBe false
            }
        }

        test("実行前でも空の結果集合を返し、null にはならない") {
            withServer { _, connection ->
                val keys = connection.createStatement().generatedKeys

                keys shouldNotBe null
                keys.next() shouldBe false
            }
        }

        test("準備済み文でも生成キーを取り出せる") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = INSERT_KEY_BODY))

                val statement = connection.prepareStatement(
                    "INSERT INTO t (name) VALUES (?)",
                    Statement.RETURN_GENERATED_KEYS,
                )
                statement.setString(1, "太郎")
                statement.executeUpdate()

                val keys = statement.generatedKeys
                keys.next() shouldBe true
                keys.getLong(1) shouldBe 42L
            }
        }
    }

    context("D1 非対応 PRAGMA の横取り") {
        test("静的応答の対象はリクエストを送らず 1 行を返す") {
            withServer { server, connection ->
                val rs = connection.createStatement().executeQuery("PRAGMA journal_mode")

                rs.next() shouldBe true
                rs.getString("journal_mode") shouldBe "wal"
                rs.next() shouldBe false
                server.requestCount shouldBe 0
            }
        }

        test("値の設定を伴う呼び出しも横取りして成功させる") {
            withServer { server, connection ->
                connection.createStatement().execute("PRAGMA synchronous = FULL") shouldBe true

                server.requestCount shouldBe 0
            }
        }

        test("D1 が受け付ける PRAGMA は静的応答表に入れず素通しする") {
            withServer { server, connection ->
                // foreign_keys / page_size / recursive_triggers は D1 が自分で答える
                // （実 D1 で実測・2026-08-12）。横取りすると実際の設定と食い違う。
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

        test("大文字小文字とスキーマ修飾があっても横取りする") {
            withServer { server, connection ->
                val statement = connection.createStatement()

                statement.executeQuery("pragma JOURNAL_MODE").next() shouldBe true
                statement.executeQuery("PRAGMA main.journal_mode").next() shouldBe true
                server.requestCount shouldBe 0
            }
        }

        test("D1 が受け付ける PRAGMA はそのまま送る") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TABLE_INFO_BODY))

                val rs = connection.createStatement().executeQuery("PRAGMA table_info('users')")

                rs.next() shouldBe true
                rs.getString("name") shouldBe "id"
                server.requestCount shouldBe 1
                server.takeSql() shouldBe "PRAGMA table_info('users')"
            }
        }

        test("PRAGMA でない文は横取りしない") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = TABLE_INFO_BODY))

                connection.createStatement().executeQuery("SELECT * FROM pragma_table_info('users')")

                server.requestCount shouldBe 1
            }
        }

        test("SQLite イントロスペクタが使う列挙系 PRAGMA も静的応答する") {
            withServer { server, connection ->
                val statement = connection.createStatement()

                // database_list: 常に main の 1 件。
                val databases = statement.executeQuery("PRAGMA database_list")
                databases.next() shouldBe true
                databases.getInt("seq") shouldBe 0
                databases.getString("name") shouldBe "main"
                databases.next() shouldBe false

                // collation_list: SQLite 組み込みの既定照合順序。
                val collations = statement.executeQuery("PRAGMA collation_list")
                val names = buildList { while (collations.next()) add(collations.getString("name")) }
                names shouldBe listOf("BINARY", "NOCASE", "RTRIM")

                // 空で応じるものも列構成は返す。
                val functions = statement.executeQuery("PRAGMA function_list")
                functions.next() shouldBe false
                functions.metaData.getColumnName(1) shouldBe "name"

                server.requestCount shouldBe 0
            }
        }

        test("閉じた文では横取り対象の PRAGMA も実行できない") {
            withServer { _, connection ->
                val statement = connection.createStatement()
                statement.close()

                shouldThrow<SQLException> { statement.executeQuery("PRAGMA journal_mode") }
            }
        }
    }
})
