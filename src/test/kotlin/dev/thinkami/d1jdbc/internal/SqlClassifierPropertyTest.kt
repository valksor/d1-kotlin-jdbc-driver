package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.of
import io.kotest.property.checkAll

/** 空白と SQL コメントの並び。コメント中には DML キーワードも混ぜる。 */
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
        "/*\n * 複数行\n */",
    ),
    0..4,
).map { it.joinToString("") }

/** 語の区切りとして安全な空白・コメント列。 */
private val separator: Arb<String> = ignorable.map { " " + it + " " }

private fun caseVariants(word: String): Arb<String> =
    Arb.list(Arb.boolean(), word.length..word.length).map { flags ->
        word.mapIndexed { i, c -> if (flags[i]) c.uppercaseChar() else c.lowercaseChar() }
            .joinToString("")
    }

private val readOnlyKeywords: Arb<String> = Arb.of("SELECT", "EXPLAIN")

private val writingKeywords: Arb<String> = Arb.of("INSERT", "UPDATE", "DELETE", "REPLACE")

private val ddlKeywords: Arb<String> = Arb.of("CREATE", "ALTER", "DROP")

/** PRAGMA 名は小文字で返る契約なので、期待値をそのまま使えるよう小文字で持つ。 */
private val pragmaNames: Arb<String> =
    Arb.of("journal_mode", "table_info", "foreign_key_list", "foreign_keys", "encoding", "user_version")

class SqlClassifierPropertyTest : FunSpec({

    test("先頭の空白・コメント・大文字小文字によらず SELECT / EXPLAIN は読み取り専用") {
        checkAll(ignorable, readOnlyKeywords) { prefix, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                SqlClassifier.isReadOnly(prefix + written + " 1 FROM t") shouldBe true
            }
        }
    }

    test("先頭の空白・コメント・大文字小文字によらず更新系文は非読み取り専用") {
        checkAll(ignorable, writingKeywords) { prefix, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                SqlClassifier.isReadOnly(prefix + written + " INTO t VALUES (1)") shouldBe false
            }
        }
    }

    test("読み取り専用の CTE は語の間の空白・コメントによらず読み取り専用") {
        checkAll(ignorable, separator, separator) { prefix, s1, s2 ->
            val sql = prefix + "WITH" + s1 + "x AS (SELECT 1 AS a)" + s2 + "SELECT * FROM x"

            SqlClassifier.isReadOnly(sql) shouldBe true
        }
    }

    test("CTE 付き DML は語の間の空白・コメントによらず非読み取り専用") {
        checkAll(separator, separator, writingKeywords) { s1, s2, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                val sql = "WITH" + s1 + "x AS (SELECT 1 AS a)" + s2 + written + " INTO t SELECT a FROM x"

                SqlClassifier.isReadOnly(sql) shouldBe false
            }
        }
    }

    test("文字列リテラル中の DML キーワードは判定を変えない") {
        checkAll(writingKeywords, separator) { keyword, s1 ->
            val sql = "WITH x AS (SELECT '" + keyword.lowercase() + " me' AS a)" + s1 + "SELECT * FROM x"

            SqlClassifier.isReadOnly(sql) shouldBe true
        }
    }

    test("末尾に空白・コメントを足しても判定は変わらない") {
        checkAll(ignorable) { suffix ->
            SqlClassifier.isReadOnly("SELECT 1 " + suffix) shouldBe true
            SqlClassifier.isReadOnly("INSERT INTO t VALUES (1) " + suffix) shouldBe false
        }
    }

    test("空白とコメントだけの入力は非読み取り専用") {
        checkAll(ignorable) { text ->
            SqlClassifier.isReadOnly(text) shouldBe false
        }
    }

    test("PRAGMA 名は前置きの空白・コメント・大文字小文字によらず取り出せる") {
        checkAll(ignorable, separator, pragmaNames) { prefix, gap, name ->
            checkAll(1, caseVariants(name)) { written ->
                SqlClassifier.pragmaName(prefix + "PRAGMA" + gap + written) shouldBe name
            }
        }
    }

    test("スキーマ修飾があっても PRAGMA 名だけが返る") {
        checkAll(separator, pragmaNames) { gap, name ->
            SqlClassifier.pragmaName("PRAGMA" + gap + "main." + name) shouldBe name
        }
    }

    test("DDL キーワードで始まる文は大文字小文字・前置きによらず DDL") {
        checkAll(ignorable, ddlKeywords) { prefix, keyword ->
            checkAll(1, caseVariants(keyword)) { written ->
                SqlClassifier.isDdl(prefix + written + " TABLE t (a INTEGER)") shouldBe true
            }
        }
    }

    test("読み取り専用文と PRAGMA は DDL でない") {
        checkAll(ignorable, pragmaNames) { prefix, name ->
            SqlClassifier.isDdl(prefix + "SELECT 1") shouldBe false
            SqlClassifier.isDdl(prefix + "PRAGMA " + name) shouldBe false
        }
    }
})
