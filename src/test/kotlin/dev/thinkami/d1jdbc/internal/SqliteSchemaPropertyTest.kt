package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.of
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll

/**
 * Identifier quoting is the last line of defense for SQL structure, so check properties on arbitrary names.
 * The point is that identifiers never close midway, even with quotes, symbols, or non-ASCII names.
 */
class SqliteSchemaPropertyTest : FunSpec({

    test("a quoted identifier can be restored to the original name") {
        checkAll(Arb.string(0..40)) { name ->
            val quoted = SqliteSchema.quoteIdentifier(name)

            quoted.first() shouldBe '"'
            quoted.last() shouldBe '"'
            quoted.substring(1, quoted.length - 1).replace("\"\"", "\"") shouldBe name
        }
    }

    test("quotes inside a quoted identifier are always paired") {
        checkAll(Arb.string(0..40)) { name ->
            // A single unpaired quote would close the identifier there and let the rest be read as SQL.
            SqliteSchema.quoteIdentifier(name).count { it == '"' } % 2 shouldBe 0
        }
    }

    test("single quotes inside a quoted string literal are always paired") {
        checkAll(Arb.string(0..40)) { value ->
            SqliteSchema.quoteLiteral(value).count { it == '\'' } % 2 shouldBe 0
        }
    }

    test("a pattern without metacharacters matches only itself") {
        checkAll(Arb.string(1..20)) { name ->
            val plain = name.filterNot { it == '%' || it == '_' }
            if (plain.isNotEmpty()) {
                SqliteSchema.patternMatcher(plain)(plain) shouldBe true
                SqliteSchema.patternMatcher(plain)(plain + "x") shouldBe false
            }
        }
    }

    test("declared types containing INT always get integer affinity per SQLite rules") {
        checkAll(Arb.string(0..8), Arb.string(0..8)) { prefix, suffix ->
            // SQLite checks INT first, so it is integer even when mixed with other type names.
            SqliteSchema.jdbcTypeOf(prefix + "INT" + suffix) shouldBe java.sql.Types.INTEGER
        }
    }

    test("declared type case does not change the result") {
        checkAll(Arb.of("INTEGER", "TEXT", "REAL", "BLOB", "NUMERIC", "VARCHAR(10)")) { type ->
            SqliteSchema.jdbcTypeOf(type.lowercase()) shouldBe SqliteSchema.jdbcTypeOf(type)
        }
    }

    test("a prefix pattern matches names with that prefix") {
        checkAll(Arb.string(1..10), Arb.string(0..10)) { prefix, rest ->
            val plainPrefix = prefix.filterNot { it == '%' || it == '_' }
            if (plainPrefix.isNotEmpty()) {
                SqliteSchema.patternMatcher(plainPrefix + "%")(plainPrefix + rest) shouldBe true
            }
        }
    }
})
