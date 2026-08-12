package dev.thinkami.d1jdbc.internal

/**
 * D1 の HTTP API が読み書きする JSON 値。
 *
 * 行の値を JDBC の getLong / getDouble に正しく割り当てられるよう、整数と実数を型で区別する。
 */
sealed interface JsonValue

data class JsonObject(val members: Map<String, JsonValue>) : JsonValue

data class JsonArray(val elements: List<JsonValue>) : JsonValue

data class JsonString(val value: String) : JsonValue

data class JsonLong(val value: Long) : JsonValue

data class JsonDouble(val value: Double) : JsonValue

data class JsonBoolean(val value: Boolean) : JsonValue

data object JsonNull : JsonValue

/** JSON テキストが不正だったことを表す。[position] は入力先頭からの文字位置。 */
class JsonParseException(message: String, val position: Int) : RuntimeException(message)

private val FORM_FEED: Char = 12.toChar()

/** 入力末尾を表す番兵。JSON テキストには現れない文字を使う。 */
private val END_OF_TEXT: Char = 0.toChar()

/** D1 のレスポンス／リクエストボディに必要な範囲の JSON パーサ／ライタ。 */
object Json {

    /** [text] 全体を 1 つの JSON 値としてパースする。不正なら [JsonParseException]。 */
    fun parse(text: String): JsonValue = JsonReader(text).readDocument()

    /** [value] を RFC 8259 準拠の JSON テキストへ変換する。 */
    fun write(value: JsonValue): String = StringBuilder().also { appendValue(value, it) }.toString()

    private fun appendValue(value: JsonValue, out: StringBuilder) {
        when (value) {
            is JsonObject -> {
                out.append('{')
                var first = true
                for ((name, member) in value.members) {
                    if (!first) out.append(',')
                    first = false
                    appendString(name, out)
                    out.append(':')
                    appendValue(member, out)
                }
                out.append('}')
            }

            is JsonArray -> {
                out.append('[')
                value.elements.forEachIndexed { index, element ->
                    if (index > 0) out.append(',')
                    appendValue(element, out)
                }
                out.append(']')
            }

            is JsonString -> appendString(value.value, out)
            is JsonLong -> out.append(value.value)
            is JsonDouble -> {
                require(value.value.isFinite()) { "JSON は NaN と Infinity を表現できません" }
                out.append(value.value)
            }

            is JsonBoolean -> out.append(if (value.value) "true" else "false")
            JsonNull -> out.append("null")
        }
    }

    private fun appendString(value: String, out: StringBuilder) {
        out.append('"')
        var index = 0
        while (index < value.length) {
            val c = value[index]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == FORM_FEED -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c.code < 0x20 -> appendUnicodeEscape(c, out)
                // 対を成さないサロゲートは UTF-8 へ符号化できないため、エスケープして保存する。
                c.isHighSurrogate() -> {
                    val low = value.getOrNull(index + 1)
                    if (low != null && low.isLowSurrogate()) {
                        out.append(c).append(low)
                        index++
                    } else {
                        appendUnicodeEscape(c, out)
                    }
                }

                c.isLowSurrogate() -> appendUnicodeEscape(c, out)
                else -> out.append(c)
            }
            index++
        }
        out.append('"')
    }

    private fun appendUnicodeEscape(c: Char, out: StringBuilder) {
        out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
    }
}

private class JsonReader(private val text: String) {

    private var index = 0

    fun readDocument(): JsonValue {
        skipWhitespace()
        val value = readValue()
        skipWhitespace()
        if (index != text.length) fail("値の後に余分なテキストがあります")
        return value
    }

    private fun readValue(): JsonValue {
        if (index >= text.length) fail("値がありません")
        return when (val c = text[index]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> JsonString(readString())
            't' -> readKeyword("true", JsonBoolean(true))
            'f' -> readKeyword("false", JsonBoolean(false))
            'n' -> readKeyword("null", JsonNull)
            '-' -> readNumber()
            in '0'..'9' -> readNumber()
            else -> fail("値の開始として不正な文字 '" + c + "' があります")
        }
    }

