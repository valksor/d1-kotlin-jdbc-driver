package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.JsonLong
import dev.thinkami.d1jdbc.internal.JsonNull
import dev.thinkami.d1jdbc.internal.JsonString
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.SQLException

/**
 * Result sets built without calling D1. They underlie metadata listings, static PRAGMA responses, and
 * empty results, so check they behave like result sets from D1 (columns, cursor, conversion, close).
 */
class D1LocalResultSetTest : FunSpec({

    test("reports columns even with zero rows") {
        val rs = D1ResultSet.local(listOf("TABLE_CAT", "TABLE_NAME"))

        rs.metaData.columnCount shouldBe 2
        rs.metaData.getColumnName(1) shouldBe "TABLE_CAT"
        rs.metaData.getColumnName(2) shouldBe "TABLE_NAME"
        rs.next() shouldBe false
    }

    test("values can be read by both column index and name") {
        val rs = D1ResultSet.local(
            listOf("name", "size"),
            listOf(listOf(JsonString("users"), JsonLong(3))),
        )

        rs.next() shouldBe true
        rs.getString(1) shouldBe "users"
        rs.getInt("size") shouldBe 3
        rs.getString("NAME") shouldBe "users"
    }

    test("the cursor moves forward and no column can be read before the first row") {
        val rs = D1ResultSet.local(
            listOf("a"),
            listOf(listOf(JsonLong(1)), listOf(JsonLong(2))),
        )

        shouldThrow<SQLException> { rs.getInt(1) }
        rs.next() shouldBe true
        rs.next() shouldBe true
        rs.next() shouldBe false
    }

    test("NULL is detected with wasNull") {
        val rs = D1ResultSet.local(
            listOf("value"),
            listOf(listOf(JsonNull)),
        )

        rs.next() shouldBe true
        rs.getString(1) shouldBe null
        rs.wasNull() shouldBe true
    }

    test("out-of-range column index and unknown column name throw") {
        val rs = D1ResultSet.local(listOf("a"), listOf(listOf(JsonLong(1))))
        rs.next()

        shouldThrow<SQLException> { rs.getInt(2) }
        shouldThrow<SQLException> { rs.getInt("missing") }
    }

    test("column access after close throws") {
        val rs = D1ResultSet.local(listOf("a"), listOf(listOf(JsonLong(1))))
        rs.next()
        rs.close()

        rs.isClosed shouldBe true
        shouldThrow<SQLException> { rs.getInt(1) }
    }

    test("a row whose value count differs from the column count is rejected on construction") {
        shouldThrow<IllegalArgumentException> {
            D1ResultSet.local(listOf("a", "b"), listOf(listOf(JsonLong(1))))
        }
    }
})
