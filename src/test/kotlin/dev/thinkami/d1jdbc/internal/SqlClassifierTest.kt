package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SqlClassifierTest : FunSpec({

    context("読み取り専用と判定される文") {
        test("SELECT") {
            SqlClassifier.isReadOnly("SELECT * FROM t WHERE id = ?") shouldBe true
        }

        test("大文字小文字を区別しない") {
            SqlClassifier.isReadOnly("select 1") shouldBe true
            SqlClassifier.isReadOnly("SeLeCt 1") shouldBe true
            SqlClassifier.isReadOnly("explain query plan select 1") shouldBe true
        }

        test("先頭の空白を読み飛ばす") {
            SqlClassifier.isReadOnly(" \t\r\n SELECT 1") shouldBe true
        }

        test("先頭のコメントを読み飛ばす") {
            SqlClassifier.isReadOnly("/* hint */ -- note\n  select 1") shouldBe true
            SqlClassifier.isReadOnly("-- c1\n-- c2\nEXPLAIN SELECT 1") shouldBe true
            SqlClassifier.isReadOnly("/* a */ /* b */SELECT 1") shouldBe true
            SqlClassifier.isReadOnly("/*\n * 複数行\n */\nSELECT 1") shouldBe true
        }

        test("EXPLAIN") {
            SqlClassifier.isReadOnly("EXPLAIN SELECT 1") shouldBe true
            SqlClassifier.isReadOnly("EXPLAIN QUERY PLAN SELECT * FROM t") shouldBe true
        }

        test("読み取り専用の CTE") {
            SqlClassifier.isReadOnly("WITH cte AS (SELECT 1 AS a) SELECT * FROM cte") shouldBe true
            SqlClassifier.isReadOnly(
                "WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c LIMIT 5) SELECT n FROM c",
            ) shouldBe true
        }

        test("CTE 内の DML キーワードらしき文字列リテラルは無視する") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT 'delete me' AS s) SELECT * FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 'it''s an insert' AS s) SELECT * FROM x") shouldBe true
        }

        test("CTE 内のコメントに現れる DML キーワードは無視する") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) /* delete */ SELECT * FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) SELECT * FROM x -- update later") shouldBe true
        }

        test("引用符付き識別子に現れる DML キーワードは無視する") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1 AS a) SELECT \"delete\" FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1 AS a) SELECT [update] FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1 AS a) SELECT `insert` FROM x") shouldBe true
        }

        test("DML キーワードを部分文字列に含む識別子は単語境界で区別する") {
            SqlClassifier.isReadOnly("WITH x AS (SELECT delete_flag FROM t) SELECT * FROM x") shouldBe true
            SqlClassifier.isReadOnly("WITH x AS (SELECT t.updated_at FROM t) SELECT * FROM x") shouldBe true
        }
    }

    context("非読み取り専用と判定される文") {
        test("更新系文") {
            SqlClassifier.isReadOnly("INSERT INTO t VALUES (1)") shouldBe false
            SqlClassifier.isReadOnly("UPDATE t SET a = 1") shouldBe false
            SqlClassifier.isReadOnly("DELETE FROM t") shouldBe false
            SqlClassifier.isReadOnly("REPLACE INTO t VALUES (1)") shouldBe false
        }

        test("DDL とその他の文") {
            SqlClassifier.isReadOnly("CREATE TABLE t (a INTEGER)") shouldBe false
            SqlClassifier.isReadOnly("DROP TABLE t") shouldBe false
            SqlClassifier.isReadOnly("PRAGMA table_info(t)") shouldBe false
            SqlClassifier.isReadOnly("BEGIN") shouldBe false
        }

        test("CTE 付き DML は保守的に非読み取り専用とする") {
            SqlClassifier.isReadOnly(
                "WITH c AS (SELECT id FROM t) DELETE FROM t WHERE id IN (SELECT id FROM c)",
            ) shouldBe false
            SqlClassifier.isReadOnly("with x as (select 1 as a) insert into t select a from x") shouldBe false
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) UPDATE t SET a = 1") shouldBe false
            SqlClassifier.isReadOnly("WITH x AS (SELECT 1) REPLACE INTO t VALUES (1)") shouldBe false
        }

        test("先頭キーワードは単語境界で判定する") {
            SqlClassifier.isReadOnly("SELECTED") shouldBe false
            SqlClassifier.isReadOnly("SELECTFROM t") shouldBe false
            SqlClassifier.isReadOnly("WITHOUT ROWID") shouldBe false
            SqlClassifier.isReadOnly("EXPLAINING") shouldBe false
        }

        test("文がない入力") {
            SqlClassifier.isReadOnly("") shouldBe false
            SqlClassifier.isReadOnly("   \n\t ") shouldBe false
            SqlClassifier.isReadOnly("-- comment only") shouldBe false
            SqlClassifier.isReadOnly("/* comment only */") shouldBe false
        }

        test("閉じられていないブロックコメント") {
            SqlClassifier.isReadOnly("/* unterminated SELECT 1") shouldBe false
        }

        test("括弧で始まる複合 SELECT は保守的に非読み取り専用とする") {
            SqlClassifier.isReadOnly("(SELECT 1) UNION (SELECT 2)") shouldBe false
        }
    }
})
