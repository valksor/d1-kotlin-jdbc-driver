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

/** 1 列 1 行の結果集合を直接組み立てる（HTTP を介さず変換だけを見る）。 */
private fun resultSetOf(value: JsonValue): D1ResultSet =
    D1ResultSet(null, listOf(mapOf("v" to value))).also { it.next() shouldBe true }

private val longs: Arb<JsonLong> = Arb.long().map { JsonLong(it) }
private val doubles: Arb<JsonDouble> = Arb.double().filter { it.isFinite() }.map { JsonDouble(it) }
private val booleans: Arb<JsonBoolean> = Arb.boolean().map { JsonBoolean(it) }

/** 数値として解釈できない文字列。 */
private val nonNumericStrings: Arb<JsonString> = Arb.string(1..12)
    .filter { it.toDoubleOrNull() == null && it.toLongOrNull() == null }
    .map { JsonString(it) }

class D1ResultSetPropertyTest : FunSpec({

    test("整数は long / double / string として例外なく取り出せる") {
        checkAll(longs) { value ->
            val rs = resultSetOf(value)

            rs.getLong("v") shouldBe value.value
            rs.getDouble("v") shouldBe value.value.toDouble()
            rs.getString("v") shouldBe value.value.toString()
            rs.getObject("v") shouldBe value.value
            rs.wasNull() shouldBe false
        }
    }

    test("int の範囲に収まる整数だけが getInt で取れる") {
        checkAll(longs) { value ->
            val rs = resultSetOf(value)

            if (value.value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
                rs.getInt("v") shouldBe value.value.toInt()
            } else {
                shouldThrow<SQLException> { rs.getInt("v") }
            }
        }
    }

    test("実数は double でそのまま、long では切り捨てて取れる") {
        checkAll(doubles) { value ->
            val rs = resultSetOf(value)

            rs.getDouble("v") shouldBe value.value
            rs.getLong("v") shouldBe value.value.toLong()
            rs.getObject("v") shouldBe value.value
        }
    }

    test("真偽値は boolean / string / object で一貫している") {
        checkAll(booleans) { value ->
            val rs = resultSetOf(value)

            rs.getBoolean("v") shouldBe value.value
            rs.getString("v") shouldBe value.value.toString()
            rs.getObject("v") shouldBe value.value
        }
    }

    test("任意の文字列は string としてそのまま取れる") {
        checkAll(Arb.string(0..30)) { text ->
            val rs = resultSetOf(JsonString(text))

            rs.getString("v") shouldBe text
            rs.getObject("v") shouldBe text
            rs.wasNull() shouldBe false
        }
    }

    test("数値でない文字列を数値として取ると必ず例外") {
        checkAll(nonNumericStrings) { value ->
            val rs = resultSetOf(value)

            shouldThrow<SQLException> { rs.getLong("v") }
            shouldThrow<SQLException> { rs.getDouble("v") }
        }
    }

    test("数値として書かれた文字列は数値としても取れる") {
        checkAll(Arb.long()) { number ->
            val rs = resultSetOf(JsonString(number.toString()))

            rs.getLong("v") shouldBe number
            rs.getString("v") shouldBe number.toString()
        }
    }

    test("NULL はどの取得でもゼロ値になり wasNull が true") {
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

    test("配列・オブジェクトはどの取得でも 0A000") {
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
