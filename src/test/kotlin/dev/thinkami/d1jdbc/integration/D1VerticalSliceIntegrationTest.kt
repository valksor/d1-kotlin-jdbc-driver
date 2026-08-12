package dev.thinkami.d1jdbc.integration

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.Connection

/**
 * 実 D1（`d1-jdbc-driver-test`）に対する縦一本の確認。
 *
 * change B の完了ゲート（PLAN.md §3）そのもの: JDBC API 経由で実 D1 への SELECT が通ること。
 * テーブルは `it_` 接頭辞 + 実行ごとの一意な接尾辞で作り、afterSpec で必ず落とす。
 */
@EnabledIf(RequiresD1::class)
class D1VerticalSliceIntegrationTest : FunSpec({

    val table = D1TestEnvironment.tableName("slice")
    lateinit var connection: Connection

    beforeSpec {
        connection = D1TestEnvironment.connect()
    }

    afterSpec {
        // 消し残しても次回を妨げないが、使い捨て DB を汚さないよう必ず試みる。
        runCatching {
            connection.createStatement().use { it.executeUpdate("DROP TABLE IF EXISTS $table") }
        }
        connection.close()
    }

    test("接続が有効である") {
        connection.isValid(10) shouldBe true
    }

    test("SELECT 1 が通る") {
        connection.createStatement().use { statement ->
            val rs = statement.executeQuery("SELECT 1 AS one")

            rs.next() shouldBe true
            rs.getInt("one") shouldBe 1
            rs.next() shouldBe false
        }
    }

    test("テーブルを作って値を書き、型どおりに読み戻せる") {
        connection.createStatement().use { statement ->
            statement.executeUpdate(
                "CREATE TABLE $table (id INTEGER PRIMARY KEY, label TEXT, score REAL, note TEXT)",
            )

            val inserted = statement.executeUpdate(
                "INSERT INTO $table (id, label, score, note) VALUES " +
                    "(1, '日本語のラベル', 1.5, NULL), " +
                    "(2, 'ascii', -2.25, 'note')",
            )
            inserted shouldBe 2

            val rs = statement.executeQuery("SELECT id, label, score, note FROM $table ORDER BY id")

            rs.next() shouldBe true
            rs.getInt("id") shouldBe 1
            rs.getString("label") shouldBe "日本語のラベル"
            rs.getDouble("score") shouldBe 1.5
            rs.getString("note") shouldBe null
            rs.wasNull() shouldBe true

            rs.next() shouldBe true
            rs.getLong("id") shouldBe 2L
            rs.getString("label") shouldBe "ascii"
            rs.getDouble("score") shouldBe -2.25
            rs.getString("note") shouldBe "note"
            rs.wasNull() shouldBe false

            rs.next() shouldBe false
        }
    }

    test("結果集合メタデータが列名を返す") {
        connection.createStatement().use { statement ->
            val rs = statement.executeQuery("SELECT id, label FROM $table ORDER BY id")
            rs.next() shouldBe true

            val meta = rs.metaData
            meta.columnCount shouldBe 2
            meta.getColumnName(1) shouldBe "id"
            meta.getColumnName(2) shouldBe "label"
        }
    }

    test("UPDATE の変更行数と DELETE が反映される") {
        connection.createStatement().use { statement ->
            statement.executeUpdate("UPDATE $table SET label = 'updated' WHERE id = 2") shouldBe 1
            statement.executeUpdate("DELETE FROM $table WHERE id = 2") shouldBe 1

            val rs = statement.executeQuery("SELECT COUNT(*) AS c FROM $table")
            rs.next() shouldBe true
            rs.getInt("c") shouldBe 1
        }
    }

    test("execute は SELECT と更新文を区別する") {
        connection.createStatement().use { statement ->
            statement.execute("SELECT id FROM $table") shouldBe true
            statement.updateCount shouldBe -1

            statement.execute("UPDATE $table SET label = 'again' WHERE id = 1") shouldBe false
            statement.updateCount shouldBe 1
        }
    }

    test("テーブルを落とせる") {
        connection.createStatement().use { statement ->
            statement.executeUpdate("DROP TABLE $table")

            val rs = statement.executeQuery(
                "SELECT COUNT(*) AS c FROM sqlite_master WHERE type = 'table' AND name = '$table'",
            )
            rs.next() shouldBe true
            rs.getInt("c") shouldBe 0
        }
    }
})
