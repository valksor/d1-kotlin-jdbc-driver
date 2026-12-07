package dev.thinkami.d1jdbc.internal

import java.sql.Types

/**
 * Rules for building schema queries (`sqlite_master` / PRAGMA) and mapping results to JDBC terms.
 *
 * Metadata listings embed table names in SQL, so identifier quoting is centralized here
 * to keep each call site from missing it (change C design.md D1).
 */
object SqliteSchema {

    /** Prefix of tables used internally by Cloudflare D1. */
    private const val D1_INTERNAL_PREFIX = "_cf_"

    /** Prefix of tables used internally by SQLite itself. */
    private const val SQLITE_INTERNAL_PREFIX = "sqlite_"

    /**
     * Quotes an identifier for embedding in SQL.
     *
     * Wraps it in double quotes and doubles any inside. Concatenating a name without this lets
     * a quote in the name break the SQL structure (PLAN.md §5, point 6).
     */
    fun quoteIdentifier(name: String): String = "\"" + name.replace("\"", "\"\"") + "\""

    /**
     * Quotes a value for embedding in SQL as a string literal.
     * Used for PRAGMA arguments and pattern comparison values.
     */
    fun quoteLiteral(value: String): String = "'" + value.replace("'", "''") + "'"

    /**
     * Whether the table is hidden from users.
     *
     * D1 `_cf_*` and SQLite `sqlite_*` tables would appear in the IDE schema tree as confusing
     * phantom nodes, so they are dropped from listings (PLAN.md §5, point 3).
     */
    fun isInternalTable(name: String): Boolean {
        val lowered = name.lowercase()
        return lowered.startsWith(D1_INTERNAL_PREFIX) || lowered.startsWith(SQLITE_INTERNAL_PREFIX)
    }

    /**
     * Maps a SQLite declared type to a JDBC type code.
     *
     * SQLite types are per-value affinities, so no exact mapping exists. Words in the CREATE TABLE
     * declared type are checked in the order of SQLite's affinity rules, giving an approximation good
     * enough for IDEs to handle the column (change C design.md Non-Goals).
     */
    fun jdbcTypeOf(declaredType: String?): Int {
        val type = declaredType?.uppercase() ?: return Types.OTHER
        return when {
            type.isBlank() -> Types.OTHER
            // Check order follows SQLite's affinity rules (do not test CHAR before INT).
            type.contains("INT") -> Types.INTEGER
            type.contains("CHAR") || type.contains("CLOB") || type.contains("TEXT") -> Types.VARCHAR
            type.contains("BLOB") -> Types.BLOB
            type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB") -> Types.DOUBLE
            type.contains("BOOL") -> Types.BOOLEAN
            type.contains("DATE") || type.contains("TIME") -> Types.VARCHAR
            else -> Types.NUMERIC
        }
    }

    /**
     * Converts a JDBC metadata search pattern (`%` any length, `_` one character) into a matcher.
     *
     * Matching happens on the client instead of SQLite LIKE, so the escape rules are ours
     * (change C design.md D1). null means no filtering.
     */
    fun patternMatcher(pattern: String?): (String) -> Boolean {
        if (pattern == null || pattern == "%") return { true }

        val regex = buildString {
            append("(?s)")
            for (c in pattern) {
                when (c) {
                    '%' -> append(".*")
                    '_' -> append(".")
                    else -> append(Regex.escape(c.toString()))
                }
            }
        }.toRegex(RegexOption.IGNORE_CASE)

        return { name -> regex.matches(name) }
    }
}
