package dev.thinkami.d1jdbc.internal

import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet
import java.sql.RowIdLifetime

/**
 * Base that answers only capability questions: SQL dialect, identifier handling, and limits.
 *
 * JetBrains IDEs call many of these around introspection. A single
 * `SQLFeatureNotSupportedException` stops loading right there, so returning correct values for
 * D1 (SQLite) across the board comes first. Values reflect actual D1 behavior; unknown ones use
 * what JDBC defines as "unknown" (for example a limit of 0).
 *
 * Queries that need a connection, such as schema listings, are handled by
 * [dev.thinkami.d1jdbc.D1DatabaseMetaData]. This class holds no connection.
 */
abstract class SqliteMetaDataDefaults internal constructor() : DatabaseMetaData by UnsupportedDatabaseMetaData {

    // --- Identifiers and vocabulary ---

    override fun getIdentifierQuoteString(): String = "\""

    override fun getSearchStringEscape(): String = "\\"

    override fun getExtraNameCharacters(): String = ""

    override fun getCatalogSeparator(): String = "."

    override fun getCatalogTerm(): String = "catalog"

    override fun getSchemaTerm(): String = "schema"

    override fun getProcedureTerm(): String = "procedure"

    override fun isCatalogAtStart(): Boolean = true

    /** SQLite preserves identifier case but compares case-insensitively. */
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

    // --- SQL grammar support ---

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

    // --- Catalogs and schemas ---
    //
    // No catalogs. A single schema `main` is reported (SQLite accepts the `main.t` qualifier
    // in DML, table definitions, and index definitions). Reporting "unsupported" here makes
    // the IDE skip schema listing altogether, leaving the tree empty.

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

    // --- Procedures and advanced features (absent from the D1 HTTP API) ---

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

    // --- Batches and generated keys ---

    override fun supportsBatchUpdates(): Boolean = true

    override fun supportsGetGeneratedKeys(): Boolean = true

    /** Generated keys are returned only when explicitly requested at execution ([java.sql.Statement.RETURN_GENERATED_KEYS]). */
    override fun generatedKeyAlwaysReturned(): Boolean = false

    // --- Transactions (the D1 HTTP API has no transactions spanning connections) ---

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

    // --- Result sets (forward-only and read-only only) ---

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

    // --- Limits (by JDBC convention, 0 means unknown or unlimited) ---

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

    // --- Version of JDBC itself ---

    override fun getJDBCMajorVersion(): Int = 4

    override fun getJDBCMinorVersion(): Int = 3

    override fun getSQLStateType(): Int = DatabaseMetaData.sqlStateSQL

    private companion object {

        /**
         * SQLite reserved words that are not in SQL:2003.
         * IDE editors use this to decide whether identifiers need quoting.
         */
        const val SQLITE_KEYWORDS: String =
            "ABORT,ATTACH,AUTOINCREMENT,CONFLICT,DATABASE,DETACH,EXCLUSIVE,EXPLAIN,FAIL," +
                "GLOB,IF,INDEXED,INSTEAD,ISNULL,LIMIT,NOTNULL,OFFSET,PLAN,PRAGMA,QUERY," +
                "RAISE,REGEXP,REINDEX,RENAME,REPLACE,TEMP,VACUUM,VIRTUAL"
    }
}
