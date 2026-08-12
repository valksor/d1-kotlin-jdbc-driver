package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.D1Exceptions
import dev.thinkami.d1jdbc.internal.D1HttpClient
import dev.thinkami.d1jdbc.internal.D1Url
import dev.thinkami.d1jdbc.internal.D1UrlException
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.sql.DriverPropertyInfo
import java.util.Properties
import java.util.logging.Logger

/**
 * Cloudflare D1 向け JDBC ドライバーの入口。
 *
 * 発見は `META-INF/services/java.sql.Driver` による ServiceLoader、登録は静的初期化子からの
 * [DriverManager.registerDriver] で行う。この 2 つは同じ機構の両輪で、どちらが欠けても
 * `DriverManager` からは見つからない（詳細は companion object の注釈）。
 * ServiceLoader が引数なしで生成するため、公開のデフォルトコンストラクタを保つ。
 */
class D1Driver : Driver {

    override fun acceptsURL(url: String?): Boolean = D1Url.accepts(url)

    /**
     * 自分宛でない URL には例外を投げず null を返す（JDBC の契約）。
     * 自分宛なら形式を検証し、誤りは SQLException で理由を伝える。
     */
    override fun connect(url: String?, info: Properties?): Connection? {
        if (!D1Url.accepts(url)) return null

        val settings = try {
            D1Url.parse(url!!, info ?: Properties())
        } catch (e: D1UrlException) {
            throw D1Exceptions.of(e)
        }

        // ここではネットワークに触れない。疎通は isValid とクエリ実行で確かめる。
        return D1Connection(
            settings,
            D1HttpClient(
                accountId = settings.accountId,
                databaseId = settings.databaseId,
                apiToken = settings.apiToken,
                baseUrl = settings.baseUrl,
            ),
        )
    }

    override fun getMajorVersion(): Int = MAJOR_VERSION

    override fun getMinorVersion(): Int = MINOR_VERSION

    /** JDBC 4.3 の完全準拠試験は通していないため false（JDBC が求める自己申告）。 */
    override fun jdbcCompliant(): Boolean = false

    override fun getParentLogger(): Logger = throw D1Exceptions.unsupported("java.sql.Driver", "getParentLogger")

    /**
     * IDE の接続設定画面が「何を指定できるか」を知るための申告。
     * トークンは既定値を持たせない（画面やログに残さないため）。
     */
    override fun getPropertyInfo(url: String?, info: Properties?): Array<DriverPropertyInfo> {
        val given = info ?: Properties()
        return arrayOf(
            property("user", given, "Cloudflare の account_id", required = true),
            property("password", given, "Cloudflare API トークン", required = true, secret = true),
            property("accountId", given, "account_id（user と等価。両方指定するなら同じ値にする）"),
            property("apiToken", given, "API トークン（password と等価。両方指定するなら同じ値にする）", secret = true),
            property("baseUrl", given, "接続先ベース URL（既定: " + D1HttpClient.DEFAULT_BASE_URL + "）"),
        )
    }

    private fun property(
        name: String,
        given: Properties,
        description: String,
        required: Boolean = false,
        secret: Boolean = false,
    ): DriverPropertyInfo =
        DriverPropertyInfo(name, if (secret) null else given.getProperty(name)).apply {
            this.description = description
            this.required = required
        }

    internal companion object {

        // ドライバー名・バージョンは DatabaseMetaData の自己申告と同じ値でなければ
        // ならないため、両者がここを参照する（change C design.md D6）。
        // リリースまでは 0.0.x 系を検証ビルドごとに増やす（PLAN.md §1 バージョン運用）。
        // 0.1.0 への引き上げはユーザーのリリース判断があったときだけ行う。
        const val MAJOR_VERSION = 0
        const val MINOR_VERSION = 0
        const val PATCH_VERSION = 3
        const val VERSION = "" + MAJOR_VERSION + "." + MINOR_VERSION + "." + PATCH_VERSION

        init {
            // ServiceLoader はこのクラスを「読み込んで生成する」だけで、DriverManager への登録は
            // 行わない（JDK の DriverManager.ensureDriversInitialized を参照）。登録はここで行う。
            // 利用者側の Class.forName が不要になるのが ServiceLoader 併用の意味であり、
            // この初期化子はハックではなく JDBC 4.0 以降の登録機構の片翼にあたる。
            DriverManager.registerDriver(D1Driver())
        }
    }
}
