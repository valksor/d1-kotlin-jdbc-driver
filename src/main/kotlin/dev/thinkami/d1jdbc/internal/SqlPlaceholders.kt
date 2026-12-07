package dev.thinkami.d1jdbc.internal

/**
 * Counts JDBC placeholders (`?`) in SQL.
 *
 * A `?` inside a string literal, quoted identifier, or comment is not a placeholder.
 * Miscounting breaks both unset parameter detection and out-of-range index rejection,
 * so the check follows SQL lexing.
 */
internal object SqlPlaceholders {

    fun count(sql: String): Int {
        var count = 0
        var index = 0

        while (index < sql.length) {
            index = when (sql[index]) {
                '?' -> {
                    count++
                    index + 1
                }

                '\'' -> skipDelimited(sql, index, '\'', '\'')
                '"' -> skipDelimited(sql, index, '"', '"')
                '`' -> skipDelimited(sql, index, '`', '`')
                '[' -> skipDelimited(sql, index, '[', ']')

                '-' -> if (sql.startsWith("--", index)) skipLineComment(sql, index) else index + 1
                '/' -> if (sql.startsWith("/*", index)) skipBlockComment(sql, index) else index + 1

                else -> index + 1
            }
        }
        return count
    }

    private fun skipDelimited(sql: String, start: Int, open: Char, close: Char): Int {
        var index = start + 1
        while (index < sql.length) {
            val c = sql[index]
            index++
            if (c != close) continue
            // When quoted with the same character, a doubled character is an escape (`it''s`).
            if (open == close && index < sql.length && sql[index] == close) {
                index++
                continue
            }
            return index
        }
        return index
    }

    private fun skipLineComment(sql: String, start: Int): Int {
        val end = sql.indexOf('\n', start)
        return if (end < 0) sql.length else end + 1
    }

    private fun skipBlockComment(sql: String, start: Int): Int {
        val end = sql.indexOf("*/", start + 2)
        return if (end < 0) sql.length else end + 2
    }
}
