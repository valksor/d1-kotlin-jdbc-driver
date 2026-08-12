package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.of
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll

/**
 * 識別子のクォートは SQL の構造を守る最後の砦なので、任意の名前で性質を確かめる。
 * 引用符・記号・日本語を含む名前が来ても、識別子が途中で閉じないことが要点。
 */
class SqliteSchemaPropertyTest : FunSpec({

    test("クォートした識別子は元の名前へ復元できる") {
        checkAll(Arb.string(0..40)) { name ->
            val quoted = SqliteSchema.quoteIdentifier(name)

            quoted.first() shouldBe '"'
            quoted.last() shouldBe '"'
            quoted.substring(1, quoted.length - 1).replace("\"\"", "\"") shouldBe name
        }
    }

    test("クォートした識別子の中で引用符は必ず対を成す") {
        checkAll(Arb.string(0..40)) { name ->
            // 対を成さない引用符が 1 つでもあると、そこで識別子が閉じて後続が SQL として解釈される。
            SqliteSchema.quoteIdentifier(name).count { it == '"' } % 2 shouldBe 0
        }
    }

    test("クォートした文字列リテラルの中で単引用符は必ず対を成す") {
        checkAll(Arb.string(0..40)) { value ->
            SqliteSchema.quoteLiteral(value).count { it == '\'' } % 2 shouldBe 0
        }
    }

    test("メタ文字を含まないパターンは自分自身にだけ一致する") {
        checkAll(Arb.string(1..20)) { name ->
            val plain = name.filterNot { it == '%' || it == '_' }
            if (plain.isNotEmpty()) {
                SqliteSchema.patternMatcher(plain)(plain) shouldBe true
                SqliteSchema.patternMatcher(plain)(plain + "x") shouldBe false
            }
        }
    }

    test("INT を含む宣言型は SQLite の規則どおり必ず整数アフィニティ") {
        checkAll(Arb.string(0..8), Arb.string(0..8)) { prefix, suffix ->
            // SQLite は INT を最初に見るため、他の型名と混ざっても整数に倒れる。
            SqliteSchema.jdbcTypeOf(prefix + "INT" + suffix) shouldBe java.sql.Types.INTEGER
        }
    }

    test("宣言型の大文字小文字は判定を変えない") {
        checkAll(Arb.of("INTEGER", "TEXT", "REAL", "BLOB", "NUMERIC", "VARCHAR(10)")) { type ->
            SqliteSchema.jdbcTypeOf(type.lowercase()) shouldBe SqliteSchema.jdbcTypeOf(type)
        }
    }

    test("接頭辞パターンはその接頭辞を持つ名前に一致する") {
        checkAll(Arb.string(1..10), Arb.string(0..10)) { prefix, rest ->
            val plainPrefix = prefix.filterNot { it == '%' || it == '_' }
            if (plainPrefix.isNotEmpty()) {
                SqliteSchema.patternMatcher(plainPrefix + "%")(plainPrefix + rest) shouldBe true
            }
        }
    }
})
