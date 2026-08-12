package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.util.Properties

private const val CONN_DATABASE_ID = "3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607"
private const val CONN_ACCOUNT_ID = "11111111111111111111111111111111"
private const val CONN_API_TOKEN = "token-must-not-leak"

internal const val SELECT_ONE_BODY = """
{"success":true,"errors":[],"result":[{"results":[{"1":1}],"meta":{"rows_read":1}}]}
"""

internal const val AUTH_ERROR_BODY = """
{"success":false,"errors":[{"code":10000,"message":"Authentication error"}],"result":[]}
"""

/** MockWebServer に向けた接続を用意する。 */
internal fun connectTo(server: MockWebServer): Connection {
    val properties = Properties().apply {
        setProperty("user", CONN_ACCOUNT_ID)
        setProperty("password", CONN_API_TOKEN)
        setProperty("baseUrl", server.url("/").toString().removeSuffix("/"))
    }
    return D1Driver().connect("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties)!!
}

internal fun withServer(block: (MockWebServer, Connection) -> Unit) {
    MockWebServer().use { server ->
        server.start()
        connectTo(server).use { connection -> block(server, connection) }
    }
}

class D1ConnectionTest : FunSpec({

    context("接続確立") {
        test("接続の生成でリクエストは 1 件も送られない") {
            MockWebServer().use { server ->
                server.start()

                connectTo(server).use { it.isClosed shouldBe false }

                server.requestCount shouldBe 0
            }
        }

        test("到達できないベース URL でも接続の生成自体は成功する") {
            val properties = Properties().apply {
                setProperty("user", CONN_ACCOUNT_ID)
                setProperty("password", CONN_API_TOKEN)
                setProperty("baseUrl", "http://127.0.0.1:1")
            }

            D1Driver().connect("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties)!!.use {
                it.isClosed shouldBe false
            }
        }
    }

    context("有効性確認") {
        test("成功すると SELECT 1 を送って true") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = SELECT_ONE_BODY))

                connection.isValid(5) shouldBe true

                server.requestCount shouldBe 1
                val body = server.takeRequest().body!!.utf8()
                body shouldContain "SELECT 1"
            }
        }

        test("認証エラーでは例外を投げず false") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 403, body = AUTH_ERROR_BODY))

                connection.isValid(5) shouldBe false
            }
        }

        test("接続できない場合も例外を投げず false") {
            val properties = Properties().apply {
                setProperty("user", CONN_ACCOUNT_ID)
                setProperty("password", CONN_API_TOKEN)
                setProperty("baseUrl", "http://127.0.0.1:1")
            }

            D1Driver().connect("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties)!!.use {
                it.isValid(5) shouldBe false
            }
        }

        test("閉じた接続では false") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                connection.isValid(5) shouldBe false
                server.requestCount shouldBe 0
            }
        }

        test("負のタイムアウトは例外") {
            withServer { _, connection ->
                shouldThrow<SQLException> { connection.isValid(-1) }
            }
        }
    }

    context("ライフサイクル") {
        test("close は冪等") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)

                connection.close()
                connection.close()

                connection.isClosed shouldBe true
            }
        }

        test("閉じた接続からは文を生成できない") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.createStatement() }
            }
        }

        test("接続を閉じると開いていた文も閉じる") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                val first = connection.createStatement()
                val second = connection.createStatement()

                connection.close()

                first.isClosed shouldBe true
                second.isClosed shouldBe true
            }
        }
    }

    context("トランザクション制御") {
        test("常に自動コミット") {
            withServer { _, connection ->
                connection.autoCommit shouldBe true
            }
        }

        test("自動コミットの無効化は 0A000 で、設定は変わらない") {
            withServer { _, connection ->
                val ex = shouldThrow<SQLFeatureNotSupportedException> { connection.autoCommit = false }

                ex.sqlState shouldBe "0A000"
                ex.message!! shouldContain "setAutoCommit"
                connection.autoCommit shouldBe true
            }
        }

        test("自動コミットを true にするのは無操作で成功する") {
            withServer { _, connection ->
                connection.autoCommit = true

                connection.autoCommit shouldBe true
            }
        }

        test("commit と rollback は 0A000") {
            withServer { _, connection ->
                shouldThrow<SQLFeatureNotSupportedException> { connection.commit() }.sqlState shouldBe "0A000"
                shouldThrow<SQLFeatureNotSupportedException> { connection.rollback() }.sqlState shouldBe "0A000"
            }
        }
    }

    context("警告チェーン") {
        test("警告は常に無く、null を返す") {
            withServer { _, connection ->
                connection.warnings shouldBe null
                connection.clearWarnings()
                connection.warnings shouldBe null
            }
        }

        test("閉じた接続の警告チェーンは例外") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.warnings }
                shouldThrow<SQLException> { connection.clearWarnings() }
            }
        }
    }

    context("シークレットの非漏洩") {
        test("接続の文字列化にトークンが含まれない") {
            withServer { _, connection ->
                connection.toString() shouldNotContain CONN_API_TOKEN
                connection.createStatement().toString() shouldNotContain CONN_API_TOKEN
            }
        }
    }

    context("DriverManager から得た接続でも同じ") {
        test("メタデータと準備済み文が使え、未実装機能は 0A000") {
            MockWebServer().use { server ->
                server.start()
                val properties = Properties().apply {
                    setProperty("user", CONN_ACCOUNT_ID)
                    setProperty("password", CONN_API_TOKEN)
                    setProperty("baseUrl", server.url("/").toString().removeSuffix("/"))
                }

                DriverManager.getConnection("jdbc:cloudflare:d1://$CONN_DATABASE_ID", properties).use {
                    it.metaData.driverName shouldBe "Cloudflare D1 JDBC Driver for JetBrains IDEs"
                    it.prepareStatement("SELECT 1") shouldNotBe null
                    shouldThrow<SQLFeatureNotSupportedException> { it.prepareCall("SELECT 1") }
                    shouldThrow<SQLFeatureNotSupportedException> { it.setSavepoint() }
                }
            }
        }
    }
})
