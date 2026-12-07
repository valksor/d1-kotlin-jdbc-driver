package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.Types

class SqliteSchemaTest : FunSpec({

    context("identifier quoting") {
        test("wraps in double quotes") {
            SqliteSchema.quoteIdentifier("users") shouldBe "\"users\""
        }

        test("doubles inner double quotes") {
            SqliteSchema.quoteIdentifier("weird\"name") shouldBe "\"weird\"\"name\""
        }

        test("a name that closes the SQL and appends a statement stays one identifier") {
            val quoted = SqliteSchema.quoteIdentifier("t\"); DROP TABLE users; --")

            quoted shouldBe "\"t\"\"); DROP TABLE users; --\""
            // An even total of quotes means the identifier is not closed midway.
            quoted.count { it == '"' } % 2 shouldBe 0
        }
    }

    context("string literal quoting") {
        test("doubles single quotes") {
            SqliteSchema.quoteLiteral("it's") shouldBe "'it''s'"
        }
    }

    context("identifying internal tables") {
        test("D1 and SQLite internal tables are internal") {
            SqliteSchema.isInternalTable("_cf_KV") shouldBe true
            SqliteSchema.isInternalTable("_cf_METADATA") shouldBe true
            SqliteSchema.isInternalTable("sqlite_sequence") shouldBe true
            SqliteSchema.isInternalTable("SQLITE_STAT1") shouldBe true
        }

        test("user tables are not internal") {
            SqliteSchema.isInternalTable("users") shouldBe false
            SqliteSchema.isInternalTable("orders") shouldBe false
            // Names where the prefix only appears midway are excluded.
            SqliteSchema.isInternalTable("my_cf_table") shouldBe false
            SqliteSchema.isInternalTable("not_sqlite_thing") shouldBe false
        }
    }

    context("mapping declared types to JDBC type codes") {
        test("integer affinity") {
            SqliteSchema.jdbcTypeOf("INTEGER") shouldBe Types.INTEGER
            SqliteSchema.jdbcTypeOf("BIGINT") shouldBe Types.INTEGER
            SqliteSchema.jdbcTypeOf("int") shouldBe Types.INTEGER
        }

        test("text affinity") {
            SqliteSchema.jdbcTypeOf("TEXT") shouldBe Types.VARCHAR
            SqliteSchema.jdbcTypeOf("VARCHAR(255)") shouldBe Types.VARCHAR
            SqliteSchema.jdbcTypeOf("CLOB") shouldBe Types.VARCHAR
        }

        test("real, binary, and typeless") {
            SqliteSchema.jdbcTypeOf("REAL") shouldBe Types.DOUBLE
            SqliteSchema.jdbcTypeOf("DOUBLE PRECISION") shouldBe Types.DOUBLE
            SqliteSchema.jdbcTypeOf("BLOB") shouldBe Types.BLOB
            SqliteSchema.jdbcTypeOf("") shouldBe Types.OTHER
            SqliteSchema.jdbcTypeOf(null) shouldBe Types.OTHER
        }

        test("a character type containing INT gets integer affinity per SQLite rules") {
            // SQLite checks INT before CHAR, so POINT becomes INTEGER.
            SqliteSchema.jdbcTypeOf("POINT") shouldBe Types.INTEGER
        }

        test("a declared type matching no rule gets numeric affinity") {
            SqliteSchema.jdbcTypeOf("NUMERIC") shouldBe Types.NUMERIC
            SqliteSchema.jdbcTypeOf("DECIMAL(10,2)") shouldBe Types.NUMERIC
        }
    }

    context("search pattern matching") {
        test("null and % mean no filtering") {
            SqliteSchema.patternMatcher(null)("anything") shouldBe true
            SqliteSchema.patternMatcher("%")("anything") shouldBe true
        }

        test("% is any length and _ is one character") {
            val prefix = SqliteSchema.patternMatcher("us%")
            prefix("users") shouldBe true
            prefix("orders") shouldBe false

            val single = SqliteSchema.patternMatcher("t_")
            single("t1") shouldBe true
            single("t12") shouldBe false
        }

        test("regex metacharacters are treated literally") {
            val matcher = SqliteSchema.patternMatcher("a.b")
            matcher("a.b") shouldBe true
            matcher("axb") shouldBe false
        }

        test("matching is case-insensitive") {
            SqliteSchema.patternMatcher("USERS")("users") shouldBe true
        }
    }
})
