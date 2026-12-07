package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.ColumnEntry
import dev.thinkami.d1jdbc.internal.ForeignKeyEntry
import dev.thinkami.d1jdbc.internal.JsonLong
import dev.thinkami.d1jdbc.internal.JsonNull
import dev.thinkami.d1jdbc.internal.JsonString
import dev.thinkami.d1jdbc.internal.JsonValue
import dev.thinkami.d1jdbc.internal.MetaDataColumns
import dev.thinkami.d1jdbc.internal.SqliteMetaDataDefaults
import dev.thinkami.d1jdbc.internal.SqliteSchema
import dev.thinkami.d1jdbc.internal.TableEntry
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet

/**
 * Exposes the D1 schema as JDBC metadata.
 *
 * There are two sources: SELECT on `sqlite_master`, and `PRAGMA table_info` /
 * `PRAGMA foreign_key_list` (change C design.md D1). Excluding internal tables and interpreting
 * search patterns happen on the client, not in the SQL sent to D1, to keep the rules in one place.
 *
 * Capability reporting (dialect, limits, and so on) belongs to [SqliteMetaDataDefaults].
 */
class D1DatabaseMetaData internal constructor(
    private val connection: D1Connection,
) : SqliteMetaDataDefaults() {

    override fun getConnection(): Connection = connection

    override fun getDriverName(): String = DRIVER_NAME

    override fun getDriverVersion(): String = D1Driver.VERSION

    override fun getDriverMajorVersion(): Int = D1Driver.MAJOR_VERSION

    override fun getDriverMinorVersion(): Int = D1Driver.MINOR_VERSION

    /**
     * Reports the DBMS name as `SQLite`, which is what it actually is.
     *
     * JetBrains IDEs choose the DML dialect of the data editor from this runtime name, not from the
     * Dialect in the driver settings (observed on 2026-08-12). Any other value than SQLite makes the
     * generic dialect generate UPDATE with a table alias without `AS`, which D1 rejects as a syntax
     * error, so grid editing fails. [getDriverName] is what identifies
     * this as Cloudflare D1.
     */
    override fun getDatabaseProductName(): String = DATABASE_PRODUCT_NAME

    /**
     * The version is a fixed value based on measurement.
     *
     * D1 rejects `sqlite_version()`, `sqlite_source_id()`, and `PRAGMA compile_options` with
     * `SQLITE_AUTH`, so it cannot be read at run time. Instead, SQLite feature availability was
     * measured on a real D1 (2026-08-12: everything up to `jsonb` from 3.45 works, `if()` from 3.48
     * does not), and a value consistent with that is reported. IDEs use it to decide which
     * version-dependent features to use, so it must not overstate.
     */
    override fun getDatabaseProductVersion(): String = DATABASE_PRODUCT_VERSION

    override fun getDatabaseMajorVersion(): Int = DATABASE_MAJOR_VERSION

    override fun getDatabaseMinorVersion(): Int = DATABASE_MINOR_VERSION

    override fun getURL(): String = connection.jdbcUrl

    override fun getUserName(): String = connection.accountId

    override fun isReadOnly(): Boolean = false

    // --- Catalogs and schemas ---
    //
    // D1 has no catalogs, but reports the single schema `main`, following SQLite convention
    // (D1 itself answers schema=main in `PRAGMA table_list`). JetBrains IDE introspection creates
    // catalog and schema nodes first and hangs tables under them, so with no namespace at all
    // there is nowhere to put tables and the tree stays empty
    // (observed in DataGrip on 2026-08-12).

    override fun getCatalogs(): ResultSet = D1ResultSet.local(MetaDataColumns.CATALOGS)

    override fun getSchemas(): ResultSet = getSchemas(null, null)

    override fun getSchemas(catalog: String?, schemaPattern: String?): ResultSet {
        val rows = if (schemaMatches(schemaPattern)) {
            listOf(listOf<JsonValue>(JsonString(SCHEMA_NAME), JsonNull))
        } else {
            emptyList()
        }
        return D1ResultSet.local(MetaDataColumns.SCHEMAS, rows)
    }

    override fun getTableTypes(): ResultSet = D1ResultSet.local(
        MetaDataColumns.TABLE_TYPES,
        TABLE_TYPES.map { listOf(JsonString(it)) },
    )

    // --- Listing tables, columns, and keys ---

    override fun getTables(
        catalog: String?,
        schemaPattern: String?,
        tableNamePattern: String?,
        types: Array<out String>?,
    ): ResultSet {
        if (!schemaMatches(schemaPattern)) return D1ResultSet.local(MetaDataColumns.TABLES)
        val matches = SqliteSchema.patternMatcher(tableNamePattern)
        val wanted = types?.toSet()

        val rows = listTables()
            .filter { matches(it.name) && (wanted == null || it.type in wanted) }
            .map { table ->
                listOf(
                    JsonNull,
                    JsonString(SCHEMA_NAME),
                    JsonString(table.name),
                    JsonString(table.type),
                    JsonNull,
                    JsonNull,
                    JsonNull,
                    JsonNull,
                    JsonNull,
                    JsonNull,
                )
            }
        return D1ResultSet.local(MetaDataColumns.TABLES, rows)
    }

    override fun getColumns(
        catalog: String?,
        schemaPattern: String?,
        tableNamePattern: String?,
        columnNamePattern: String?,
    ): ResultSet {
        if (!schemaMatches(schemaPattern)) return D1ResultSet.local(MetaDataColumns.COLUMNS)
        val matchesTable = SqliteSchema.patternMatcher(tableNamePattern)
        val matchesColumn = SqliteSchema.patternMatcher(columnNamePattern)

        val rows = listTables()
            .filter { matchesTable(it.name) }
            .flatMap { table ->
                tableInfo(table.name)
                    .filter { matchesColumn(it.name) }
                    .map { column -> columnRow(table.name, column) }
            }
        return D1ResultSet.local(MetaDataColumns.COLUMNS, rows)
    }

    override fun getPrimaryKeys(catalog: String?, schema: String?, table: String?): ResultSet {
        val name = table?.takeIf { schemaAccepts(schema) }
            ?: return D1ResultSet.local(MetaDataColumns.PRIMARY_KEYS)

        val rows = tableInfo(name)
            .filter { it.primaryKeySeq > 0 }
            .sortedBy { it.primaryKeySeq }
            .map { column ->
                listOf(
                    JsonNull,
                    JsonString(SCHEMA_NAME),
                    JsonString(name),
                    JsonString(column.name),
                    JsonLong(column.primaryKeySeq.toLong()),
                    JsonNull,
                )
            }
        return D1ResultSet.local(MetaDataColumns.PRIMARY_KEYS, rows)
    }

    override fun getImportedKeys(catalog: String?, schema: String?, table: String?): ResultSet {
        val name = table?.takeIf { schemaAccepts(schema) }
            ?: return D1ResultSet.local(MetaDataColumns.CROSS_REFERENCE)
        return D1ResultSet.local(MetaDataColumns.CROSS_REFERENCE, importedKeyRows(name))
    }

    /** Collects foreign keys that reference the given table as parent, by searching the child tables. */
    override fun getExportedKeys(catalog: String?, schema: String?, table: String?): ResultSet {
        val parent = table?.takeIf { schemaAccepts(schema) }
            ?: return D1ResultSet.local(MetaDataColumns.CROSS_REFERENCE)

        val rows = listTables()
            .filter { it.type == TABLE_TYPE }
            .flatMap { child -> importedKeyRows(child.name) }
            .filter { row -> textOf(row[PK_TABLE_NAME_INDEX]).equals(parent, ignoreCase = true) }
        return D1ResultSet.local(MetaDataColumns.CROSS_REFERENCE, rows)
    }

    override fun getCrossReference(
        parentCatalog: String?,
        parentSchema: String?,
        parentTable: String?,
        foreignCatalog: String?,
        foreignSchema: String?,
        foreignTable: String?,
    ): ResultSet {
        val child = foreignTable ?: return D1ResultSet.local(MetaDataColumns.CROSS_REFERENCE)

        val rows = importedKeyRows(child).filter { row ->
            parentTable == null || textOf(row[PK_TABLE_NAME_INDEX]).equals(parentTable, ignoreCase = true)
        }
        return D1ResultSet.local(MetaDataColumns.CROSS_REFERENCE, rows)
    }

    // --- Listings for concepts D1 lacks. Answer with empty result sets so IDE queries keep going ---

    override fun getProcedures(catalog: String?, schemaPattern: String?, procedureNamePattern: String?): ResultSet =
        D1ResultSet.local(MetaDataColumns.PROCEDURES)

    override fun getProcedureColumns(
        catalog: String?,
        schemaPattern: String?,
        procedureNamePattern: String?,
        columnNamePattern: String?,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.PROCEDURE_COLUMNS)

    override fun getFunctions(catalog: String?, schemaPattern: String?, functionNamePattern: String?): ResultSet =
        D1ResultSet.local(MetaDataColumns.FUNCTIONS)

    override fun getFunctionColumns(
        catalog: String?,
        schemaPattern: String?,
        functionNamePattern: String?,
        columnNamePattern: String?,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.FUNCTION_COLUMNS)

    override fun getUDTs(
        catalog: String?,
        schemaPattern: String?,
        typeNamePattern: String?,
        types: IntArray?,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.UDTS)

    override fun getSuperTables(catalog: String?, schemaPattern: String?, tableNamePattern: String?): ResultSet =
        D1ResultSet.local(MetaDataColumns.SUPER_TABLES)

    override fun getSuperTypes(catalog: String?, schemaPattern: String?, typeNamePattern: String?): ResultSet =
        D1ResultSet.local(MetaDataColumns.SUPER_TYPES)

    override fun getAttributes(
        catalog: String?,
        schemaPattern: String?,
        typeNamePattern: String?,
        attributeNamePattern: String?,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.ATTRIBUTES)

    override fun getTablePrivileges(catalog: String?, schemaPattern: String?, tableNamePattern: String?): ResultSet =
        D1ResultSet.local(MetaDataColumns.TABLE_PRIVILEGES)

    override fun getColumnPrivileges(
        catalog: String?,
        schema: String?,
        table: String?,
        columnNamePattern: String?,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.COLUMN_PRIVILEGES)

    override fun getBestRowIdentifier(
        catalog: String?,
        schema: String?,
        table: String?,
        scope: Int,
        nullable: Boolean,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.BEST_ROW_IDENTIFIER)

    override fun getVersionColumns(catalog: String?, schema: String?, table: String?): ResultSet =
        D1ResultSet.local(MetaDataColumns.BEST_ROW_IDENTIFIER)

    override fun getPseudoColumns(
        catalog: String?,
        schemaPattern: String?,
        tableNamePattern: String?,
        columnNamePattern: String?,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.PSEUDO_COLUMNS)

    override fun getClientInfoProperties(): ResultSet = D1ResultSet.local(MetaDataColumns.CLIENT_INFO_PROPERTIES)

    /** Index reporting is out of scope for this change. Answers empty, so the IDE shows no indexes. */
    override fun getIndexInfo(
        catalog: String?,
        schema: String?,
        table: String?,
        unique: Boolean,
        approximate: Boolean,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.INDEX_INFO)

    override fun getTypeInfo(): ResultSet = D1ResultSet.local(MetaDataColumns.TYPE_INFO)

    override fun toString(): String = "D1DatabaseMetaData(" + DATABASE_PRODUCT_NAME + ")"

    /** Reads the user-visible tables and views from `sqlite_master`, ordered by name. */
    private fun listTables(): List<TableEntry> =
        connection.schemaCache.tables {
            connection.execute(
                "SELECT name, type FROM sqlite_master WHERE type IN ('table', 'view') ORDER BY name",
            ).rows.mapNotNull { row ->
                val name = textOf(row["name"] ?: JsonNull)
                val type = when (textOf(row["type"] ?: JsonNull)) {
                    "table" -> TABLE_TYPE
                    "view" -> VIEW_TYPE
                    else -> return@mapNotNull null
                }
                if (SqliteSchema.isInternalTable(name)) null else TableEntry(name, type)
            }
        }

    private fun tableInfo(table: String): List<ColumnEntry> =
        connection.schemaCache.columns(table) {
            connection.execute("PRAGMA table_info(" + SqliteSchema.quoteIdentifier(table) + ")")
                .rows.map { row ->
                    ColumnEntry(
                        ordinal = numberOf(row["cid"]).toInt() + 1,
                        name = textOf(row["name"] ?: JsonNull),
                        declaredType = row["type"]?.takeIf { it != JsonNull }?.let { textOf(it) },
                        nullable = numberOf(row["notnull"]) == 0L,
                        defaultValue = row["dflt_value"]?.takeIf { it != JsonNull }?.let { textOf(it) },
                        primaryKeySeq = numberOf(row["pk"]).toInt(),
                    )
                }
        }

    private fun foreignKeys(table: String): List<ForeignKeyEntry> =
        connection.schemaCache.foreignKeys(table) {
            connection.execute("PRAGMA foreign_key_list(" + SqliteSchema.quoteIdentifier(table) + ")")
                .rows.map { row ->
                    ForeignKeyEntry(
                        id = numberOf(row["id"]).toInt(),
                        seq = numberOf(row["seq"]).toInt(),
                        parentTable = textOf(row["table"] ?: JsonNull),
                        fromColumn = textOf(row["from"] ?: JsonNull),
                        toColumn = row["to"]?.takeIf { it != JsonNull }?.let { textOf(it) },
                        onUpdate = textOf(row["on_update"] ?: JsonNull),
                        onDelete = textOf(row["on_delete"] ?: JsonNull),
                    )
                }
        }

    /** Maps the foreign keys of [table] to the 14 JDBC columns, ordered by parent table and key position. */
    private fun importedKeyRows(table: String): List<List<JsonValue>> =
        foreignKeys(table)
            .sortedWith(compareBy({ it.parentTable }, { it.id }, { it.seq }))
            .map { key ->
                listOf(
                    JsonNull,
                    JsonString(SCHEMA_NAME),
                    JsonString(key.parentTable),
                    // A foreign key that omits the referenced column points to the parent's primary key.
                    JsonString(key.toColumn ?: parentKeyColumn(key.parentTable, key.seq)),
                    JsonNull,
                    JsonString(SCHEMA_NAME),
                    JsonString(table),
                    JsonString(key.fromColumn),
                    JsonLong((key.seq + 1).toLong()),
                    JsonLong(ruleOf(key.onUpdate).toLong()),
                    JsonLong(ruleOf(key.onDelete).toLong()),
                    JsonNull,
                    JsonNull,
                    JsonLong(DatabaseMetaData.importedKeyNotDeferrable.toLong()),
                )
            }

    private fun parentKeyColumn(parentTable: String, seq: Int): String =
        tableInfo(parentTable)
            .filter { it.primaryKeySeq > 0 }
            .sortedBy { it.primaryKeySeq }
            .getOrNull(seq)
            ?.name
            ?: ROWID_COLUMN

    private fun columnRow(table: String, column: ColumnEntry): List<JsonValue> {
        val nullable = if (column.nullable) {
            DatabaseMetaData.columnNullable
        } else {
            DatabaseMetaData.columnNoNulls
        }
        return listOf(
            JsonNull,
            JsonString(SCHEMA_NAME),
            JsonString(table),
            JsonString(column.name),
            JsonLong(SqliteSchema.jdbcTypeOf(column.declaredType).toLong()),
            JsonString(column.declaredType ?: ""),
            JsonLong(0),
            JsonNull,
            JsonLong(0),
            JsonLong(RADIX_DECIMAL.toLong()),
            JsonLong(nullable.toLong()),
            JsonNull,
            column.defaultValue?.let { JsonString(it) } ?: JsonNull,
            JsonLong(0),
            JsonLong(0),
            JsonLong(0),
            JsonLong(column.ordinal.toLong()),
            JsonString(if (column.nullable) "YES" else "NO"),
            JsonNull,
            JsonNull,
            JsonNull,
            JsonNull,
            // table_info cannot tell whether a column is auto-incremented, so return JDBC "unknown".
            JsonString(""),
            JsonString("NO"),
        )
    }

    /** Maps the referential action of `PRAGMA foreign_key_list` to JDBC constants. */
    private fun ruleOf(action: String): Int = when (action.uppercase()) {
        "CASCADE" -> DatabaseMetaData.importedKeyCascade
        "SET NULL" -> DatabaseMetaData.importedKeySetNull
        "SET DEFAULT" -> DatabaseMetaData.importedKeySetDefault
        "RESTRICT" -> DatabaseMetaData.importedKeyRestrict
        else -> DatabaseMetaData.importedKeyNoAction
    }

    /**
     * Whether the schema search pattern matches the only schema, `main`.
     *
     * Strictly, an empty string means "without a schema" in JDBC, but hosts that handle namespaces
     * naively may pass an empty string, so null and empty both match
     * (too strict leads directly to an empty tree, while too lenient does no harm).
     */
    private fun schemaMatches(schemaPattern: String?): Boolean =
        schemaPattern.isNullOrEmpty() || SqliteSchema.patternMatcher(schemaPattern)(SCHEMA_NAME)

    /** For arguments that take a schema name rather than a pattern (getPrimaryKeys etc.). Lenient for the same reason. */
    private fun schemaAccepts(schema: String?): Boolean =
        schema.isNullOrEmpty() || schema.equals(SCHEMA_NAME, ignoreCase = true)

    private fun textOf(value: JsonValue): String = when (value) {
        is JsonString -> value.value
        is JsonLong -> value.value.toString()
        JsonNull -> ""
        else -> value.toString()
    }

    private fun numberOf(value: JsonValue?): Long = when (value) {
        is JsonLong -> value.value
        is JsonString -> value.value.toLongOrNull() ?: 0L
        else -> 0L
    }

    internal companion object {

        /** The driver name states that the backend is D1 and spells out the support scope (PLAN.md §1, §5). */
        const val DRIVER_NAME = "Cloudflare D1 JDBC Driver for JetBrains IDEs"

        /** Reports SQLite for the IDE's DML dialect detection (see [getDatabaseProductName]). */
        const val DATABASE_PRODUCT_NAME = "SQLite"

        /** Fixed value consistent with the measured features (see [getDatabaseProductVersion]). */
        const val DATABASE_PRODUCT_VERSION = "3.45.1"
        const val DATABASE_MAJOR_VERSION = 3
        const val DATABASE_MINOR_VERSION = 45

        const val TABLE_TYPE = "TABLE"
        const val VIEW_TYPE = "VIEW"
        val TABLE_TYPES = listOf(TABLE_TYPE, VIEW_TYPE)

        /**
         * The only schema name, matching SQLite's main database name `main`
         * (D1 also reports schema=main in `PRAGMA table_list`).
         */
        const val SCHEMA_NAME = "main"

        /** SQLite's implicit primary key. Used when the referenced column is omitted and there is no explicit primary key. */
        const val ROWID_COLUMN = "rowid"

        /** Position of the parent table name in a foreign key row (0-based). */
        const val PK_TABLE_NAME_INDEX = 2

        const val RADIX_DECIMAL = 10
    }
}
