package dev.thinkami.d1jdbc.internal

/**
 * D1 が受け付けない PRAGMA への静的応答表。
 *
 * JetBrains IDE は接続直後やイントロスペクションの途中で SQLite の各種 PRAGMA を発行する。
 * D1 はそのうち一部しか実装しておらず、素通しするとエラーになって接続や
 * スキーマの読み込みが途中で止まる。そこで「D1 が受け付けないが SQLite なら答えられる」
 * PRAGMA にだけ、もっともらしい既定値を返す（change C design.md D3）。
 *
 * 表に無い PRAGMA（`table_info` / `foreign_key_list` / `foreign_keys` / `page_size` /
 * `recursive_triggers` など D1 が実装しているもの）は横取りせず D1 へ送る。
 * どれを D1 が受け付けるかは実 D1 で実測して決めた（2026-08-12。拒否は `SQLITE_AUTH`）。
 * 表は DataGrip の目視確認で不足が判明した時点で足す。
 */
internal object PragmaResponses {

    /**
     * PRAGMA 名（小文字）から、返す 1 行ぶんの値へ。
     *
     * SQLite の PRAGMA 結果は PRAGMA 名と同じ名前の 1 列 1 行なので、値だけを持てばよい。
     */
    private val STATIC_VALUES: Map<String, JsonValue> = mapOf(
        // D1 のストレージは利用者から見て WAL 相当。IDE の「ジャーナルモード」表示用。
        "journal_mode" to JsonString("wal"),
        "encoding" to JsonString("UTF-8"),
        "locking_mode" to JsonString("normal"),
        "auto_vacuum" to JsonLong(0),
        "synchronous" to JsonLong(2),
        "temp_store" to JsonLong(0),
        "busy_timeout" to JsonLong(0),
        "cache_size" to JsonLong(-2000),
        "user_version" to JsonLong(0),
        "schema_version" to JsonLong(0),
        "application_id" to JsonLong(0),
        "max_page_count" to JsonLong(1073741823),
    )

    /**
     * [pragmaName]（小文字）に対する静的応答の行。横取りしない PRAGMA では null。
     *
     * 値の設定を伴う呼び出し（`PRAGMA foreign_keys = ON`）も同じ行を返して成功させる。
     * IDE の接続初期化を止めないことが目的で、設定値を覚える意味は D1 では無い。
     */
    fun staticResponse(pragmaName: String): List<JsonValue>? =
        STATIC_VALUES[pragmaName]?.let { listOf(it) }

    /** 静的応答を返す PRAGMA 名の一覧。テストと申し送りのために公開する。 */
    val interceptedNames: Set<String> get() = STATIC_VALUES.keys
}
