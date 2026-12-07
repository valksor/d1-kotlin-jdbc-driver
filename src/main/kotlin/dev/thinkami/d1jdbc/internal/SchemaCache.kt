package dev.thinkami.d1jdbc.internal

/** A user-visible table or view read from `sqlite_master`. [type] is the JDBC TABLE_TYPE. */
internal data class TableEntry(val name: String, val type: String)

/** One row of `PRAGMA table_info`. [ordinal] is 1-based; [primaryKeySeq] 0 means not in the primary key. */
internal data class ColumnEntry(
    val ordinal: Int,
    val name: String,
    val declaredType: String?,
    val nullable: Boolean,
    val defaultValue: String?,
    val primaryKeySeq: Int,
)

/** One row of `PRAGMA foreign_key_list`. A null [toColumn] means the parent's primary key. */
internal data class ForeignKeyEntry(
    val id: Int,
    val seq: Int,
    val parentTable: String,
    val fromColumn: String,
    val toColumn: String?,
    val onUpdate: String,
    val onDelete: String,
)

/**
 * Per-connection cache of schema information.
 *
 * IDE introspection repeatedly calls `PRAGMA table_info` and `PRAGMA foreign_key_list` for each
 * table. D1 costs one HTTP round trip per query, so sending every time makes the number of
 * round trips grow with the number of tables.
 *
 * Not showing stale information matters more, so DDL on the same connection discards everything.
 * No per-table invalidation, because DDL is rare and reloading is cheap
 * (change C design.md D7). DDL from other connections cannot be detected.
 */
internal class SchemaCache {

    private var tables: List<TableEntry>? = null
    private val columns = mutableMapOf<String, List<ColumnEntry>>()
    private val foreignKeys = mutableMapOf<String, List<ForeignKeyEntry>>()

    fun tables(load: () -> List<TableEntry>): List<TableEntry> = tables ?: load().also { tables = it }

    fun columns(table: String, load: () -> List<ColumnEntry>): List<ColumnEntry> =
        columns.getOrPut(key(table), load)

    fun foreignKeys(table: String, load: () -> List<ForeignKeyEntry>): List<ForeignKeyEntry> =
        foreignKeys.getOrPut(key(table), load)

    /** Discards everything cached after a statement that may change the schema. */
    fun invalidateIfDdl(sql: String) {
        if (SqlClassifier.isDdl(sql)) invalidate()
    }

    fun invalidate() {
        tables = null
        columns.clear()
        foreignKeys.clear()
    }

    /** SQLite matches table names case-insensitively, so the keys do too. */
    private fun key(table: String): String = table.lowercase()
}
