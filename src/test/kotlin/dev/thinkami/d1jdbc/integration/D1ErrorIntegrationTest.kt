package dev.thinkami.d1jdbc.integration

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import java.sql.SQLException
import java.sql.SQLInvalidAuthorizationSpecException
import java.sql.SQLSyntaxErrorException

/**
 * Error cases against a real D1.
 *
 * Checks against actual Cloudflare responses, not mocks, that exception types and SQLStates
 * arrive as assigned in design.md §1-3. Token values are never put in assertions.
 */
@EnabledIf(RequiresD1::class)
class D1ErrorIntegrationTest : FunSpec({

    test("isValid is false with a bad token") {
        D1TestEnvironment.connectWithBadToken().use { connection ->
            connection.isValid(10) shouldBe false
        }
    }

    test("a query with a bad token gives 28000") {
        D1TestEnvironment.connectWithBadToken().use { connection ->
            val ex = shouldThrow<SQLInvalidAuthorizationSpecException> {
                connection.createStatement().use { it.executeQuery("SELECT 1") }
            }

            ex.sqlState shouldBe "28000"
        }
    }

    test("the authentication exception contains no token-like string") {
        D1TestEnvironment.connectWithBadToken().use { connection ->
            val ex = shouldThrow<SQLException> {
                connection.createStatement().use { it.executeQuery("SELECT 1") }
            }

            // Neither the real token nor the test dummy token appears in the exception.
            ex.toString() shouldNotContain "definitely-not-a-valid-token"
            System.getenv(D1TestEnvironment.API_TOKEN_VAR)?.let { token ->
                ex.toString() shouldNotContain token
            }
        }
    }

    test("SELECT from a missing table gives 42000") {
        D1TestEnvironment.connect().use { connection ->
            val missing = D1TestEnvironment.tableName("missing")

            val ex = shouldThrow<SQLSyntaxErrorException> {
                connection.createStatement().use { it.executeQuery("SELECT * FROM $missing") }
            }

            ex.sqlState shouldBe "42000"
        }
    }

    test("a syntax error gives 42000") {
        D1TestEnvironment.connect().use { connection ->
            val ex = shouldThrow<SQLSyntaxErrorException> {
                connection.createStatement().use { it.executeQuery("SELCT 1") }
            }

            ex.sqlState shouldBe "42000"
        }
    }
})
