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
{"success":true,"errors":[],"result":[{"results":[{"id":5,"name":"太郎"}],"meta":{"rows_read":1}}]}
"""

private const val ONE_CHANGE_BODY = """
{"success":true,"errors":[],"result":[{"results":[],"meta":{"changes":1,"last_row_id":42}}]}
"""

private const val CONSTRAINT_ERROR_BODY = """
{"success":false,"errors":[{"code":7500,"message":"UNIQUE constraint failed: t.name"}],"result":[]}
"""

/** 直近のリクエストボディから sql と params を取り出す。 */
private fun MockWebServer.takeBody(): Pair<String, List<JsonValue>> {
    val body = takeRequest().body!!.utf8()
    val root = Json.parse(body) as JsonObject
    val sql = (root.members["sql"] as JsonString).value
    val params = (root.members["params"] as JsonArray).elements
    return sql to params
}

class D1PreparedStatementTest : FunSpec({

    context("パラメータのバインド") {
        test("バインド値は params として送られ、SQL には埋め込まれない") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))

                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ? AND name = ?")
                statement.setInt(1, 5)
                statement.setString(2, "太郎")
                statement.executeQuery()

                val (sql, params) = server.takeBody()
                sql shouldBe "SELECT * FROM t WHERE id = ? AND name = ?"
                sql shouldNotContain "太郎"
                params shouldBe listOf(JsonLong(5), JsonString("太郎"))
            }
        }

        test("各種の型がそれぞれの JSON 値として送られる") {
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

        test("setString(null) は NULL として送られる") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, null)
                statement.executeUpdate()

                server.takeBody().second shouldBe listOf(JsonNull)
            }
        }

        test("setObject は対応する型を受け付け、未対応の型は例外") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t VALUES (?, ?, ?)")
                statement.setObject(1, "文字列")
                statement.setObject(2, 7)
                statement.setObject(3, null)
                statement.executeUpdate()

                server.takeBody().second shouldBe listOf(JsonString("文字列"), JsonLong(7), JsonNull)

                val other = connection.prepareStatement("INSERT INTO t VALUES (?)")
                shouldThrow<SQLException> { other.setObject(1, java.math.BigInteger.ONE) }
            }
        }

        test("範囲外のパラメータ番号は例外") {
            withServer { _, connection ->
                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ?")

                shouldThrow<SQLException> { statement.setInt(2, 1) }
                shouldThrow<SQLException> { statement.setInt(0, 1) }
            }
        }

        test("文字列リテラルとコメント中の ? はプレースホルダとして数えない") {
            withServer { _, connection ->
                val statement = connection.prepareStatement(
                    "SELECT '?' AS q, /* ? */ x FROM t WHERE id = ? -- ?\n",
                )

                statement.setInt(1, 1)
                shouldThrow<SQLException> { statement.setInt(2, 1) }
            }
        }
    }

    context("未設定パラメータ") {
        test("未設定のまま実行するとリクエストを送らずに例外") {
            withServer { server, connection ->
                val statement = connection.prepareStatement("SELECT * FROM t WHERE a = ? AND b = ?")
                statement.setInt(1, 1)

                val ex = shouldThrow<SQLException> { statement.executeQuery() }

                ex.message!! shouldContain "2"
                server.requestCount shouldBe 0
            }
        }
    }

    context("パラメータの保持とクリア") {
        test("再実行では前回のバインド値が使われる") {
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

        test("同じ番号への再バインドは前の値を置き換える") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))

                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ?")
                statement.setInt(1, 5)
                statement.setInt(1, 6)
                statement.executeQuery()

                server.takeBody().second shouldBe listOf(JsonLong(6))
            }
        }

        test("clearParameters の後は未設定に戻る") {
            withServer { server, connection ->
                val statement = connection.prepareStatement("SELECT * FROM t WHERE id = ?")
                statement.setInt(1, 5)
                statement.clearParameters()

                shouldThrow<SQLException> { statement.executeQuery() }
                server.requestCount shouldBe 0
            }
        }
    }

    context("実行 API") {
        test("executeQuery は結果集合を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))

                val statement = connection.prepareStatement("SELECT id, name FROM t WHERE id = ?")
                statement.setInt(1, 5)
                val rs = statement.executeQuery()

                rs.next() shouldBe true
                rs.getInt("id") shouldBe 5
                rs.getString("name") shouldBe "太郎"
            }
        }

        test("executeUpdate は変更行数を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, "太郎")

                statement.executeUpdate() shouldBe 1
            }
        }

        test("execute は結果集合の有無を返す") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_ROW_BODY))
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val query = connection.prepareStatement("SELECT id FROM t WHERE id = ?")
                query.setInt(1, 5)
                query.execute() shouldBe true

                val update = connection.prepareStatement("UPDATE t SET name = ? WHERE id = 1")
                update.setString(1, "次郎")
                update.execute() shouldBe false
                update.updateCount shouldBe 1
            }
        }

        test("SQL を引数に取る実行 API は拒否される") {
            withServer { _, connection ->
                val statement = connection.prepareStatement("SELECT 1")

                shouldThrow<SQLException> { statement.executeQuery("SELECT 2") }
                shouldThrow<SQLException> { statement.executeUpdate("UPDATE t SET a = 1") }
                shouldThrow<SQLException> { statement.execute("SELECT 2") }
                shouldThrow<SQLException> { statement.addBatch("SELECT 2") }
            }
        }
    }

    context("バッチ実行") {
        test("項目ごとに 1 リクエストを記録順で送り、更新件数を並べて返す") {
            withServer { server, connection ->
                repeat(3) { server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY)) }

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                for (name in listOf("一郎", "二郎", "三郎")) {
                    statement.setString(1, name)
                    statement.addBatch()
                }

                statement.executeBatch() shouldBe intArrayOf(1, 1, 1)

                server.requestCount shouldBe 3
                server.takeBody().second shouldBe listOf(JsonString("一郎"))
                server.takeBody().second shouldBe listOf(JsonString("二郎"))
                server.takeBody().second shouldBe listOf(JsonString("三郎"))
            }
        }

        test("途中の失敗は成功済みの更新件数を載せた BatchUpdateException になる") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))
                server.enqueue(MockResponse(code = 400, body = CONSTRAINT_ERROR_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                for (name in listOf("一郎", "二郎", "三郎")) {
                    statement.setString(1, name)
                    statement.addBatch()
                }

                val ex = shouldThrow<java.sql.BatchUpdateException> { statement.executeBatch() }

                // 1 件目は成功として残り、3 件目は送られない。
                ex.updateCounts shouldBe intArrayOf(1)
                server.requestCount shouldBe 2
            }
        }

        test("空のバッチは空配列を返し、リクエストを送らない") {
            withServer { server, connection ->
                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")

                statement.executeBatch() shouldBe IntArray(0)
                server.requestCount shouldBe 0
            }
        }

        test("実行後とクリア後は記録済み項目が空になる") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY))

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, "一郎")
                statement.addBatch()
                statement.executeBatch()

                statement.executeBatch() shouldBe IntArray(0)

                statement.addBatch()
                statement.clearBatch()
                statement.executeBatch() shouldBe IntArray(0)
                server.requestCount shouldBe 1
            }
        }

        test("addBatch はその時点のバインド値を写し取る") {
            withServer { server, connection ->
                repeat(2) { server.enqueue(MockResponse(code = 200, body = ONE_CHANGE_BODY)) }

                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")
                statement.setString(1, "一郎")
                statement.addBatch()
                statement.setString(1, "二郎")
                statement.addBatch()
                statement.executeBatch()

                server.takeBody().second shouldBe listOf(JsonString("一郎"))
                server.takeBody().second shouldBe listOf(JsonString("二郎"))
            }
        }

        test("未設定のまま addBatch すると例外") {
            withServer { _, connection ->
                val statement = connection.prepareStatement("INSERT INTO t (name) VALUES (?)")

                shouldThrow<SQLException> { statement.addBatch() }
            }
        }
    }

    context("パラメータメタデータ") {
        test("個数は分かり、型は不明として答え、例外にしない") {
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

    context("接続からの生成") {
        test("生成キー指定の有無どちらでも準備済み文が返る") {
            withServer { _, connection ->
                connection.prepareStatement("SELECT 1") shouldNotBe null
                connection.prepareStatement("SELECT 1", Statement.RETURN_GENERATED_KEYS) shouldNotBe null
                connection.prepareStatement("SELECT 1", Statement.NO_GENERATED_KEYS) shouldNotBe null
            }
        }

        test("閉じた接続からは生成できない") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.prepareStatement("SELECT 1") }
            }
        }

        test("接続を閉じると準備済み文も閉じる") {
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
