package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.JsonLong
import dev.thinkami.d1jdbc.internal.JsonNull
import dev.thinkami.d1jdbc.internal.JsonString
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.SQLException

/**
 * D1 を呼ばずに組み立てる結果集合。メタデータ列挙・PRAGMA 静的応答・空結果集合の共通土台なので、
 * D1 由来の結果集合と同じ挙動（列構成・カーソル・型変換・クローズ）になることを確かめる。
 */
class D1LocalResultSetTest : FunSpec({

    test("行が 0 件でも列構成を申告する") {
        val rs = D1ResultSet.local(listOf("TABLE_CAT", "TABLE_NAME"))

        rs.metaData.columnCount shouldBe 2
        rs.metaData.getColumnName(1) shouldBe "TABLE_CAT"
        rs.metaData.getColumnName(2) shouldBe "TABLE_NAME"
        rs.next() shouldBe false
    }

    test("列番号・列名の双方で値を取り出せる") {
        val rs = D1ResultSet.local(
            listOf("name", "size"),
            listOf(listOf(JsonString("users"), JsonLong(3))),
        )

        rs.next() shouldBe true
        rs.getString(1) shouldBe "users"
        rs.getInt("size") shouldBe 3
        rs.getString("NAME") shouldBe "users"
    }

    test("カーソルは順方向に進み、行の手前では列を取れない") {
        val rs = D1ResultSet.local(
            listOf("a"),
            listOf(listOf(JsonLong(1)), listOf(JsonLong(2))),
        )

        shouldThrow<SQLException> { rs.getInt(1) }
        rs.next() shouldBe true
        rs.next() shouldBe true
        rs.next() shouldBe false
    }

    test("NULL は wasNull で判別できる") {
        val rs = D1ResultSet.local(
            listOf("value"),
            listOf(listOf(JsonNull)),
        )

        rs.next() shouldBe true
        rs.getString(1) shouldBe null
        rs.wasNull() shouldBe true
    }

    test("範囲外の列番号と未知の列名は例外") {
        val rs = D1ResultSet.local(listOf("a"), listOf(listOf(JsonLong(1))))
        rs.next()

        shouldThrow<SQLException> { rs.getInt(2) }
        shouldThrow<SQLException> { rs.getInt("missing") }
    }

    test("閉じた後の列アクセスは例外") {
        val rs = D1ResultSet.local(listOf("a"), listOf(listOf(JsonLong(1))))
        rs.next()
        rs.close()

        rs.isClosed shouldBe true
        shouldThrow<SQLException> { rs.getInt(1) }
    }

    test("列数と値の数が食い違う行は組み立て時に弾く") {
        shouldThrow<IllegalArgumentException> {
            D1ResultSet.local(listOf("a", "b"), listOf(listOf(JsonLong(1))))
        }
    }
})
