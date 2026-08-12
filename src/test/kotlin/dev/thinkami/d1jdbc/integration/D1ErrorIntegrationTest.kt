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
 * 実 D1 に対する異常系。
 *
 * 例外の種別・SQLState が design.md §1-3 の割り当てどおりに届くことを、モックではなく
 * 実際の Cloudflare の応答で確かめる。トークン値は一切アサーションに載せない。
 */
@EnabledIf(RequiresD1::class)
class D1ErrorIntegrationTest : FunSpec({

    test("不正なトークンでは isValid が false") {
        D1TestEnvironment.connectWithBadToken().use { connection ->
            connection.isValid(10) shouldBe false
        }
    }

    test("不正なトークンでのクエリは 28000") {
        D1TestEnvironment.connectWithBadToken().use { connection ->
            val ex = shouldThrow<SQLInvalidAuthorizationSpecException> {
                connection.createStatement().use { it.executeQuery("SELECT 1") }
            }

            ex.sqlState shouldBe "28000"
        }
    }

    test("認証失敗の例外にトークンらしき文字列が載らない") {
        D1TestEnvironment.connectWithBadToken().use { connection ->
            val ex = shouldThrow<SQLException> {
                connection.createStatement().use { it.executeQuery("SELECT 1") }
            }

            // 実トークンも、テスト用のダミートークンも例外には現れない。
            ex.toString() shouldNotContain "definitely-not-a-valid-token"
            System.getenv(D1TestEnvironment.API_TOKEN_VAR)?.let { token ->
                ex.toString() shouldNotContain token
            }
        }
    }

    test("存在しないテーブルへの SELECT は 42000") {
        D1TestEnvironment.connect().use { connection ->
            val missing = D1TestEnvironment.tableName("missing")

            val ex = shouldThrow<SQLSyntaxErrorException> {
                connection.createStatement().use { it.executeQuery("SELECT * FROM $missing") }
            }

            ex.sqlState shouldBe "42000"
        }
    }

    test("構文エラーは 42000") {
        D1TestEnvironment.connect().use { connection ->
            val ex = shouldThrow<SQLSyntaxErrorException> {
                connection.createStatement().use { it.executeQuery("SELCT 1") }
            }

            ex.sqlState shouldBe "42000"
        }
    }
})
