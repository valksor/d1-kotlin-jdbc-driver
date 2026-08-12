package dev.thinkami.d1jdbc.internal

import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet
import java.sql.RowIdLifetime

/**
 * SQL 方言・識別子の扱い・上限値といった「能力の申告」だけを答える土台。
 *
 * JetBrains IDE はイントロスペクションの前後でこれらを大量に呼ぶ。1 つでも
 * `SQLFeatureNotSupportedException` を返すとそこで読み込みが止まるため、
 * D1（SQLite）として正しい値を返しきることを優先する。値は D1 の実際の挙動に基づき、
 * 分からないものは JDBC が「不明」と定めた値（上限 0 など）にする。
 *
 * スキーマの列挙のように接続を必要とする問い合わせは
 * [dev.thinkami.d1jdbc.D1DatabaseMetaData] が受け持つ。ここは接続を持たない。
 */
abstract class SqliteMetaDataDefaults internal constructor() : DatabaseMetaData by UnsupportedDatabaseMetaData {

    // --- 識別子と語彙 ---

    override fun getIdentifierQuoteString(): String = "\""

    override fun getSearchStringEscape(): String = "\\"

    override fun getExtraNameCharacters(): String = ""

    override fun getCatalogSeparator(): String = "."

    override fun getCatalogTerm(): String = "catalog"

    override fun getSchemaTerm(): String = "schema"

    override fun getProcedureTerm(): String = "procedure"

    override fun isCatalogAtStart(): Boolean = true

    /** SQLite は識別子の大文字小文字を保持したまま、照合では区別しない。 */
    override fun supportsMixedCaseIdentifiers(): Boolean = false

    override fun supportsMixedCaseQuotedIdentifiers(): Boolean = false

    override fun storesMixedCaseIdentifiers(): Boolean = true

    override fun storesMixedCaseQuotedIdentifiers(): Boolean = true

    override fun storesUpperCaseIdentifiers(): Boolean = false

    override fun storesUpperCaseQuotedIdentifiers(): Boolean = false

    override fun storesLowerCaseIdentifiers(): Boolean = false

    override fun storesLowerCaseQuotedIdentifiers(): Boolean = false

    override fun getSQLKeywords(): String = SQLITE_KEYWORDS

    override fun getNumericFunctions(): String = "abs,max,min,random,round"

    override fun getStringFunctions(): String =
        "instr,length,lower,ltrim,replace,rtrim,substr,trim,upper"

    override fun getSystemFunctions(): String = "sqlite_version,typeof,total_changes"

    override fun getTimeDateFunctions(): String =
        "date,datetime,julianday,strftime,time,unixepoch"

    // --- SQL 文法のサポート ---

    override fun supportsColumnAliasing(): Boolean = true

    override fun supportsTableCorrelationNames(): Boolean = true

    override fun supportsDifferentTableCorrelationNames(): Boolean = false

    override fun supportsExpressionsInOrderBy(): Boolean = true

    override fun supportsOrderByUnrelated(): Boolean = true

    override fun supportsGroupBy(): Boolean = true

    override fun supportsGroupByUnrelated(): Boolean = true

    override fun supportsGroupByBeyondSelect(): Boolean = true

    override fun supportsLikeEscapeClause(): Boolean = true

    override fun supportsOuterJoins(): Boolean = true

    override fun supportsFullOuterJoins(): Boolean = true

    override fun supportsLimitedOuterJoins(): Boolean = true

    override fun supportsSubqueriesInComparisons(): Boolean = true

    override fun supportsSubqueriesInExists(): Boolean = true

    override fun supportsSubqueriesInIns(): Boolean = true

    override fun supportsSubqueriesInQuantifieds(): Boolean = true

    override fun supportsCorrelatedSubqueries(): Boolean = true

    override fun supportsUnion(): Boolean = true

    override fun supportsUnionAll(): Boolean = true

    override fun supportsNonNullableColumns(): Boolean = true

    override fun supportsAlterTableWithAddColumn(): Boolean = true

    override fun supportsAlterTableWithDropColumn(): Boolean = true

    override fun supportsMinimumSQLGrammar(): Boolean = true

