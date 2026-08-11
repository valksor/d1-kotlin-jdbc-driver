package dev.thinkami.d1jdbc.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.of
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import java.util.Properties

private const val PROP_ACCOUNT_ID = "11111111111111111111111111111111"
private const val PROP_API_TOKEN = "token-must-not-leak"

private val hexDigits: Arb<Char> = Arb.of(('0'..'9') + ('a'..'f') + ('A'..'F'))

/** 8-4-4-4-12 の 16 進。大文字小文字は混在させる。 */
private val uuids: Arb<String> = Arb.list(hexDigits, 32..32).map { digits ->
    val text = digits.joinToString("")
    text.substring(0, 8) + "-" + text.substring(8, 12) + "-" + text.substring(12, 16) +
        "-" + text.substring(16, 20) + "-" + text.substring(20, 32)
}

/** サブプロトコルの大文字小文字のゆらぎ。 */
private val prefixVariants: Arb<String> =
    Arb.list(Arb.boolean(), D1Url.PREFIX.length..D1Url.PREFIX.length).map { flags ->
        D1Url.PREFIX.mapIndexed { i, c -> if (flags[i]) c.uppercaseChar() else c.lowercaseChar() }
            .joinToString("")
    }

private val trailingSlashes: Arb<String> = Arb.of("", "/")

/**
 * database_id として解釈されうる部分（クエリ・フラグメント・パスを除いた先頭）が
 * UUID 形式にならない文字列。`<uuid>/` のように末尾要素だけが違う入力を除外する。
 */
private val nonUuids: Arb<String> = Arb.string(0..40)
    .filter { text -> !isUuidShaped(text.substringBefore('/').substringBefore('?').substringBefore('#')) }

private fun isUuidShaped(text: String): Boolean =
    Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}").matches(text)

private fun credentials(): Properties = Properties().apply {
    setProperty("user", PROP_ACCOUNT_ID)
    setProperty("password", PROP_API_TOKEN)
}

class D1UrlPropertyTest : FunSpec({

    test("任意の UUID は大文字小文字・末尾スラッシュによらず受理される") {
        checkAll(uuids, prefixVariants, trailingSlashes) { uuid, prefix, slash ->
            val url = prefix + "//" + uuid + slash

            D1Url.accepts(url) shouldBe true
            D1Url.parse(url, credentials()).databaseId shouldBe uuid
        }
    }

    test("UUID 形式でないホスト部は必ず拒否される") {
        checkAll(nonUuids) { host ->
            // '?' '#' '@' '/' を含む入力も含め、いずれにせよ設定は組み立てられない。
            shouldThrow<D1UrlException> { D1Url.parse(D1Url.PREFIX + "//" + host, credentials()) }
        }
    }

    test("認識できないプロパティキーは必ず拒否され、キー名が伝わる") {
        val knownKeys = setOf("user", "password", "accountId", "apiToken", "baseUrl")
        checkAll(uuids, Arb.string(1..12).filter { it !in knownKeys && it.isNotBlank() }) { uuid, key ->
            val properties = credentials().apply { setProperty(key, "x") }

            val ex = shouldThrow<D1UrlException> { D1Url.parse(D1Url.PREFIX + "//" + uuid, properties) }
            ex.message!!.contains(key) shouldBe true
        }
    }

    test("例外メッセージに API トークンが漏れない") {
        checkAll(nonUuids) { host ->
            val ex = shouldThrow<D1UrlException> { D1Url.parse(D1Url.PREFIX + "//" + host, credentials()) }

            ex.message!!.contains(PROP_API_TOKEN) shouldBe false
        }
    }

    test("自ドライバー宛でない URL はどんな形でも受理しない") {
        checkAll(Arb.string(0..30).filter { !it.startsWith("jdbc:cloudflare:d1:", ignoreCase = true) }) { url ->
            D1Url.accepts(url) shouldBe false
        }
    }
})
