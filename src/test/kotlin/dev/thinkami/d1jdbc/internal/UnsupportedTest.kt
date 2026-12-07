package dev.thinkami.d1jdbc.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.sql.Connection
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.SQLFeatureNotSupportedException
import java.sql.Statement

/** Methods not rejected as unimplemented because the JDK-defined behavior is used as is. */
private val KEEP_DEFAULT = setOf(
    "beginRequest",
    "endRequest",
    "enquoteLiteral",
    "enquoteIdentifier",
    "isSimpleIdentifier",
    "enquoteNCharLiteral",
)

/** Argument values are unused (it always throws), so pass the zero value of each type. */
private fun zeroValue(type: Class<*>): Any? = when (type) {
    Int::class.javaPrimitiveType -> 0
    Long::class.javaPrimitiveType -> 0L
    Boolean::class.javaPrimitiveType -> false
    Double::class.javaPrimitiveType -> 0.0
    Float::class.javaPrimitiveType -> 0.0f
    Short::class.javaPrimitiveType -> 0.toShort()
    Byte::class.javaPrimitiveType -> 0.toByte()
    Char::class.javaPrimitiveType -> ' '
    else -> null
}

private fun invoke(target: Any, method: Method): Throwable? =
    try {
        method.invoke(target, *method.parameterTypes.map { zeroValue(it) }.toTypedArray())
        null
    } catch (e: InvocationTargetException) {
        e.cause
    }

private fun checkAllMethodsRejected(target: Any, iface: Class<*>) {
    val checked = iface.methods.filterNot { it.name in KEEP_DEFAULT }
    checked.shouldNotBe(emptyList<Method>())

    for (method in checked) {
        withClue(iface.simpleName + "." + method.name) {
            val thrown = invoke(target, method)

            // It did not slip through by returning null, and the kind is 0A000.
            thrown shouldNotBe null
            thrown!!::class.java shouldBe SQLFeatureNotSupportedException::class.java
            (thrown as SQLFeatureNotSupportedException).sqlState shouldBe "0A000"
            thrown.message!! shouldContain method.name
        }
    }
}

class UnsupportedTest : FunSpec({

    context("every method is rejected as unimplemented") {
        test("Connection") { checkAllMethodsRejected(UnsupportedConnection, Connection::class.java) }
        test("Statement") { checkAllMethodsRejected(UnsupportedStatement, Statement::class.java) }
        test("ResultSet") { checkAllMethodsRejected(UnsupportedResultSet, ResultSet::class.java) }
        test("ResultSetMetaData") {
            checkAllMethodsRejected(UnsupportedResultSetMetaData, ResultSetMetaData::class.java)
        }
    }

    context("representative unsupported features") {
        test("creating a scrollable result set gives 0A000") {
            val ex = shouldThrow<SQLFeatureNotSupportedException> {
                UnsupportedConnection.createStatement(
                    ResultSet.TYPE_SCROLL_INSENSITIVE,
                    ResultSet.CONCUR_READ_ONLY,
                )
            }
            ex.sqlState shouldBe "0A000"
            ex.message!! shouldContain "java.sql.Connection"
            ex.message!! shouldContain "createStatement"
        }

        test("DatabaseMetaData gives 0A000 until change C") {
            val ex = shouldThrow<SQLFeatureNotSupportedException> { UnsupportedConnection.metaData }
            ex.message!! shouldContain "getMetaData"
        }

        test("creating a PreparedStatement gives 0A000 until change C") {
            val ex = shouldThrow<SQLFeatureNotSupportedException> {
                UnsupportedConnection.prepareStatement("SELECT 1")
            }
            ex.message!! shouldContain "prepareStatement"
        }
    }

    context("methods that keep the JDK default implementation") {
        test("beginRequest / endRequest are no-op hints and do not throw") {
            UnsupportedConnection.beginRequest()
            UnsupportedConnection.endRequest()
        }

        test("identifier quoting uses the JDK implementation") {
            UnsupportedStatement.enquoteLiteral("it's") shouldBe "'it''s'"
            UnsupportedStatement.isSimpleIdentifier("abc") shouldBe true
        }
    }
})
