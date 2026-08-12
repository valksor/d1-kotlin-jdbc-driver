package dev.thinkami.d1jdbc

import java.sql.ParameterMetaData
import java.sql.SQLException
import java.sql.Types

/**
 * 準備済み文のパラメータに関する申告。
 *
 * D1 はパラメータの型情報を一切返さないため、確実に分かるのは個数
 * （SQL 中のプレースホルダの数）だけ。型に関する問い合わせには JDBC が
 * 「不明」を表すために用意した値を返し、例外にはしない
 * （JetBrains IDE はグリッド Submit の準備中にここを呼びうるため、
 * 例外にすると編集経路が止まる）。
 */
class D1ParameterMetaData internal constructor(
    private val parameterCount: Int,
) : ParameterMetaData {

    override fun getParameterCount(): Int = parameterCount

    override fun isNullable(param: Int): Int {
        requireInRange(param)
        return ParameterMetaData.parameterNullableUnknown
    }

    /** 型が不明である以上、符号の有無も分からない。控えめに false を返す。 */
    override fun isSigned(param: Int): Boolean {
        requireInRange(param)
        return false
    }

    override fun getPrecision(param: Int): Int {
        requireInRange(param)
        return 0
    }

    override fun getScale(param: Int): Int {
        requireInRange(param)
        return 0
    }

    override fun getParameterType(param: Int): Int {
        requireInRange(param)
        return Types.OTHER
    }

    override fun getParameterTypeName(param: Int): String {
        requireInRange(param)
        return ""
    }

    override fun getParameterClassName(param: Int): String {
        requireInRange(param)
        return java.lang.Object::class.java.name
    }

    /** D1 のパラメータは入力のみ（OUT パラメータを持つ構文が無い）。 */
    override fun getParameterMode(param: Int): Int {
        requireInRange(param)
        return ParameterMetaData.parameterModeIn
    }

    override fun isWrapperFor(iface: Class<*>?): Boolean = iface != null && iface.isInstance(this)

    override fun <T : Any?> unwrap(iface: Class<T>?): T {
        if (iface == null || !iface.isInstance(this)) {
            throw SQLException("このパラメータメタデータは " + iface?.name + " として扱えません", "0A000")
        }
        return iface.cast(this)
    }

    override fun toString(): String = "D1ParameterMetaData(parameters=" + parameterCount + ")"

    private fun requireInRange(param: Int) {
        if (param < 1 || param > parameterCount) {
            throw SQLException(
                "パラメータ番号 " + param + " は範囲外です（1〜" + parameterCount + "）",
                "07009",
            )
        }
    }
}
