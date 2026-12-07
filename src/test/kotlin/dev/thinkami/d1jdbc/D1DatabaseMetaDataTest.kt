package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.Json
import dev.thinkami.d1jdbc.internal.JsonObject
import dev.thinkami.d1jdbc.internal.JsonString
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.sql.DatabaseMetaData
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Types

/** sqlite_master listing, with internal tables mixed in to verify they are excluded. */
private const val MASTER_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"name":"_cf_KV","type":"table"},
  {"name":"orders","type":"table"},
  {"name":"sqlite_sequence","type":"table"},
  {"name":"users","type":"table"},
  {"name":"v_summary","type":"view"}
],"meta":{"rows_read":5}}]}
"""

private const val USERS_TABLE_INFO_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"cid":0,"name":"id","type":"INTEGER","notnull":1,"dflt_value":null,"pk":1},
  {"cid":1,"name":"name","type":"TEXT","notnull":1,"dflt_value":null,"pk":0},
  {"cid":2,"name":"score","type":"REAL","notnull":0,"dflt_value":"0.0","pk":0}
],"meta":{"rows_read":3}}]}
"""

/** Table with a composite primary key, to check that KEY_SEQ follows key definition order. */
private const val COMPOSITE_PK_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"cid":0,"name":"left_id","type":"INTEGER","notnull":1,"dflt_value":null,"pk":1},
  {"cid":1,"name":"right_id","type":"INTEGER","notnull":1,"dflt_value":null,"pk":2},
  {"cid":2,"name":"note","type":"TEXT","notnull":0,"dflt_value":null,"pk":0}
],"meta":{"rows_read":3}}]}
"""

private const val ORDERS_FK_BODY = """
{"success":true,"errors":[],"result":[{"results":[
  {"id":0,"seq":0,"table":"users","from":"user_id","to":"id","on_update":"NO ACTION","on_delete":"CASCADE","match":"NONE"}
],"meta":{"rows_read":1}}]}
"""

private const val EMPTY_BODY = """
{"success":true,"errors":[],"result":[{"results":[],"meta":{"rows_read":0}}]}
"""

private fun MockWebServer.takeSql(): String {
    val root = Json.parse(takeRequest().body!!.utf8()) as JsonObject
    return (root.members["sql"] as JsonString).value
}

private fun ResultSet.readAll(vararg columns: String): List<Map<String, Any?>> {
    val rows = mutableListOf<Map<String, Any?>>()
    while (next()) {
        rows.add(columns.associateWith { getObject(it) })
    }
    return rows
}

class D1DatabaseMetaDataTest : FunSpec({

    context("driver and DBMS self-report") {
        test("the driver name states the support scope") {
            withServer { _, connection ->
                connection.metaData.driverName shouldBe "Cloudflare D1 JDBC Driver for JetBrains IDEs"
            }
        }

        test("the driver version equals what Driver reports") {
            withServer { _, connection ->
                val metaData = connection.metaData
                val driver = D1Driver()

                metaData.driverMajorVersion shouldBe driver.majorVersion
                metaData.driverMinorVersion shouldBe driver.minorVersion
                // The 0.0.x patch number appears only in the string (JDBC integer versions have two parts).
                metaData.driverVersion shouldBe "0.0.3"
            }
        }

        test("the DBMS name is SQLite (for the IDE DML dialect detection)") {
            withServer { _, connection ->
                connection.metaData.databaseProductName shouldBe "SQLite"
            }
        }

        test("the DBMS version is a fixed measured value and sends no query") {
            withServer { server, connection ->
                val metaData = connection.metaData

                // D1 rejects sqlite_version() with SQLITE_AUTH, so a fixed value consistent with the
                // measured features is reported (change C design.md D6).
                metaData.databaseProductVersion shouldBe "3.45.1"
                metaData.databaseMajorVersion shouldBe 3
                metaData.databaseMinorVersion shouldBe 45
                server.requestCount shouldBe 0
            }
        }

        test("reports connection info and the URL has no token") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.url shouldContain "jdbc:cloudflare:d1://"
                metaData.connection shouldBe connection
                metaData.isReadOnly shouldBe false
                metaData.identifierQuoteString shouldBe "\""
            }
        }
    }

    context("schema reporting") {
        test("there are no catalogs and only the single schema main") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.catalogs.next() shouldBe false

                val schemas = metaData.schemas.readAll("TABLE_SCHEM", "TABLE_CATALOG")
                schemas shouldBe listOf(mapOf("TABLE_SCHEM" to "main", "TABLE_CATALOG" to null))
            }
        }

        test("schema patterns are matched against main") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.getSchemas(null, "m%").next() shouldBe true
                metaData.getSchemas(null, "main").next() shouldBe true
                metaData.getSchemas(null, "other").next() shouldBe false
                // An empty string matches, for hosts that handle namespaces naively.
                metaData.getSchemas(null, "").next() shouldBe true
            }
        }

        test("reports that schema-qualified SQL is accepted") {
            withServer { _, connection ->
                connection.metaData.supportsSchemasInTableDefinitions() shouldBe true
                connection.metaData.supportsSchemasInDataManipulation() shouldBe true
                connection.metaData.supportsCatalogsInTableDefinitions() shouldBe false
            }
        }
    }

    context("listing tables") {
        test("returns tables and views by name and drops internal tables") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                val rows = connection.metaData.getTables(null, null, null, null)
                    .readAll("TABLE_SCHEM", "TABLE_NAME", "TABLE_TYPE")

                rows shouldBe listOf(
                    mapOf("TABLE_SCHEM" to "main", "TABLE_NAME" to "orders", "TABLE_TYPE" to "TABLE"),
                    mapOf("TABLE_SCHEM" to "main", "TABLE_NAME" to "users", "TABLE_TYPE" to "TABLE"),
                    mapOf("TABLE_SCHEM" to "main", "TABLE_NAME" to "v_summary", "TABLE_TYPE" to "VIEW"),
                )
            }
        }

        test("schema pattern main returns all and other schema names return nothing") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                connection.metaData.getTables(null, "main", null, null)
                    .readAll("TABLE_NAME").size shouldBe 3
                // The table list is cached, so no extra request.
                connection.metaData.getTables(null, "other", null, null).next() shouldBe false
            }
        }

        test("lists by querying sqlite_master") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                connection.metaData.getTables(null, null, null, null)

                val sql = server.takeSql()
                sql shouldContain "sqlite_master"
                sql shouldContain "ORDER BY name"
            }
        }

        test("can filter by name pattern") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                val rows = connection.metaData.getTables(null, null, "us%", null)
                    .readAll("TABLE_NAME")

                rows shouldBe listOf(mapOf("TABLE_NAME" to "users"))
            }
        }

        test("can filter by type") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                val rows = connection.metaData.getTables(null, null, null, arrayOf("VIEW"))
                    .readAll("TABLE_NAME")

                rows shouldBe listOf(mapOf("TABLE_NAME" to "v_summary"))
            }
        }

        test("the table columns follow the JDBC specification") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                val metaData = connection.metaData.getTables(null, null, null, null).metaData

                metaData.columnCount shouldBe 10
                metaData.getColumnName(1) shouldBe "TABLE_CAT"
                metaData.getColumnName(3) shouldBe "TABLE_NAME"
                metaData.getColumnName(4) shouldBe "TABLE_TYPE"
            }
        }

        test("returns the list of table types") {
            withServer { _, connection ->
                connection.metaData.tableTypes.readAll("TABLE_TYPE") shouldBe listOf(
                    mapOf("TABLE_TYPE" to "TABLE"),
                    mapOf("TABLE_TYPE" to "VIEW"),
                )
            }
        }
    }

    context("listing columns") {
        test("returns definition order, nullability, default value, and JDBC type code") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                val rows = connection.metaData.getColumns(null, null, "users", null)
                    .readAll("COLUMN_NAME", "ORDINAL_POSITION", "DATA_TYPE", "TYPE_NAME", "NULLABLE", "IS_NULLABLE", "COLUMN_DEF")

                rows shouldBe listOf(
                    mapOf(
                        "COLUMN_NAME" to "id",
                        "ORDINAL_POSITION" to 1L,
                        "DATA_TYPE" to Types.INTEGER.toLong(),
                        "TYPE_NAME" to "INTEGER",
                        "NULLABLE" to DatabaseMetaData.columnNoNulls.toLong(),
                        "IS_NULLABLE" to "NO",
                        "COLUMN_DEF" to null,
                    ),
                    mapOf(
                        "COLUMN_NAME" to "name",
                        "ORDINAL_POSITION" to 2L,
                        "DATA_TYPE" to Types.VARCHAR.toLong(),
                        "TYPE_NAME" to "TEXT",
                        "NULLABLE" to DatabaseMetaData.columnNoNulls.toLong(),
                        "IS_NULLABLE" to "NO",
                        "COLUMN_DEF" to null,
                    ),
                    mapOf(
                        "COLUMN_NAME" to "score",
                        "ORDINAL_POSITION" to 3L,
                        "DATA_TYPE" to Types.DOUBLE.toLong(),
                        "TYPE_NAME" to "REAL",
                        "NULLABLE" to DatabaseMetaData.columnNullable.toLong(),
                        "IS_NULLABLE" to "YES",
                        "COLUMN_DEF" to "0.0",
                    ),
                )
            }
        }

        test("can filter by column name pattern") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                val rows = connection.metaData.getColumns(null, null, "users", "na%")
                    .readAll("COLUMN_NAME")

                rows shouldBe listOf(mapOf("COLUMN_NAME" to "name"))
            }
        }

        test("the column listing columns follow the JDBC specification") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                val metaData = connection.metaData.getColumns(null, null, "users", null).metaData

                metaData.columnCount shouldBe 24
                metaData.getColumnName(4) shouldBe "COLUMN_NAME"
                metaData.getColumnName(5) shouldBe "DATA_TYPE"
                metaData.getColumnName(17) shouldBe "ORDINAL_POSITION"
            }
        }

        test("the table name is quoted as an identifier when passed to PRAGMA") {
            withServer { server, connection ->
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[
                            {"name":"weird\"name","type":"table"}
                        ],"meta":{}}]}""",
                    ),
                )
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                connection.metaData.getColumns(null, null, null, null)

                server.takeSql()
                val pragmaSql = server.takeSql()
                pragmaSql shouldBe "PRAGMA table_info(\"weird\"\"name\")"
                // If the quotes are paired, the identifier is not closed midway.
                pragmaSql.count { it == '"' } % 2 shouldBe 0
            }
        }
    }

    context("listing primary keys") {
        test("a composite primary key is returned with KEY_SEQ in definition order") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = COMPOSITE_PK_BODY))

                val rows = connection.metaData.getPrimaryKeys(null, null, "link")
                    .readAll("TABLE_NAME", "COLUMN_NAME", "KEY_SEQ")

                rows shouldBe listOf(
                    mapOf("TABLE_NAME" to "link", "COLUMN_NAME" to "left_id", "KEY_SEQ" to 1L),
                    mapOf("TABLE_NAME" to "link", "COLUMN_NAME" to "right_id", "KEY_SEQ" to 2L),
                )
            }
        }

        test("empty for a table without a primary key") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = EMPTY_BODY))

                connection.metaData.getPrimaryKeys(null, null, "t").next() shouldBe false
            }
        }
    }

    context("listing foreign keys") {
        test("returns referencing and referenced sides in JDBC columns") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ORDERS_FK_BODY))

                val rows = connection.metaData.getImportedKeys(null, null, "orders").readAll(
                    "PKTABLE_NAME", "PKCOLUMN_NAME", "FKTABLE_NAME", "FKCOLUMN_NAME", "KEY_SEQ", "DELETE_RULE",
                )

                rows shouldBe listOf(
                    mapOf(
                        "PKTABLE_NAME" to "users",
                        "PKCOLUMN_NAME" to "id",
                        "FKTABLE_NAME" to "orders",
                        "FKCOLUMN_NAME" to "user_id",
                        "KEY_SEQ" to 1L,
                        "DELETE_RULE" to DatabaseMetaData.importedKeyCascade.toLong(),
                    ),
                )
            }
        }

        test("empty for a table without foreign keys") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = EMPTY_BODY))

                connection.metaData.getImportedKeys(null, null, "users").next() shouldBe false
            }
        }

        test("a foreign key without a referenced column is completed with the parent primary key") {
            withServer { server, connection ->
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[
                            {"id":0,"seq":0,"table":"users","from":"user_id","to":null,
                             "on_update":"NO ACTION","on_delete":"NO ACTION","match":"NONE"}
                        ],"meta":{}}]}""",
                    ),
                )
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                val rows = connection.metaData.getImportedKeys(null, null, "orders")
                    .readAll("PKCOLUMN_NAME")

                rows shouldBe listOf(mapOf("PKCOLUMN_NAME" to "id"))
            }
        }

        test("getCrossReference filters by parent and child pair") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ORDERS_FK_BODY))

                val matching = connection.metaData
                    .getCrossReference(null, null, "users", null, null, "orders")
                    .readAll("PKTABLE_NAME", "FKTABLE_NAME")
                matching shouldBe listOf(mapOf("PKTABLE_NAME" to "users", "FKTABLE_NAME" to "orders"))

                // Foreign keys of the same child table are cached, so no extra request.
                connection.metaData
                    .getCrossReference(null, null, "products", null, null, "orders")
                    .next() shouldBe false
                server.requestCount shouldBe 1
            }
        }

        test("the foreign key columns follow the JDBC specification") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = EMPTY_BODY))

                val metaData = connection.metaData.getImportedKeys(null, null, "t").metaData

                metaData.columnCount shouldBe 14
                metaData.getColumnName(3) shouldBe "PKTABLE_NAME"
                metaData.getColumnName(7) shouldBe "FKTABLE_NAME"
                metaData.getColumnName(9) shouldBe "KEY_SEQ"
            }
        }
    }

    context("following schema changes") {
        test("a second listing of the same table is answered from the cache") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                connection.metaData.getColumns(null, null, "users", null).readAll("COLUMN_NAME")
                connection.metaData.getColumns(null, null, "users", null).readAll("COLUMN_NAME")

                // One sqlite_master query and one PRAGMA; the second call makes no round trip.
                server.requestCount shouldBe 2
            }
        }

        test("after DDL it reloads and returns the new schema") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))
                server.enqueue(MockResponse(code = 200, body = EMPTY_BODY))
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """{"success":true,"errors":[],"result":[{"results":[
                            {"cid":0,"name":"id","type":"INTEGER","notnull":1,"dflt_value":null,"pk":1},
                            {"cid":1,"name":"name","type":"TEXT","notnull":1,"dflt_value":null,"pk":0},
                            {"cid":2,"name":"score","type":"REAL","notnull":0,"dflt_value":"0.0","pk":0},
                            {"cid":3,"name":"extra","type":"TEXT","notnull":0,"dflt_value":null,"pk":0}
                        ],"meta":{}}]}""",
                    ),
                )

                connection.metaData.getColumns(null, null, "users", null).readAll("COLUMN_NAME").size shouldBe 3
                connection.createStatement().execute("ALTER TABLE users ADD COLUMN extra TEXT")

                val rows = connection.metaData.getColumns(null, null, "users", null).readAll("COLUMN_NAME")

                rows.map { it["COLUMN_NAME"] } shouldBe listOf("id", "name", "score", "extra")
            }
        }
    }

    context("listings for concepts D1 lacks") {
        test("returns empty result sets without throwing") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.getProcedures(null, null, null).next() shouldBe false
                metaData.getFunctions(null, null, null).next() shouldBe false
                metaData.getUDTs(null, null, null, null).next() shouldBe false
                metaData.getTablePrivileges(null, null, null).next() shouldBe false
                metaData.getIndexInfo(null, null, "t", false, true).next() shouldBe false
                metaData.getBestRowIdentifier(null, null, "t", 0, true).next() shouldBe false
                metaData.getSuperTables(null, null, null).next() shouldBe false
                metaData.getPseudoColumns(null, null, null, null).next() shouldBe false
                metaData.getClientInfoProperties().next() shouldBe false
                metaData.typeInfo.next() shouldBe false
                metaData.catalogs.next() shouldBe false
            }
        }

        test("even when empty they have the JDBC column layout") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.getProcedures(null, null, null).metaData.columnCount shouldBe 9
                metaData.getProcedures(null, null, null).metaData.getColumnName(3) shouldBe "PROCEDURE_NAME"
                metaData.getIndexInfo(null, null, "t", false, true).metaData.columnCount shouldBe 13
                metaData.catalogs.metaData.getColumnName(1) shouldBe "TABLE_CAT"
            }
        }

        test("capability reporting does not throw") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.supportsBatchUpdates() shouldBe true
                metaData.supportsGetGeneratedKeys() shouldBe true
                metaData.supportsTransactions() shouldBe false
                metaData.supportsStoredProcedures() shouldBe false
                metaData.supportsResultSetType(java.sql.ResultSet.TYPE_FORWARD_ONLY) shouldBe true
                metaData.maxTableNameLength shouldBe 0
                metaData.jdbcMajorVersion shouldBe 4
                metaData.searchStringEscape shouldNotBe null
                metaData.sqlKeywords shouldContain "PRAGMA"
            }
        }
    }

    context("obtaining from a connection") {
        test("an open connection returns metadata") {
            withServer { _, connection ->
                connection.metaData shouldNotBe null
                connection.metaData.driverName shouldContain "Cloudflare D1"
            }
        }

        test("the same connection returns the same metadata") {
            withServer { _, connection ->
                connection.metaData shouldBe connection.metaData
            }
        }

        test("cannot be obtained from a closed connection") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.metaData }
            }
        }
    }
})
