package dev.thinkami.d1jdbc.internal

/**
 * JSON values read and written by the D1 HTTP API.
 *
 * Integers and reals are distinct types so row values map correctly to JDBC getLong / getDouble.
 */
sealed interface JsonValue

data class JsonObject(val members: Map<String, JsonValue>) : JsonValue

data class JsonArray(val elements: List<JsonValue>) : JsonValue

data class JsonString(val value: String) : JsonValue

data class JsonLong(val value: Long) : JsonValue

data class JsonDouble(val value: Double) : JsonValue

data class JsonBoolean(val value: Boolean) : JsonValue

data object JsonNull : JsonValue

/** The JSON text was invalid. [position] is the character offset from the start of the input. */
class JsonParseException(message: String, val position: Int) : RuntimeException(message)

private val FORM_FEED: Char = 12.toChar()

/** Sentinel for end of input, using a character that does not appear in JSON text. */
private val END_OF_TEXT: Char = 0.toChar()

/** JSON parser and writer covering what D1 request and response bodies need. */
object Json {

    /** Parses all of [text] as one JSON value. Throws [JsonParseException] if invalid. */
    fun parse(text: String): JsonValue = JsonReader(text).readDocument()

    /** Converts [value] to RFC 8259 JSON text. */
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
                require(value.value.isFinite()) { "JSON cannot represent NaN or Infinity" }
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
                // Unpaired surrogates cannot be encoded in UTF-8, so escape them to preserve them.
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
        if (index != text.length) fail("Extra text after the value")
        return value
    }

    private fun readValue(): JsonValue {
        if (index >= text.length) fail("Missing value")
        return when (val c = text[index]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> JsonString(readString())
            't' -> readKeyword("true", JsonBoolean(true))
            'f' -> readKeyword("false", JsonBoolean(false))
            'n' -> readKeyword("null", JsonNull)
            '-' -> readNumber()
            in '0'..'9' -> readNumber()
            else -> fail("Invalid character '" + c + "' at the start of a value")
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
            if (peek() != '"') fail("An object key must be a string")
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

                else -> fail("Expected ',' or '}' in object")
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

                else -> fail("Expected ',' or ']' in array")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val builder = StringBuilder()
        while (true) {
            if (index >= text.length) fail("Unterminated string")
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

                c.code < 0x20 -> fail("Unescaped control character in string")
                else -> {
                    builder.append(c)
                    index++
                }
            }
        }
    }

    private fun readEscape(): Char {
        if (index >= text.length) fail("Unterminated escape")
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
            else -> fail("Unknown escape '" + c + "'")
        }
    }

    private fun readUnicodeEscape(): Char {
        if (index + 4 > text.length) fail("A u escape needs 4 hex digits")
        var code = 0
        repeat(4) {
            val digit = Character.digit(text[index], 16)
            if (digit < 0) fail("Non-hex character in u escape")
            code = code * 16 + digit
            index++
        }
        return code.toChar()
    }

    private fun readKeyword(keyword: String, value: JsonValue): JsonValue {
        if (!text.startsWith(keyword, index)) fail("Cannot read as '" + keyword + "'")
        index += keyword.length
        return value
    }

    private fun readNumber(): JsonValue {
        val start = index
        if (peek() == '-') index++

        when (peek()) {
            '0' -> index++
            in '1'..'9' -> while (isDigit(peek())) index++
            else -> fail("Number has no integer part")
        }

        var fractional = false
        if (peek() == '.') {
            fractional = true
            index++
            if (!isDigit(peek())) fail("No digit after the decimal point")
            while (isDigit(peek())) index++
        }
        if (peek() == 'e' || peek() == 'E') {
            fractional = true
            index++
            if (peek() == '+' || peek() == '-') index++
            if (!isDigit(peek())) fail("No digit in the exponent")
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
        if (peek() != expected) fail("Expected '" + expected + "'")
        index++
    }

    private fun peek(): Char = if (index < text.length) text[index] else END_OF_TEXT

    private fun isDigit(c: Char): Boolean = c in '0'..'9'

    private fun fail(reason: String): Nothing {
        val from = maxOf(0, index - NEIGHBORHOOD)
        val to = minOf(text.length, index + NEIGHBORHOOD)
        throw JsonParseException(
            "JSON parse failed (position " + index + "): " + reason +
                " near: " + text.substring(from, to),
            index,
        )
    }

    private companion object {
        const val NEIGHBORHOOD = 16
    }
}
