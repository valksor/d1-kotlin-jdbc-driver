package dev.valksor.d1jdbc.internal

/**
 * Decides whether an SQL statement is read-only. Used only to decide whether it may be retried.
 *
 * Wrongly saying "not read-only" only loses a retry; the reverse runs an update twice.
 * So the check is conservative (anything unclear is not read-only).
 */
object SqlClassifier {

    private const val SELECT = "SELECT"
    private const val EXPLAIN = "EXPLAIN"
    private const val WITH = "WITH"
    private const val PRAGMA = "PRAGMA"

    /** Keywords indicating that the body of a CTE statement writes. */
    private val WRITING_KEYWORDS = setOf("INSERT", "UPDATE", "DELETE", "REPLACE")

    /** Leading keywords of statements that may change the schema. Signals metadata cache invalidation. */
    private val DDL_KEYWORDS = setOf("CREATE", "ALTER", "DROP")

    fun isReadOnly(sql: String): Boolean {
        val scanner = SqlScanner(sql)
        scanner.skipIgnorable()
        if (!scanner.atWordStart()) return false

        return when (scanner.readWord()) {
            SELECT, EXPLAIN -> true
            // SQLite allows DML with CTEs such as `WITH ... DELETE FROM ...`,
            // so treat it as not read-only if a writing keyword appears in the body.
            WITH -> generateSequence { scanner.nextWord() }.none { it in WRITING_KEYWORDS }
            else -> false
        }
    }

    /**
     * Whether the statement may change the schema. If so, the connection discards its metadata cache.
     *
     * A miss would show a stale schema, so the check is lenient (leans toward DDL).
     * A false positive only reloads metadata, which is harmless.
     */
    fun isDdl(sql: String): Boolean = firstKeyword(sql) in DDL_KEYWORDS

    /**
     * Returns the PRAGMA name (lowercase) for a PRAGMA statement, otherwise null.
     *
     * D1 has a single schema, so a schema qualifier such as `PRAGMA main.journal_mode`
     * is dropped and only the PRAGMA name is used.
     */
    fun pragmaName(sql: String): String? = readPragmaName(SqlScanner(sql))

    /**
     * Reads `PRAGMA [schema.]name` from the start and returns the name in lowercase, leaving the
     * scanner just after it. The schema may be bare or quoted (IDEs send `"main".table_xinfo(...)`).
     */
    private fun readPragmaName(scanner: SqlScanner): String? {
        scanner.skipIgnorable()
        if (!scanner.atWordStart() || scanner.readWord() != PRAGMA) return null

        val first = scanner.readRawToken() ?: return null
        if (!scanner.consumeIfNext('.')) return first.lowercase()
        return scanner.readWordAfterIgnorable()?.lowercase()
    }

    /**
     * Returns the parenthesized argument of a PRAGMA statement (`PRAGMA table_info("t")` gives `t`),
     * unquoted and with doubled quotes undone. null when the statement is not exactly that query
     * form (an optional trailing `;` is allowed).
     */
    fun pragmaArgument(sql: String): String? {
        val scanner = SqlScanner(sql)
        readPragmaName(scanner) ?: return null
        if (!scanner.consumeIfNext('(')) return null
        val argument = scanner.readRawToken() ?: return null
        // Only the plain query form `PRAGMA name(arg)` with an optional `;`; anything after it is not ours to answer.
        if (!scanner.consumeIfNext(')')) return null
        scanner.consumeIfNext(';')
        return if (scanner.atEnd()) argument else null
    }

    private fun firstKeyword(sql: String): String? {
        val scanner = SqlScanner(sql)
        scanner.skipIgnorable()
        return if (scanner.atWordStart()) scanner.readWord() else null
    }
}

/**
 * Scanner that yields words. Contents of string literals, quoted identifiers, and comments are not words.
 */
private class SqlScanner(private val sql: String) {

    private var index = 0

    /** Skips whitespace and SQL comments (`--` line and `/* */` block). */
    fun skipIgnorable() {
        while (index < sql.length) {
            val c = sql[index]
            when {
                c.isWhitespace() -> index++

                c == '-' && sql.startsWith("--", index) -> {
                    index += 2
                    while (index < sql.length && sql[index] != '\n') index++
                }

                c == '/' && sql.startsWith("/*", index) -> {
                    index += 2
                    val end = sql.indexOf("*/", index)
                    // An unterminated comment is skipped to the end (yielding no words).
                    index = if (end < 0) sql.length else end + 2
                }

                else -> return
            }
        }
    }

    /** Skips whitespace and comments; true when nothing remains. */
    fun atEnd(): Boolean {
        skipIgnorable()
        return index >= sql.length
    }

    fun atWordStart(): Boolean = index < sql.length && isWordStart(sql[index])

    /** Skips whitespace and comments, then reads a word if there is one; otherwise null. */
    fun readWordAfterIgnorable(): String? {
        skipIgnorable()
        return if (atWordStart()) readWord() else null
    }

    /** Skips whitespace and comments; consumes [expected] if next and returns true. */
    fun consumeIfNext(expected: Char): Boolean {
        skipIgnorable()
        if (index >= sql.length || sql[index] != expected) return false
        index++
        return true
    }

    fun readWord(): String {
        val start = index
        while (index < sql.length && isWordPart(sql[index])) index++
        return sql.substring(start, index).uppercase()
    }

    /**
     * Skips whitespace and comments, then reads one identifier or literal as written: a bare word
     * keeps its case, a quoted one (`'..'`, `"..."`, `` `..` ``, `[..]`) loses its quotes. null if none.
     */
    fun readRawToken(): String? {
        skipIgnorable()
        if (index >= sql.length) return null
        val close = when (sql[index]) {
            '\'' -> '\''
            '"' -> '"'
            '`' -> '`'
            '[' -> ']'
            else -> {
                val start = index
                while (index < sql.length && isWordPart(sql[index])) index++
                return if (index > start) sql.substring(start, index) else null
            }
        }
        val doubled = close != ']'
        val text = StringBuilder()
        index++
        while (index < sql.length) {
            val c = sql[index++]
            if (c != close) {
                text.append(c)
                continue
            }
            if (doubled && index < sql.length && sql[index] == close) {
                text.append(close)
                index++
                continue
            }
            return text.toString()
        }
        return null
    }

    fun nextWord(): String? {
        while (true) {
            skipIgnorable()
            if (index >= sql.length) return null
            val c = sql[index]
            when {
                isWordStart(c) -> return readWord()
                c.isDigit() -> skipWordParts()
                c == '\'' -> skipDelimited('\'', '\'')
                c == '"' -> skipDelimited('"', '"')
                c == '`' -> skipDelimited('`', '`')
                c == '[' -> skipDelimited('[', ']')
                else -> index++
            }
        }
    }

    /** Skips a numeric literal as one unit (so `1e5` does not yield the word `E5`). */
    private fun skipWordParts() {
        while (index < sql.length && isWordPart(sql[index])) index++
    }

    private fun skipDelimited(open: Char, close: Char) {
        index++
        while (index < sql.length) {
            val c = sql[index]
            index++
            if (c != close) continue
            // When quoted with the same character, a doubled character is an escape (`it''s`).
            if (open == close && index < sql.length && sql[index] == close) {
                index++
                continue
            }
            return
        }
    }

    private fun isWordStart(c: Char): Boolean = c.isLetter() || c == '_'

    private fun isWordPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'
}
