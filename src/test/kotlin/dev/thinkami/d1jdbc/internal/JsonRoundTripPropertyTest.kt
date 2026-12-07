package dev.thinkami.d1jdbc.internal

import io.kotest.common.ExperimentalKotest
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.double
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.of
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll

/** Excludes NaN / Infinity, which JSON cannot represent. */
private val jsonDoubles: Arb<Double> = Arb.double().map { if (it.isFinite()) it else 0.0 }

/** Generator that reliably hits escapes, surrogates, and non-ASCII. */
private val trickyStrings: Arb<String> = Arb.choice(
    Arb.string(0..12),
    Arb.list(
        Arb.of(
            QUOTE,
            BACKSLASH,
            "/",
            "\n",
            "\r",
            "\t",
            BACKSPACE.toString(),
            FORM_FEED.toString(),
            0.toChar().toString(),
            1.toChar().toString(),
            0x1F.toChar().toString(),
            "Zoë",
            EMOJI_GRINNING,
            0xD83D.toChar().toString(),
            0xDE00.toChar().toString(),
            "a",
            " ",
        ),
        0..8,
    ).map { it.joinToString("") },
)

private val jsonLeaves: Arb<JsonValue> = Arb.choice(
    trickyStrings.map { JsonString(it) },
    Arb.long().map { JsonLong(it) },
    jsonDoubles.map { JsonDouble(it) },
    Arb.boolean().map { JsonBoolean(it) },
    Arb.constant(JsonNull),
)

private fun jsonValues(depth: Int): Arb<JsonValue> =
    if (depth == 0) {
        jsonLeaves
    } else {
        Arb.choice(
            jsonLeaves,
            Arb.list(jsonValues(depth - 1), 0..4).map { JsonArray(it) },
            Arb.list(
                Arb.bind(trickyStrings, jsonValues(depth - 1)) { name, value -> name to value },
                0..4,
            ).map { JsonObject(it.toMap()) },
        )
    }

/** Cuts off nesting at a shallow level (generation cost). Depth itself is covered by example tests. */
private val arbitraryJson: Arb<JsonValue> = jsonValues(depth = 3)

@OptIn(ExperimentalKotest::class)
class JsonRoundTripPropertyTest : FunSpec({

    test("write then parse restores the original value") {
        checkAll(PropTestConfig(iterations = 500), arbitraryJson) { value ->
            Json.parse(Json.write(value)) shouldBe value
        }
    }

    test("Long keeps precision") {
        checkAll(Arb.long()) { n ->
            Json.parse(Json.write(JsonLong(n))) shouldBe JsonLong(n)
        }
    }

    test("finite Double keeps precision") {
        checkAll(jsonDoubles) { d ->
            Json.parse(Json.write(JsonDouble(d))) shouldBe JsonDouble(d)
        }
    }

    test("strings are unchanged by write then parse") {
        checkAll(trickyStrings) { s ->
            Json.parse(Json.write(JsonString(s))) shouldBe JsonString(s)
        }
    }

    test("written JSON text contains no raw control characters") {
        checkAll(arbitraryJson) { value ->
            Json.write(value).none { it.code < 0x20 } shouldBe true
        }
    }

    test("parse then write then parse is stable") {
        checkAll(PropTestConfig(iterations = 300), arbitraryJson) { value ->
            val once = Json.parse(Json.write(value))
            Json.parse(Json.write(once)) shouldBe once
        }
    }
})
