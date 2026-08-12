package dev.thinkami.d1jdbc.integration

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet
import java.sql.Types

/**
 * 実 D1 に対するメタデータ列挙の確認。
 *
 * MockWebServer では「D1 が本当にその問い合わせを受け付けるか」を確かめられない。
 * ここでは特に `sqlite_master` への SELECT が通ること（change C design.md Open Question 2）を
 * 最初に確かめ、続けてテーブル・列・主キー・外部キーの列挙を実データで検証する。
 */
@EnabledIf(RequiresD1::class)
class D1MetaDataIntegrationTest : FunSpec({

    val parentTable = D1TestEnvironment.tableName("meta_parent")
    val childTable = D1TestEnvironment.tableName("meta_child")
    lateinit var connection: Connection

    fun ResultSet.column(name: String): List<String> = use {
        buildList { while (next()) add(getString(name) ?: "") }
    }

    beforeSpec {
        connection = D1TestEnvironment.connect()
        connection.createStatement().use { statement ->
            statement.executeUpdate("DROP TABLE IF EXISTS $childTable")
            statement.executeUpdate("DROP TABLE IF EXISTS $parentTable")
            statement.executeUpdate(
                "CREATE TABLE $parentTable (id INTEGER PRIMARY KEY, name TEXT NOT NULL, score REAL)",
            )
            statement.executeUpdate(
                "CREATE TABLE $childTable (" +
                    "id INTEGER PRIMARY KEY, " +
                    "parent_id INTEGER NOT NULL REFERENCES $parentTable(id) ON DELETE CASCADE, " +
                    "memo TEXT DEFAULT 'なし')",
            )
        }
    }

    afterSpec {
        runCatching {
            connection.createStatement().use { statement ->
                statement.executeUpdate("DROP TABLE IF EXISTS $childTable")
                statement.executeUpdate("DROP TABLE IF EXISTS $parentTable")
            }
        }
        connection.close()
    }

    test("sqlite_master への SELECT が D1 で通る") {
        connection.createStatement().use { statement ->
            val rs = statement.executeQuery("SELECT name, type FROM sqlite_master WHERE type = 'table'")

            val names = buildList { while (rs.next()) add(rs.getString("name")) }
            names shouldContain parentTable
        }
    }

    test("DBMS 名は空にならず、バージョンは名乗れないので unknown になる") {
        connection.metaData.databaseProductName shouldBe "Cloudflare D1"
        connection.metaData.databaseProductVersion.shouldNotBeBlank()
        connection.metaData.databaseProductVersion shouldBe "unknown"
    }

    test("D1 は sqlite_version() を拒否する（unknown を返す根拠）") {
        connection.createStatement().use { statement ->
            val ex = shouldThrow<java.sql.SQLException> { statement.executeQuery("SELECT sqlite_version()") }

            ex.message!! shouldContain "sqlite_version"
        }
    }

    test("テーブルが列挙され、内部テーブルは現れない") {
        val names = connection.metaData.getTables(null, null, null, null).column("TABLE_NAME")

        names shouldContain parentTable
        names shouldContain childTable
        names.filter { it.startsWith("_cf_") } shouldBe emptyList()
        names.filter { it.startsWith("sqlite_") } shouldBe emptyList()
        names shouldNotContain "sqlite_sequence"
    }

    test("列が定義順で、型と NULL 許容とともに返る") {
        val rs = connection.metaData.getColumns(null, null, parentTable, null)
        val columns = buildList {
            while (rs.next()) {
                add(
                    Triple(
                        rs.getString("COLUMN_NAME"),
                        rs.getInt("DATA_TYPE"),
                        rs.getInt("NULLABLE"),
                    ),
                )
            }
        }

        columns.map { it.first } shouldBe listOf("id", "name", "score")
        columns[0].second shouldBe Types.INTEGER
        columns[1].second shouldBe Types.VARCHAR
        columns[2].second shouldBe Types.DOUBLE
        columns[1].third shouldBe DatabaseMetaData.columnNoNulls
        columns[2].third shouldBe DatabaseMetaData.columnNullable
    }

    test("主キーを取得できる") {
        val rs = connection.metaData.getPrimaryKeys(null, null, parentTable)

        rs.next() shouldBe true
        rs.getString("COLUMN_NAME") shouldBe "id"
        rs.getInt("KEY_SEQ") shouldBe 1
        rs.next() shouldBe false
    }

    test("外部キーを参照元・参照先とともに取得できる") {
        val rs = connection.metaData.getImportedKeys(null, null, childTable)

        rs.next() shouldBe true
        rs.getString("FKTABLE_NAME") shouldBe childTable
        rs.getString("FKCOLUMN_NAME") shouldBe "parent_id"
        rs.getString("PKTABLE_NAME") shouldBe parentTable
        rs.getString("PKCOLUMN_NAME") shouldBe "id"
        rs.getInt("DELETE_RULE") shouldBe DatabaseMetaData.importedKeyCascade
        rs.next() shouldBe false
    }

    test("外部キーを持たないテーブルでは空") {
        connection.metaData.getImportedKeys(null, null, parentTable).next() shouldBe false
    }

    test("getCrossReference は親子の組で絞り込む") {
        connection.metaData
            .getCrossReference(null, null, parentTable, null, null, childTable)
            .next() shouldBe true
        connection.metaData
            .getCrossReference(null, null, childTable, null, null, childTable)
            .next() shouldBe false
    }

    test("DDL の後は新しいスキーマが見える") {
        val added = D1TestEnvironment.tableName("meta_added")
        try {
            connection.metaData.getTables(null, null, added, null).next() shouldBe false

            connection.createStatement().use { it.executeUpdate("CREATE TABLE $added (a INTEGER)") }

            connection.metaData.getTables(null, null, added, null).next() shouldBe true
            connection.metaData.getColumns(null, null, added, null).column("COLUMN_NAME") shouldBe listOf("a")
        } finally {
            runCatching {
                connection.createStatement().use { it.executeUpdate("DROP TABLE IF EXISTS $added") }
            }
        }
    }
})
