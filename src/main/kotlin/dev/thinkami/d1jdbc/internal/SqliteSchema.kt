package dev.thinkami.d1jdbc.internal

import java.sql.Types

/**
 * スキーマ問い合わせ（`sqlite_master` / PRAGMA）を組み立て、その結果を JDBC の語彙へ写すための規則。
 *
 * メタデータ列挙はテーブル名を SQL に埋め込むため、識別子のクォートをここに集約して
 * 組み立て箇所ごとの取りこぼしを防ぐ（change C design.md D1）。
 */
object SqliteSchema {

    /** Cloudflare D1 が内部で使うテーブルの接頭辞。 */
    private const val D1_INTERNAL_PREFIX = "_cf_"

    /** SQLite 自身が内部で使うテーブルの接頭辞。 */
    private const val SQLITE_INTERNAL_PREFIX = "sqlite_"

    /**
     * 識別子を SQL に埋め込める形にクォートする。
     *
     * 二重引用符で囲み、中の二重引用符は 2 つ重ねて無害化する。これを通さずに名前を
     * 連結すると、名前の中の引用符で SQL の構造が壊れる（PLAN.md §5 の観点 6）。
     */
    fun quoteIdentifier(name: String): String = "\"" + name.replace("\"", "\"\"") + "\""

    /**
     * 文字列リテラルとして SQL に埋め込める形にクォートする。
     * PRAGMA の引数やパターン照合の比較値に使う。
     */
    fun quoteLiteral(value: String): String = "'" + value.replace("'", "''") + "'"

    /**
     * 利用者に見せないテーブルかどうか。
     *
     * D1 の `_cf_*` と SQLite の `sqlite_*` は IDE のスキーマツリーに出すと
     * 実体のないノードとして混乱を招くため、列挙から落とす（PLAN.md §5 の観点 3）。
     */
    fun isInternalTable(name: String): Boolean {
        val lowered = name.lowercase()
        return lowered.startsWith(D1_INTERNAL_PREFIX) || lowered.startsWith(SQLITE_INTERNAL_PREFIX)
    }

    /**
     * SQLite の宣言型を JDBC の型コードへ写す。
     *
     * SQLite の型は値ごとのアフィニティなので厳密な対応は取れない。CREATE TABLE の宣言型に
     * 現れる語から SQLite の型アフィニティ規則と同じ順で判定し、IDE が列を扱える程度の
     * 近似を返す（change C design.md Non-Goals）。
     */
    fun jdbcTypeOf(declaredType: String?): Int {
        val type = declaredType?.uppercase() ?: return Types.OTHER
        return when {
            type.isBlank() -> Types.OTHER
            // 判定順は SQLite の型アフィニティ規則に合わせる（INT より先に CHAR を見ない）。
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
     * JDBC のメタデータ検索パターン（`%` が任意長、`_` が 1 文字）を照合器へ変換する。
     *
     * SQLite の LIKE へ流さずクライアント側で照合し、エスケープ規則を自分で握る
     * （change C design.md D1）。null は「絞り込みなし」を意味する。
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
