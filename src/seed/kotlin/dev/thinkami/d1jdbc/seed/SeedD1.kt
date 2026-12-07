package dev.thinkami.d1jdbc.seed

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

/**
 * Loads seed data for visual checks in DataGrip into a real D1 (`./gradlew seedD1`).
 *
 * Loading goes through this driver's own JDBC path. It lives in a source set separate from main
 * and test so it stays out of the distribution. Credentials come only from environment variables and are never printed.
 */
fun main(args: Array<String>) {
    val sqlFile = File(args.firstOrNull() ?: "seed.sql")
    if (!sqlFile.isFile) {
        System.err.println("Seed script not found: " + sqlFile.path)
        kotlin.system.exitProcess(1)
    }

    val accountId = env("CLOUDFLARE_ACCOUNT_ID")
    val apiToken = env("CLOUDFLARE_API_TOKEN")
    val databaseId = env("CLOUDFLARE_D1_DATABASE_ID")
    if (accountId == null || apiToken == null || databaseId == null) {
        println(
            "Skipping seed load because the connection environment variables (CLOUDFLARE_ACCOUNT_ID / " +
                "CLOUDFLARE_API_TOKEN / CLOUDFLARE_D1_DATABASE_ID) are not all set.",
        )
        return
    }

    val statements = splitStatements(sqlFile.readText())
    println("Loading seed: " + sqlFile.name + " / statements: " + statements.size)

    connect(databaseId, accountId, apiToken).use { connection ->
        connection.createStatement().use { statement ->
            for ((index, sql) in statements.withIndex()) {
                try {
                    statement.execute(sql)
                } catch (e: java.sql.SQLException) {
                    // Show which statement failed, printing only its start because the full text is long.
                    System.err.println(
                        "Statement " + (index + 1) + " failed: " + summarize(sql) + "\n  " + e.message,
                    )
                    throw e
                }
            }
        }
    }
    println("Seed load complete.")
}

private fun connect(databaseId: String, accountId: String, apiToken: String): Connection {
    val properties = Properties().apply {
        setProperty("user", accountId)
        setProperty("password", apiToken)
    }
    // Registered through ServiceLoader, so no explicit class loading is needed (PLAN.md §5).
    return DriverManager.getConnection("jdbc:cloudflare:d1://" + databaseId, properties)
}

private fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

private fun summarize(sql: String): String {
    val oneLine = sql.replace(Regex("\\s+"), " ").trim()
    return if (oneLine.length <= SUMMARY_LENGTH) oneLine else oneLine.take(SUMMARY_LENGTH) + "…"
}

private const val SUMMARY_LENGTH = 60

/**
 * Splits an SQL script into statements.
 *
 * A simple lexical scan avoids cutting at semicolons inside string literals and comments.
 * Seed data contains strings with newlines and apostrophes, which a plain split would break.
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
        // A doubled quote is an escape (`it''s`).
        if (index < script.length && script[index] == quote) {
            index++
            continue
        }
        return index
    }
    return index
}
