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
 * D1 のスキーマを JDBC のメタデータとして見せる。
 *
 * 取得経路は `sqlite_master` への SELECT と `PRAGMA table_info` / `PRAGMA foreign_key_list` の
 * 2 本立て（change C design.md D1）。内部テーブルの除外と検索パターンの解釈は
 * D1 へ送る SQL ではなくクライアント側で行い、規則を 1 か所に閉じ込める。
 *
 * 能力の申告（方言・上限値など）は [SqliteMetaDataDefaults] が受け持つ。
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
     * DBMS 名は実体である `SQLite` を名乗る。
     *
     * JetBrains IDE はドライバー設定の Dialect ではなく、実行時に申告されるこの名前で
     * データエディタの DML 生成方言を決める（実機で確認・2026-08-12）。ここを SQLite
     * 以外にすると汎用方言の `AS` 無しテーブル別名付き UPDATE が生成され、D1 が構文
     * エラーで拒否してグリッド編集が成立しない。「Cloudflare D1 である」ことの自己申告は
     * [getDriverName] が担う。
     */
    override fun getDatabaseProductName(): String = DATABASE_PRODUCT_NAME

    /**
     * バージョンは実測に基づく固定値。
     *
     * D1 は `sqlite_version()` / `sqlite_source_id()` / `PRAGMA compile_options` をすべて
     * `SQLITE_AUTH` で拒否するため、実行時には取得できない。代わりに SQLite 機能の有無を
     * 実 D1 で実測し（2026-08-12: 3.45 の `jsonb` までが利用可能、3.48 の `if()` は不可）、
     * 実態と矛盾しない値を申告する。IDE はこの値でバージョン依存機能の使用可否を
     * 判断するため、過大申告しない。
     */
    override fun getDatabaseProductVersion(): String = DATABASE_PRODUCT_VERSION

    override fun getDatabaseMajorVersion(): Int = DATABASE_MAJOR_VERSION

    override fun getDatabaseMinorVersion(): Int = DATABASE_MINOR_VERSION

    override fun getURL(): String = connection.jdbcUrl

    override fun getUserName(): String = connection.accountId

    override fun isReadOnly(): Boolean = false

    // --- カタログ・スキーマ ---
    //
    // D1 はカタログを持たないが、スキーマは SQLite の慣行どおり単一の `main` を申告する
    // （D1 自身も `PRAGMA table_list` で schema=main と答える）。JetBrains IDE の
    // イントロスペクションはカタログ・スキーマのノードを作ってからテーブルをぶら下げるため、
    // 名前空間を 1 つも申告しないとテーブルの置き場が作られず、ツリーが空になる
    // （DataGrip 実機で確認・2026-08-12）。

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

    // --- テーブル・列・キーの列挙 ---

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

    /** 引数のテーブルを親として参照している外部キーを、子テーブル側から探して集める。 */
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

    // --- D1 に概念が無い列挙。IDE の問い合わせを止めないよう、空の結果集合で応じる ---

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

    /** 索引の申告は本 change の対象外。空で応じ、IDE には「索引なし」と見せる。 */
    override fun getIndexInfo(
        catalog: String?,
        schema: String?,
        table: String?,
        unique: Boolean,
        approximate: Boolean,
    ): ResultSet = D1ResultSet.local(MetaDataColumns.INDEX_INFO)

    override fun getTypeInfo(): ResultSet = D1ResultSet.local(MetaDataColumns.TYPE_INFO)

    override fun toString(): String = "D1DatabaseMetaData(" + DATABASE_PRODUCT_NAME + ")"

    /** `sqlite_master` から利用者に見せるテーブルとビューを名前順で取り出す。 */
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

    /** [table] が持つ外部キーを JDBC の 14 列へ写す。並びは親テーブル名・キー内順序。 */
    private fun importedKeyRows(table: String): List<List<JsonValue>> =
        foreignKeys(table)
            .sortedWith(compareBy({ it.parentTable }, { it.id }, { it.seq }))
            .map { key ->
                listOf(
                    JsonNull,
                    JsonString(SCHEMA_NAME),
                    JsonString(key.parentTable),
                    // 参照先の列を省いた外部キーは、親テーブルの主キーを指す。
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
            // 自動採番かどうかは table_info からは判別できないため、JDBC の「不明」を返す。
            JsonString(""),
            JsonString("NO"),
        )
    }

    /** `PRAGMA foreign_key_list` の参照動作を JDBC の定数へ写す。 */
    private fun ruleOf(action: String): Int = when (action.uppercase()) {
        "CASCADE" -> DatabaseMetaData.importedKeyCascade
        "SET NULL" -> DatabaseMetaData.importedKeySetNull
        "SET DEFAULT" -> DatabaseMetaData.importedKeySetDefault
        "RESTRICT" -> DatabaseMetaData.importedKeyRestrict
        else -> DatabaseMetaData.importedKeyNoAction
    }

    /**
     * スキーマの検索パターンが唯一のスキーマ `main` に一致するか。
     *
     * JDBC の厳密な解釈では空文字は「スキーマを持たない」の意味だが、名前空間の扱いが
     * 素朴なホストが空文字を渡してくる可能性に備え、null・空文字は一致とみなす
     * （厳しすぎる解釈はツリーが空になる事故に直結し、緩すぎる解釈の実害は無いため）。
     */
    private fun schemaMatches(schemaPattern: String?): Boolean =
        schemaPattern.isNullOrEmpty() || SqliteSchema.patternMatcher(schemaPattern)(SCHEMA_NAME)

    /** パターンではなくスキーマ名そのものを取る引数（getPrimaryKeys 等）用。同じ理由で寛容にする。 */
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

        /** 「実体は D1」の自己申告とサポート範囲の明示はドライバー名が担う（PLAN.md §1・§5）。 */
        const val DRIVER_NAME = "Cloudflare D1 JDBC Driver for JetBrains IDEs"

        /** IDE の DML 方言判定のため SQLite を名乗る（[getDatabaseProductName] の注釈参照）。 */
        const val DATABASE_PRODUCT_NAME = "SQLite"

        /** 実測した機能の有無と矛盾しない固定値（[getDatabaseProductVersion] の注釈参照）。 */
        const val DATABASE_PRODUCT_VERSION = "3.45.1"
        const val DATABASE_MAJOR_VERSION = 3
        const val DATABASE_MINOR_VERSION = 45

        const val TABLE_TYPE = "TABLE"
        const val VIEW_TYPE = "VIEW"
        val TABLE_TYPES = listOf(TABLE_TYPE, VIEW_TYPE)

        /**
         * 唯一のスキーマ名。SQLite の主データベース名 `main` に合わせる
         * （D1 も `PRAGMA table_list` で schema=main と申告する）。
         */
        const val SCHEMA_NAME = "main"

        /** SQLite の暗黙の主キー。参照先の列が省かれ、明示的な主キーも無いときに使う。 */
        const val ROWID_COLUMN = "rowid"

        /** 外部キー行のうち親テーブル名が入る位置（0 始まり）。 */
        const val PK_TABLE_NAME_INDEX = 2

        const val RADIX_DECIMAL = 10
    }
}
