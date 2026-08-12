package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import mockwebserver3.MockResponse
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Statement

private const val THREE_ROWS_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"id":1},{"id":2},{"id":3}
],"meta":{"rows_read":3}}]}
"""

/**
 * JetBrains IDE が結果グリッドやイントロスペクションの前後で呼ぶ、設定・状態問い合わせの確認。
 *
 * これらが `SQLFeatureNotSupportedException` になると IDE の操作がそこで止まるため、
 * 「D1 で答えられるものは答える／答えられないものは黙って偽らない」という線引きを固定する。
 */
class D1JdbcSurfaceTest : FunSpec({

    context("接続の設定と状態") {
        test("カタログは null、スキーマは main を返し、設定要求は無視する") {
            withServer { _, connection ->
                connection.catalog shouldBe null
                connection.schema shouldBe "main"
                connection.catalog = "何か"
                connection.schema = "何か"
                connection.catalog shouldBe null
                connection.schema shouldBe "main"
            }
        }

        test("標準の隔離水準の設定は受理し、問い合わせは実態の TRANSACTION_NONE を返す") {
            withServer { _, connection ->
                connection.transactionIsolation shouldBe Connection.TRANSACTION_NONE

                // DataGrip はグリッド Submit のトランザクション開始時に隔離水準も設定する。
                connection.transactionIsolation = Connection.TRANSACTION_READ_COMMITTED
                connection.transactionIsolation = Connection.TRANSACTION_SERIALIZABLE
                connection.transactionIsolation = Connection.TRANSACTION_NONE

                connection.transactionIsolation shouldBe Connection.TRANSACTION_NONE
                shouldThrow<SQLException> { connection.transactionIsolation = 999 }
            }
        }

        test("カーソル保持はコミット時クローズのみ") {
            withServer { _, connection ->
                connection.holdability shouldBe ResultSet.CLOSE_CURSORS_AT_COMMIT
                connection.holdability = ResultSet.CLOSE_CURSORS_AT_COMMIT

                shouldThrow<SQLException> {
                    connection.holdability = ResultSet.HOLD_CURSORS_OVER_COMMIT
                }
            }
        }

        test("クライアント情報と型マップは空、nativeSQL は SQL をそのまま返す") {
            withServer { _, connection ->
                connection.clientInfo.isEmpty shouldBe true
                connection.getClientInfo("何か") shouldBe null
                connection.typeMap.isEmpty() shouldBe true
                connection.nativeSQL("SELECT {fn now()}") shouldBe "SELECT {fn now()}"
                connection.networkTimeout shouldBe 0
            }
        }

        test("自分自身へのアンラップだけを受け付ける") {
            withServer { _, connection ->
                connection.isWrapperFor(Connection::class.java) shouldBe true
                connection.unwrap(Connection::class.java) shouldBe connection

                connection.isWrapperFor(String::class.java) shouldBe false
                shouldThrow<SQLException> { connection.unwrap(String::class.java) }
            }
        }
    }

    context("結果集合の種別指定") {
        test("前方向・読み取り専用なら文を生成できる") {
            withServer { _, connection ->
                connection.createStatement(
                    ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY,
                ) shouldNotBe null
                connection.createStatement(
                    ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY,
                    ResultSet.CLOSE_CURSORS_AT_COMMIT,
                ) shouldNotBe null
                connection.prepareStatement(
                    "SELECT 1",
                    ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY,
                ) shouldNotBe null
            }
        }

        test("スクロール可能・更新可能は黙って格下げせず断る") {
            withServer { _, connection ->
                shouldThrow<SQLException> {
                    connection.createStatement(ResultSet.TYPE_SCROLL_INSENSITIVE, ResultSet.CONCUR_READ_ONLY)
                }
                shouldThrow<SQLException> {
                    connection.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_UPDATABLE)
                }
                shouldThrow<SQLException> {
                    connection.prepareStatement("SELECT 1", ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_UPDATABLE)
                }
            }
        }

        test("列を指定した生成キーの要求も準備済み文になる") {
            withServer { server, connection ->
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[],
                            "meta":{"changes":1,"last_row_id":9}}]}""",
                    ),
                )

                val statement = connection.prepareStatement("INSERT INTO t (a) VALUES (1)", arrayOf("id"))
                statement.executeUpdate()

                val keys = statement.generatedKeys
                keys.next() shouldBe true
                keys.getLong(1) shouldBe 9L
            }
        }
    }

    context("文の設定") {
        test("最大行数は実際に効き、超えた行は返さない") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val statement = connection.createStatement()
                statement.maxRows = 2

                val rs = statement.executeQuery("SELECT id FROM t")

                rs.next() shouldBe true
                rs.next() shouldBe true
                rs.next() shouldBe false
            }
        }

        test("最大行数 0 は制限なし") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val statement = connection.createStatement()
                statement.maxRows = 0

                val rs = statement.executeQuery("SELECT id FROM t")

                var count = 0
                while (rs.next()) count++
                count shouldBe 3
            }
        }

        test("クエリタイムアウトと取得件数は覚えて申告する") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.queryTimeout = 30
                statement.queryTimeout shouldBe 30
                statement.fetchSize = 100
                statement.fetchSize shouldBe 100
            }
        }

        test("負の設定値は拒否する") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                shouldThrow<SQLException> { statement.maxRows = -1 }
                shouldThrow<SQLException> { statement.queryTimeout = -1 }
                shouldThrow<SQLException> { statement.fetchSize = -1 }
            }
        }

        test("結果集合の種別と取得方向を申告する") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.resultSetType shouldBe ResultSet.TYPE_FORWARD_ONLY
                statement.resultSetConcurrency shouldBe ResultSet.CONCUR_READ_ONLY
                statement.resultSetHoldability shouldBe ResultSet.CLOSE_CURSORS_AT_COMMIT
                statement.fetchDirection shouldBe ResultSet.FETCH_FORWARD
                statement.maxFieldSize shouldBe 0

                statement.fetchDirection = ResultSet.FETCH_FORWARD
                shouldThrow<SQLException> { statement.fetchDirection = ResultSet.FETCH_REVERSE }
                shouldThrow<SQLException> { statement.maxFieldSize = 1024 }
            }
        }

        test("ヒント系の設定は受け取っても挙動を偽らない") {
            withServer { _, connection ->
                val statement = connection.createStatement()

                statement.setEscapeProcessing(true)
                statement.isPoolable shouldBe false
                statement.isPoolable = true
                statement.isCloseOnCompletion shouldBe false
                statement.closeOnCompletion()
                statement.isCloseOnCompletion shouldBe true
            }
        }

        test("次の結果への移動は現在の結果の扱いを問わず false") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val statement = connection.createStatement()
                statement.execute("SELECT id FROM t")

                statement.getMoreResults(Statement.CLOSE_CURRENT_RESULT) shouldBe false
            }
        }
    }

    context("結果集合の状態") {
        test("カーソル位置を問い合わせられる") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id FROM t")

                rs.isBeforeFirst shouldBe true
                rs.row shouldBe 0

                rs.next()
                rs.isFirst shouldBe true
                rs.row shouldBe 1

                rs.next()
                rs.next()
                rs.isLast shouldBe true
                rs.row shouldBe 3

                rs.next() shouldBe false
                rs.isAfterLast shouldBe true
                rs.row shouldBe 0
            }
        }

        test("空の結果集合では手前も末尾も後も無い") {
            withServer { server, connection ->
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[],"meta":{}}]}""",
                    ),
                )
                val rs = connection.createStatement().executeQuery("SELECT id FROM t WHERE 0")

                rs.isBeforeFirst shouldBe false
                rs.next() shouldBe false
                rs.isAfterLast shouldBe false
                rs.row shouldBe 0
            }
        }

        test("種別と取得方向を申告する") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id FROM t")

                rs.type shouldBe ResultSet.TYPE_FORWARD_ONLY
                rs.concurrency shouldBe ResultSet.CONCUR_READ_ONLY
                rs.holdability shouldBe ResultSet.CLOSE_CURSORS_AT_COMMIT
                rs.fetchDirection shouldBe ResultSet.FETCH_FORWARD
                rs.fetchSize = 50
                rs.fetchSize shouldBe 50
                shouldThrow<SQLException> { rs.fetchDirection = ResultSet.FETCH_REVERSE }
            }
        }

        test("閉じた結果集合への状態問い合わせは例外") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = THREE_ROWS_BODY))
                val rs = connection.createStatement().executeQuery("SELECT id FROM t")
                rs.close()

                shouldThrow<SQLException> { rs.row }
                shouldThrow<SQLException> { rs.type }
            }
        }
    }
})
