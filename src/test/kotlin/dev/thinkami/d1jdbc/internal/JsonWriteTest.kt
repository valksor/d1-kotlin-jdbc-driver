package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

class JsonWriteTest : FunSpec({

    context("building request bodies") {
        test("writes an SQL string and parameter array") {
            val body = JsonObject(
                linkedMapOf(
                    "sql" to JsonString("SELECT * FROM t WHERE id = ? AND name = ?"),
                    "params" to JsonArray(listOf(JsonLong(1), JsonString("Zoë"), JsonNull)),
                ),
            )

            val text = Json.write(body)

            text shouldBe
                """{"sql":"SELECT * FROM t WHERE id = ? AND name = ?","params":[1,"Zoë",null]}"""
            Json.parse(text) shouldBe body
        }

        test("empty object and array") {
            Json.write(JsonObject(emptyMap())) shouldBe "{}"
            Json.write(JsonArray(emptyList())) shouldBe "[]"
        }

        test("booleans and numbers") {
            Json.write(JsonBoolean(true)) shouldBe "true"
            Json.write(JsonBoolean(false)) shouldBe "false"
            Json.write(JsonNull) shouldBe "null"
            Json.write(JsonLong(Long.MIN_VALUE)) shouldBe "-9223372036854775808"
            Json.write(JsonDouble(3.14)) shouldBe "3.14"
        }

        test("a Double is still parsed as Double after writing") {
            Json.parse(Json.write(JsonDouble(1.0e10))) shouldBe JsonDouble(1.0e10)
            Json.parse(Json.write(JsonDouble(-0.5))) shouldBe JsonDouble(-0.5)
        }
    }

    context("escaping") {
        test("quotes and backslashes") {
            val written = Json.write(JsonString("a" + QUOTE + "b" + BACKSLASH + "c"))

            written shouldBe jsonStringText("a" + BACKSLASH + QUOTE + "b" + BACKSLASH + BACKSLASH + "c")
        }

        test("control characters are not output raw") {
            val raw = "\n" + "\t" + "\r" + BACKSPACE + FORM_FEED + 1.toChar()

            val written = Json.write(JsonString(raw))

            written shouldBe jsonStringText(
                BACKSLASH + "n" + BACKSLASH + "t" + BACKSLASH + "r" +
                    BACKSLASH + "b" + BACKSLASH + "f" + unicodeEscape("0001"),
            )
            raw.forEach { written shouldNotContain it.toString() }
            Json.parse(written) shouldBe JsonString(raw)
        }

        test("non-ASCII characters are output as is without escaping") {
            val written = Json.write(JsonString("Zoë" + EMOJI_GRINNING))

            written shouldContain "Zoë"
            written shouldContain EMOJI_GRINNING
        }

        test("unpaired surrogates are preserved by escaping") {
            val lone = 0xD83D.toChar().toString()

            val written = Json.write(JsonString(lone))

            written shouldBe jsonStringText(unicodeEscape("d83d"))
            Json.parse(written) shouldBe JsonString(lone)
        }
    }
})
