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

    context("URL acceptance") {
        test("accepts its own URL") {
            driver.acceptsURL(URL) shouldBe true
        }

        test("does not accept another driver's URL") {
            driver.acceptsURL("jdbc:postgresql://localhost/db") shouldBe false
        }

        test("does not accept null") {
            driver.acceptsURL(null) shouldBe false
        }
    }

    context("connection requests") {
        test("returns null without throwing for another driver's URL") {
            driver.connect("jdbc:postgresql://localhost/db", credentials()) shouldBe null
            driver.connect(null, credentials()) shouldBe null
        }

        test("08001 for its own URL when database_id is not a UUID") {
            val ex = shouldThrow<SQLNonTransientConnectionException> {
                driver.connect("jdbc:cloudflare:d1://not-a-uuid", credentials())
            }
            ex.sqlState shouldBe "08001"
            ex.message!! shouldContain "not-a-uuid"
        }

        test("08001 when credentials are missing") {
            val ex = shouldThrow<SQLNonTransientConnectionException> { driver.connect(URL, Properties()) }
            ex.sqlState shouldBe "08001"
        }

        test("an unknown property key gives 08001 and names the key") {
            val properties = credentials().apply { setProperty("baseURL", "http://localhost") }

            val ex = shouldThrow<SQLNonTransientConnectionException> { driver.connect(URL, properties) }

            ex.message!! shouldContain "baseURL"
        }

        test("the failure exception does not contain the token") {
            val ex = shouldThrow<SQLNonTransientConnectionException> {
                driver.connect("jdbc:cloudflare:d1://bad", credentials())
            }
            ex.message!! shouldNotContain API_TOKEN
            ex.toString() shouldNotContain API_TOKEN
        }

        test("null properties do not crash (rejected as missing credentials)") {
            shouldThrow<SQLNonTransientConnectionException> { driver.connect(URL, null) }
        }

        test("returns a connection object when the format is valid") {
            driver.connect(URL, credentials()).use { connection ->
                connection shouldNotBe null
                connection!!.isClosed shouldBe false
            }
        }
    }

    context("driver self-report") {
        test("is not fully JDBC compliant") {
            driver.jdbcCompliant() shouldBe false
        }

        test("reports its version") {
            driver.majorVersion shouldBe 0
            driver.minorVersion shouldBe 0
        }

        test("getting the parent logger gives 0A000") {
            shouldThrow<SQLFeatureNotSupportedException> { driver.parentLogger }.sqlState shouldBe "0A000"
        }

        test("connection property info lists recognized keys and has no default token") {
            val info = driver.getPropertyInfo(URL, credentials())

            info.map { it.name }.toSet() shouldBe setOf("user", "password", "accountId", "apiToken", "baseUrl")
            info.single { it.name == "password" }.value shouldBe null
        }
    }

    context("registration through ServiceLoader") {
        test("DriverManager returns this driver without explicit class loading") {
            DriverManager.getDriver(URL).shouldBeInstanceOf<D1Driver>()
        }

        test("can connect through DriverManager") {
            DriverManager.getConnection(URL, ACCOUNT_ID, API_TOKEN).use { connection ->
                connection.isClosed shouldBe false
            }
        }

        test("manual instantiation does not register twice") {
            D1Driver()
            D1Driver()

            DriverManager.getDrivers().toList().count { it is D1Driver } shouldBe 1
        }
    }
})
