package dev.thinkami.d1jdbc.internal

/**
 * SQL 文が読み取り専用かどうかを判定する。判定結果は「リトライしてよいか」の判断だけに使う。
 *
 * 誤って非読み取り専用へ倒してもリトライの機会を失うだけだが、逆は更新文の二重実行を招く。
 * そのため判定は保守的に行う（判断がつかない入力は非読み取り専用とする）。
 */
object SqlClassifier {

    private const val SELECT = "SELECT"
    private const val EXPLAIN = "EXPLAIN"
    private const val WITH = "WITH"
    private const val PRAGMA = "PRAGMA"

    /** CTE の本体が更新文であることを示すキーワード。 */
    private val WRITING_KEYWORDS = setOf("INSERT", "UPDATE", "DELETE", "REPLACE")

    /** スキーマを変えうる文の先頭キーワード。メタデータのキャッシュ破棄の合図に使う。 */
    private val DDL_KEYWORDS = setOf("CREATE", "ALTER", "DROP")

    fun isReadOnly(sql: String): Boolean {
        val scanner = SqlScanner(sql)
        scanner.skipIgnorable()
        if (!scanner.atWordStart()) return false

        return when (scanner.readWord()) {
            SELECT, EXPLAIN -> true
            // SQLite は `WITH ... DELETE FROM ...` のような CTE 付き DML を許すため、
            // 本体に更新系キーワードが現れたら非読み取り専用に倒す。
            WITH -> generateSequence { scanner.nextWord() }.none { it in WRITING_KEYWORDS }
            else -> false
        }
    }

    /**
     * スキーマを変えうる文かどうか。真なら接続が抱えるメタデータのキャッシュを捨てる合図とする。
     *
     * 取りこぼすと古いスキーマを見せてしまうため、判定は寛容に（DDL 寄りに）行う。
     * 誤って真に倒しても、余分にメタデータを取り直すだけで害が無い。
     */
    fun isDdl(sql: String): Boolean = firstKeyword(sql) in DDL_KEYWORDS

    /**
     * PRAGMA 文ならその PRAGMA 名（小文字）を返し、そうでなければ null を返す。
     *
     * `PRAGMA main.journal_mode` のようなスキーマ修飾は、D1 に単一スキーマしか無いため
     * スキーマ名を捨てて PRAGMA 名だけを見る。
     */
    fun pragmaName(sql: String): String? {
        val scanner = SqlScanner(sql)
        scanner.skipIgnorable()
        if (!scanner.atWordStart() || scanner.readWord() != PRAGMA) return null

        val first = scanner.readWordAfterIgnorable() ?: return null
        if (!scanner.consumeIfNext('.')) return first.lowercase()
        return scanner.readWordAfterIgnorable()?.lowercase()
    }

    private fun firstKeyword(sql: String): String? {
        val scanner = SqlScanner(sql)
        scanner.skipIgnorable()
        return if (scanner.atWordStart()) scanner.readWord() else null
    }
}

/**
 * 語の並びを取り出すスキャナ。文字列リテラル・引用符付き識別子・コメントの中身は語として扱わない。
 */
private class SqlScanner(private val sql: String) {

    private var index = 0

    /** 空白と SQL コメント（`--` 行・`/* */` ブロック）を読み飛ばす。 */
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
                    // 閉じられていないコメントは末尾まで読み飛ばす（語は得られない）。
                    index = if (end < 0) sql.length else end + 2
                }

                else -> return
            }
        }
    }

    fun atWordStart(): Boolean = index < sql.length && isWordStart(sql[index])

    /** 空白・コメントを読み飛ばした先に語があれば読む。無ければ null。 */
    fun readWordAfterIgnorable(): String? {
        skipIgnorable()
        return if (atWordStart()) readWord() else null
    }

    /** 空白・コメントを読み飛ばした先が [expected] なら消費して true。 */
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

    /** 次の語を返す。語がもう無ければ null。 */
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

    /** 数値リテラルを 1 つの塊として読み飛ばす（`1e5` が語 `E5` に化けるのを防ぐ）。 */
    private fun skipWordParts() {
        while (index < sql.length && isWordPart(sql[index])) index++
    }

    private fun skipDelimited(open: Char, close: Char) {
        index++
        while (index < sql.length) {
            val c = sql[index]
            index++
            if (c != close) continue
            // 同じ記号で囲む場合、記号の 2 連続はエスケープ（`it''s` 等）。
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
