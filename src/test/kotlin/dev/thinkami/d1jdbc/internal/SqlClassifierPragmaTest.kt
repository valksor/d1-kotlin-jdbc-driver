package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** PRAGMA 横取り（change C design.md D3）とメタデータキャッシュ破棄（D7）の判定材料。 */
class SqlClassifierPragmaTest : FunSpec({

    context("PRAGMA の識別") {
        test("PRAGMA 名を小文字で取り出す") {
            SqlClassifier.pragmaName("PRAGMA journal_mode") shouldBe "journal_mode"
            SqlClassifier.pragmaName("pragma Journal_Mode") shouldBe "journal_mode"
        }

        test("値の設定・引数付きでも PRAGMA 名は取り出せる") {
            SqlClassifier.pragmaName("PRAGMA foreign_keys = ON") shouldBe "foreign_keys"
            SqlClassifier.pragmaName("PRAGMA table_info('users')") shouldBe "table_info"
            SqlClassifier.pragmaName("PRAGMA table_info(\"weird name\")") shouldBe "table_info"
        }

        test("スキーマ修飾はスキーマ名を捨てて PRAGMA 名を返す") {
            SqlClassifier.pragmaName("PRAGMA main.journal_mode") shouldBe "journal_mode"
            SqlClassifier.pragmaName("PRAGMA main . table_info('t')") shouldBe "table_info"
        }

        test("先頭の空白とコメントは判定を変えない") {
            SqlClassifier.pragmaName("  -- note\n /* c */ PRAGMA journal_mode") shouldBe "journal_mode"
        }

        test("PRAGMA でない文と名前の無い PRAGMA は null") {
            SqlClassifier.pragmaName("SELECT 1") shouldBe null
            SqlClassifier.pragmaName("PRAGMA") shouldBe null
            SqlClassifier.pragmaName("PRAGMA ") shouldBe null
            SqlClassifier.pragmaName("PRAGMA main.") shouldBe null
            SqlClassifier.pragmaName("") shouldBe null
            // 語の一部として PRAGMA が現れるだけの文は PRAGMA 文ではない。
            SqlClassifier.pragmaName("SELECT * FROM pragma_table_info('t')") shouldBe null
        }
    }

    context("DDL の識別") {
        test("CREATE / ALTER / DROP は DDL") {
            SqlClassifier.isDdl("CREATE TABLE t (a INTEGER)") shouldBe true
            SqlClassifier.isDdl("alter table t add column b TEXT") shouldBe true
            SqlClassifier.isDdl("  /* c */ DROP TABLE t") shouldBe true
            SqlClassifier.isDdl("CREATE INDEX i ON t (a)") shouldBe true
        }

        test("問い合わせと DML は DDL でない") {
            SqlClassifier.isDdl("SELECT 1") shouldBe false
            SqlClassifier.isDdl("INSERT INTO t VALUES (1)") shouldBe false
            SqlClassifier.isDdl("PRAGMA table_info('t')") shouldBe false
            SqlClassifier.isDdl("") shouldBe false
        }

        test("文字列リテラル中の DDL キーワードは判定を変えない") {
            SqlClassifier.isDdl("INSERT INTO t VALUES ('DROP TABLE x')") shouldBe false
        }
    }
})
