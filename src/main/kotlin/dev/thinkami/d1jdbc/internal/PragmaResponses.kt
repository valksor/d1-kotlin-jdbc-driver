package dev.thinkami.d1jdbc.internal

/** Static result for a PRAGMA that D1 rejects. Each row has as many values as [columns]. */
internal data class PragmaResponse(val columns: List<String>, val rows: List<List<JsonValue>>)

/**
 * Table of static responses for PRAGMAs that D1 rejects.
 *
 * JetBrains IDEs issue various SQLite PRAGMAs right after connecting and during introspection.
 * D1 implements only some of them, and passing the rest through causes errors that stop the
 * connection or schema loading midway. So plausible defaults are returned only for PRAGMAs that
 * D1 rejects but SQLite could answer (change C design.md D3).
 *
 * PRAGMAs not in the table (those D1 implements, such as `table_info` / `table_xinfo` /
 * `index_info` / `index_xinfo` / `table_list` / `foreign_keys` / `page_size` /
 * `recursive_triggers`) are not intercepted and go to D1.
 * Which ones D1 accepts was measured on a real D1 (2026-08-12; rejection is `SQLITE_AUTH`).
 * Add entries when a visual check in DataGrip reveals a gap.
 */
internal object PragmaResponses {

    /** A one-column, one-row response. SQLite setting PRAGMAs return one column named after the PRAGMA. */
    private fun single(name: String, value: JsonValue): Pair<String, PragmaResponse> =
        name to PragmaResponse(listOf(name), listOf(listOf(value)))

    private val STATIC_RESPONSES: Map<String, PragmaResponse> = mapOf(
        // D1 storage is WAL-like from the user's point of view. For the IDE's journal mode display.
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

        // Listings issued by the SQLite introspector (DataGrip drivers that treat this as SQLite).
        // There is always exactly one database, main (empty string, as there is no file path).
        "database_list" to PragmaResponse(
            listOf("seq", "name", "file"),
            listOf(listOf(JsonLong(0), JsonString("main"), JsonString(""))),
        ),
        // SQLite's built-in default collations.
        "collation_list" to PragmaResponse(
            listOf("seq", "name"),
            listOf(
                listOf(JsonLong(0), JsonString("BINARY")),
                listOf(JsonLong(1), JsonString("NOCASE")),
                listOf(JsonLong(2), JsonString("RTRIM")),
            ),
        ),
        // Functions and modules cannot be listed from D1, so answer empty (still with the columns).
        "function_list" to PragmaResponse(
            listOf("name", "builtin", "type", "enc", "narg", "flags"),
            emptyList(),
        ),
        "module_list" to PragmaResponse(listOf("name"), emptyList()),
    )

    /**
     * Static response for [pragmaName] (lowercase). null for PRAGMAs that are not intercepted.
     *
     * Calls that set a value (`PRAGMA synchronous = FULL`) succeed with the same response.
     * The aim is not to stall IDE connection setup; remembering the value means nothing on D1.
     */
    fun staticResponse(pragmaName: String): PragmaResponse? = STATIC_RESPONSES[pragmaName]

    /** Names of PRAGMAs with static responses. Exposed for tests and handover. */
    val interceptedNames: Set<String> get() = STATIC_RESPONSES.keys
}
