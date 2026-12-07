package dev.thinkami.d1jdbc.internal

import dev.thinkami.d1jdbc.D1Connection
import dev.thinkami.d1jdbc.D1Statement
import java.sql.PreparedStatement

/*
 * Base that rejects all the prepared statement methods this driver does not implement.
 *
 * Other JDBC interfaces delegate to Unsupported objects with `by`, but PreparedStatement extends
 * Statement and should share execution and cleanup with [D1Statement]. Satisfying both with `by`
 * delegation would duplicate the Statement implementation, so here only it is an abstract class
 * that extends D1Statement and rejects just the
 * PreparedStatement-specific methods.
 *
 * Unit is declared even on methods without a return value, because the type inferred from
 * `= throw` (Nothing) would make it impossible to override supported methods.
 *
 * The contents are mechanical boilerplate, so parameters are p0, p1, ...; meaningful names are
 * given by [dev.thinkami.d1jdbc.D1PreparedStatement], which overrides the supported methods.
 */
abstract class UnsupportedPreparedStatement internal constructor(
    connection: D1Connection,
) : D1Statement(connection), PreparedStatement {

    override fun addBatch(): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "addBatch")

    override fun clearParameters(): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "clearParameters")

    override fun execute(): Boolean =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "execute")

    override fun executeQuery(): java.sql.ResultSet? =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "executeQuery")

    override fun executeUpdate(): Int =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "executeUpdate")

    override fun getMetaData(): java.sql.ResultSetMetaData? =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "getMetaData")

    override fun getParameterMetaData(): java.sql.ParameterMetaData? =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "getParameterMetaData")

    override fun setArray(p0: Int, p1: java.sql.Array?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setArray")

    override fun setAsciiStream(p0: Int, p1: java.io.InputStream?, p2: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setAsciiStream")

    override fun setAsciiStream(p0: Int, p1: java.io.InputStream?, p2: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setAsciiStream")

    override fun setAsciiStream(p0: Int, p1: java.io.InputStream?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setAsciiStream")

    override fun setBigDecimal(p0: Int, p1: java.math.BigDecimal?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBigDecimal")

    override fun setBinaryStream(p0: Int, p1: java.io.InputStream?, p2: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBinaryStream")

    override fun setBinaryStream(p0: Int, p1: java.io.InputStream?, p2: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBinaryStream")

    override fun setBinaryStream(p0: Int, p1: java.io.InputStream?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBinaryStream")

    override fun setBlob(p0: Int, p1: java.io.InputStream?, p2: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBlob")

    override fun setBlob(p0: Int, p1: java.io.InputStream?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBlob")

    override fun setBlob(p0: Int, p1: java.sql.Blob?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBlob")

    override fun setBoolean(p0: Int, p1: Boolean): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBoolean")

    override fun setByte(p0: Int, p1: Byte): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setByte")

    override fun setBytes(p0: Int, p1: ByteArray?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setBytes")

    override fun setCharacterStream(p0: Int, p1: java.io.Reader?, p2: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setCharacterStream")

    override fun setCharacterStream(p0: Int, p1: java.io.Reader?, p2: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setCharacterStream")

    override fun setCharacterStream(p0: Int, p1: java.io.Reader?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setCharacterStream")

    override fun setClob(p0: Int, p1: java.io.Reader?, p2: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setClob")

    override fun setClob(p0: Int, p1: java.io.Reader?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setClob")

    override fun setClob(p0: Int, p1: java.sql.Clob?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setClob")

    override fun setDate(p0: Int, p1: java.sql.Date?, p2: java.util.Calendar?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setDate")

    override fun setDate(p0: Int, p1: java.sql.Date?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setDate")

    override fun setDouble(p0: Int, p1: Double): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setDouble")

    override fun setFloat(p0: Int, p1: Float): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setFloat")

    override fun setInt(p0: Int, p1: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setInt")

    override fun setLong(p0: Int, p1: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setLong")

    override fun setNCharacterStream(p0: Int, p1: java.io.Reader?, p2: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNCharacterStream")

    override fun setNCharacterStream(p0: Int, p1: java.io.Reader?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNCharacterStream")

    override fun setNClob(p0: Int, p1: java.io.Reader?, p2: Long): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNClob")

    override fun setNClob(p0: Int, p1: java.io.Reader?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNClob")

    override fun setNClob(p0: Int, p1: java.sql.NClob?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNClob")

    override fun setNString(p0: Int, p1: String?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNString")

    override fun setNull(p0: Int, p1: Int, p2: String?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNull")

    override fun setNull(p0: Int, p1: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setNull")

    override fun setObject(p0: Int, p1: Any?, p2: Int, p3: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setObject")

    override fun setObject(p0: Int, p1: Any?, p2: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setObject")

    override fun setObject(p0: Int, p1: Any?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setObject")

    override fun setRef(p0: Int, p1: java.sql.Ref?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setRef")

    override fun setRowId(p0: Int, p1: java.sql.RowId?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setRowId")

    override fun setSQLXML(p0: Int, p1: java.sql.SQLXML?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setSQLXML")

    override fun setShort(p0: Int, p1: Short): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setShort")

    override fun setString(p0: Int, p1: String?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setString")

    override fun setTime(p0: Int, p1: java.sql.Time?, p2: java.util.Calendar?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setTime")

    override fun setTime(p0: Int, p1: java.sql.Time?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setTime")

    override fun setTimestamp(p0: Int, p1: java.sql.Timestamp?, p2: java.util.Calendar?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setTimestamp")

    override fun setTimestamp(p0: Int, p1: java.sql.Timestamp?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setTimestamp")

    override fun setURL(p0: Int, p1: java.net.URL?): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setURL")

    override fun setUnicodeStream(p0: Int, p1: java.io.InputStream?, p2: Int): Unit =
        throw D1Exceptions.unsupported("java.sql.PreparedStatement", "setUnicodeStream")
}
