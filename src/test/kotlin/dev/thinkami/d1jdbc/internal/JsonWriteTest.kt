package dev.thinkami.d1jdbc.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

class JsonWriteTest : FunSpec({

    context("リクエストボディの生成") {
        test("SQL 文字列とパラメータ配列を書き出せる") {
            val body = JsonObject(
                linkedMapOf(
                    "sql" to JsonString("SELECT * FROM t WHERE id = ? AND name = ?"),
                    "params" to JsonArray(listOf(JsonLong(1), JsonString("太郎"), JsonNull)),
                ),
            )

            val text = Json.write(body)

            text shouldBe
                """{"sql":"SELECT * FROM t WHERE id = ? AND name = ?","params":[1,"太郎",null]}"""
            Json.parse(text) shouldBe body
        }

        test("空のオブジェクト・配列") {
            Json.write(JsonObject(emptyMap())) shouldBe "{}"
            Json.write(JsonArray(emptyList())) shouldBe "[]"
        }

        test("真偽値と数値") {
            Json.write(JsonBoolean(true)) shouldBe "true"
            Json.write(JsonBoolean(false)) shouldBe "false"
            Json.write(JsonNull) shouldBe "null"
            Json.write(JsonLong(Long.MIN_VALUE)) shouldBe "-9223372036854775808"
            Json.write(JsonDouble(3.14)) shouldBe "3.14"
        }

        test("Double は書き出し後もパースで Double に戻る") {
            Json.parse(Json.write(JsonDouble(1.0e10))) shouldBe JsonDouble(1.0e10)
            Json.parse(Json.write(JsonDouble(-0.5))) shouldBe JsonDouble(-0.5)
        }
    }

    context("エスケープ") {
        test("引用符とバックスラッシュ") {
            val written = Json.write(JsonString("a" + QUOTE + "b" + BACKSLASH + "c"))

            written shouldBe jsonStringText("a" + BACKSLASH + QUOTE + "b" + BACKSLASH + BACKSLASH + "c")
        }

        test("制御文字は生のまま出力されない") {
            val raw = "\n" + "\t" + "\r" + BACKSPACE + FORM_FEED + 1.toChar()

            val written = Json.write(JsonString(raw))

            written shouldBe jsonStringText(
                BACKSLASH + "n" + BACKSLASH + "t" + BACKSLASH + "r" +
                    BACKSLASH + "b" + BACKSLASH + "f" + unicodeEscape("0001"),
            )
            raw.forEach { written shouldNotContain it.toString() }
            Json.parse(written) shouldBe JsonString(raw)
        }

        test("非 ASCII 文字はエスケープせずそのまま出力する") {
            val written = Json.write(JsonString("太郎" + EMOJI_GRINNING))

            written shouldContain "太郎"
            written shouldContain EMOJI_GRINNING
        }

        test("対を成さないサロゲートはエスケープして保存する") {
            val lone = 0xD83D.toChar().toString()

            val written = Json.write(JsonString(lone))

            written shouldBe jsonStringText(unicodeEscape("d83d"))
            Json.parse(written) shouldBe JsonString(lone)
        }
    }
})
