package dev.thinkami.d1jdbc.internal

/** `sqlite_master` から読んだ、利用者に見せるテーブルまたはビュー。[type] は JDBC の TABLE_TYPE。 */
internal data class TableEntry(val name: String, val type: String)

/** `PRAGMA table_info` の 1 行。[ordinal] は 1 始まり、[primaryKeySeq] は 0 なら主キーでない。 */
internal data class ColumnEntry(
    val ordinal: Int,
    val name: String,
    val declaredType: String?,
    val nullable: Boolean,
    val defaultValue: String?,
    val primaryKeySeq: Int,
)

/** `PRAGMA foreign_key_list` の 1 行。[toColumn] が null なら親テーブルの主キーを指す。 */
internal data class ForeignKeyEntry(
    val id: Int,
    val seq: Int,
    val parentTable: String,
    val fromColumn: String,
    val toColumn: String?,
    val onUpdate: String,
    val onDelete: String,
)

/**
 * 接続ごとのスキーマ情報のキャッシュ。
 *
 * IDE のイントロスペクションはテーブル 1 つにつき `PRAGMA table_info` と
 * `PRAGMA foreign_key_list` を繰り返し呼ぶ。D1 は 1 問い合わせ 1 往復の HTTP なので、
 * 素直に毎回送ると往復回数がテーブル数に比例して膨らむ。
 *
 * 古い情報を見せないことの方が大切なので、同じ接続で DDL を実行したら中身を全部捨てる。
 * テーブル単位で無効化しないのは、DDL の頻度が低く、取り直しても安いため
 * （change C design.md D7）。他の接続からの DDL は検知できない。
 */
internal class SchemaCache {

    private var tables: List<TableEntry>? = null
    private val columns = mutableMapOf<String, List<ColumnEntry>>()
    private val foreignKeys = mutableMapOf<String, List<ForeignKeyEntry>>()

    fun tables(load: () -> List<TableEntry>): List<TableEntry> = tables ?: load().also { tables = it }

    fun columns(table: String, load: () -> List<ColumnEntry>): List<ColumnEntry> =
        columns.getOrPut(key(table), load)

    fun foreignKeys(table: String, load: () -> List<ForeignKeyEntry>): List<ForeignKeyEntry> =
        foreignKeys.getOrPut(key(table), load)

    /** スキーマを変えうる文を実行したら、覚えている内容をすべて捨てる。 */
    fun invalidateIfDdl(sql: String) {
        if (SqlClassifier.isDdl(sql)) invalidate()
    }

    fun invalidate() {
        tables = null
        columns.clear()
        foreignKeys.clear()
    }

    /** SQLite のテーブル名照合は大文字小文字を区別しないので、鍵も区別しない。 */
    private fun key(table: String): String = table.lowercase()
}