    override fun supportsCoreSQLGrammar(): Boolean = false

    override fun supportsExtendedSQLGrammar(): Boolean = false

    override fun supportsANSI92EntryLevelSQL(): Boolean = false

    override fun supportsANSI92IntermediateSQL(): Boolean = false

    override fun supportsANSI92FullSQL(): Boolean = false

    override fun supportsIntegrityEnhancementFacility(): Boolean = false

    override fun supportsConvert(): Boolean = false

    override fun supportsConvert(fromType: Int, toType: Int): Boolean = false

    override fun nullPlusNonNullIsNull(): Boolean = true

    override fun nullsAreSortedHigh(): Boolean = false

    override fun nullsAreSortedLow(): Boolean = true

    override fun nullsAreSortedAtStart(): Boolean = false

    override fun nullsAreSortedAtEnd(): Boolean = false

    override fun allProceduresAreCallable(): Boolean = false

    override fun allTablesAreSelectable(): Boolean = true

    override fun usesLocalFiles(): Boolean = false

    override fun usesLocalFilePerTable(): Boolean = false

    // --- カタログ・スキーマ ---
    //
    // カタログは持たない。スキーマは単一の `main` を申告する（SQLite は `main.t` の
    // 修飾を DML・テーブル定義・索引定義で受け付ける）。ここを「非対応」と申告すると、
    // IDE がスキーマの列挙自体を行わずツリーが空になる。

    override fun supportsCatalogsInDataManipulation(): Boolean = false

    override fun supportsCatalogsInIndexDefinitions(): Boolean = false

    override fun supportsCatalogsInPrivilegeDefinitions(): Boolean = false

    override fun supportsCatalogsInProcedureCalls(): Boolean = false

    override fun supportsCatalogsInTableDefinitions(): Boolean = false

    override fun supportsSchemasInDataManipulation(): Boolean = true

    override fun supportsSchemasInIndexDefinitions(): Boolean = true

    override fun supportsSchemasInPrivilegeDefinitions(): Boolean = false

    override fun supportsSchemasInProcedureCalls(): Boolean = false

    override fun supportsSchemasInTableDefinitions(): Boolean = true

    // --- 手続き・高度な機能（D1 の HTTP API には無い） ---

    override fun supportsStoredProcedures(): Boolean = false

    override fun supportsStoredFunctionsUsingCallSyntax(): Boolean = false

    override fun supportsNamedParameters(): Boolean = false

    override fun supportsRefCursors(): Boolean = false

    override fun supportsSharding(): Boolean = false

    override fun supportsStatementPooling(): Boolean = false

    override fun supportsPositionedDelete(): Boolean = false

    override fun supportsPositionedUpdate(): Boolean = false

    override fun supportsSelectForUpdate(): Boolean = false

    override fun supportsMultipleResultSets(): Boolean = false

    override fun supportsMultipleOpenResults(): Boolean = false

    override fun locatorsUpdateCopy(): Boolean = false

    override fun doesMaxRowSizeIncludeBlobs(): Boolean = false

    // --- バッチと生成キー ---

    override fun supportsBatchUpdates(): Boolean = true

    override fun supportsGetGeneratedKeys(): Boolean = true

    /** 生成キーは実行時に明示的に要求したときだけ返す（[java.sql.Statement.RETURN_GENERATED_KEYS]）。 */
    override fun generatedKeyAlwaysReturned(): Boolean = false

    // --- トランザクション（D1 の HTTP API は接続をまたぐトランザクションを持たない） ---

    override fun supportsTransactions(): Boolean = false

    override fun supportsMultipleTransactions(): Boolean = false

    override fun supportsSavepoints(): Boolean = false

    override fun getDefaultTransactionIsolation(): Int = Connection.TRANSACTION_NONE

    override fun supportsTransactionIsolationLevel(level: Int): Boolean = level == Connection.TRANSACTION_NONE

    override fun supportsDataDefinitionAndDataManipulationTransactions(): Boolean = false

    override fun supportsDataManipulationTransactionsOnly(): Boolean = false

    override fun dataDefinitionCausesTransactionCommit(): Boolean = false

