package dev.thinkami.d1jdbc.integration

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.Connection

/**
 * End-to-end vertical check against a real D1 (`d1-jdbc-driver-test`).
 *
 * This is the change B completion gate (PLAN.md §3): SELECT on a real D1 works through the JDBC API.
 * Tables use the `it_` prefix plus a unique per-run suffix and are always dropped in afterSpec.
 */
@EnabledIf(RequiresD1::class)
class D1VerticalSliceIntegrationTest : FunSpec({

    val table = D1TestEnvironment.tableName("slice")
    lateinit var connection: Connection

    beforeSpec {
        connection = D1TestEnvironment.connect()
    }

    afterSpec {
        // A leftover would not block the next run, but always try, to keep the disposable DB clean.
        runCatching {
            connection.createStatement().use { it.executeUpdate("DROP TABLE IF EXISTS $table") }
        }
        connection.close()
    }

    test("the connection is valid") {
        connection.isValid(10) shouldBe true
    }

    test("SELECT 1 works") {
        connection.createStatement().use { statement ->
            val rs = statement.executeQuery("SELECT 1 AS one")

            rs.next() shouldBe true
            rs.getInt("one") shouldBe 1
            rs.next() shouldBe false
        }
    }

    test("creates a table, writes values, and reads them back with their types") {
        connection.createStatement().use { statement ->
            statement.executeUpdate(
                "CREATE TABLE $table (id INTEGER PRIMARY KEY, label TEXT, score REAL, note TEXT)",
            )

            val inserted = statement.executeUpdate(
                "INSERT INTO $table (id, label, score, note) VALUES " +
                    "(1, 'Étiquette – €', 1.5, NULL), " +
                    "(2, 'ascii', -2.25, 'note')",
            )
            inserted shouldBe 2

            val rs = statement.executeQuery("SELECT id, label, score, note FROM $table ORDER BY id")

            rs.next() shouldBe true
            rs.getInt("id") shouldBe 1
            rs.getString("label") shouldBe "Étiquette – €"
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

    test("result set metadata returns column names") {
        connection.createStatement().use { statement ->
            val rs = statement.executeQuery("SELECT id, label FROM $table ORDER BY id")
            rs.next() shouldBe true

            val meta = rs.metaData
            meta.columnCount shouldBe 2
            meta.getColumnName(1) shouldBe "id"
            meta.getColumnName(2) shouldBe "label"
        }
    }

    test("UPDATE changed row count and DELETE are reflected") {
        connection.createStatement().use { statement ->
            statement.executeUpdate("UPDATE $table SET label = 'updated' WHERE id = 2") shouldBe 1
            statement.executeUpdate("DELETE FROM $table WHERE id = 2") shouldBe 1

            val rs = statement.executeQuery("SELECT COUNT(*) AS c FROM $table")
            rs.next() shouldBe true
            rs.getInt("c") shouldBe 1
        }
    }

    test("execute distinguishes SELECT from updates") {
        connection.createStatement().use { statement ->
            statement.execute("SELECT id FROM $table") shouldBe true
            statement.updateCount shouldBe -1

            statement.execute("UPDATE $table SET label = 'again' WHERE id = 1") shouldBe false
            statement.updateCount shouldBe 1
        }
    }

    test("the table can be dropped") {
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
