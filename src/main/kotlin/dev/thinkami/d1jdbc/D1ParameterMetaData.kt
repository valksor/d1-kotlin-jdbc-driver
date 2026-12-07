package dev.thinkami.d1jdbc

import java.sql.ParameterMetaData
import java.sql.SQLException
import java.sql.Types

/**
 * Reports on the parameters of a prepared statement.
 *
 * D1 returns no parameter type information, so only the count (the number of placeholders in the
 * SQL) is certain. Type queries return the values JDBC provides for "unknown"
 * instead of throwing,
 * because JetBrains IDEs may call these while preparing a grid Submit,
 * and an exception would stop the editing path.
 */
class D1ParameterMetaData internal constructor(
    private val parameterCount: Int,
) : ParameterMetaData {

    override fun getParameterCount(): Int = parameterCount

    override fun isNullable(param: Int): Int {
        requireInRange(param)
        return ParameterMetaData.parameterNullableUnknown
    }

    /** With the type unknown, signedness is unknown too. Conservatively false. */
    override fun isSigned(param: Int): Boolean {
        requireInRange(param)
        return false
    }

    override fun getPrecision(param: Int): Int {
        requireInRange(param)
        return 0
    }

    override fun getScale(param: Int): Int {
        requireInRange(param)
        return 0
    }

    override fun getParameterType(param: Int): Int {
        requireInRange(param)
        return Types.OTHER
    }

    override fun getParameterTypeName(param: Int): String {
        requireInRange(param)
        return ""
    }

    override fun getParameterClassName(param: Int): String {
        requireInRange(param)
        return java.lang.Object::class.java.name
    }

    /** D1 parameters are input only (no syntax has OUT parameters). */
    override fun getParameterMode(param: Int): Int {
        requireInRange(param)
        return ParameterMetaData.parameterModeIn
    }

    override fun isWrapperFor(iface: Class<*>?): Boolean = iface != null && iface.isInstance(this)

    override fun <T : Any?> unwrap(iface: Class<T>?): T {
        if (iface == null || !iface.isInstance(this)) {
            throw SQLException("This parameter metadata cannot be used as " + iface?.name, "0A000")
        }
        return iface.cast(this)
    }

    override fun toString(): String = "D1ParameterMetaData(parameters=" + parameterCount + ")"

    private fun requireInRange(param: Int) {
        if (param < 1 || param > parameterCount) {
            throw SQLException(
                "Parameter index " + param + " is out of range (1 to " + parameterCount + ")",
                "07009",
            )
        }
    }
}
