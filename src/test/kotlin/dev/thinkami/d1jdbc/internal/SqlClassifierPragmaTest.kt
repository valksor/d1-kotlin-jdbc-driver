package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** Inputs for PRAGMA interception (change C design.md D3) and metadata cache invalidation (D7). */
class SqlClassifierPragmaTest : FunSpec({

    context("identifying PRAGMA") {
        test("extracts the PRAGMA name in lowercase") {
            SqlClassifier.pragmaName("PRAGMA journal_mode") shouldBe "journal_mode"
            SqlClassifier.pragmaName("pragma Journal_Mode") shouldBe "journal_mode"
        }

        test("the PRAGMA name is extracted even with a value or argument") {
            SqlClassifier.pragmaName("PRAGMA foreign_keys = ON") shouldBe "foreign_keys"
            SqlClassifier.pragmaName("PRAGMA table_info('users')") shouldBe "table_info"
            SqlClassifier.pragmaName("PRAGMA table_info(\"weird name\")") shouldBe "table_info"
        }

        test("a schema qualifier is dropped and the PRAGMA name returned") {
            SqlClassifier.pragmaName("PRAGMA main.journal_mode") shouldBe "journal_mode"
            SqlClassifier.pragmaName("PRAGMA main . table_info('t')") shouldBe "table_info"
        }

        test("leading whitespace and comments do not change the result") {
            SqlClassifier.pragmaName("  -- note\n /* c */ PRAGMA journal_mode") shouldBe "journal_mode"
        }

        test("non-PRAGMA statements and a PRAGMA without a name give null") {
            SqlClassifier.pragmaName("SELECT 1") shouldBe null
            SqlClassifier.pragmaName("PRAGMA") shouldBe null
            SqlClassifier.pragmaName("PRAGMA ") shouldBe null
            SqlClassifier.pragmaName("PRAGMA main.") shouldBe null
            SqlClassifier.pragmaName("") shouldBe null
            // A statement where PRAGMA only appears as part of a word is not a PRAGMA statement.
            SqlClassifier.pragmaName("SELECT * FROM pragma_table_info('t')") shouldBe null
        }
    }

    context("identifying DDL") {
        test("CREATE / ALTER / DROP are DDL") {
            SqlClassifier.isDdl("CREATE TABLE t (a INTEGER)") shouldBe true
            SqlClassifier.isDdl("alter table t add column b TEXT") shouldBe true
            SqlClassifier.isDdl("  /* c */ DROP TABLE t") shouldBe true
            SqlClassifier.isDdl("CREATE INDEX i ON t (a)") shouldBe true
        }

        test("queries and DML are not DDL") {
            SqlClassifier.isDdl("SELECT 1") shouldBe false
            SqlClassifier.isDdl("INSERT INTO t VALUES (1)") shouldBe false
            SqlClassifier.isDdl("PRAGMA table_info('t')") shouldBe false
            SqlClassifier.isDdl("") shouldBe false
        }

        test("DDL keywords in string literals do not change the result") {
            SqlClassifier.isDdl("INSERT INTO t VALUES ('DROP TABLE x')") shouldBe false
        }
    }
})
