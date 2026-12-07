package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.of
import io.kotest.property.checkAll

/** Sequences of whitespace and SQL comments, with DML keywords mixed into the comments. */
private val ignorable: Arb<String> = Arb.list(
    Arb.of(
        " ",
        "\t",
        "\n",
        "\r\n",
        "   ",
        "-- note\n",
        "-- delete from t\n",
        "/* hint */",
        "/* insert update delete replace */",
        "/*\n * multi-line\n */",
    ),
    0..4,
).map { it.joinToString("") }

/** Whitespace and comment sequences that are safe as word separators. */
private val separator: Arb<String> = ignorable.map { " " + it + " " }

private fun caseVariants(word: String): Arb<String> =
    Arb.list(Arb.boolean(), word.length..word.length).map { flags ->
        word.mapIndexed { i, c -> if (flags[i]) c.uppercaseChar() else c.lowercaseChar() }
            .joinToString("")
    }

private val readOnlyKeywords: Arb<String> = Arb.of("SELECT", "EXPLAIN")

private val writingKeywords: Arb<String> = Arb.of("INSERT", "UPDATE", "DELETE", "REPLACE")

private val ddlKeywords: Arb<String> = Arb.of("CREATE", "ALTER", "DROP")

/** PRAGMA names are returned in lowercase by contract, so keep them lowercase to use as expected values. */
private val pragmaNames: Arb<String> =
    Arb.of("journal_mode", "table_info", "foreign_key_list", "foreign_keys", "encoding", "user_version")

class SqlClassifierPropertyTest : FunSpec({

    test("SELECT / EXPLAIN are read-only regardless of leading whitespace, comments, and case") {
        checkAll(ignorable, readOnlyKeywords) { prefix, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                SqlClassifier.isReadOnly(prefix + written + " 1 FROM t") shouldBe true
            }
        }
    }

    test("writing statements are not read-only regardless of leading whitespace, comments, and case") {
        checkAll(ignorable, writingKeywords) { prefix, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                SqlClassifier.isReadOnly(prefix + written + " INTO t VALUES (1)") shouldBe false
            }
        }
    }

    test("a read-only CTE stays read-only whatever whitespace and comments separate words") {
        checkAll(ignorable, separator, separator) { prefix, s1, s2 ->
            val sql = prefix + "WITH" + s1 + "x AS (SELECT 1 AS a)" + s2 + "SELECT * FROM x"

            SqlClassifier.isReadOnly(sql) shouldBe true
        }
    }

    test("DML with a CTE is not read-only whatever whitespace and comments separate words") {
        checkAll(separator, separator, writingKeywords) { s1, s2, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                val sql = "WITH" + s1 + "x AS (SELECT 1 AS a)" + s2 + written + " INTO t SELECT a FROM x"

                SqlClassifier.isReadOnly(sql) shouldBe false
            }
        }
    }

    test("DML keywords in string literals do not change the result") {
        checkAll(writingKeywords, separator) { keyword, s1 ->
            val sql = "WITH x AS (SELECT '" + keyword.lowercase() + " me' AS a)" + s1 + "SELECT * FROM x"

            SqlClassifier.isReadOnly(sql) shouldBe true
        }
    }

    test("appending whitespace and comments does not change the result") {
        checkAll(ignorable) { suffix ->
            SqlClassifier.isReadOnly("SELECT 1 " + suffix) shouldBe true
            SqlClassifier.isReadOnly("INSERT INTO t VALUES (1) " + suffix) shouldBe false
        }
    }

    test("input of only whitespace and comments is not read-only") {
        checkAll(ignorable) { text ->
            SqlClassifier.isReadOnly(text) shouldBe false
        }
    }

    test("the PRAGMA name is extracted regardless of leading whitespace, comments, and case") {
        checkAll(ignorable, separator, pragmaNames) { prefix, gap, name ->
            checkAll(1, caseVariants(name)) { written ->
                SqlClassifier.pragmaName(prefix + "PRAGMA" + gap + written) shouldBe name
            }
        }
    }

    test("only the PRAGMA name is returned even with a schema qualifier") {
        checkAll(separator, pragmaNames) { gap, name ->
            SqlClassifier.pragmaName("PRAGMA" + gap + "main." + name) shouldBe name
        }
    }

    test("statements starting with a DDL keyword are DDL regardless of case and preamble") {
        checkAll(ignorable, ddlKeywords) { prefix, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                SqlClassifier.isDdl(prefix + written + " TABLE t (a INTEGER)") shouldBe true
            }
        }
    }

    test("read-only statements and PRAGMA are not DDL") {
        checkAll(ignorable, pragmaNames) { prefix, name ->
            SqlClassifier.isDdl(prefix + "SELECT 1") shouldBe false
            SqlClassifier.isDdl(prefix + "PRAGMA " + name) shouldBe false
        }
    }
})
