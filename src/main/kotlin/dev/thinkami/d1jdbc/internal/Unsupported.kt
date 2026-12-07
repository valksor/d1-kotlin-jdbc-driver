package dev.thinkami.d1jdbc.internal

import java.sql.Connection
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.Statement

/*
 * Defines, for each JDBC interface, a delegate in which every method is unimplemented.
 *
 * Implementation classes (D1Connection etc.) delegate to these with `by` and override only
 * supported methods. The class body alone then shows what is implemented, and a missing method
 * can never silently return null or 0 (change B design.md D6).
 *
 * The contents are mechanical boilerplate, so parameters are p0, p1, ...; meaningful names are
 * given in the implementation classes. The exceptions are methods where the JDK behavior suffices
 * (the no-op hints beginRequest / endRequest and the enquote utilities), which keep the JDK default.
 */
/** Delegate that rejects every [java.sql.Connection] method as unimplemented. */
object UnsupportedConnection : Connection {

    override fun abort(p0: java.util.concurrent.Executor?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "abort")

    override fun clearWarnings() =
        throw D1Exceptions.unsupported("java.sql.Connection", "clearWarnings")

    override fun close() =
        throw D1Exceptions.unsupported("java.sql.Connection", "close")

    override fun commit() =
        throw D1Exceptions.unsupported("java.sql.Connection", "commit")

    override fun createArrayOf(p0: String?, p1: Array<Any?>?): java.sql.Array? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createArrayOf")

    override fun createBlob(): java.sql.Blob? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createBlob")

    override fun createClob(): java.sql.Clob? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createClob")

    override fun createNClob(): java.sql.NClob? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createNClob")

    override fun createSQLXML(): java.sql.SQLXML? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createSQLXML")

    override fun createStatement(): java.sql.Statement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createStatement")

    override fun createStatement(p0: Int, p1: Int, p2: Int): java.sql.Statement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createStatement")

    override fun createStatement(p0: Int, p1: Int): java.sql.Statement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createStatement")

    override fun createStruct(p0: String?, p1: Array<Any?>?): java.sql.Struct? =
        throw D1Exceptions.unsupported("java.sql.Connection", "createStruct")

    override fun getAutoCommit(): Boolean =
        throw D1Exceptions.unsupported("java.sql.Connection", "getAutoCommit")

    override fun getCatalog(): String? =
        throw D1Exceptions.unsupported("java.sql.Connection", "getCatalog")

    override fun getClientInfo(): java.util.Properties? =
        throw D1Exceptions.unsupported("java.sql.Connection", "getClientInfo")

    override fun getClientInfo(p0: String?): String? =
        throw D1Exceptions.unsupported("java.sql.Connection", "getClientInfo")

    override fun getHoldability(): Int =
        throw D1Exceptions.unsupported("java.sql.Connection", "getHoldability")

    override fun getMetaData(): java.sql.DatabaseMetaData? =
        throw D1Exceptions.unsupported("java.sql.Connection", "getMetaData")

    override fun getNetworkTimeout(): Int =
        throw D1Exceptions.unsupported("java.sql.Connection", "getNetworkTimeout")

    override fun getSchema(): String? =
        throw D1Exceptions.unsupported("java.sql.Connection", "getSchema")

    override fun getTransactionIsolation(): Int =
        throw D1Exceptions.unsupported("java.sql.Connection", "getTransactionIsolation")

    override fun getTypeMap(): MutableMap<String, Class<*>>? =
        throw D1Exceptions.unsupported("java.sql.Connection", "getTypeMap")

    override fun getWarnings(): java.sql.SQLWarning? =
        throw D1Exceptions.unsupported("java.sql.Connection", "getWarnings")

    override fun isClosed(): Boolean =
        throw D1Exceptions.unsupported("java.sql.Connection", "isClosed")

    override fun isReadOnly(): Boolean =
        throw D1Exceptions.unsupported("java.sql.Connection", "isReadOnly")

