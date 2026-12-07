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
 * Metadata listing against a real D1.
 *
 * MockWebServer cannot show whether D1 really accepts these queries.
 * First check in particular that SELECT on `sqlite_master` works (change C design.md Open Question 2),
 * then verify table, column, primary key, and foreign key listings with real data.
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
                    "memo TEXT DEFAULT 'none')",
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

    test("SELECT on sqlite_master works on D1") {
        connection.createStatement().use { statement ->
            val rs = statement.executeQuery("SELECT name, type FROM sqlite_master WHERE type = 'table'")

            val names = buildList { while (rs.next()) add(rs.getString("name")) }
            names shouldContain parentTable
        }
    }

    test("the DBMS name is SQLite and the version is a fixed measured value") {
        connection.metaData.databaseProductName shouldBe "SQLite"
        connection.metaData.databaseProductVersion.shouldNotBeBlank()
        connection.metaData.databaseProductVersion shouldBe "3.45.1"
    }

    test("D1 rejects sqlite_version() (the reason for the fixed value)") {
        connection.createStatement().use { statement ->
            val ex = shouldThrow<java.sql.SQLException> { statement.executeQuery("SELECT sqlite_version()") }

            ex.message!! shouldContain "sqlite_version"
        }
    }

    test("tables are listed and internal tables do not appear") {
        val names = connection.metaData.getTables(null, null, null, null).column("TABLE_NAME")

        names shouldContain parentTable
        names shouldContain childTable
        names.filter { it.startsWith("_cf_") } shouldBe emptyList()
        names.filter { it.startsWith("sqlite_") } shouldBe emptyList()
        names shouldNotContain "sqlite_sequence"
    }

    test("columns are returned in definition order with types and nullability") {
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

    test("the primary key can be retrieved") {
        val rs = connection.metaData.getPrimaryKeys(null, null, parentTable)

        rs.next() shouldBe true
        rs.getString("COLUMN_NAME") shouldBe "id"
        rs.getInt("KEY_SEQ") shouldBe 1
        rs.next() shouldBe false
    }

    test("foreign keys can be retrieved with referencing and referenced sides") {
        val rs = connection.metaData.getImportedKeys(null, null, childTable)

        rs.next() shouldBe true
        rs.getString("FKTABLE_NAME") shouldBe childTable
        rs.getString("FKCOLUMN_NAME") shouldBe "parent_id"
        rs.getString("PKTABLE_NAME") shouldBe parentTable
        rs.getString("PKCOLUMN_NAME") shouldBe "id"
        rs.getInt("DELETE_RULE") shouldBe DatabaseMetaData.importedKeyCascade
        rs.next() shouldBe false
    }

    test("empty for a table without foreign keys") {
        connection.metaData.getImportedKeys(null, null, parentTable).next() shouldBe false
    }

    test("getCrossReference filters by parent and child pair") {
        connection.metaData
            .getCrossReference(null, null, parentTable, null, null, childTable)
            .next() shouldBe true
        connection.metaData
            .getCrossReference(null, null, childTable, null, null, childTable)
            .next() shouldBe false
    }

    test("the new schema is visible after DDL") {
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
