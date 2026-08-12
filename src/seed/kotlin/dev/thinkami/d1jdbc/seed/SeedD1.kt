package dev.thinkami.d1jdbc.seed

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

/**
 * DataGrip 目視確認用のシードデータを実 D1 へ投入する（`./gradlew seedD1`）。
 *
 * 投入は本ドライバー自身の JDBC 経路で行う。配布物に混ぜないよう、本体ともテストとも
 * 別のソースセットに置いている。接続情報は環境変数からのみ読み、値は表示しない。
 */
fun main(args: Array<String>) {
    val sqlFile = File(args.firstOrNull() ?: "seed.sql")
    if (!sqlFile.isFile) {
        System.err.println("シードスクリプトが見つかりません: " + sqlFile.path)
        kotlin.system.exitProcess(1)
    }

    val accountId = env("CLOUDFLARE_ACCOUNT_ID")
    val apiToken = env("CLOUDFLARE_API_TOKEN")
    val databaseId = env("CLOUDFLARE_D1_DATABASE_ID")
    if (accountId == null || apiToken == null || databaseId == null) {
        println(
            "接続情報の環境変数（CLOUDFLARE_ACCOUNT_ID / CLOUDFLARE_API_TOKEN / " +
                "CLOUDFLARE_D1_DATABASE_ID）が揃っていないため、シード投入をスキップします。",
        )
        return
    }

    val statements = splitStatements(sqlFile.readText())
    println("シード投入: " + sqlFile.name + " / " + statements.size + " 文")

    connect(databaseId, accountId, apiToken).use { connection ->
        connection.createStatement().use { statement ->
            for ((index, sql) in statements.withIndex()) {
                try {
                    statement.execute(sql)
                } catch (e: java.sql.SQLException) {
                    // どの文で落ちたかを示す。値そのものは長くなるため先頭だけを出す。
                    System.err.println(
                        "" + (index + 1) + " 文目で失敗しました: " + summarize(sql) + "\n  " + e.message,
                    )
                    throw e
                }
            }
        }
    }
    println("シード投入が完了しました。")
}

private fun connect(databaseId: String, accountId: String, apiToken: String): Connection {
    val properties = Properties().apply {
        setProperty("user", accountId)
        setProperty("password", apiToken)
    }
    // ServiceLoader 登録済みなので明示的なクラスロードは要らない（PLAN.md §5）。
    return DriverManager.getConnection("jdbc:cloudflare:d1://" + databaseId, properties)
}

private fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

private fun summarize(sql: String): String {
    val oneLine = sql.replace(Regex("\\s+"), " ").trim()
    return if (oneLine.length <= SUMMARY_LENGTH) oneLine else oneLine.take(SUMMARY_LENGTH) + "…"
}

private const val SUMMARY_LENGTH = 60

/**
 * SQL スクリプトを文へ分割する。
 *
 * 文字列リテラルとコメントの中のセミコロンで切らないよう、素朴な字句解析で走査する。
 * シードデータには改行やアポストロフィを含む文字列が入るため、単純な split では壊れる。
 */
internal fun splitStatements(script: String): List<String> {
    val statements = mutableListOf<String>()
    val current = StringBuilder()
    var index = 0

    while (index < script.length) {
        val c = script[index]
        when {
            c == ';' -> {
                statements.add(current.toString())
                current.setLength(0)
                index++
            }

            c == '\'' || c == '"' -> {
                val end = skipDelimited(script, index, c)
                current.append(script, index, end)
                index = end
            }

            script.startsWith("--", index) -> {
                val end = script.indexOf('\n', index).let { if (it < 0) script.length else it }
                index = end
            }

            script.startsWith("/*", index) -> {
                val end = script.indexOf("*/", index + 2).let { if (it < 0) script.length else it + 2 }
                index = end
            }

            else -> {
                current.append(c)
                index++
            }
        }
    }
    statements.add(current.toString())

    return statements.map { it.trim() }.filter { it.isNotEmpty() }
}

private fun skipDelimited(script: String, start: Int, quote: Char): Int {
    var index = start + 1
    while (index < script.length) {
        val c = script[index]
        index++
        if (c != quote) continue
        // 引用符の 2 連続はエスケープ（`it''s`）。
        if (index < script.length && script[index] == quote) {
            index++
            continue
        }
        return index
    }
    return index
}
