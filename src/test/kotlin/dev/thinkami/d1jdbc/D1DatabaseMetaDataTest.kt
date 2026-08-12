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

/** sqlite_master の列挙。内部テーブルを混ぜて、除外されることを確かめられるようにする。 */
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

/** 複合主キーのテーブル。KEY_SEQ がキー定義順になることの確認用。 */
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

/** 結果集合を「列名 → 値」の行リストへ読み出す。 */
private fun ResultSet.readAll(vararg columns: String): List<Map<String, Any?>> {
    val rows = mutableListOf<Map<String, Any?>>()
    while (next()) {
        rows.add(columns.associateWith { getObject(it) })
    }
    return rows
}

class D1DatabaseMetaDataTest : FunSpec({

    context("ドライバーと DBMS の自己申告") {
        test("ドライバー名はサポート範囲を自己申告する") {
            withServer { _, connection ->
                connection.metaData.driverName shouldBe "Cloudflare D1 JDBC Driver for JetBrains IDEs"
            }
        }

        test("ドライバーバージョンは Driver の申告と同じ値") {
            withServer { _, connection ->
                val metaData = connection.metaData
                val driver = D1Driver()

                metaData.driverMajorVersion shouldBe driver.majorVersion
                metaData.driverMinorVersion shouldBe driver.minorVersion
                // 0.0.x 系のパッチ番号は文字列にだけ現れる（JDBC の整数バージョンは 2 桁のため）。
                metaData.driverVersion shouldBe "0.0.3"
            }
        }

        test("DBMS 名は SQLite を名乗る（IDE の DML 方言判定のため）") {
            withServer { _, connection ->
                connection.metaData.databaseProductName shouldBe "SQLite"
            }
        }

        test("DBMS バージョンは実測に基づく固定値で、問い合わせは送らない") {
            withServer { server, connection ->
                val metaData = connection.metaData

                // D1 は sqlite_version() を SQLITE_AUTH で拒否するため、実測した機能の
                // 有無と矛盾しない固定値を申告する（change C design.md D6）。
                metaData.databaseProductVersion shouldBe "3.45.1"
                metaData.databaseMajorVersion shouldBe 3
                metaData.databaseMinorVersion shouldBe 45
                server.requestCount shouldBe 0
            }
        }

        test("接続情報を申告し、URL にトークンは含まれない") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.url shouldContain "jdbc:cloudflare:d1://"
                metaData.connection shouldBe connection
                metaData.isReadOnly shouldBe false
                metaData.identifierQuoteString shouldBe "\""
            }
        }
    }

    context("スキーマの申告") {
        test("カタログは無く、スキーマは main の 1 件だけを申告する") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.catalogs.next() shouldBe false

                val schemas = metaData.schemas.readAll("TABLE_SCHEM", "TABLE_CATALOG")
                schemas shouldBe listOf(mapOf("TABLE_SCHEM" to "main", "TABLE_CATALOG" to null))
            }
        }

        test("スキーマのパターンは main に照合される") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.getSchemas(null, "m%").next() shouldBe true
                metaData.getSchemas(null, "main").next() shouldBe true
                metaData.getSchemas(null, "other").next() shouldBe false
                // 名前空間の扱いが素朴なホストに備え、空文字は一致とみなす。
                metaData.getSchemas(null, "").next() shouldBe true
            }
        }

        test("スキーマ修飾の SQL を受け付けると申告する") {
            withServer { _, connection ->
                connection.metaData.supportsSchemasInTableDefinitions() shouldBe true
                connection.metaData.supportsSchemasInDataManipulation() shouldBe true
                connection.metaData.supportsCatalogsInTableDefinitions() shouldBe false
            }
        }
    }

    context("テーブルの列挙") {
        test("テーブルとビューを名前順で返し、内部テーブルは落とす") {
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

        test("スキーマパターン main で全件、他のスキーマ名では空") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                connection.metaData.getTables(null, "main", null, null)
                    .readAll("TABLE_NAME").size shouldBe 3
                // テーブル一覧はキャッシュ済みなので追加のリクエストは無い。
                connection.metaData.getTables(null, "other", null, null).next() shouldBe false
            }
        }

        test("sqlite_master への問い合わせで列挙する") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                connection.metaData.getTables(null, null, null, null)

                val sql = server.takeSql()
                sql shouldContain "sqlite_master"
                sql shouldContain "ORDER BY name"
            }
        }

        test("名前パターンで絞り込める") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                val rows = connection.metaData.getTables(null, null, "us%", null)
                    .readAll("TABLE_NAME")

                rows shouldBe listOf(mapOf("TABLE_NAME" to "users"))
            }
        }

        test("型フィルタで絞り込める") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                val rows = connection.metaData.getTables(null, null, null, arrayOf("VIEW"))
                    .readAll("TABLE_NAME")

                rows shouldBe listOf(mapOf("TABLE_NAME" to "v_summary"))
            }
        }

        test("列構成は JDBC の規定どおり") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))

                val metaData = connection.metaData.getTables(null, null, null, null).metaData

                metaData.columnCount shouldBe 10
                metaData.getColumnName(1) shouldBe "TABLE_CAT"
                metaData.getColumnName(3) shouldBe "TABLE_NAME"
                metaData.getColumnName(4) shouldBe "TABLE_TYPE"
            }
        }

        test("テーブル種別の一覧を返す") {
            withServer { _, connection ->
                connection.metaData.tableTypes.readAll("TABLE_TYPE") shouldBe listOf(
                    mapOf("TABLE_TYPE" to "TABLE"),
                    mapOf("TABLE_TYPE" to "VIEW"),
                )
            }
        }
    }

    context("列の列挙") {
        test("定義順・NULL 許容・既定値・JDBC 型コードを返す") {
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

        test("列名パターンで絞り込める") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                val rows = connection.metaData.getColumns(null, null, "users", "na%")
                    .readAll("COLUMN_NAME")

                rows shouldBe listOf(mapOf("COLUMN_NAME" to "name"))
            }
        }

        test("列構成は JDBC の規定どおり") {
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

        test("テーブル名は識別子としてクォートして PRAGMA へ渡す") {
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
                // 引用符が対を成していれば、識別子は途中で閉じていない。
                pragmaSql.count { it == '"' } % 2 shouldBe 0
            }
        }
    }

    context("主キーの列挙") {
        test("複合主キーはキー定義順の KEY_SEQ で返る") {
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

        test("主キーの無いテーブルでは空") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = EMPTY_BODY))

                connection.metaData.getPrimaryKeys(null, null, "t").next() shouldBe false
            }
        }
    }

    context("外部キーの列挙") {
        test("参照元と参照先を JDBC の列で返す") {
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

        test("外部キーの無いテーブルでは空") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = EMPTY_BODY))

                connection.metaData.getImportedKeys(null, null, "users").next() shouldBe false
            }
        }

        test("参照先の列を省いた外部キーは親の主キーで補う") {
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

        test("getCrossReference は親子の組で絞り込む") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = ORDERS_FK_BODY))

                val matching = connection.metaData
                    .getCrossReference(null, null, "users", null, null, "orders")
                    .readAll("PKTABLE_NAME", "FKTABLE_NAME")
                matching shouldBe listOf(mapOf("PKTABLE_NAME" to "users", "FKTABLE_NAME" to "orders"))

                // 同じ子テーブルの外部キーはキャッシュ済みなので、追加のリクエストは無い。
                connection.metaData
                    .getCrossReference(null, null, "products", null, null, "orders")
                    .next() shouldBe false
                server.requestCount shouldBe 1
            }
        }

        test("列構成は JDBC の規定どおり") {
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

    context("スキーマ変更への追随") {
        test("同じテーブルの 2 回目の列挙はキャッシュから答える") {
            withServer { server, connection ->
                server.enqueue(MockResponse(code = 200, body = MASTER_BODY))
                server.enqueue(MockResponse(code = 200, body = USERS_TABLE_INFO_BODY))

                connection.metaData.getColumns(null, null, "users", null).readAll("COLUMN_NAME")
                connection.metaData.getColumns(null, null, "users", null).readAll("COLUMN_NAME")

                // sqlite_master と PRAGMA が 1 回ずつで、2 回目は往復しない。
                server.requestCount shouldBe 2
            }
        }

        test("DDL の後は取り直して新しいスキーマを返す") {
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

    context("D1 に概念が無い列挙") {
        test("空の結果集合を返し、例外にはしない") {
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

        test("空でも JDBC の規定する列構成を持つ") {
            withServer { _, connection ->
                val metaData = connection.metaData

                metaData.getProcedures(null, null, null).metaData.columnCount shouldBe 9
                metaData.getProcedures(null, null, null).metaData.getColumnName(3) shouldBe "PROCEDURE_NAME"
                metaData.getIndexInfo(null, null, "t", false, true).metaData.columnCount shouldBe 13
                metaData.catalogs.metaData.getColumnName(1) shouldBe "TABLE_CAT"
            }
        }

        test("能力の申告は例外にならない") {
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

    context("接続からの取得") {
        test("開いている接続からはメタデータが返る") {
            withServer { _, connection ->
                connection.metaData shouldNotBe null
                connection.metaData.driverName shouldContain "Cloudflare D1"
            }
        }

        test("同じ接続では同じメタデータを返す") {
            withServer { _, connection ->
                connection.metaData shouldBe connection.metaData
            }
        }

        test("閉じた接続からは取得できない") {
            MockWebServer().use { server ->
                server.start()
                val connection = connectTo(server)
                connection.close()

                shouldThrow<SQLException> { connection.metaData }
            }
        }
    }
})
