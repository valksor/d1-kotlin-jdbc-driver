package dev.thinkami.d1jdbc.integration

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.BatchUpdateException
import java.sql.Connection
import java.sql.Statement

/**
 * Checks prepared statements, generated keys, and batches against a real D1.
 *
 * The core point is that the semantics of the two batch kinds differ in reality as described:
 * a statement batch (many statements, one request) is atomic, while a prepared statement batch
 * (split into requests) is not (PLAN.md §7 / change C design.md D4).
 */
@EnabledIf(RequiresD1::class)
class D1BatchIntegrationTest : FunSpec({

    val table = D1TestEnvironment.tableName("batch")
    lateinit var connection: Connection

    fun countRows(): Int =
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) AS c FROM $table").use { rs ->
                rs.next()
                rs.getInt("c")
            }
        }

    fun truncate() {
        connection.createStatement().use { it.executeUpdate("DELETE FROM $table") }
    }

    beforeSpec {
        connection = D1TestEnvironment.connect()
        connection.createStatement().use { statement ->
            statement.executeUpdate("DROP TABLE IF EXISTS $table")
            // The unique constraint on name is the device for failing midway through a batch.
            statement.executeUpdate(
                "CREATE TABLE $table (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE, score REAL)",
            )
        }
    }

    afterSpec {
        runCatching {
            connection.createStatement().use { it.executeUpdate("DROP TABLE IF EXISTS $table") }
        }
        connection.close()
    }

    test("a row written by a bound INSERT can be read back via its generated key") {
        truncate()
        val insert = connection.prepareStatement(
            "INSERT INTO $table (name, score) VALUES (?, ?)",
            Statement.RETURN_GENERATED_KEYS,
        )
        insert.setString(1, "Zoë")
        insert.setDouble(2, 1.5)

        insert.executeUpdate() shouldBe 1

        val key = insert.generatedKeys.use { keys ->
            keys.next() shouldBe true
            keys.getLong(1)
        }

        connection.prepareStatement("SELECT name, score FROM $table WHERE id = ?").use { select ->
            select.setLong(1, key)
            select.executeQuery().use { rs ->
                rs.next() shouldBe true
                rs.getString("name") shouldBe "Zoë"
                rs.getDouble("score") shouldBe 1.5
            }
        }
        insert.close()
    }

    test("a bound NULL is written as NULL") {
        truncate()
        connection.prepareStatement("INSERT INTO $table (name, score) VALUES (?, ?)").use { insert ->
            insert.setString(1, "Chloé")
            insert.setNull(2, java.sql.Types.DOUBLE)
            insert.executeUpdate()
        }

        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT score FROM $table WHERE name = 'Chloé'").use { rs ->
                rs.next() shouldBe true
                rs.getObject("score") shouldBe null
                rs.wasNull() shouldBe true
            }
        }
    }

    test("a statement batch runs in one request and returns per-statement update counts") {
        truncate()
        connection.createStatement().use { statement ->
            statement.addBatch("INSERT INTO $table (name) VALUES ('Anaïs')")
            statement.addBatch("INSERT INTO $table (name) VALUES ('Björn')")
            statement.addBatch("INSERT INTO $table (name) VALUES ('Dóra')")

            statement.executeBatch() shouldBe intArrayOf(1, 1, 1)
        }

        countRows() shouldBe 3
    }

    test("a statement batch is atomic and a midway failure leaves no earlier statements") {
        truncate()
        connection.createStatement().use { statement ->
            statement.addBatch("INSERT INTO $table (name) VALUES ('first')")
            // Insert the same name twice to hit the unique constraint.
            statement.addBatch("INSERT INTO $table (name) VALUES ('duplicate')")
            statement.addBatch("INSERT INTO $table (name) VALUES ('duplicate')")

            shouldThrow<BatchUpdateException> { statement.executeBatch() }
        }

        // D1's implicit transaction rolls back the whole batch.
        countRows() shouldBe 0
    }

    test("a prepared statement batch is not atomic and successful items remain") {
        truncate()
        connection.prepareStatement("INSERT INTO $table (name) VALUES (?)").use { insert ->
            for (name in listOf("first", "duplicate", "duplicate")) {
                insert.setString(1, name)
                insert.addBatch()
            }

            val ex = shouldThrow<BatchUpdateException> { insert.executeBatch() }

            // Items 1 and 2 went through in separate requests and are not undone.
            ex.updateCounts shouldBe intArrayOf(1, 1)
        }

        countRows() shouldBe 2
    }

    test("a fully successful prepared statement batch returns the counts in order") {
        truncate()
        connection.prepareStatement("INSERT INTO $table (name, score) VALUES (?, ?)").use { insert ->
            for ((index, name) in listOf("alpha", "beta", "gamma").withIndex()) {
                insert.setString(1, name)
                insert.setDouble(2, index.toDouble())
                insert.addBatch()
            }

            insert.executeBatch() shouldBe intArrayOf(1, 1, 1)
        }

        countRows() shouldBe 3
    }
})