    override fun dataDefinitionIgnoredInTransactions(): Boolean = false

    override fun supportsOpenCursorsAcrossCommit(): Boolean = false

    override fun supportsOpenCursorsAcrossRollback(): Boolean = false

    override fun supportsOpenStatementsAcrossCommit(): Boolean = false

    override fun supportsOpenStatementsAcrossRollback(): Boolean = false

    override fun autoCommitFailureClosesAllResultSets(): Boolean = false

    // --- 結果集合（前方向・読み取り専用のみ） ---

    override fun supportsResultSetType(type: Int): Boolean = type == ResultSet.TYPE_FORWARD_ONLY

    override fun supportsResultSetConcurrency(type: Int, concurrency: Int): Boolean =
        type == ResultSet.TYPE_FORWARD_ONLY && concurrency == ResultSet.CONCUR_READ_ONLY

    override fun supportsResultSetHoldability(holdability: Int): Boolean =
        holdability == ResultSet.CLOSE_CURSORS_AT_COMMIT

    override fun getResultSetHoldability(): Int = ResultSet.CLOSE_CURSORS_AT_COMMIT

    override fun ownDeletesAreVisible(type: Int): Boolean = false

    override fun ownInsertsAreVisible(type: Int): Boolean = false

    override fun ownUpdatesAreVisible(type: Int): Boolean = false

    override fun othersDeletesAreVisible(type: Int): Boolean = false

    override fun othersInsertsAreVisible(type: Int): Boolean = false

    override fun othersUpdatesAreVisible(type: Int): Boolean = false

    override fun deletesAreDetected(type: Int): Boolean = false

    override fun insertsAreDetected(type: Int): Boolean = false

    override fun updatesAreDetected(type: Int): Boolean = false

    override fun getRowIdLifetime(): RowIdLifetime = RowIdLifetime.ROWID_UNSUPPORTED

    // --- 上限値（0 は「不明または上限なし」を意味する JDBC の約束） ---

    override fun getMaxBinaryLiteralLength(): Int = 0

    override fun getMaxCharLiteralLength(): Int = 0

    override fun getMaxColumnNameLength(): Int = 0

    override fun getMaxColumnsInGroupBy(): Int = 0

    override fun getMaxColumnsInIndex(): Int = 0

    override fun getMaxColumnsInOrderBy(): Int = 0

    override fun getMaxColumnsInSelect(): Int = 0

    override fun getMaxColumnsInTable(): Int = 0

    override fun getMaxConnections(): Int = 0

    override fun getMaxCursorNameLength(): Int = 0

    override fun getMaxIndexLength(): Int = 0

    override fun getMaxProcedureNameLength(): Int = 0

    override fun getMaxCatalogNameLength(): Int = 0

    override fun getMaxRowSize(): Int = 0

    override fun getMaxSchemaNameLength(): Int = 0

    override fun getMaxStatementLength(): Int = 0

    override fun getMaxStatements(): Int = 0

    override fun getMaxTableNameLength(): Int = 0

    override fun getMaxTablesInSelect(): Int = 0

    override fun getMaxUserNameLength(): Int = 0

    override fun getMaxLogicalLobSize(): Long = 0

    // --- JDBC 自体のバージョン ---

    override fun getJDBCMajorVersion(): Int = 4

    override fun getJDBCMinorVersion(): Int = 3

    override fun getSQLStateType(): Int = DatabaseMetaData.sqlStateSQL

    private companion object {

        /**
         * SQLite の予約語のうち、SQL:2003 に無いもの。
         * IDE のエディタが識別子のクォート要否を判断するのに使う。
         */
        const val SQLITE_KEYWORDS: String =
            "ABORT,ATTACH,AUTOINCREMENT,CONFLICT,DATABASE,DETACH,EXCLUSIVE,EXPLAIN,FAIL," +
                "GLOB,IF,INDEXED,INSTEAD,ISNULL,LIMIT,NOTNULL,OFFSET,PLAN,PRAGMA,QUERY," +
                "RAISE,REGEXP,REINDEX,RENAME,REPLACE,TEMP,VACUUM,VIRTUAL"
    }
}