    private fun readObject(): JsonObject {
        expect('{')
        val members = LinkedHashMap<String, JsonValue>()
        skipWhitespace()
        if (peek() == '}') {
            index++
            return JsonObject(members)
        }
        while (true) {
            skipWhitespace()
            if (peek() != '"') fail("オブジェクトのキーは文字列でなければなりません")
            val name = readString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            members[name] = readValue()
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                '}' -> {
                    index++
                    return JsonObject(members)
                }

                else -> fail("オブジェクトに ',' か '}' が必要です")
            }
        }
    }

    private fun readArray(): JsonArray {
        expect('[')
        val elements = ArrayList<JsonValue>()
        skipWhitespace()
        if (peek() == ']') {
            index++
            return JsonArray(elements)
        }
        while (true) {
            skipWhitespace()
            elements.add(readValue())
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                ']' -> {
                    index++
                    return JsonArray(elements)
                }

                else -> fail("配列に ',' か ']' が必要です")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val builder = StringBuilder()
        while (true) {
            if (index >= text.length) fail("文字列が閉じられていません")
            val c = text[index]
            when {
                c == '"' -> {
                    index++
                    return builder.toString()
                }

                c == '\\' -> {
                    index++
                    builder.append(readEscape())
                }

                c.code < 0x20 -> fail("文字列中にエスケープされていない制御文字があります")
                else -> {
                    builder.append(c)
                    index++
                }
            }
        }
    }

    private fun readEscape(): Char {
        if (index >= text.length) fail("エスケープが途中で終わっています")
        val c = text[index]
        index++
        return when (c) {
            '"' -> '"'
            '\\' -> '\\'
            '/' -> '/'
            'b' -> '\b'
            'f' -> FORM_FEED
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> readUnicodeEscape()
            else -> fail("未知のエスケープ '" + c + "' です")
        }
    }

    private fun readUnicodeEscape(): Char {
        if (index + 4 > text.length) fail("u エスケープの 16 進 4 桁が足りません")
        var code = 0
        repeat(4) {
            val digit = Character.digit(text[index], 16)
            if (digit < 0) fail("u エスケープに 16 進以外の文字があります")
            code = code * 16 + digit
            index++
        }
        return code.toChar()
    }

    private fun readKeyword(keyword: String, value: JsonValue): JsonValue {
        if (!text.startsWith(keyword, index)) fail("'" + keyword + "' として解釈できません")
        index += keyword.length
        return value
    }

    private fun readNumber(): JsonValue {
        val start = index
        if (peek() == '-') index++

        when (peek()) {
            '0' -> index++
            in '1'..'9' -> while (isDigit(peek())) index++
            else -> fail("数値の整数部がありません")
        }

        var fractional = false
        if (peek() == '.') {
            fractional = true
            index++
            if (!isDigit(peek())) fail("小数点の後に数字がありません")
            while (isDigit(peek())) index++
        }
        if (peek() == 'e' || peek() == 'E') {
            fractional = true
            index++
            if (peek() == '+' || peek() == '-') index++
            if (!isDigit(peek())) fail("指数部に数字がありません")
            while (isDigit(peek())) index++
        }

        val literal = text.substring(start, index)
        if (!fractional) {
            literal.toLongOrNull()?.let { return JsonLong(it) }
        }
        return JsonDouble(literal.toDouble())
    }

    private fun skipWhitespace() {
        while (index < text.length && isWhitespace(text[index])) index++
    }

    private fun isWhitespace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r'

    private fun expect(expected: Char) {
        if (peek() != expected) fail("'" + expected + "' が必要です")
        index++
    }

    private fun peek(): Char = if (index < text.length) text[index] else END_OF_TEXT

    private fun isDigit(c: Char): Boolean = c in '0'..'9'

    private fun fail(reason: String): Nothing {
        val from = maxOf(0, index - NEIGHBORHOOD)
        val to = minOf(text.length, index + NEIGHBORHOOD)
        throw JsonParseException(
            "JSON のパースに失敗しました（位置 " + index + "）: " + reason +
                " 近傍: " + text.substring(from, to),
            index,
        )
    }

    private companion object {
        const val NEIGHBORHOOD = 16
    }
}
