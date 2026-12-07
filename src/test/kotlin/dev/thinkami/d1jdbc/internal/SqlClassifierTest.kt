package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SqlClassifierTest : FunSpec({

    context("statements judged read-only") {
        test("SELECT") {
            SqlClassifier.isReadOnly("SELECT * FROM t WHERE id = ?") shouldBe true
        }

        test("case-insensitive") {
            SqlClassifier.isReadOnly("select 1") shouldBe true
            SqlClassifier.isReadOnly("SeLeCt 1") shouldBe true
            SqlClassifier.isReadOnly("explain query plan select 1") shouldBe true
        }

        test("skips leading whitespace") {
            SqlClassifier.isReadOnly(" \t\r\n SELECT 1") shouldBe true
        }

        test("skips leading comments") {
            SqlClassifier.isReadOnly("/* hint */ -- note\n  select 1") shouldBe true
            SqlClassifier.isReadOnly("-- c1\n-- c2\nEXPLAIN SELECT 1") shouldBe true
            SqlClassifier.isReadOnly("/* a */ /* b */SELECT 1") shouldBe true
            SqlClassifier.isReadOnly("/*\n * multi-line\n */\nSELECT 1") shouldBe true
        }

        test("EXPLAIN") {
            SqlClassifier.isReadOnly("EXPLAIN SELECT 1") shouldBe true
            SqlClassifier.isReadOnly("EXPLAIN QUERY PLAN SELECT * FROM t") shouldBe true
        }

        test("read-only CTE") {
            SqlClassifier.isReadOnly("WITH cte AS (SELECT 1 AS a) SELECT * FROM cte") shouldBe true
            SqlClassifier.isReadOnly(
                "WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c LIMIT 5) SELECT n FROM c",
            ) shouldBe true
        }

        test("ignores string literals resembling DML keywords in a CTE") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT 'delete me' AS s) SELECT * FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 'it''s an insert' AS s) SELECT * FROM x") shouldBe true
        }

        test("ignores DML keywords in comments inside a CTE") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) /* delete */ SELECT * FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) SELECT * FROM x -- update later") shouldBe true
        }

        test("ignores DML keywords in quoted identifiers") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1 AS a) SELECT \"delete\" FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1 AS a) SELECT [update] FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1 AS a) SELECT `insert` FROM x") shouldBe true
        }

        test("distinguishes identifiers containing DML keywords by word boundary") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT delete_flag FROM t) SELECT * FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT t.updated_at FROM t) SELECT * FROM x") shouldBe true
        }
    }

    context("statements judged not read-only") {
        test("writing statements") {
            SqlClassifier.isReadOnly("INSERT INTO t VALUES (1)") shouldBe false
            SqlClassifier.isReadOnly("UPDATE t SET a = 1") shouldBe false
            SqlClassifier.isReadOnly("DELETE FROM t") shouldBe false
            SqlClassifier.isReadOnly("REPLACE INTO t VALUES (1)") shouldBe false
        }

        test("DDL and other statements") {
            SqlClassifier.isReadOnly("CREATE TABLE t (a INTEGER)") shouldBe false
            SqlClassifier.isReadOnly("DROP TABLE t") shouldBe false
            SqlClassifier.isReadOnly("PRAGMA table_info(t)") shouldBe false
            SqlClassifier.isReadOnly("BEGIN") shouldBe false
        }

        test("DML with a CTE is conservatively not read-only") {
            SqlClassifier.isReadOnly(
                "WITH c AS (SELECT id FROM t) DELETE FROM t WHERE id IN (SELECT id FROM c)",
            ) shouldBe false
            SqlClassifier.isReadOnly("with x as (select 1 as a) insert into t select a from x") shouldBe false
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) UPDATE t SET a = 1") shouldBe false
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) REPLACE INTO t VALUES (1)") shouldBe false
        }

        test("the leading keyword is matched on word boundaries") {
            SqlClassifier.isReadOnly("SELECTED") shouldBe false
            SqlClassifier.isReadOnly("SELECTFROM t") shouldBe false
            SqlClassifier.isReadOnly("WITHOUT ROWID") shouldBe false
            SqlClassifier.isReadOnly("EXPLAINING") shouldBe false
        }

        test("input with no statement") {
            SqlClassifier.isReadOnly("") shouldBe false
            SqlClassifier.isReadOnly("   \n\t ") shouldBe false
            SqlClassifier.isReadOnly("-- comment only") shouldBe false
            SqlClassifier.isReadOnly("/* comment only */") shouldBe false
        }

        test("unterminated block comment") {
            SqlClassifier.isReadOnly("/* unterminated SELECT 1") shouldBe false
        }

        test("a compound SELECT starting with a parenthesis is conservatively not read-only") {
            SqlClassifier.isReadOnly("(SELECT 1) UNION (SELECT 2)") shouldBe false
        }
    }
})
