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

/** 8-4-4-4-12 hexadecimal with mixed case. */
private val uuids: Arb<String> = Arb.list(hexDigits, 32..32).map { digits ->
    val text = digits.joinToString("")
    text.substring(0, 8) + "-" + text.substring(8, 12) + "-" + text.substring(12, 16) +
        "-" + text.substring(16, 20) + "-" + text.substring(20, 32)
}

/** Case variations of the subprotocol. */
private val prefixVariants: Arb<String> =
    Arb.list(Arb.boolean(), D1Url.PREFIX.length..D1Url.PREFIX.length).map { flags ->
        D1Url.PREFIX.mapIndexed { i, c -> if (flags[i]) c.uppercaseChar() else c.lowercaseChar() }
            .joinToString("")
    }

private val trailingSlashes: Arb<String> = Arb.of("", "/")

/**
 * Strings whose possible database_id part (the head without query, fragment, and path)
 * is not a UUID. Excludes inputs such as `<uuid>/` that differ only in the trailing element.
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

    test("any UUID is accepted regardless of case and trailing slash") {
        checkAll(uuids, prefixVariants, trailingSlashes) { uuid, prefix, slash ->
            val url = prefix + "//" + uuid + slash

            D1Url.accepts(url) shouldBe true
            D1Url.parse(url, credentials()).databaseId shouldBe uuid
        }
    }

    test("a non-UUID host part is always rejected") {
        checkAll(nonUuids) { host ->
            // Including inputs with '?' '#' '@' '/', no settings can be built in any case.
            shouldThrow<D1UrlException> { D1Url.parse(D1Url.PREFIX + "//" + host, credentials()) }
        }
    }

    test("an unrecognized property key is always rejected and named") {
        val knownKeys = setOf("user", "password", "accountId", "apiToken", "baseUrl")
        checkAll(uuids, Arb.string(1..12).filter { it !in knownKeys && it.isNotBlank() }) { uuid, key ->
            val properties = credentials().apply { setProperty(key, "x") }

            val ex = shouldThrow<D1UrlException> { D1Url.parse(D1Url.PREFIX + "//" + uuid, properties) }
            ex.message!!.contains(key) shouldBe true
        }
    }

    test("the API token does not leak into exception messages") {
        checkAll(nonUuids) { host ->
            val ex = shouldThrow<D1UrlException> { D1Url.parse(D1Url.PREFIX + "//" + host, credentials()) }

            ex.message!!.contains(PROP_API_TOKEN) shouldBe false
        }
    }

    test("a URL for another driver is never accepted in any form") {
        checkAll(Arb.string(0..30).filter { !it.startsWith("jdbc:cloudflare:d1:", ignoreCase = true) }) { url ->
            D1Url.accepts(url) shouldBe false
        }
    }
})
