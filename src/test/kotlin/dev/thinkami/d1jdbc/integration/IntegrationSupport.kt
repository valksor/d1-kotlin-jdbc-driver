package dev.thinkami.d1jdbc.integration

import io.kotest.core.annotation.Condition
import io.kotest.core.spec.Spec
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.atomic.AtomicInteger
import kotlin.reflect.KClass

/**
 * 実 D1 に接続する統合テストの土台。
 *
 * 接続情報は環境変数からのみ読み、値をログ・例外メッセージ・アサーションに載せない。
 * 環境変数が無い開発環境と CI では [RequiresD1] によりスペックごと無効化されるため、
 * `./gradlew test` の常時緑は崩れない。
 */
object D1TestEnvironment {

    const val ACCOUNT_ID_VAR = "CLOUDFLARE_ACCOUNT_ID"
    const val API_TOKEN_VAR = "CLOUDFLARE_API_TOKEN"
    const val DATABASE_ID_VAR = "CLOUDFLARE_D1_DATABASE_ID"

    /** 統合テストを実行できる環境かどうか。トークンの有無をゲートにする（PLAN.md §6-3）。 */
    fun isAvailable(): Boolean = listOf(ACCOUNT_ID_VAR, API_TOKEN_VAR, DATABASE_ID_VAR)
        .all { !System.getenv(it).isNullOrBlank() }

    fun url(): String = "jdbc:cloudflare:d1://" + require(DATABASE_ID_VAR)

    fun connect(): Connection {
        val properties = Properties().apply {
            setProperty("user", require(ACCOUNT_ID_VAR))
            setProperty("password", require(API_TOKEN_VAR))
        }
        return DriverManager.getConnection(url(), properties)
    }

    /** 不正なトークンでの接続（異常系の確認用）。 */
    fun connectWithBadToken(): Connection {
        val properties = Properties().apply {
            setProperty("user", require(ACCOUNT_ID_VAR))
            setProperty("password", "definitely-not-a-valid-token")
        }
        return DriverManager.getConnection(url(), properties)
    }

    /**
     * 衝突と消し残しに耐えるテーブル名を作る。
     * `it_` 接頭辞は teardown 漏れを後から掃除できるようにするための目印（PLAN.md §6）。
     */
    fun tableName(label: String): String =
        "it_" + label + "_" + java.lang.Long.toString(runId, 36) + "_" + counter.incrementAndGet()

    /** 値そのものは返さず、欠けていれば変数名だけを示して失敗させる。 */
    private fun require(name: String): String =
        System.getenv(name)?.takeIf { it.isNotBlank() }
            ?: error("環境変数 " + name + " が設定されていません")

    /** 実行ごとに変わる識別子。並行実行や消し残しがあっても名前が衝突しない。 */
    private val runId: Long = System.nanoTime()

    private val counter = AtomicInteger()
}

/** 接続情報の環境変数が揃っているときだけスペックを有効にする。 */
class RequiresD1 : Condition {
    override fun evaluate(kclass: KClass<out Spec>): Boolean = D1TestEnvironment.isAvailable()
}
