package dev.thinkami.d1jdbc

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

/**
 * Smoke test that only checks the test setup (Kotest FunSpec + kotest-property) works.
 * No network or environment variable dependency.
 */
class TestHarnessSmokeTest : FunSpec({
    test("FunSpec runs") {
        (1 + 1) shouldBe 2
    }

    test("kotest-property runs") {
        checkAll(Arb.int()) { n ->
            (n.toLong() * 2) shouldBe (n.toLong() + n.toLong())
        }
    }
})
