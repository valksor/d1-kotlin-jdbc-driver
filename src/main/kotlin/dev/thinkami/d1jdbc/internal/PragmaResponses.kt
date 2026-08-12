package dev.thinkami.d1jdbc.internal

/** D1 が受け付けない PRAGMA へ返す静的な結果。[columns] の並びと各行の値数は一致する。 */
internal data class PragmaResponse(val columns: List<String>, val rows: List<List<JsonValue>>)

/**
 * D1 が受け付けない PRAGMA への静的応答表。
 *
 * JetBrains IDE は接続直後やイントロスペクションの途中で SQLite の各種 PRAGMA を発行する。
 * D1 はそのうち一部しか実装しておらず、素通しするとエラーになって接続や
 * スキーマの読み込みが途中で止まる。そこで「D1 が受け付けないが SQLite なら答えられる」
 * PRAGMA にだけ、もっともらしい既定値を返す（change C design.md D3）。
 *
 * 表に無い PRAGMA（`table_info` / `table_xinfo` / `foreign_key_list` / `index_list` /
 * `index_info` / `index_xinfo` / `table_list` / `foreign_keys` / `page_size` /
 * `recursive_triggers` など D1 が実装しているもの）は横取りせず D1 へ送る。
 * どれを D1 が受け付けるかは実 D1 で実測して決めた（2026-08-12。拒否は `SQLITE_AUTH`）。
 * 表は DataGrip の目視確認で不足が判明した時点で足す。
 */
internal object PragmaResponses {

    /** 単一列・単一行の応答。SQLite の設定系 PRAGMA は「PRAGMA 名と同じ 1 列 1 行」で返る。 */
    private fun single(name: String, value: JsonValue): Pair<String, PragmaResponse> =
        name to PragmaResponse(listOf(name), listOf(listOf(value)))

    private val STATIC_RESPONSES: Map<String, PragmaResponse> = mapOf(
        // D1 のストレージは利用者から見て WAL 相当。IDE の「ジャーナルモード」表示用。
        single("journal_mode", JsonString("wal")),
        single("encoding", JsonString("UTF-8")),
        single("locking_mode", JsonString("normal")),
        single("auto_vacuum", JsonLong(0)),
        single("synchronous", JsonLong(2)),
        single("temp_store", JsonLong(0)),
        single("busy_timeout", JsonLong(0)),
        single("cache_size", JsonLong(-2000)),
        single("user_version", JsonLong(0)),
        single("schema_version", JsonLong(0)),
        single("application_id", JsonLong(0)),
        single("max_page_count", JsonLong(1073741823)),
        single("freelist_count", JsonLong(0)),

        // SQLite 用イントロスペクタ（SQLite として扱う DataGrip ドライバー）が発行する列挙系。
        // データベースは常に main の 1 つ（ファイルパスは無いので空文字）。
        "database_list" to PragmaResponse(
            listOf("seq", "name", "file"),
            listOf(listOf(JsonLong(0), JsonString("main"), JsonString(""))),
        ),
        // SQLite 組み込みの既定照合順序。
        "collation_list" to PragmaResponse(
            listOf("seq", "name"),
            listOf(
                listOf(JsonLong(0), JsonString("BINARY")),
                listOf(JsonLong(1), JsonString("NOCASE")),
                listOf(JsonLong(2), JsonString("RTRIM")),
            ),
        ),
        // 関数・モジュールの列挙は D1 から取得できないため空で応じる（空でも列構成は返す）。
        "function_list" to PragmaResponse(
            listOf("name", "builtin", "type", "enc", "narg", "flags"),
            emptyList(),
        ),
        "module_list" to PragmaResponse(listOf("name"), emptyList()),
    )

    /**
     * [pragmaName]（小文字）に対する静的応答。横取りしない PRAGMA では null。
     *
     * 値の設定を伴う呼び出し（`PRAGMA synchronous = FULL`）も同じ応答を返して成功させる。
     * IDE の接続初期化を止めないことが目的で、設定値を覚える意味は D1 では無い。
     */
    fun staticResponse(pragmaName: String): PragmaResponse? = STATIC_RESPONSES[pragmaName]

    /** 静的応答を返す PRAGMA 名の一覧。テストと申し送りのために公開する。 */
    val interceptedNames: Set<String> get() = STATIC_RESPONSES.keys
}
