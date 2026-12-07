package dev.thinkami.d1jdbc.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf

/**
 * JSON text containing escapes is built from character codes rather than written as escapes
 * in source (to avoid misreading due to notation differences).
 */
internal val BACKSLASH: String = 92.toChar().toString()
internal val QUOTE: String = 34.toChar().toString()
internal val BACKSPACE: Char = 8.toChar()
internal val FORM_FEED: Char = 12.toChar()
internal val EMOJI_GRINNING: String = String(Character.toChars(0x1F600))

internal fun unicodeEscape(hex: String): String = BACKSLASH + "u" + hex

internal fun jsonStringText(body: String): String = QUOTE + body + QUOTE

class JsonParseTest : FunSpec({

    context("D1 response shape") {
        test("nesting of objects, arrays, strings, numbers, and booleans is preserved") {
            val text = """{"success":true,"errors":[],"result":[{"results":[{"id":1,"name":"Zoë"}]}]}"""

            val root = Json.parse(text).shouldBeInstanceOf<JsonObject>()
            root.members["success"] shouldBe JsonBoolean(true)
            root.members["errors"] shouldBe JsonArray(emptyList())

            val result = root.members["result"].shouldBeInstanceOf<JsonArray>()
            val first = result.elements.single().shouldBeInstanceOf<JsonObject>()
            val rows = first.members["results"].shouldBeInstanceOf<JsonArray>()
            val row = rows.elements.single().shouldBeInstanceOf<JsonObject>()
            row.members["id"] shouldBe JsonLong(1)
            row.members["name"] shouldBe JsonString("Zoë")
        }

        test("null values are kept") {
            val root = Json.parse("""{"last_row_id":null}""").shouldBeInstanceOf<JsonObject>()
            root.members["last_row_id"] shouldBe JsonNull
        }

        test("whitespace around values (space / tab / LF / CR) is ignored") {
            Json.parse(" \t\r\n {\n\t\"a\" : [ 1 , 2 ]\r\n} \n") shouldBe
                JsonObject(mapOf("a" to JsonArray(listOf(JsonLong(1), JsonLong(2)))))
        }

        test("empty object and empty array") {
            Json.parse("{}") shouldBe JsonObject(emptyMap())
            Json.parse("[]") shouldBe JsonArray(emptyList())
        }
    }

    context("deeply nested input") {
        test("parses 100 levels of nested arrays") {
            val depth = 100
            val text = "[".repeat(depth) + "1" + "]".repeat(depth)

            var value = Json.parse(text)
            repeat(depth) {
                value = value.shouldBeInstanceOf<JsonArray>().elements.single()
            }
            value shouldBe JsonLong(1)
        }

        test("parses 100 levels of nested objects") {
            val depth = 100
            val text = """{"a":""".repeat(depth) + "1" + "}".repeat(depth)

            var value = Json.parse(text)
            repeat(depth) {
                value = value.shouldBeInstanceOf<JsonObject>().members.getValue("a")
            }
            value shouldBe JsonLong(1)
        }
    }

    context("string escapes and Unicode") {
        test("basic escapes") {
            val text = jsonStringText("a" + BACKSLASH + QUOTE + "b" + BACKSLASH + BACKSLASH + "c" + BACKSLASH + "nd")

            Json.parse(text) shouldBe JsonString("a" + QUOTE + "b" + BACKSLASH + "c\nd")
        }

        test("interprets all two-character escapes") {
            val body = listOf(QUOTE, BACKSLASH, "/", "b", "f", "n", "r", "t")
                .joinToString("") { BACKSLASH + it }

            Json.parse(jsonStringText(body)) shouldBe
                JsonString(QUOTE + BACKSLASH + "/" + BACKSPACE + FORM_FEED + "\n" + "\r" + "\t")
        }

        test("interprets u escapes") {
            val text = jsonStringText(unicodeEscape("0041") + unicodeEscape("20AC"))

            Json.parse(text) shouldBe JsonString("A€")
        }

        test("a surrogate pair is restored as one code point") {
            val text = jsonStringText(unicodeEscape("D83D") + unicodeEscape("DE00"))

            val parsed = Json.parse(text).shouldBeInstanceOf<JsonString>()
            parsed.value.codePointAt(0) shouldBe 0x1F600
            parsed.value.codePointCount(0, parsed.value.length) shouldBe 1
            parsed shouldBe JsonString(EMOJI_GRINNING)
        }

        test("raw emoji are preserved") {
            Json.parse(jsonStringText(EMOJI_GRINNING)) shouldBe JsonString(EMOJI_GRINNING)
        }
    }

    context("number interpretation") {
        test("Long.MAX_VALUE keeps precision") {
            Json.parse("9223372036854775807") shouldBe JsonLong(Long.MAX_VALUE)
        }

        test("Long.MIN_VALUE keeps precision") {
            Json.parse("-9223372036854775808") shouldBe JsonLong(Long.MIN_VALUE)
        }

        test("decimals and exponent notation become Double") {
            Json.parse("3.14") shouldBe JsonDouble(3.14)
            Json.parse("1.0e10") shouldBe JsonDouble(1.0e10)
            Json.parse("1E-3") shouldBe JsonDouble(1E-3)
        }

        test("integers beyond Long range become Double") {
            Json.parse("9223372036854775808") shouldBe JsonDouble(9223372036854775808.0)
            Json.parse("-9223372036854775809") shouldBe JsonDouble(-9223372036854775809.0)
        }

        test("zero and negative zero") {
            Json.parse("0") shouldBe JsonLong(0)
            Json.parse("-0") shouldBe JsonLong(0)
        }
    }

    context("rejecting invalid input") {
        test("truncated input fails with an error position") {
            val ex = shouldThrow<JsonParseException> { Json.parse("""{"success":tru""") }

            ex.position shouldBeGreaterThanOrEqual 0
            ex.message!! shouldContain ex.position.toString()
        }

        test("trailing garbage") {
            shouldThrow<JsonParseException> { Json.parse("{} extra") }
        }

        test("empty string") {
            shouldThrow<JsonParseException> { Json.parse("") }
        }

        test("unterminated string") {
            shouldThrow<JsonParseException> { Json.parse(QUOTE + "abc") }
        }

        test("unknown escape") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText(BACKSLASH + "x")) }
        }

        test("incomplete u escape") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText(BACKSLASH + "u12")) }
        }

        test("non-hex character in a u escape") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText(unicodeEscape("12g4"))) }
        }

        test("raw control character in a string") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText("ab" + 1.toChar() + "c")) }
        }

        test("trailing comma in an array") {
            shouldThrow<JsonParseException> { Json.parse("[1,]") }
        }

        test("trailing comma in an object") {
            shouldThrow<JsonParseException> { Json.parse("""{"a":1,}""") }
        }

        test("unquoted key") {
            shouldThrow<JsonParseException> { Json.parse("{a:1}") }
        }

        test("number with a leading zero") {
            shouldThrow<JsonParseException> { Json.parse("01") }
        }

        test("no digit after the decimal point") {
            shouldThrow<JsonParseException> { Json.parse("1.") }
        }

        test("no digit in the exponent") {
            shouldThrow<JsonParseException> { Json.parse("1e") }
        }

        test("the exception position points at the invalid spot") {
            val ex = shouldThrow<JsonParseException> { Json.parse("""{"a":1,"b":}""") }

            ex.position shouldBe 11
        }
    }
})
