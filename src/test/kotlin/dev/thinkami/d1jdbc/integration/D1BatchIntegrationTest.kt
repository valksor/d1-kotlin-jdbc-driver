package dev.thinkami.d1jdbc.integration

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.sql.BatchUpdateException
import java.sql.Connection
import java.sql.Statement

/**
 * 準備済み文・生成キー・バッチを実 D1 で確認する。
 *
 * ここで確かめたい核心は、2 つのバッチの意味論の違いが実物でもそのとおりであること:
 * 文のバッチ（複数文 1 リクエスト）は原子的で、準備済み文のバッチ（リクエスト分割）は
 * 原子的でない（PLAN.md §7 / change C design.md D4）。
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
            // name の一意制約を、バッチ途中の失敗を起こす仕掛けに使う。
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

    test("バインド付き INSERT の生成キーで書いた行を読み戻せる") {
        truncate()
        val insert = connection.prepareStatement(
            "INSERT INTO $table (name, score) VALUES (?, ?)",
            Statement.RETURN_GENERATED_KEYS,
        )
        insert.setString(1, "太郎")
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
                rs.getString("name") shouldBe "太郎"
                rs.getDouble("score") shouldBe 1.5
            }
        }
        insert.close()
    }

    test("NULL のバインドが NULL として書き込まれる") {
        truncate()
        connection.prepareStatement("INSERT INTO $table (name, score) VALUES (?, ?)").use { insert ->
            insert.setString(1, "次郎")
            insert.setNull(2, java.sql.Types.DOUBLE)
            insert.executeUpdate()
        }

        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT score FROM $table WHERE name = '次郎'").use { rs ->
                rs.next() shouldBe true
                rs.getObject("score") shouldBe null
                rs.wasNull() shouldBe true
            }
        }
    }

    test("文のバッチは 1 リクエストで実行され、更新件数が文ごとに返る") {
        truncate()
        connection.createStatement().use { statement ->
            statement.addBatch("INSERT INTO $table (name) VALUES ('一郎')")
            statement.addBatch("INSERT INTO $table (name) VALUES ('二郎')")
            statement.addBatch("INSERT INTO $table (name) VALUES ('三郎')")

            statement.executeBatch() shouldBe intArrayOf(1, 1, 1)
        }

        countRows() shouldBe 3
    }

    test("文のバッチは原子的で、途中で失敗すると先行文も残らない") {
        truncate()
        connection.createStatement().use { statement ->
            statement.addBatch("INSERT INTO $table (name) VALUES ('先行')")
            // 同じ name を 2 度入れて一意制約に当てる。
            statement.addBatch("INSERT INTO $table (name) VALUES ('重複')")
            statement.addBatch("INSERT INTO $table (name) VALUES ('重複')")

            shouldThrow<BatchUpdateException> { statement.executeBatch() }
        }

        // D1 の暗黙トランザクションによりバッチ全体がロールバックされる。
        countRows() shouldBe 0
    }

    test("準備済み文のバッチは非原子的で、成功済みの項目は残る") {
        truncate()
        connection.prepareStatement("INSERT INTO $table (name) VALUES (?)").use { insert ->
            for (name in listOf("先行", "重複", "重複")) {
                insert.setString(1, name)
                insert.addBatch()
            }

            val ex = shouldThrow<BatchUpdateException> { insert.executeBatch() }

            // 1 件目と 2 件目は別リクエストで通っており、取り消されない。
            ex.updateCounts shouldBe intArrayOf(1, 1)
        }

        countRows() shouldBe 2
    }

    test("準備済み文のバッチが全件成功すると件数が並んで返る") {
        truncate()
        connection.prepareStatement("INSERT INTO $table (name, score) VALUES (?, ?)").use { insert ->
            for ((index, name) in listOf("甲", "乙", "丙").withIndex()) {
                insert.setString(1, name)
                insert.setDouble(2, index.toDouble())
                insert.addBatch()
            }

            insert.executeBatch() shouldBe intArrayOf(1, 1, 1)
        }

        countRows() shouldBe 3
    }
})