    override fun isValid(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.Connection", "isValid")

    override fun isWrapperFor(p0: Class<*>?): Boolean =
        throw D1Exceptions.unsupported("java.sql.Connection", "isWrapperFor")

    override fun nativeSQL(p0: String?): String? =
        throw D1Exceptions.unsupported("java.sql.Connection", "nativeSQL")

    override fun prepareCall(p0: String?, p1: Int, p2: Int, p3: Int): java.sql.CallableStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareCall")

    override fun prepareCall(p0: String?, p1: Int, p2: Int): java.sql.CallableStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareCall")

    override fun prepareCall(p0: String?): java.sql.CallableStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareCall")

    override fun prepareStatement(p0: String?, p1: IntArray?): java.sql.PreparedStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

    override fun prepareStatement(p0: String?, p1: Array<String>?): java.sql.PreparedStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

    override fun prepareStatement(p0: String?, p1: Int, p2: Int, p3: Int): java.sql.PreparedStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

    override fun prepareStatement(p0: String?, p1: Int, p2: Int): java.sql.PreparedStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

    override fun prepareStatement(p0: String?, p1: Int): java.sql.PreparedStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

    override fun prepareStatement(p0: String?): java.sql.PreparedStatement? =
        throw D1Exceptions.unsupported("java.sql.Connection", "prepareStatement")

    override fun releaseSavepoint(p0: java.sql.Savepoint?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "releaseSavepoint")

    override fun rollback() =
        throw D1Exceptions.unsupported("java.sql.Connection", "rollback")

    override fun rollback(p0: java.sql.Savepoint?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "rollback")

    override fun setAutoCommit(p0: Boolean) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setAutoCommit")

    override fun setCatalog(p0: String?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setCatalog")

    override fun setClientInfo(p0: String?, p1: String?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setClientInfo")

    override fun setClientInfo(p0: java.util.Properties?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setClientInfo")

    override fun setHoldability(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setHoldability")

    override fun setNetworkTimeout(p0: java.util.concurrent.Executor?, p1: Int) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setNetworkTimeout")

    override fun setReadOnly(p0: Boolean) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setReadOnly")

    override fun setSavepoint(): java.sql.Savepoint? =
        throw D1Exceptions.unsupported("java.sql.Connection", "setSavepoint")

    override fun setSavepoint(p0: String?): java.sql.Savepoint? =
        throw D1Exceptions.unsupported("java.sql.Connection", "setSavepoint")

    override fun setSchema(p0: String?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setSchema")

    override fun setShardingKey(p0: java.sql.ShardingKey?, p1: java.sql.ShardingKey?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setShardingKey")

    override fun setShardingKey(p0: java.sql.ShardingKey?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setShardingKey")

    override fun setShardingKeyIfValid(p0: java.sql.ShardingKey?, p1: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.Connection", "setShardingKeyIfValid")

    override fun setShardingKeyIfValid(p0: java.sql.ShardingKey?, p1: java.sql.ShardingKey?, p2: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.Connection", "setShardingKeyIfValid")

    override fun setTransactionIsolation(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setTransactionIsolation")

    override fun setTypeMap(p0: MutableMap<String, Class<*>>?) =
        throw D1Exceptions.unsupported("java.sql.Connection", "setTypeMap")

    override fun <T> unwrap(p0: Class<T>?): T =
        throw D1Exceptions.unsupported("java.sql.Connection", "unwrap")

}

/** Delegate that rejects every [java.sql.Statement] method as unimplemented. */
object UnsupportedStatement : Statement {

    override fun addBatch(p0: String?) =
        throw D1Exceptions.unsupported("java.sql.Statement", "addBatch")

    override fun cancel() =
        throw D1Exceptions.unsupported("java.sql.Statement", "cancel")

    override fun clearBatch() =
        throw D1Exceptions.unsupported("java.sql.Statement", "clearBatch")

    override fun clearWarnings() =
        throw D1Exceptions.unsupported("java.sql.Statement", "clearWarnings")

    override fun close() =
        throw D1Exceptions.unsupported("java.sql.Statement", "close")

    override fun closeOnCompletion() =
        throw D1Exceptions.unsupported("java.sql.Statement", "closeOnCompletion")

    override fun execute(p0: String?, p1: IntArray?): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "execute")

    override fun execute(p0: String?, p1: Array<String>?): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "execute")

    override fun execute(p0: String?, p1: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "execute")

    override fun execute(p0: String?): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "execute")

    override fun executeBatch(): IntArray? =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeBatch")

    override fun executeLargeBatch(): LongArray? =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeLargeBatch")

    override fun executeLargeUpdate(p0: String?, p1: IntArray?): Long =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeLargeUpdate")

    override fun executeLargeUpdate(p0: String?, p1: Array<String>?): Long =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeLargeUpdate")

    override fun executeLargeUpdate(p0: String?, p1: Int): Long =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeLargeUpdate")

    override fun executeLargeUpdate(p0: String?): Long =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeLargeUpdate")

    override fun executeQuery(p0: String?): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeQuery")

    override fun executeUpdate(p0: String?, p1: IntArray?): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeUpdate")

    override fun executeUpdate(p0: String?, p1: Array<String>?): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeUpdate")

    override fun executeUpdate(p0: String?, p1: Int): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeUpdate")

    override fun executeUpdate(p0: String?): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "executeUpdate")

    override fun getConnection(): java.sql.Connection? =
        throw D1Exceptions.unsupported("java.sql.Statement", "getConnection")

    override fun getFetchDirection(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getFetchDirection")

    override fun getFetchSize(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getFetchSize")

    override fun getGeneratedKeys(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.Statement", "getGeneratedKeys")

    override fun getLargeMaxRows(): Long =
        throw D1Exceptions.unsupported("java.sql.Statement", "getLargeMaxRows")

    override fun getLargeUpdateCount(): Long =
        throw D1Exceptions.unsupported("java.sql.Statement", "getLargeUpdateCount")

    override fun getMaxFieldSize(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getMaxFieldSize")

    override fun getMaxRows(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getMaxRows")

    override fun getMoreResults(): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "getMoreResults")

    override fun getMoreResults(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "getMoreResults")

    override fun getQueryTimeout(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getQueryTimeout")

    override fun getResultSet(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.Statement", "getResultSet")

    override fun getResultSetConcurrency(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getResultSetConcurrency")

    override fun getResultSetHoldability(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getResultSetHoldability")

    override fun getResultSetType(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getResultSetType")

    override fun getUpdateCount(): Int =
        throw D1Exceptions.unsupported("java.sql.Statement", "getUpdateCount")

    override fun getWarnings(): java.sql.SQLWarning? =
        throw D1Exceptions.unsupported("java.sql.Statement", "getWarnings")

    override fun isCloseOnCompletion(): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "isCloseOnCompletion")

    override fun isClosed(): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "isClosed")

    override fun isPoolable(): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "isPoolable")

    override fun isWrapperFor(p0: Class<*>?): Boolean =
        throw D1Exceptions.unsupported("java.sql.Statement", "isWrapperFor")

    override fun setCursorName(p0: String?) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setCursorName")

    override fun setEscapeProcessing(p0: Boolean) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setEscapeProcessing")

    override fun setFetchDirection(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setFetchDirection")

    override fun setFetchSize(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setFetchSize")

    override fun setLargeMaxRows(p0: Long) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setLargeMaxRows")

    override fun setMaxFieldSize(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setMaxFieldSize")

    override fun setMaxRows(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setMaxRows")

    override fun setPoolable(p0: Boolean) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setPoolable")

    override fun setQueryTimeout(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.Statement", "setQueryTimeout")

    override fun <T> unwrap(p0: Class<T>?): T =
        throw D1Exceptions.unsupported("java.sql.Statement", "unwrap")

}

/** Delegate that rejects every [java.sql.ResultSet] method as unimplemented. */
object UnsupportedResultSet : ResultSet {

    override fun absolute(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "absolute")

    override fun afterLast() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "afterLast")

    override fun beforeFirst() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "beforeFirst")

    override fun cancelRowUpdates() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "cancelRowUpdates")

    override fun clearWarnings() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "clearWarnings")

    override fun close() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "close")

    override fun deleteRow() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "deleteRow")

    override fun findColumn(p0: String?): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "findColumn")

    override fun first(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "first")

    override fun getArray(p0: String?): java.sql.Array? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getArray")

    override fun getArray(p0: Int): java.sql.Array? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getArray")

    override fun getAsciiStream(p0: String?): java.io.InputStream? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getAsciiStream")

    override fun getAsciiStream(p0: Int): java.io.InputStream? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getAsciiStream")

    override fun getBigDecimal(p0: String?, p1: Int): java.math.BigDecimal? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBigDecimal")

    override fun getBigDecimal(p0: String?): java.math.BigDecimal? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBigDecimal")

    override fun getBigDecimal(p0: Int, p1: Int): java.math.BigDecimal? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBigDecimal")

    override fun getBigDecimal(p0: Int): java.math.BigDecimal? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBigDecimal")

    override fun getBinaryStream(p0: String?): java.io.InputStream? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBinaryStream")

    override fun getBinaryStream(p0: Int): java.io.InputStream? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBinaryStream")

    override fun getBlob(p0: String?): java.sql.Blob? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBlob")

    override fun getBlob(p0: Int): java.sql.Blob? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBlob")

    override fun getBoolean(p0: String?): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBoolean")

    override fun getBoolean(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBoolean")

    override fun getByte(p0: String?): Byte =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getByte")

    override fun getByte(p0: Int): Byte =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getByte")

    override fun getBytes(p0: String?): ByteArray? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBytes")

    override fun getBytes(p0: Int): ByteArray? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getBytes")

    override fun getCharacterStream(p0: String?): java.io.Reader? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getCharacterStream")

    override fun getCharacterStream(p0: Int): java.io.Reader? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getCharacterStream")

    override fun getClob(p0: String?): java.sql.Clob? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getClob")

    override fun getClob(p0: Int): java.sql.Clob? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getClob")

    override fun getConcurrency(): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getConcurrency")

    override fun getCursorName(): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getCursorName")

    override fun getDate(p0: String?, p1: java.util.Calendar?): java.sql.Date? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getDate")

    override fun getDate(p0: String?): java.sql.Date? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getDate")

    override fun getDate(p0: Int, p1: java.util.Calendar?): java.sql.Date? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getDate")

    override fun getDate(p0: Int): java.sql.Date? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getDate")

    override fun getDouble(p0: String?): Double =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getDouble")

    override fun getDouble(p0: Int): Double =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getDouble")

    override fun getFetchDirection(): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getFetchDirection")

    override fun getFetchSize(): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getFetchSize")

    override fun getFloat(p0: String?): Float =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getFloat")

    override fun getFloat(p0: Int): Float =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getFloat")

    override fun getHoldability(): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getHoldability")

    override fun getInt(p0: String?): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getInt")

    override fun getInt(p0: Int): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getInt")

    override fun getLong(p0: String?): Long =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getLong")

    override fun getLong(p0: Int): Long =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getLong")

    override fun getMetaData(): java.sql.ResultSetMetaData? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getMetaData")

    override fun getNCharacterStream(p0: String?): java.io.Reader? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getNCharacterStream")

    override fun getNCharacterStream(p0: Int): java.io.Reader? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getNCharacterStream")

    override fun getNClob(p0: String?): java.sql.NClob? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getNClob")

    override fun getNClob(p0: Int): java.sql.NClob? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getNClob")

    override fun getNString(p0: String?): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getNString")

    override fun getNString(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getNString")

    override fun <T> getObject(p0: String?, p1: Class<T>?): T =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getObject")

    override fun getObject(p0: String?, p1: MutableMap<String, Class<*>>?): Any? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getObject")

    override fun getObject(p0: String?): Any? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getObject")

    override fun <T> getObject(p0: Int, p1: Class<T>?): T =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getObject")

    override fun getObject(p0: Int, p1: MutableMap<String, Class<*>>?): Any? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getObject")

    override fun getObject(p0: Int): Any? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getObject")

    override fun getRef(p0: String?): java.sql.Ref? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getRef")

    override fun getRef(p0: Int): java.sql.Ref? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getRef")

    override fun getRow(): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getRow")

    override fun getRowId(p0: String?): java.sql.RowId? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getRowId")

    override fun getRowId(p0: Int): java.sql.RowId? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getRowId")

    override fun getSQLXML(p0: String?): java.sql.SQLXML? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getSQLXML")

    override fun getSQLXML(p0: Int): java.sql.SQLXML? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getSQLXML")

    override fun getShort(p0: String?): Short =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getShort")

    override fun getShort(p0: Int): Short =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getShort")

    override fun getStatement(): java.sql.Statement? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getStatement")

    override fun getString(p0: String?): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getString")

    override fun getString(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getString")

    override fun getTime(p0: String?, p1: java.util.Calendar?): java.sql.Time? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTime")

    override fun getTime(p0: String?): java.sql.Time? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTime")

    override fun getTime(p0: Int, p1: java.util.Calendar?): java.sql.Time? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTime")

    override fun getTime(p0: Int): java.sql.Time? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTime")

    override fun getTimestamp(p0: String?, p1: java.util.Calendar?): java.sql.Timestamp? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTimestamp")

    override fun getTimestamp(p0: String?): java.sql.Timestamp? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTimestamp")

    override fun getTimestamp(p0: Int, p1: java.util.Calendar?): java.sql.Timestamp? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTimestamp")

    override fun getTimestamp(p0: Int): java.sql.Timestamp? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getTimestamp")

    override fun getType(): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getType")

    override fun getURL(p0: String?): java.net.URL? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getURL")

    override fun getURL(p0: Int): java.net.URL? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getURL")

    override fun getUnicodeStream(p0: String?): java.io.InputStream? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getUnicodeStream")

    override fun getUnicodeStream(p0: Int): java.io.InputStream? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getUnicodeStream")

    override fun getWarnings(): java.sql.SQLWarning? =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "getWarnings")

    override fun insertRow() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "insertRow")

    override fun isAfterLast(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "isAfterLast")

    override fun isBeforeFirst(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "isBeforeFirst")

    override fun isClosed(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "isClosed")

    override fun isFirst(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "isFirst")

    override fun isLast(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "isLast")

    override fun isWrapperFor(p0: Class<*>?): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "isWrapperFor")

    override fun last(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "last")

    override fun moveToCurrentRow() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "moveToCurrentRow")

    override fun moveToInsertRow() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "moveToInsertRow")

    override fun next(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "next")

    override fun previous(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "previous")

    override fun refreshRow() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "refreshRow")

    override fun relative(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "relative")

    override fun rowDeleted(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "rowDeleted")

    override fun rowInserted(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "rowInserted")

    override fun rowUpdated(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "rowUpdated")

    override fun setFetchDirection(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "setFetchDirection")

    override fun setFetchSize(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "setFetchSize")

    override fun <T> unwrap(p0: Class<T>?): T =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "unwrap")

    override fun updateArray(p0: String?, p1: java.sql.Array?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateArray")

    override fun updateArray(p0: Int, p1: java.sql.Array?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateArray")

    override fun updateAsciiStream(p0: String?, p1: java.io.InputStream?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateAsciiStream")

    override fun updateAsciiStream(p0: String?, p1: java.io.InputStream?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateAsciiStream")

    override fun updateAsciiStream(p0: String?, p1: java.io.InputStream?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateAsciiStream")

    override fun updateAsciiStream(p0: Int, p1: java.io.InputStream?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateAsciiStream")

    override fun updateAsciiStream(p0: Int, p1: java.io.InputStream?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateAsciiStream")

    override fun updateAsciiStream(p0: Int, p1: java.io.InputStream?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateAsciiStream")

    override fun updateBigDecimal(p0: String?, p1: java.math.BigDecimal?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBigDecimal")

    override fun updateBigDecimal(p0: Int, p1: java.math.BigDecimal?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBigDecimal")

    override fun updateBinaryStream(p0: String?, p1: java.io.InputStream?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBinaryStream")

    override fun updateBinaryStream(p0: String?, p1: java.io.InputStream?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBinaryStream")

    override fun updateBinaryStream(p0: String?, p1: java.io.InputStream?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBinaryStream")

    override fun updateBinaryStream(p0: Int, p1: java.io.InputStream?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBinaryStream")

    override fun updateBinaryStream(p0: Int, p1: java.io.InputStream?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBinaryStream")

    override fun updateBinaryStream(p0: Int, p1: java.io.InputStream?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBinaryStream")

    override fun updateBlob(p0: String?, p1: java.io.InputStream?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBlob")

    override fun updateBlob(p0: String?, p1: java.io.InputStream?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBlob")

    override fun updateBlob(p0: String?, p1: java.sql.Blob?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBlob")

    override fun updateBlob(p0: Int, p1: java.io.InputStream?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBlob")

    override fun updateBlob(p0: Int, p1: java.io.InputStream?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBlob")

    override fun updateBlob(p0: Int, p1: java.sql.Blob?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBlob")

    override fun updateBoolean(p0: String?, p1: Boolean) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBoolean")

    override fun updateBoolean(p0: Int, p1: Boolean) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBoolean")

    override fun updateByte(p0: String?, p1: Byte) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateByte")

    override fun updateByte(p0: Int, p1: Byte) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateByte")

    override fun updateBytes(p0: String?, p1: ByteArray?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBytes")

    override fun updateBytes(p0: Int, p1: ByteArray?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateBytes")

    override fun updateCharacterStream(p0: String?, p1: java.io.Reader?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateCharacterStream")

    override fun updateCharacterStream(p0: String?, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateCharacterStream")

    override fun updateCharacterStream(p0: String?, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateCharacterStream")

    override fun updateCharacterStream(p0: Int, p1: java.io.Reader?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateCharacterStream")

    override fun updateCharacterStream(p0: Int, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateCharacterStream")

    override fun updateCharacterStream(p0: Int, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateCharacterStream")

    override fun updateClob(p0: String?, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateClob")

    override fun updateClob(p0: String?, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateClob")

    override fun updateClob(p0: String?, p1: java.sql.Clob?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateClob")

    override fun updateClob(p0: Int, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateClob")

    override fun updateClob(p0: Int, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateClob")

    override fun updateClob(p0: Int, p1: java.sql.Clob?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateClob")

    override fun updateDate(p0: String?, p1: java.sql.Date?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateDate")

    override fun updateDate(p0: Int, p1: java.sql.Date?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateDate")

    override fun updateDouble(p0: String?, p1: Double) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateDouble")

    override fun updateDouble(p0: Int, p1: Double) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateDouble")

    override fun updateFloat(p0: String?, p1: Float) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateFloat")

    override fun updateFloat(p0: Int, p1: Float) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateFloat")

    override fun updateInt(p0: String?, p1: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateInt")

    override fun updateInt(p0: Int, p1: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateInt")

    override fun updateLong(p0: String?, p1: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateLong")

    override fun updateLong(p0: Int, p1: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateLong")

    override fun updateNCharacterStream(p0: String?, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNCharacterStream")

    override fun updateNCharacterStream(p0: String?, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNCharacterStream")

    override fun updateNCharacterStream(p0: Int, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNCharacterStream")

    override fun updateNCharacterStream(p0: Int, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNCharacterStream")

    override fun updateNClob(p0: String?, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNClob")

    override fun updateNClob(p0: String?, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNClob")

    override fun updateNClob(p0: String?, p1: java.sql.NClob?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNClob")

    override fun updateNClob(p0: Int, p1: java.io.Reader?, p2: Long) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNClob")

    override fun updateNClob(p0: Int, p1: java.io.Reader?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNClob")

    override fun updateNClob(p0: Int, p1: java.sql.NClob?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNClob")

    override fun updateNString(p0: String?, p1: String?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNString")

    override fun updateNString(p0: Int, p1: String?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNString")

    override fun updateNull(p0: String?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNull")

    override fun updateNull(p0: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateNull")

    override fun updateObject(p0: String?, p1: Any?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateObject(p0: String?, p1: Any?, p2: java.sql.SQLType?, p3: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateObject(p0: String?, p1: Any?, p2: java.sql.SQLType?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateObject(p0: String?, p1: Any?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateObject(p0: Int, p1: Any?, p2: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateObject(p0: Int, p1: Any?, p2: java.sql.SQLType?, p3: Int) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateObject(p0: Int, p1: Any?, p2: java.sql.SQLType?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateObject(p0: Int, p1: Any?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateObject")

    override fun updateRef(p0: String?, p1: java.sql.Ref?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateRef")

    override fun updateRef(p0: Int, p1: java.sql.Ref?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateRef")

    override fun updateRow() =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateRow")

    override fun updateRowId(p0: String?, p1: java.sql.RowId?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateRowId")

    override fun updateRowId(p0: Int, p1: java.sql.RowId?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateRowId")

    override fun updateSQLXML(p0: String?, p1: java.sql.SQLXML?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateSQLXML")

    override fun updateSQLXML(p0: Int, p1: java.sql.SQLXML?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateSQLXML")

    override fun updateShort(p0: String?, p1: Short) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateShort")

    override fun updateShort(p0: Int, p1: Short) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateShort")

    override fun updateString(p0: String?, p1: String?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateString")

    override fun updateString(p0: Int, p1: String?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateString")

    override fun updateTime(p0: String?, p1: java.sql.Time?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateTime")

    override fun updateTime(p0: Int, p1: java.sql.Time?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateTime")

    override fun updateTimestamp(p0: String?, p1: java.sql.Timestamp?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateTimestamp")

    override fun updateTimestamp(p0: Int, p1: java.sql.Timestamp?) =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "updateTimestamp")

    override fun wasNull(): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSet", "wasNull")

}

/** Delegate that rejects every [java.sql.ResultSetMetaData] method as unimplemented. */
object UnsupportedResultSetMetaData : ResultSetMetaData {

    override fun getCatalogName(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getCatalogName")

    override fun getColumnClassName(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getColumnClassName")

    override fun getColumnCount(): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getColumnCount")

    override fun getColumnDisplaySize(p0: Int): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getColumnDisplaySize")

    override fun getColumnLabel(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getColumnLabel")

    override fun getColumnName(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getColumnName")

    override fun getColumnType(p0: Int): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getColumnType")

    override fun getColumnTypeName(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getColumnTypeName")

    override fun getPrecision(p0: Int): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getPrecision")

    override fun getScale(p0: Int): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getScale")

    override fun getSchemaName(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getSchemaName")

    override fun getTableName(p0: Int): String? =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "getTableName")

    override fun isAutoIncrement(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isAutoIncrement")

    override fun isCaseSensitive(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isCaseSensitive")

    override fun isCurrency(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isCurrency")

    override fun isDefinitelyWritable(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isDefinitelyWritable")

    override fun isNullable(p0: Int): Int =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isNullable")

    override fun isReadOnly(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isReadOnly")

    override fun isSearchable(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isSearchable")

    override fun isSigned(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isSigned")

    override fun isWrapperFor(p0: Class<*>?): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isWrapperFor")

    override fun isWritable(p0: Int): Boolean =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "isWritable")

    override fun <T> unwrap(p0: Class<T>?): T =
        throw D1Exceptions.unsupported("java.sql.ResultSetMetaData", "unwrap")

}
