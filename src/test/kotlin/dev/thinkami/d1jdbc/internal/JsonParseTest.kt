package dev.thinkami.d1jdbc.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf

/**
 * エスケープを含む JSON テキストはソース上のエスケープ表記を避け、
 * 文字コードから組み立てる（表記ゆれによる誤読を防ぐため）。
 */
internal val BACKSLASH: String = 92.toChar().toString()
internal val QUOTE: String = 34.toChar().toString()
internal val BACKSPACE: Char = 8.toChar()
internal val FORM_FEED: Char = 12.toChar()
internal val EMOJI_GRINNING: String = String(Character.toChars(0x1F600))

internal fun unicodeEscape(hex: String): String = BACKSLASH + "u" + hex

internal fun jsonStringText(body: String): String = QUOTE + body + QUOTE

class JsonParseTest : FunSpec({

    context("D1 レスポンス形状") {
        test("オブジェクト・配列・文字列・数値・真偽値のネストがそのまま保たれる") {
            val text = """{"success":true,"errors":[],"result":[{"results":[{"id":1,"name":"太郎"}]}]}"""

            val root = Json.parse(text).shouldBeInstanceOf<JsonObject>()
            root.members["success"] shouldBe JsonBoolean(true)
            root.members["errors"] shouldBe JsonArray(emptyList())

            val result = root.members["result"].shouldBeInstanceOf<JsonArray>()
            val first = result.elements.single().shouldBeInstanceOf<JsonObject>()
            val rows = first.members["results"].shouldBeInstanceOf<JsonArray>()
            val row = rows.elements.single().shouldBeInstanceOf<JsonObject>()
            row.members["id"] shouldBe JsonLong(1)
            row.members["name"] shouldBe JsonString("太郎")
        }

        test("null 値を保持する") {
            val root = Json.parse("""{"last_row_id":null}""").shouldBeInstanceOf<JsonObject>()
            root.members["last_row_id"] shouldBe JsonNull
        }

        test("値の前後の空白（space / tab / LF / CR）は無視される") {
            Json.parse(" \t\r\n {\n\t\"a\" : [ 1 , 2 ]\r\n} \n") shouldBe
                JsonObject(mapOf("a" to JsonArray(listOf(JsonLong(1), JsonLong(2)))))
        }

        test("空のオブジェクトと空の配列") {
            Json.parse("{}") shouldBe JsonObject(emptyMap())
            Json.parse("[]") shouldBe JsonArray(emptyList())
        }
    }

    context("ネストの深い入力") {
        test("配列 100 段のネストをパースできる") {
            val depth = 100
            val text = "[".repeat(depth) + "1" + "]".repeat(depth)

            var value = Json.parse(text)
            repeat(depth) {
                value = value.shouldBeInstanceOf<JsonArray>().elements.single()
            }
            value shouldBe JsonLong(1)
        }

        test("オブジェクト 100 段のネストをパースできる") {
            val depth = 100
            val text = """{"a":""".repeat(depth) + "1" + "}".repeat(depth)

            var value = Json.parse(text)
            repeat(depth) {
                value = value.shouldBeInstanceOf<JsonObject>().members.getValue("a")
            }
            value shouldBe JsonLong(1)
        }
    }

    context("文字列エスケープと Unicode") {
        test("基本エスケープ") {
            val text = jsonStringText("a" + BACKSLASH + QUOTE + "b" + BACKSLASH + BACKSLASH + "c" + BACKSLASH + "nd")

            Json.parse(text) shouldBe JsonString("a" + QUOTE + "b" + BACKSLASH + "c\nd")
        }

        test("2 文字エスケープをすべて解釈する") {
            val body = listOf(QUOTE, BACKSLASH, "/", "b", "f", "n", "r", "t")
                .joinToString("") { BACKSLASH + it }

            Json.parse(jsonStringText(body)) shouldBe
                JsonString(QUOTE + BACKSLASH + "/" + BACKSPACE + FORM_FEED + "\n" + "\r" + "\t")
        }

        test("u エスケープを解釈する") {
            val text = jsonStringText(unicodeEscape("0041") + unicodeEscape("3042"))

            Json.parse(text) shouldBe JsonString("Aあ")
        }

        test("サロゲートペアは 1 つのコードポイントとして復元される") {
            val text = jsonStringText(unicodeEscape("D83D") + unicodeEscape("DE00"))

            val parsed = Json.parse(text).shouldBeInstanceOf<JsonString>()
            parsed.value.codePointAt(0) shouldBe 0x1F600
            parsed.value.codePointCount(0, parsed.value.length) shouldBe 1
            parsed shouldBe JsonString(EMOJI_GRINNING)
        }

        test("生の絵文字もそのまま保持される") {
            Json.parse(jsonStringText(EMOJI_GRINNING)) shouldBe JsonString(EMOJI_GRINNING)
        }
    }

    context("数値の解釈") {
        test("Long.MAX_VALUE が精度を失わない") {
            Json.parse("9223372036854775807") shouldBe JsonLong(Long.MAX_VALUE)
        }

        test("Long.MIN_VALUE が精度を失わない") {
            Json.parse("-9223372036854775808") shouldBe JsonLong(Long.MIN_VALUE)
        }

        test("小数と指数表記は Double になる") {
            Json.parse("3.14") shouldBe JsonDouble(3.14)
            Json.parse("1.0e10") shouldBe JsonDouble(1.0e10)
            Json.parse("1E-3") shouldBe JsonDouble(1E-3)
        }

        test("Long の範囲を超える整数は Double になる") {
            Json.parse("9223372036854775808") shouldBe JsonDouble(9223372036854775808.0)
            Json.parse("-9223372036854775809") shouldBe JsonDouble(-9223372036854775809.0)
        }

        test("0 と負のゼロ") {
            Json.parse("0") shouldBe JsonLong(0)
            Json.parse("-0") shouldBe JsonLong(0)
        }
    }

    context("不正入力の拒否") {
        test("途中で切れた入力はエラー位置つきで失敗する") {
            val ex = shouldThrow<JsonParseException> { Json.parse("""{"success":tru""") }

            ex.position shouldBeGreaterThanOrEqual 0
            ex.message!! shouldContain ex.position.toString()
        }

        test("末尾のゴミ") {
            shouldThrow<JsonParseException> { Json.parse("{} extra") }
        }

        test("空文字列") {
            shouldThrow<JsonParseException> { Json.parse("") }
        }

        test("閉じられていない文字列") {
            shouldThrow<JsonParseException> { Json.parse(QUOTE + "abc") }
        }

        test("未知のエスケープ") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText(BACKSLASH + "x")) }
        }

        test("不完全な u エスケープ") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText(BACKSLASH + "u12")) }
        }

        test("u エスケープに 16 進以外が混じる") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText(unicodeEscape("12g4"))) }
        }

        test("文字列中の生の制御文字") {
            shouldThrow<JsonParseException> { Json.parse(jsonStringText("ab" + 1.toChar() + "c")) }
        }

        test("配列の末尾カンマ") {
            shouldThrow<JsonParseException> { Json.parse("[1,]") }
        }

        test("オブジェクトの末尾カンマ") {
            shouldThrow<JsonParseException> { Json.parse("""{"a":1,}""") }
        }

        test("引用符なしのキー") {
            shouldThrow<JsonParseException> { Json.parse("{a:1}") }
        }

        test("先頭ゼロ付きの数値") {
            shouldThrow<JsonParseException> { Json.parse("01") }
        }

        test("小数点の後に数字がない") {
            shouldThrow<JsonParseException> { Json.parse("1.") }
        }

        test("指数部に数字がない") {
            shouldThrow<JsonParseException> { Json.parse("1e") }
        }

        test("例外の位置情報が不正箇所を指す") {
            val ex = shouldThrow<JsonParseException> { Json.parse("""{"a":1,"b":}""") }

            ex.position shouldBe 11
        }
    }
})
