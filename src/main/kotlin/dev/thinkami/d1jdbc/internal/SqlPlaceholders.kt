package dev.thinkami.d1jdbc.internal

/**
 * SQL 中の JDBC プレースホルダ（`?`）を数える。
 *
 * 文字列リテラル・引用符付き識別子・コメントの中の `?` はプレースホルダではないため数えない。
 * 数え違えると「未設定パラメータの検出」と「範囲外番号の拒否」が両方とも狂うので、
 * 判定は SQL の字句どおりに行う。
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
            // 同じ記号で囲む場合、記号の 2 連続はエスケープ（`it''s` 等）。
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
