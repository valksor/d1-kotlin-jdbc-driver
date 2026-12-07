package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.JsonArray
import dev.thinkami.d1jdbc.internal.JsonBoolean
import dev.thinkami.d1jdbc.internal.JsonDouble
import dev.thinkami.d1jdbc.internal.JsonLong
import dev.thinkami.d1jdbc.internal.JsonNull
import dev.thinkami.d1jdbc.internal.JsonObject
import dev.thinkami.d1jdbc.internal.JsonString
import dev.thinkami.d1jdbc.internal.JsonValue
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.double
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException

/** Builds a one-column, one-row result set directly (tests conversion only, without HTTP). */
private fun resultSetOf(value: JsonValue): D1ResultSet =
    D1ResultSet(null, listOf(mapOf("v" to value))).also { it.next() shouldBe true }

private val longs: Arb<JsonLong> = Arb.long().map { JsonLong(it) }
private val doubles: Arb<JsonDouble> = Arb.double().filter { it.isFinite() }.map { JsonDouble(it) }
private val booleans: Arb<JsonBoolean> = Arb.boolean().map { JsonBoolean(it) }

/** Strings that cannot be read as numbers. */
private val nonNumericStrings: Arb<JsonString> = Arb.string(1..12)
    .filter { it.toDoubleOrNull() == null && it.toLongOrNull() == null }
    .map { JsonString(it) }

class D1ResultSetPropertyTest : FunSpec({

    test("integers can be read as long / double / string without exceptions") {
        checkAll(longs) { value ->
            val rs = resultSetOf(value)

            rs.getLong("v") shouldBe value.value
            rs.getDouble("v") shouldBe value.value.toDouble()
            rs.getString("v") shouldBe value.value.toString()
            rs.getObject("v") shouldBe value.value
            rs.wasNull() shouldBe false
        }
    }

    test("only integers within int range can be read with getInt") {
        checkAll(longs) { value ->
            val rs = resultSetOf(value)

            if (value.value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
                rs.getInt("v") shouldBe value.value.toInt()
            } else {
                shouldThrow<SQLException> { rs.getInt("v") }
            }
        }
    }

    test("reals are read as is with double and truncated with long") {
        checkAll(doubles) { value ->
            val rs = resultSetOf(value)

            rs.getDouble("v") shouldBe value.value
            rs.getLong("v") shouldBe value.value.toLong()
            rs.getObject("v") shouldBe value.value
        }
    }

    test("booleans are consistent across boolean / string / object") {
        checkAll(booleans) { value ->
            val rs = resultSetOf(value)

            rs.getBoolean("v") shouldBe value.value
            rs.getString("v") shouldBe value.value.toString()
            rs.getObject("v") shouldBe value.value
        }
    }

    test("any string can be read back unchanged as string") {
        checkAll(Arb.string(0..30)) { text ->
            val rs = resultSetOf(JsonString(text))

            rs.getString("v") shouldBe text
            rs.getObject("v") shouldBe text
            rs.wasNull() shouldBe false
        }
    }

    test("reading a non-numeric string as a number always throws") {
        checkAll(nonNumericStrings) { value ->
            val rs = resultSetOf(value)

            shouldThrow<SQLException> { rs.getLong("v") }
            shouldThrow<SQLException> { rs.getDouble("v") }
        }
    }

    test("a string written as a number can also be read as a number") {
        checkAll(Arb.long()) { number ->
            val rs = resultSetOf(JsonString(number.toString()))

            rs.getLong("v") shouldBe number
            rs.getString("v") shouldBe number.toString()
        }
    }

    test("NULL gives the zero value from every getter and wasNull is true") {
        val rs = resultSetOf(JsonNull)

        rs.getString("v") shouldBe null
        rs.wasNull() shouldBe true
        rs.getLong("v") shouldBe 0L
        rs.wasNull() shouldBe true
        rs.getDouble("v") shouldBe 0.0
        rs.getBoolean("v") shouldBe false
        rs.getObject("v") shouldBe null
        rs.wasNull() shouldBe true
    }

    test("arrays and objects give 0A000 from every getter") {
        val values = listOf<JsonValue>(
            JsonArray(listOf(JsonLong(1), JsonLong(2))),
            JsonArray(emptyList()),
            JsonObject(mapOf("a" to JsonLong(1))),
        )

        for (value in values) {
            val rs = resultSetOf(value)

            shouldThrow<SQLFeatureNotSupportedException> { rs.getString("v") }.sqlState shouldBe "0A000"
            shouldThrow<SQLFeatureNotSupportedException> { rs.getLong("v") }
            shouldThrow<SQLFeatureNotSupportedException> { rs.getDouble("v") }
            shouldThrow<SQLFeatureNotSupportedException> { rs.getBoolean("v") }
            shouldThrow<SQLFeatureNotSupportedException> { rs.getObject("v") }
        }
    }
})
