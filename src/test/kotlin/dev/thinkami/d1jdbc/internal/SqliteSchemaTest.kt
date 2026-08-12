package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.Types

class SqliteSchemaTest : FunSpec({

    context("識別子のクォート") {
        test("二重引用符で囲む") {
            SqliteSchema.quoteIdentifier("users") shouldBe "\"users\""
        }

        test("中の二重引用符は 2 つ重ねる") {
            SqliteSchema.quoteIdentifier("weird\"name") shouldBe "\"weird\"\"name\""
        }

        test("SQL を閉じて別の文を足す名前でも 1 つの識別子に収まる") {
            val quoted = SqliteSchema.quoteIdentifier("t\"); DROP TABLE users; --")

            quoted shouldBe "\"t\"\"); DROP TABLE users; --\""
            // 引用符の総数が偶数であれば、識別子は途中で閉じていない。
            quoted.count { it == '"' } % 2 shouldBe 0
        }
    }

    context("文字列リテラルのクォート") {
        test("単引用符は 2 つ重ねる") {
            SqliteSchema.quoteLiteral("it's") shouldBe "'it''s'"
        }
    }

    context("内部テーブルの判別") {
        test("D1 と SQLite の内部テーブルは内部扱い") {
            SqliteSchema.isInternalTable("_cf_KV") shouldBe true
            SqliteSchema.isInternalTable("_cf_METADATA") shouldBe true
            SqliteSchema.isInternalTable("sqlite_sequence") shouldBe true
            SqliteSchema.isInternalTable("SQLITE_STAT1") shouldBe true
        }

        test("利用者のテーブルは内部扱いしない") {
            SqliteSchema.isInternalTable("users") shouldBe false
            SqliteSchema.isInternalTable("orders") shouldBe false
            // 接頭辞が途中に現れるだけの名前は対象外。
            SqliteSchema.isInternalTable("my_cf_table") shouldBe false
            SqliteSchema.isInternalTable("not_sqlite_thing") shouldBe false
        }
    }

    context("宣言型から JDBC 型コードへの写像") {
        test("整数アフィニティ") {
            SqliteSchema.jdbcTypeOf("INTEGER") shouldBe Types.INTEGER
            SqliteSchema.jdbcTypeOf("BIGINT") shouldBe Types.INTEGER
            SqliteSchema.jdbcTypeOf("int") shouldBe Types.INTEGER
        }

        test("文字列アフィニティ") {
            SqliteSchema.jdbcTypeOf("TEXT") shouldBe Types.VARCHAR
            SqliteSchema.jdbcTypeOf("VARCHAR(255)") shouldBe Types.VARCHAR
            SqliteSchema.jdbcTypeOf("CLOB") shouldBe Types.VARCHAR
        }

        test("実数・バイナリ・型無し") {
            SqliteSchema.jdbcTypeOf("REAL") shouldBe Types.DOUBLE
            SqliteSchema.jdbcTypeOf("DOUBLE PRECISION") shouldBe Types.DOUBLE
            SqliteSchema.jdbcTypeOf("BLOB") shouldBe Types.BLOB
            SqliteSchema.jdbcTypeOf("") shouldBe Types.OTHER
            SqliteSchema.jdbcTypeOf(null) shouldBe Types.OTHER
        }

        test("INT を含む文字型は SQLite の規則どおり整数アフィニティ") {
            // SQLite は INT を CHAR より先に見るため POINT は INTEGER になる。
            SqliteSchema.jdbcTypeOf("POINT") shouldBe Types.INTEGER
        }

        test("どの規則にも当たらない宣言型は数値アフィニティ") {
            SqliteSchema.jdbcTypeOf("NUMERIC") shouldBe Types.NUMERIC
            SqliteSchema.jdbcTypeOf("DECIMAL(10,2)") shouldBe Types.NUMERIC
        }
    }

    context("検索パターンの照合") {
        test("null と % は絞り込みなし") {
            SqliteSchema.patternMatcher(null)("anything") shouldBe true
            SqliteSchema.patternMatcher("%")("anything") shouldBe true
        }

        test("% は任意長、_ は 1 文字") {
            val prefix = SqliteSchema.patternMatcher("us%")
            prefix("users") shouldBe true
            prefix("orders") shouldBe false

            val single = SqliteSchema.patternMatcher("t_")
            single("t1") shouldBe true
            single("t12") shouldBe false
        }

        test("正規表現のメタ文字は文字として扱う") {
            val matcher = SqliteSchema.patternMatcher("a.b")
            matcher("a.b") shouldBe true
            matcher("axb") shouldBe false
        }

        test("照合は大文字小文字を区別しない") {
            SqliteSchema.patternMatcher("USERS")("users") shouldBe true
        }
    }
})
