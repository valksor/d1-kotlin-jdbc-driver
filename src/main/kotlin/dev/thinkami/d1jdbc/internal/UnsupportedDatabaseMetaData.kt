package dev.thinkami.d1jdbc.internal

import java.sql.DatabaseMetaData

/** Delegate that rejects every [java.sql.DatabaseMetaData] method as unimplemented. */
object UnsupportedDatabaseMetaData : DatabaseMetaData {

    override fun allProceduresAreCallable(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "allProceduresAreCallable")

    override fun allTablesAreSelectable(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "allTablesAreSelectable")

    override fun autoCommitFailureClosesAllResultSets(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "autoCommitFailureClosesAllResultSets")

    override fun dataDefinitionCausesTransactionCommit(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "dataDefinitionCausesTransactionCommit")

    override fun dataDefinitionIgnoredInTransactions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "dataDefinitionIgnoredInTransactions")

    override fun deletesAreDetected(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "deletesAreDetected")

    override fun doesMaxRowSizeIncludeBlobs(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "doesMaxRowSizeIncludeBlobs")

    override fun generatedKeyAlwaysReturned(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "generatedKeyAlwaysReturned")

    override fun getAttributes(p0: String?, p1: String?, p2: String?, p3: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getAttributes")

    override fun getBestRowIdentifier(p0: String?, p1: String?, p2: String?, p3: Int, p4: Boolean): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getBestRowIdentifier")

    override fun getCatalogSeparator(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getCatalogSeparator")

    override fun getCatalogTerm(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getCatalogTerm")

    override fun getCatalogs(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getCatalogs")

    override fun getClientInfoProperties(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getClientInfoProperties")

    override fun getColumnPrivileges(p0: String?, p1: String?, p2: String?, p3: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getColumnPrivileges")

    override fun getColumns(p0: String?, p1: String?, p2: String?, p3: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getColumns")

    override fun getConnection(): java.sql.Connection? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getConnection")

    override fun getCrossReference(p0: String?, p1: String?, p2: String?, p3: String?, p4: String?, p5: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getCrossReference")

    override fun getDatabaseMajorVersion(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDatabaseMajorVersion")

    override fun getDatabaseMinorVersion(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDatabaseMinorVersion")

    override fun getDatabaseProductName(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDatabaseProductName")

    override fun getDatabaseProductVersion(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDatabaseProductVersion")

    override fun getDefaultTransactionIsolation(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDefaultTransactionIsolation")

    override fun getDriverMajorVersion(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDriverMajorVersion")

    override fun getDriverMinorVersion(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDriverMinorVersion")

    override fun getDriverName(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDriverName")

    override fun getDriverVersion(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getDriverVersion")

    override fun getExportedKeys(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getExportedKeys")

    override fun getExtraNameCharacters(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getExtraNameCharacters")

    override fun getFunctionColumns(p0: String?, p1: String?, p2: String?, p3: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getFunctionColumns")

    override fun getFunctions(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getFunctions")

    override fun getIdentifierQuoteString(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getIdentifierQuoteString")

    override fun getImportedKeys(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getImportedKeys")

    override fun getIndexInfo(p0: String?, p1: String?, p2: String?, p3: Boolean, p4: Boolean): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getIndexInfo")

    override fun getJDBCMajorVersion(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getJDBCMajorVersion")

    override fun getJDBCMinorVersion(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getJDBCMinorVersion")

    override fun getMaxBinaryLiteralLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxBinaryLiteralLength")

    override fun getMaxCatalogNameLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxCatalogNameLength")

    override fun getMaxCharLiteralLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxCharLiteralLength")

    override fun getMaxColumnNameLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxColumnNameLength")

    override fun getMaxColumnsInGroupBy(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxColumnsInGroupBy")

    override fun getMaxColumnsInIndex(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxColumnsInIndex")

    override fun getMaxColumnsInOrderBy(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxColumnsInOrderBy")

    override fun getMaxColumnsInSelect(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxColumnsInSelect")

    override fun getMaxColumnsInTable(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxColumnsInTable")

    override fun getMaxConnections(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxConnections")

    override fun getMaxCursorNameLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxCursorNameLength")

    override fun getMaxIndexLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxIndexLength")

    override fun getMaxProcedureNameLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxProcedureNameLength")

    override fun getMaxRowSize(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxRowSize")

    override fun getMaxSchemaNameLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxSchemaNameLength")

    override fun getMaxStatementLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxStatementLength")

    override fun getMaxStatements(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxStatements")

    override fun getMaxTableNameLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxTableNameLength")

    override fun getMaxTablesInSelect(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxTablesInSelect")

    override fun getMaxUserNameLength(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getMaxUserNameLength")

    override fun getNumericFunctions(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getNumericFunctions")

    override fun getPrimaryKeys(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getPrimaryKeys")

    override fun getProcedureColumns(p0: String?, p1: String?, p2: String?, p3: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getProcedureColumns")

    override fun getProcedureTerm(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getProcedureTerm")

    override fun getProcedures(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getProcedures")

    override fun getPseudoColumns(p0: String?, p1: String?, p2: String?, p3: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getPseudoColumns")

    override fun getResultSetHoldability(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getResultSetHoldability")

    override fun getRowIdLifetime(): java.sql.RowIdLifetime? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getRowIdLifetime")

    override fun getSQLKeywords(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSQLKeywords")

    override fun getSQLStateType(): Int =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSQLStateType")

    override fun getSchemaTerm(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSchemaTerm")

    override fun getSchemas(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSchemas")

    override fun getSchemas(p0: String?, p1: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSchemas")

    override fun getSearchStringEscape(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSearchStringEscape")

    override fun getStringFunctions(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getStringFunctions")

    override fun getSuperTables(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSuperTables")

    override fun getSuperTypes(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSuperTypes")

    override fun getSystemFunctions(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getSystemFunctions")

    override fun getTablePrivileges(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getTablePrivileges")

    override fun getTableTypes(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getTableTypes")

    override fun getTables(p0: String?, p1: String?, p2: String?, p3: Array<String?>?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getTables")

    override fun getTimeDateFunctions(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getTimeDateFunctions")

    override fun getTypeInfo(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getTypeInfo")

    override fun getUDTs(p0: String?, p1: String?, p2: String?, p3: IntArray?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getUDTs")

    override fun getURL(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getURL")

    override fun getUserName(): String? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getUserName")

    override fun getVersionColumns(p0: String?, p1: String?, p2: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "getVersionColumns")

    override fun insertsAreDetected(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "insertsAreDetected")

    override fun isCatalogAtStart(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "isCatalogAtStart")

    override fun isReadOnly(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "isReadOnly")

    override fun locatorsUpdateCopy(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "locatorsUpdateCopy")

    override fun nullPlusNonNullIsNull(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "nullPlusNonNullIsNull")

    override fun nullsAreSortedAtEnd(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "nullsAreSortedAtEnd")

    override fun nullsAreSortedAtStart(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "nullsAreSortedAtStart")

    override fun nullsAreSortedHigh(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "nullsAreSortedHigh")

    override fun nullsAreSortedLow(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "nullsAreSortedLow")

    override fun othersDeletesAreVisible(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "othersDeletesAreVisible")

    override fun othersInsertsAreVisible(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "othersInsertsAreVisible")

    override fun othersUpdatesAreVisible(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "othersUpdatesAreVisible")

    override fun ownDeletesAreVisible(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "ownDeletesAreVisible")

    override fun ownInsertsAreVisible(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "ownInsertsAreVisible")

    override fun ownUpdatesAreVisible(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "ownUpdatesAreVisible")

    override fun storesLowerCaseIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "storesLowerCaseIdentifiers")

    override fun storesLowerCaseQuotedIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "storesLowerCaseQuotedIdentifiers")

    override fun storesMixedCaseIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "storesMixedCaseIdentifiers")

    override fun storesMixedCaseQuotedIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "storesMixedCaseQuotedIdentifiers")

    override fun storesUpperCaseIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "storesUpperCaseIdentifiers")

    override fun storesUpperCaseQuotedIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "storesUpperCaseQuotedIdentifiers")

    override fun supportsANSI92EntryLevelSQL(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsANSI92EntryLevelSQL")

    override fun supportsANSI92FullSQL(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsANSI92FullSQL")

    override fun supportsANSI92IntermediateSQL(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsANSI92IntermediateSQL")

    override fun supportsAlterTableWithAddColumn(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsAlterTableWithAddColumn")

    override fun supportsAlterTableWithDropColumn(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsAlterTableWithDropColumn")

    override fun supportsBatchUpdates(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsBatchUpdates")

    override fun supportsCatalogsInDataManipulation(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsCatalogsInDataManipulation")

    override fun supportsCatalogsInIndexDefinitions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsCatalogsInIndexDefinitions")

    override fun supportsCatalogsInPrivilegeDefinitions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsCatalogsInPrivilegeDefinitions")

    override fun supportsCatalogsInProcedureCalls(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsCatalogsInProcedureCalls")

    override fun supportsCatalogsInTableDefinitions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsCatalogsInTableDefinitions")

    override fun supportsColumnAliasing(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsColumnAliasing")

    override fun supportsConvert(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsConvert")

    override fun supportsConvert(p0: Int, p1: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsConvert")

    override fun supportsCoreSQLGrammar(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsCoreSQLGrammar")

    override fun supportsCorrelatedSubqueries(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsCorrelatedSubqueries")

    override fun supportsDataDefinitionAndDataManipulationTransactions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsDataDefinitionAndDataManipulationTransactions")

    override fun supportsDataManipulationTransactionsOnly(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsDataManipulationTransactionsOnly")

    override fun supportsDifferentTableCorrelationNames(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsDifferentTableCorrelationNames")

    override fun supportsExpressionsInOrderBy(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsExpressionsInOrderBy")

    override fun supportsExtendedSQLGrammar(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsExtendedSQLGrammar")

    override fun supportsFullOuterJoins(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsFullOuterJoins")

    override fun supportsGetGeneratedKeys(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsGetGeneratedKeys")

    override fun supportsGroupBy(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsGroupBy")

    override fun supportsGroupByBeyondSelect(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsGroupByBeyondSelect")

    override fun supportsGroupByUnrelated(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsGroupByUnrelated")

    override fun supportsIntegrityEnhancementFacility(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsIntegrityEnhancementFacility")

    override fun supportsLikeEscapeClause(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsLikeEscapeClause")

    override fun supportsLimitedOuterJoins(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsLimitedOuterJoins")

    override fun supportsMinimumSQLGrammar(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsMinimumSQLGrammar")

    override fun supportsMixedCaseIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsMixedCaseIdentifiers")

    override fun supportsMixedCaseQuotedIdentifiers(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsMixedCaseQuotedIdentifiers")

    override fun supportsMultipleOpenResults(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsMultipleOpenResults")

    override fun supportsMultipleResultSets(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsMultipleResultSets")

    override fun supportsMultipleTransactions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsMultipleTransactions")

    override fun supportsNamedParameters(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsNamedParameters")

    override fun supportsNonNullableColumns(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsNonNullableColumns")

    override fun supportsOpenCursorsAcrossCommit(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsOpenCursorsAcrossCommit")

    override fun supportsOpenCursorsAcrossRollback(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsOpenCursorsAcrossRollback")

    override fun supportsOpenStatementsAcrossCommit(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsOpenStatementsAcrossCommit")

    override fun supportsOpenStatementsAcrossRollback(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsOpenStatementsAcrossRollback")

    override fun supportsOrderByUnrelated(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsOrderByUnrelated")

    override fun supportsOuterJoins(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsOuterJoins")

    override fun supportsPositionedDelete(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsPositionedDelete")

    override fun supportsPositionedUpdate(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsPositionedUpdate")

    override fun supportsResultSetConcurrency(p0: Int, p1: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsResultSetConcurrency")

    override fun supportsResultSetHoldability(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsResultSetHoldability")

    override fun supportsResultSetType(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsResultSetType")

    override fun supportsSavepoints(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSavepoints")

    override fun supportsSchemasInDataManipulation(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSchemasInDataManipulation")

    override fun supportsSchemasInIndexDefinitions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSchemasInIndexDefinitions")

    override fun supportsSchemasInPrivilegeDefinitions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSchemasInPrivilegeDefinitions")

    override fun supportsSchemasInProcedureCalls(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSchemasInProcedureCalls")

    override fun supportsSchemasInTableDefinitions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSchemasInTableDefinitions")

    override fun supportsSelectForUpdate(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSelectForUpdate")

    override fun supportsStatementPooling(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsStatementPooling")

    override fun supportsStoredFunctionsUsingCallSyntax(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsStoredFunctionsUsingCallSyntax")

    override fun supportsStoredProcedures(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsStoredProcedures")

    override fun supportsSubqueriesInComparisons(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSubqueriesInComparisons")

    override fun supportsSubqueriesInExists(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSubqueriesInExists")

    override fun supportsSubqueriesInIns(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSubqueriesInIns")

    override fun supportsSubqueriesInQuantifieds(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsSubqueriesInQuantifieds")

    override fun supportsTableCorrelationNames(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsTableCorrelationNames")

    override fun supportsTransactionIsolationLevel(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsTransactionIsolationLevel")

    override fun supportsTransactions(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsTransactions")

    override fun supportsUnion(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsUnion")

    override fun supportsUnionAll(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "supportsUnionAll")

    override fun updatesAreDetected(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "updatesAreDetected")

    override fun usesLocalFilePerTable(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "usesLocalFilePerTable")

    override fun usesLocalFiles(): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "usesLocalFiles")

    override fun isWrapperFor(p0: Class<*>?): Boolean =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "isWrapperFor")

    override fun <T> unwrap(p0: Class<T>?): T =
        throw D1Exceptions.unsupported("java.sql.DatabaseMetaData", "unwrap")
}
