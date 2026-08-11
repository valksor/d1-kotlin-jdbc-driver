package dev.thinkami.d1jdbc

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import java.sql.DriverManager
import java.sql.SQLFeatureNotSupportedException
import java.sql.SQLNonTransientConnectionException
import java.util.Properties

private const val DATABASE_ID = "3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607"
private const val ACCOUNT_ID = "11111111111111111111111111111111"
private const val API_TOKEN = "token-must-not-leak"
private const val URL = "jdbc:cloudflare:d1://$DATABASE_ID"

private fun credentials(): Properties = Properties().apply {
    setProperty("user", ACCOUNT_ID)
    setProperty("password", API_TOKEN)
}

class D1DriverTest : FunSpec({

    val driver = D1Driver()

    context("URL の受理判定") {
        test("自分宛の URL を受理する") {
            driver.acceptsURL(URL) shouldBe true
        }

        test("他ドライバー宛の URL は受理しない") {
            driver.acceptsURL("jdbc:postgresql://localhost/db") shouldBe false
        }

        test("null は受理しない") {
            driver.acceptsURL(null) shouldBe false
        }
    }

    context("接続要求") {
        test("他ドライバー宛の URL では例外を投げず null を返す") {
            driver.connect("jdbc:postgresql://localhost/db", credentials()) shouldBe null
            driver.connect(null, credentials()) shouldBe null
        }

        test("自分宛だが database_id が UUID でなければ 08001") {
            val ex = shouldThrow<SQLNonTransientConnectionException> {
                driver.connect("jdbc:cloudflare:d1://not-a-uuid", credentials())
            }
            ex.sqlState shouldBe "08001"
            ex.message!! shouldContain "not-a-uuid"
        }

        test("認証情報が足りなければ 08001") {
            val ex = shouldThrow<SQLNonTransientConnectionException> { driver.connect(URL, Properties()) }
            ex.sqlState shouldBe "08001"
        }

        test("未知のプロパティキーは 08001 でキー名が伝わる") {
            val properties = credentials().apply { setProperty("baseURL", "http://localhost") }

            val ex = shouldThrow<SQLNonTransientConnectionException> { driver.connect(URL, properties) }

            ex.message!! shouldContain "baseURL"
        }

        test("失敗時の例外にトークンが含まれない") {
            val ex = shouldThrow<SQLNonTransientConnectionException> {
                driver.connect("jdbc:cloudflare:d1://bad", credentials())
            }
            ex.message!! shouldNotContain API_TOKEN
            ex.toString() shouldNotContain API_TOKEN
        }

        test("properties が null でも落ちない（認証情報不足として拒否する）") {
            shouldThrow<SQLNonTransientConnectionException> { driver.connect(URL, null) }
        }

        test("形式が正しければ接続オブジェクトを返す") {
            driver.connect(URL, credentials()).use { connection ->
                connection shouldNotBe null
                connection!!.isClosed shouldBe false
            }
        }
    }

    context("ドライバーの自己申告") {
        test("JDBC 完全準拠ではない") {
            driver.jdbcCompliant() shouldBe false
        }

        test("バージョンを申告する") {
            driver.majorVersion shouldBe 0
            driver.minorVersion shouldBe 1
        }

        test("親ロガーの取得は 0A000") {
            shouldThrow<SQLFeatureNotSupportedException> { driver.parentLogger }.sqlState shouldBe "0A000"
        }

        test("接続プロパティ情報は認識するキーを申告し、トークンの既定値を持たない") {
            val info = driver.getPropertyInfo(URL, credentials())

            info.map { it.name }.toSet() shouldBe setOf("user", "password", "accountId", "apiToken", "baseUrl")
            info.single { it.name == "password" }.value shouldBe null
        }
    }

    context("ServiceLoader による登録") {
        test("DriverManager が明示的なクラスロードなしに本ドライバーを返す") {
            DriverManager.getDriver(URL).shouldBeInstanceOf<D1Driver>()
        }

        test("DriverManager 経由で接続できる") {
            DriverManager.getConnection(URL, ACCOUNT_ID, API_TOKEN).use { connection ->
                connection.isClosed shouldBe false
            }
        }

        test("手で生成しても二重登録にならない") {
            D1Driver()
            D1Driver()

            DriverManager.getDrivers().toList().count { it is D1Driver } shouldBe 1
        }
    }
})
